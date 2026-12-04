const {getFirestore} = require('firebase-admin/firestore');
const {onSchedule} = require('firebase-functions/v2/scheduler');
const logger = require('firebase-functions/logger');
const {deliver} = require('./inbox');
const {createReminderEngine} = require('./reminder-core');
const {DEFAULT_ZONE} = require('./schedule');

const engine = createReminderEngine(getFirestore(), {deliver, warn: logger.warn});
// One instance and no platform retries: the cursor already catches up missed minutes on the next run.
exports.sendTodoReminders = onSchedule({region: 'asia-northeast3', schedule: 'every 1 minutes', timeZone: DEFAULT_ZONE,
  retryCount: 0, maxInstances: 1, memory: '256MiB', timeoutSeconds: 120}, async () => {
  const notified = await engine.run();
  if (notified) logger.info('todo_reminders_sent', {notified});
});
