// Run with the Firestore emulator ONLY. The clock is injected; no FCM is contacted here.
const assert=require('node:assert/strict');
const {randomUUID}=require('node:crypto');
const {initializeApp}=require('firebase-admin/app');
const {getFirestore,Timestamp}=require('firebase-admin/firestore');
assert.equal(process.env.GCLOUD_PROJECT,'demo-dogs-onboarding');
assert.ok(process.env.FIRESTORE_EMULATOR_HOST);
initializeApp({projectId:'demo-dogs-onboarding'});
const db=getFirestore();
const {deliver,notificationRef}=require('../inbox');
const {createReminderEngine}=require('../reminder-core');
let count=0;const ok=s=>{console.log('PASS',++count,s)};
const DAY='2026-12-04'; // Friday
// Each run uses its own wall-clock minute so leftovers from other suites cannot collide.
const at=(hhmm,sec=10)=>Date.parse(`${DAY}T${hhmm}:${String(sec).padStart(2,'0')}+09:00`);
(async()=>{
 const warns=[];let clock=0;
 const engine=createReminderEngine(db,{now:()=>clock,deliver,warn:(...v)=>warns.push(v)});
 const old=Timestamp.fromMillis(at('00:00')-86400000);
 const group=async(extra={})=>{const gid='rem-'+randomUUID();const ids=['leader','mom','kid'].map(r=>`${r}-${randomUUID()}`);
  await db.doc(`groups/${gid}`).set({leader_id:ids[0],timezone:'Asia/Seoul',...extra});
  for(const uid of ids){await db.doc(`users/${uid}`).set({active_group_id:gid});await db.doc(`groups/${gid}/members/${uid}`).set({joined_at:old});}
  return {gid,ids};};
 const todo=(gid,tid,time,extra={})=>db.doc(`groups/${gid}/todos/${tid}`).set({id:tid,group_id:gid,title:'산책 '+tid,due_at:time,
  repeat_rule:{frequency:'daily',weekdays:[]},created_by:'x',note:'',...extra});
 const notice=(uid,tid)=>notificationRef(uid,`due:${tid}:${DAY}`).get();
 const has=async(uid,tid)=>(await notice(uid,tid)).exists;

 // 21:01 — basic delivery and exclusions in one minute.
 const g=await group(),[leader,mom,kid]=g.ids;
 await todo(g.gid,'daily','21:01');
 await todo(g.gid,'monOnly','21:01',{repeat_rule:{frequency:'weekly',weekdays:[1]}});
 await todo(g.gid,'friOnly','21:01',{repeat_rule:{frequency:'weekly',weekdays:[5]}});
 await todo(g.gid,'done','21:01');await db.doc(`groups/${g.gid}/todoLogs/done_${DAY}`).set({todo_id:'done',done_by:mom});
 await todo(g.gid,'untimed','');
 await todo(g.gid,'other','21:02');
 await todo(g.gid,'helped','21:01');
 await db.doc(`groups/${g.gid}/requests/r1`).set({todo_id:'helped',occurrence_day:DAY,status:'accepted',to_user_id:kid,from_user_id:leader});
 await todo(g.gid,'pendingHelp','21:01');
 await db.doc(`groups/${g.gid}/requests/r2`).set({todo_id:'pendingHelp',occurrence_day:DAY,status:'pending',to_user_id:kid,from_user_id:leader});
 const late=`late-${randomUUID()}`;await db.doc(`users/${late}`).set({active_group_id:g.gid});
 await db.doc(`groups/${g.gid}/members/${late}`).set({joined_at:Timestamp.fromMillis(at('21:01',30))});
 const closed=await group({status:'closed'});await todo(closed.gid,'closedTodo','21:01');
 const abroad=await group({timezone:'America/New_York'});await todo(abroad.gid,'abroadTodo','21:01');

 await db.doc('system/todoReminderCursor').delete();
 clock=at('21:01');await engine.run();
 for(const uid of g.ids)assert.ok(await has(uid,'daily'));
 const n=(await notice(mom,'daily')).data();
 assert.equal(n.type,'todo_due');assert.equal(n.ref_id,'daily');assert.equal(n.occurrence_day,DAY);assert.equal(n.group_id,g.gid);
 assert.equal(n.title,'돌봄 할 시간이에요');assert.equal(n.body,'산책 daily · 21:01');assert.equal(n.is_read,false);
 ok('due daily ToDo notifies every member with title and time');
 for(const uid of g.ids)assert.ok(await has(uid,'friOnly'));
 for(const uid of g.ids)assert.ok(!(await has(uid,'monOnly')));ok('weekday rule follows the Seoul calendar day');
 for(const uid of g.ids)assert.ok(!(await has(uid,'done')));ok('already completed occurrence skipped');
 for(const uid of g.ids)assert.ok(!(await has(uid,'untimed'))&&!(await has(uid,'other')));ok('untimed and other-minute ToDos skipped');
 assert.ok(await has(kid,'helped'));assert.ok(!(await has(leader,'helped')));assert.ok(!(await has(mom,'helped')));ok('accepted helper is the only recipient');
 for(const uid of g.ids)assert.ok(await has(uid,'pendingHelp'));ok('pending request does not narrow recipients');
 assert.ok(!(await has(late,'daily')));ok('member who joined after the scheduled time skipped');
 for(const uid of closed.ids)assert.ok(!(await has(uid,'closedTodo')));ok('closed group skipped');
 for(const uid of abroad.ids)assert.ok(!(await has(uid,'abroadTodo')));
 assert.ok(warns.some(w=>w[0]==='todo_reminder_zone_skipped'&&w[1].groupId===abroad.gid));ok('non-Seoul group skipped with a log');

 // Re-processing the same minute keeps one notice and its read state.
 await notificationRef(mom,`due:daily:${DAY}`).update({is_read:true});
 await engine.processMinute(Math.floor(at('21:01')/60000));
 assert.equal((await notice(mom,'daily')).get('is_read'),true);
 const inbox=await db.collection(`users/${mom}/notifications`).where('ref_id','==','daily').where('type','==','todo_due').get();assert.equal(inbox.size,1);
 ok('overlapping runs do not duplicate or reset a notice');

 // Moving the time later on the same day does not notify that occurrence twice.
 await todo(g.gid,'daily','21:03');clock=at('21:03');await engine.run();
 const again=await db.collection(`users/${leader}/notifications`).where('ref_id','==','daily').get();assert.equal(again.size,1);
 ok('same-day time change does not send a second reminder');

 // A missed scheduler run is caught up from the cursor; older minutes beyond the window are not.
 const c=await group(),[cLeader]=c.ids;
 await todo(c.gid,'missed','21:05');await todo(c.gid,'tooOld','20:40');
 await db.doc('system/todoReminderCursor').set({last_minute:Math.floor(at('20:30')/60000)});
 clock=at('21:07');await engine.run();
 assert.ok(await has(cLeader,'missed'));assert.ok(!(await has(cLeader,'tooOld')));
 assert.equal((await db.doc('system/todoReminderCursor').get()).get('last_minute'),Math.floor(at('21:07')/60000));
 ok('catch-up covers the last ten minutes only and advances the cursor');

 // Deleted ToDo and a cursor already ahead are no-ops.
 await todo(c.gid,'gone','21:10');await db.doc(`groups/${c.gid}/todos/gone`).delete();
 clock=at('21:10');await engine.run();assert.ok(!(await has(cLeader,'gone')));ok('deleted ToDo skipped');
 const before=(await db.doc('system/todoReminderCursor').get()).get('last_minute');
 clock=at('21:05');assert.equal(await engine.run(),0);
 assert.equal((await db.doc('system/todoReminderCursor').get()).get('last_minute'),before);ok('cursor never moves backwards');

 console.log(`Passed ${count} todo reminder integration checks.`);process.exit(0);
})().catch(e=>{console.error(e);process.exit(1)});
