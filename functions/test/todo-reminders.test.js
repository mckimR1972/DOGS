const {test} = require('node:test');
const assert = require('node:assert/strict');
const {dueOn, localMinute} = require('../schedule');
const {minutesToProcess, chooseRecipients, reminderBody, CATCH_UP_MINUTES} = require('../reminder-core');
const minuteOf = iso => Math.floor(Date.parse(iso) / 60000);

test('Seoul wall clock and day, including across UTC midnight', () => {
  assert.deepEqual(localMinute(Date.parse('2026-12-04T10:00:30Z')), {day: '2026-12-04', time: '19:00'});
  assert.deepEqual(localMinute(Date.parse('2026-12-04T15:05:00Z')), {day: '2026-12-05', time: '00:05'});
  assert.deepEqual(localMinute(Date.parse('2026-12-04T14:59:59Z')), {day: '2026-12-04', time: '23:59'});
});

test('daily and ISO weekday rules (Mon=1 ... Sun=7)', () => {
  assert.ok(dueOn({repeat_rule: {frequency: 'daily', weekdays: []}}, '2026-12-04'));
  assert.ok(dueOn({repeat_rule: {frequency: 'weekly', weekdays: [5]}}, '2026-12-04')); // Friday
  assert.ok(!dueOn({repeat_rule: {frequency: 'weekly', weekdays: [1, 2]}}, '2026-12-04'));
  assert.ok(dueOn({repeat_rule: {frequency: 'weekly', weekdays: [7]}}, '2026-12-06')); // Sunday
  assert.ok(!dueOn({}, '2026-12-04'));
});

test('minutes after the cursor are processed, bounded to the catch-up window', () => {
  const now = Date.parse('2026-12-04T10:00:40Z'), current = minuteOf('2026-12-04T10:00:00Z');
  assert.deepEqual(minutesToProcess(undefined, now), [current]);
  assert.deepEqual(minutesToProcess(current, now), []);
  assert.deepEqual(minutesToProcess(current - 3, now), [current - 2, current - 1, current]);
  const long = minutesToProcess(current - 60, now);
  assert.equal(long.length, CATCH_UP_MINUTES);
  assert.equal(long.at(-1), current);
  assert.deepEqual(minutesToProcess(current + 5, now), []); // A cursor ahead of the clock never goes backwards.
});

test('accepted acceptor for the same occurrence wins, otherwise everyone', () => {
  const members = ['leader', 'mom', 'kid'];
  const req = (o = {}) => ({todo_id: 't1', occurrence_day: '2026-12-04', status: 'accepted', to_user_id: 'kid', ...o});
  assert.deepEqual(chooseRecipients(members, [], 't1', '2026-12-04'), members);
  assert.deepEqual(chooseRecipients(members, [req()], 't1', '2026-12-04'), ['kid']);
  assert.deepEqual(chooseRecipients(members, [req({status: 'pending'})], 't1', '2026-12-04'), members);
  assert.deepEqual(chooseRecipients(members, [req({status: 'rejected'})], 't1', '2026-12-04'), members);
  assert.deepEqual(chooseRecipients(members, [req({occurrence_day: '2026-12-05'})], 't1', '2026-12-04'), members);
  assert.deepEqual(chooseRecipients(members, [req({todo_id: 't2'})], 't1', '2026-12-04'), members);
  assert.deepEqual(chooseRecipients(members, [req({to_user_id: 'left-group'})], 't1', '2026-12-04'), members);
});

test('body is the ToDo title and time, with the title capped', () => {
  assert.equal(reminderBody({title: '저녁 산책', due_at: '19:00'}), '저녁 산책 · 19:00');
  assert.equal(reminderBody({title: 'x'.repeat(200), due_at: '07:30'}), 'x'.repeat(80) + ' · 07:30');
});
