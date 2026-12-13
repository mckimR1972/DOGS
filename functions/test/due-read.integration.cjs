// Completing a ToDo occurrence marks its due-time alert read for every member. Emulator only.
const assert=require('node:assert/strict');
const {randomUUID}=require('node:crypto');
const {initializeApp}=require('firebase-admin/app');
const {getFirestore,Timestamp}=require('firebase-admin/firestore');
assert.equal(process.env.GCLOUD_PROJECT,'demo-dogs-onboarding');assert.ok(process.env.FIRESTORE_EMULATOR_HOST);
initializeApp({projectId:'demo-dogs-onboarding'});
const db=getFirestore();
const {deliver,notificationRef}=require('../inbox');
let count=0;const ok=s=>{console.log('PASS',++count,s)};
// Generous wait: on a slow PC each cold function worker can take several seconds and triggers queue up.
const until=async(check,ms=90000)=>{const end=Date.now()+ms;while(Date.now()<end){if(await check())return true;await new Promise(r=>setTimeout(r,300))}return false};
(async()=>{
 const gid='due-read-'+randomUUID(),[a,b]=[randomUUID(),randomUUID()],day='2026-12-04',old=Timestamp.fromMillis(Date.now()-86400000);
 await db.doc(`groups/${gid}`).set({leader_id:a,timezone:'Asia/Seoul'});
 for(const uid of [a,b]){await db.doc(`users/${uid}`).set({active_group_id:gid});await db.doc(`groups/${gid}/members/${uid}`).set({joined_at:old});}
 for(const tid of ['walk','meal'])await db.doc(`groups/${gid}/todos/${tid}`).set({id:tid,group_id:gid,title:tid,due_at:'19:00',repeat_rule:{frequency:'daily',weekdays:[]}});
 for(const uid of [a,b])for(const tid of ['walk','meal'])
  await deliver(gid,uid,`due:${tid}:${day}`,{type:'todo_due',ref_id:tid,occurrence_day:day,title:'돌봄 할 시간이에요',body:tid},new Date());
 const read=async(uid,tid,d=day)=>(await notificationRef(uid,`due:${tid}:${d}`).get()).get('is_read');
 assert.equal(await read(a,'walk'),false);ok('due alerts start unread');

 await db.doc(`groups/${gid}/todoLogs/walk_${day}`).set({id:`walk_${day}`,todo_id:'walk',done_by:b,done_at:Timestamp.now(),occurrence_day:day});
 assert.ok(await until(async()=>await read(a,'walk')===true && await read(b,'walk')===true));ok('completion marks the alert read for every member');
 assert.equal(await read(a,'meal'),false);assert.equal(await read(b,'meal'),false);ok('other ToDo alerts stay unread');

 await deliver(gid,a,`due:meal:2026-12-05`,{type:'todo_due',ref_id:'meal',occurrence_day:'2026-12-05',title:'t',body:'b'},new Date());
 await db.doc(`groups/${gid}/todoLogs/meal_${day}`).set({id:`meal_${day}`,todo_id:'meal',done_by:a,done_at:Timestamp.now(),occurrence_day:day});
 assert.ok(await until(async()=>await read(a,'meal')===true));
 assert.equal(await read(a,'meal','2026-12-05'),false);ok('only the completed day is marked read');
 console.log(`DUE ALERT READ: ${count} checks passed`);process.exit(0);
})().catch(e=>{console.error(e);process.exit(1)});
