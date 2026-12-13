// ToDo time reminders: turn each due occurrence into inbox notices (FCM follows via onInboxNotificationCreated).
// Kept free of firebase-functions so tests can inject the clock and the inbox writer.
const {DEFAULT_ZONE, dueOn, localMinute} = require('./schedule');
const MINUTE_MS = 60000;
const CATCH_UP_MINUTES = 10; // Same bound as other server events: older occurrences are not notified.
const TITLE = '돌봄 할 시간이에요';
const CURSOR = 'system/todoReminderCursor';

// Epoch minutes to process: after the cursor, never more than CATCH_UP_MINUTES back.
function minutesToProcess(lastMinute, nowMs) {
  const current = Math.floor(nowMs / MINUTE_MS);
  const start = Math.max(Number.isSafeInteger(lastMinute) ? lastMinute + 1 : current, current - CATCH_UP_MINUTES + 1);
  const out = [];
  for (let m = start; m <= current; m++) out.push(m);
  return out;
}

// An accepted care request for this occurrence makes its (still present) acceptor the only recipient.
function chooseRecipients(memberIds, requests, todoId, day) {
  const helper = requests.find(r => r.todo_id === todoId && r.occurrence_day === day &&
    r.status === 'accepted' && memberIds.includes(r.to_user_id));
  return helper ? [helper.to_user_id] : memberIds;
}

const reminderBody = todo => `${String(todo.title).slice(0, 80)} · ${todo.due_at}`;

function createReminderEngine(db, {now = Date.now, deliver, warn = () => {}} = {}) {
  async function processMinute(minute) {
    const scheduledAt = new Date(minute * MINUTE_MS).toISOString();
    const {day, time} = localMinute(minute * MINUTE_MS, DEFAULT_ZONE);
    const todos = await db.collectionGroup('todos').where('due_at', '==', time).get();
    const groups = new Map();
    let notified = 0;
    for (const doc of todos.docs) {
      const groupRef = doc.ref.parent.parent;
      if (!groupRef || doc.ref.path !== `groups/${groupRef.id}/todos/${doc.id}`) continue;
      if (!groups.has(groupRef.id)) groups.set(groupRef.id, (await groupRef.get()).data() || null);
      const group = groups.get(groupRef.id), todo = doc.data();
      if (!group || group.status === 'closed') continue;
      if ((group.timezone || DEFAULT_ZONE) !== DEFAULT_ZONE) {
        warn('todo_reminder_zone_skipped', {groupId: groupRef.id});
        continue;
      }
      if (!dueOn(todo, day)) continue;
      if ((await groupRef.collection('todoLogs').doc(`${doc.id}_${day}`).get()).exists) continue;
      const [members, requests] = await Promise.all([
        groupRef.collection('members').get(),
        groupRef.collection('requests').where('todo_id', '==', doc.id).get(),
      ]);
      const to = chooseRecipients(members.docs.map(m => m.id), requests.docs.map(r => r.data()), doc.id, day);
      // The key fixes one notice per ToDo, day and person, so overlapping runs or a same-day time change cannot repeat it.
      for (const uid of to) {
        await deliver(groupRef.id, uid, `due:${doc.id}:${day}`, {type: 'todo_due', ref_id: doc.id,
          occurrence_day: day, title: TITLE, body: reminderBody(todo)}, scheduledAt);
        notified++;
      }
    }
    return notified;
  }
  async function advance(minute) {
    const ref = db.doc(CURSOR);
    await db.runTransaction(async tx => {
      const last = (await tx.get(ref)).get('last_minute');
      if (!Number.isSafeInteger(last) || last < minute) tx.set(ref, {last_minute: minute});
    });
  }
  // A failure stops before advancing the cursor, so the next run retries that minute while it is still in range.
  async function run() {
    const last = (await db.doc(CURSOR).get()).get('last_minute');
    let notified = 0;
    for (const minute of minutesToProcess(last, now())) {
      notified += await processMinute(minute);
      await advance(minute);
    }
    return notified;
  }
  return {run, processMinute};
}

module.exports = {createReminderEngine, minutesToProcess, chooseRecipients, reminderBody, TITLE, CATCH_UP_MINUTES};
