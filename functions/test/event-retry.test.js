const {test} = require('node:test');
const assert = require('node:assert/strict');
const {withinEventWindow} = require('../event-retry');
const start = Date.parse('2026-11-29T00:00:00Z');
const event = {id: 'retry-test', type: 'test', time: new Date(start).toISOString()};

test('fresh event executes and preserves handler result', async () => {
  assert.equal(await withinEventWindow(async e => {assert.equal(e, event); return 'done'},
    {now: () => start + 599999})(event), 'done');
});
test('exact ten-minute boundary and older events acknowledge without running', async () => {
  for (const age of [600000, 600001, 86400000]) {
    const logs = [];
    await withinEventWindow(() => assert.fail('expired handler ran'),
      {now: () => start + age, warn: (...v) => logs.push(v)})(event);
    assert.equal(logs.length, 1);
    assert.equal(logs[0][1].reason, 'expired');
    assert.equal(logs[0][1].ageMs, age);
  }
});
test('failures retry only until original timestamp expires, without resetting window', async () => {
  let clock = start, attempts = 0;
  const failure = new Error('temporary database failure');
  const run = withinEventWindow(async () => {attempts++; throw failure},
    {now: () => clock, warn: () => {}});
  await assert.rejects(run(event), e => e === failure);
  clock = start + 599999;
  await assert.rejects(run(event), e => e === failure);
  clock = start + 600000;
  await run(event);
  assert.equal(attempts, 2);
});
test('missing and malformed timestamps are acknowledged with minimal warning', async () => {
  for (const time of [undefined, null, '', 'invalid', 123]) {
    const logs = [];
    await withinEventWindow(() => assert.fail('invalid event ran'),
      {now: () => start, warn: (...v) => logs.push(v)})({...event, time, data: 'private payload'});
    assert.equal(logs[0][1].reason, 'invalid_event_time');
    assert.equal(JSON.stringify(logs).includes('private payload'), false);
  }
});
test('small future timestamp from clock skew is allowed', async () => {
  assert.equal(await withinEventWindow(async () => true,
    {now: () => start - 1000})(event), true);
});
test('all four exported triggers skip expired events before reading data or touching Firestore', async () => {
  const {initializeApp, deleteApp} = require('firebase-admin/app');
  const app = initializeApp({projectId: 'demo-dogs-onboarding'});
  try {
    const triggers = require('../care-requests');
    for (const name of ['onCareTodoWritten', 'onCareLogCreated', 'onCareMemberLeft', 'onCareLeaderChanged']) {
      // No data/params: accessing either would fail. No emulator/network is needed.
      await triggers[name].run({id: name, time: '2000-01-01T00:00:00Z'});
      await triggers[name].run({id: name});
    }
  } finally {await deleteApp(app)}
});
