const {getFirestore,FieldValue,Timestamp}=require('firebase-admin/firestore');
const {onCall,HttpsError}=require('firebase-functions/v2/https');
const {onDocumentWritten,onDocumentCreated,onDocumentDeleted}=require('firebase-functions/v2/firestore');
const {authenticated}=require('./policy');
const {notify,deliver,notificationRef}=require('./inbox');
const {withinEventWindow}=require('./event-retry');
const {isDeepStrictEqual}=require('node:util');
const db=getFirestore(),stamp=()=>FieldValue.serverTimestamp();
const options={region:'asia-northeast3',maxInstances:2,memory:'256MiB',timeoutSeconds:60};
const id=v=>typeof v==='string' && /^[A-Za-z0-9_-]{1,128}$/.test(v);
const fail=(c,m)=>{throw new HttpsError(c,m)};
const dateOK=s=>typeof s==='string' && /^\d{4}-\d{2}-\d{2}$/.test(s) && !isNaN(Date.parse(s)) && new Date(s).toISOString().slice(0,10)===s;
function today(zone){return new Intl.DateTimeFormat('en-CA',{timeZone:zone||'Asia/Seoul',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date())}
const {dueOn:due}=require('./schedule');
function input(r){const uid=authenticated(r.auth),d=r.data||{};
 if(!id(d.groupId)||!id(d.requestId))fail('invalid-argument','요청 정보를 확인해 주세요.');
 return {uid,d,g:db.doc(`groups/${d.groupId}`),ref:db.doc(`groups/${d.groupId}/requests/${d.requestId}`)};}
async function membership(tx,g,uid){const [group,m,u]=await tx.getAll(g,g.collection('members').doc(uid),db.doc(`users/${uid}`));
 if(!group.exists||group.get('status')==='closed'||!m.exists||u.get('active_group_id')!==g.id)fail('permission-denied','현재 그룹 구성원만 사용할 수 있어요.');
 return {group:group.data(),member:m.data()};}
async function availability(tx,g,p,group){
 const [from,to,fu,tu]=await tx.getAll(g.collection('members').doc(p.from_user_id),g.collection('members').doc(p.to_user_id),db.doc(`users/${p.from_user_id}`),db.doc(`users/${p.to_user_id}`));
 const valid=(m,u,joined)=>m.exists && u.get('active_group_id')===g.id && (!joined || joined.isEqual(m.get('joined_at')));
 let reason=group?.status==='closed'?'종료된 그룹의 요청이에요.':
   !valid(from,fu,p.from_joined_at)||!valid(to,tu,p.to_joined_at)?'요청 당사자의 그룹 소속이 변경됐어요.':'';
 if(!reason && p.occurrence_day && p.occurrence_day<today(group?.timezone))reason='돌봄 날짜가 지난 요청이에요.';
 let todo;
 if(p.todo_id){const [t,log]=await tx.getAll(g.collection('todos').doc(p.todo_id),g.collection('todoLogs').doc(`${p.todo_id}_${p.occurrence_day}`));todo=t.data();
  if(!reason)reason=!t.exists?'연결된 일정이 삭제됐어요.':log.exists?'이미 완료된 돌봄이에요.':!due(todo,p.occurrence_day)?'해당 날짜의 반복 일정이 변경됐어요.':'';
 }
 return {reason,from:from.data(),to:to.data(),todo};
}
function finish(tx,g,ref,p,status,decision,reason,actor,canNotify){
 tx.update(ref,{status,decision,resolution:reason,responded_by:actor,responded_at:stamp()});
 if(canNotify)notify(tx,p.from_user_id,`care:${g.id}:${ref.id}:result`,{group_id:g.id,type:'care_result',ref_id:ref.id,
   title:status==='accepted'?'돌봄 요청을 수락했어요':status==='rejected'?'돌봄 요청을 거절했어요':'돌봄 요청을 처리할 수 없어요',
   body:p.content,occurrence_day:p.occurrence_day||''});
}
exports.sendCareRequest=onCall(options,async r=>{
 const {uid,d,g,ref}=input(r);
 if(!id(d.toUserId)||d.toUserId===uid||typeof d.content!=='string'||!d.content.trim()||d.content.length>1000||
  !dateOK(d.day)||!(d.todoId==null||id(d.todoId)))fail('invalid-argument','받을 가족, 요청 내용과 날짜를 확인해 주세요.');
 const signature={from_user_id:uid,to_user_id:d.toUserId,content:d.content.trim(),todo_id:d.todoId??null,occurrence_day:d.day};
 return db.runTransaction(async tx=>{
  const {group,member}=await membership(tx,g,uid),old=await tx.get(ref);
  if(old.exists){if(Object.keys(signature).some(k=>!isDeepStrictEqual(old.get(k),signature[k])))fail('already-exists','다른 내용으로 사용된 요청 번호예요.');return {status:old.get('status')};}
  const check=await availability(tx,g,signature,group);
  if(check.reason)fail('failed-precondition',check.reason);
  let slot;
  if(signature.todo_id){slot=g.collection('careRequestSlots').doc(`${signature.todo_id}_${d.day}`);const lock=await tx.get(slot);
   if(lock.exists){const active=await tx.get(g.collection('requests').doc(lock.get('request_id')));
    if(active.exists && ['pending','accepted'].includes(active.get('status'))){const prior=await availability(tx,g,active.data(),group);
     if(!prior.reason)fail('already-exists','이 날짜의 돌봄은 이미 다른 요청이 대기 중이거나 수락됐어요. 요청함을 확인해 주세요.');}
   }
  }
  const rate=db.doc(`groupRateLimits/${uid}_careRequest`),limited=await tx.get(rate),now=Date.now(),fresh=!limited.exists||limited.get('until').toMillis()<=now;
  if(!fresh && limited.get('count')>=60)fail('resource-exhausted','요청이 너무 많아요. 잠시 후 다시 시도해 주세요.');
  tx.set(rate,{count:fresh?1:limited.get('count')+1,until:Timestamp.fromMillis(fresh?now+600000:limited.get('until').toMillis())});
  tx.create(ref,{id:ref.id,group_id:g.id,...signature,status:'pending',created_at:stamp(),from_joined_at:member.joined_at,
   to_joined_at:check.to.joined_at,todo_title:check.todo?.title||'',todo_time:check.todo?.due_at||'',resolution:''});
  if(slot)tx.set(slot,{request_id:ref.id});
  notify(tx,d.toUserId,`care:${g.id}:${ref.id}:new`,{group_id:g.id,type:'care_request',ref_id:ref.id,title:'돌봄 요청이 도착했어요',body:signature.content,occurrence_day:d.day});
  return {status:'pending'};
 });
});
exports.respondCareRequest=onCall(options,async r=>{
 const {uid,d,g,ref}=input(r);
 if(!['accept','reject'].includes(d.decision))fail('invalid-argument','수락 또는 거절을 선택해 주세요.');
 return db.runTransaction(async tx=>{
  const {group}=await membership(tx,g,uid),snap=await tx.get(ref),p=snap.data();
  if(!p)fail('not-found','요청을 찾을 수 없어요.');
  if(p.to_user_id!==uid)fail('permission-denied','요청받은 가족만 응답할 수 있어요.');
  if(p.status!=='pending'){if(p.decision===d.decision||p.status==='unavailable')return {status:p.status};fail('failed-precondition','이미 응답한 요청이에요.');}
  const check=await availability(tx,g,p,group),status=check.reason?'unavailable':d.decision==='accept'?'accepted':'rejected';
  finish(tx,g,ref,p,status,d.decision,check.reason,uid,!!check.from);
  return {status};
 });
});
// A delayed trigger always rechecks current documents; it cannot invalidate a newly valid request using stale event data.
async function reconcile(gid,query){const g=db.doc(`groups/${gid}`),rows=await query.get();
 for(const row of rows.docs)await db.runTransaction(async tx=>{
  const [snap,group]=await tx.getAll(row.ref,g),p=snap.data();
  if(!p||p.status!=='pending')return;
  const check=await availability(tx,g,p,group.data());
  if(check.reason)finish(tx,g,row.ref,p,'unavailable','unavailable',check.reason,null,!!check.from);
 });
}
exports.onCareTodoWritten=onDocumentWritten({...options,document:'groups/{gid}/todos/{tid}',retry:true},withinEventWindow(async event=>{
 const {gid,tid}=event.params,g=db.doc(`groups/${gid}`),before=event.data.before.data(),after=event.data.after.data();
 await reconcile(gid,g.collection('requests').where('todo_id','==',tid));
 if(!after)return;
 const editable=x=>x&&['title','dog_id','due_at','note','repeat_rule'].map(k=>x[k]);
 if(before && isDeepStrictEqual(editable(before),editable(after)))return;
 const actor=before?after.updated_by:after.created_by;
 // The proposer already receives the decision notification for an approved change.
 const proposalChanged=after.last_change_request_id && after.last_change_request_id!==before?.last_change_request_id;
 const proposal=proposalChanged?(await g.collection('changeRequests').doc(after.last_change_request_id).get()).data():null;
 const members=await g.collection('members').get();
 for(const m of members.docs)if(m.id!==actor && m.id!==proposal?.proposer_id)await deliver(gid,m.id,`todo:${event.id}`,
  {type:before?'todo_changed':'todo_created',ref_id:tid,title:before?'돌봄 일정이 변경됐어요':'새 돌봄 일정이 생겼어요',body:after.title},event.time);
}));
exports.onCareLogCreated=onDocumentCreated({...options,document:'groups/{gid}/todoLogs/{lid}',retry:true},withinEventWindow(async event=>{
 const p=event.data.data();await reconcile(event.params.gid,db.collection(`groups/${event.params.gid}/requests`).where('todo_id','==',p.todo_id));
 await readDueAlerts(event.params.gid,p.todo_id,p.occurrence_day);
}));
// Once an occurrence is done its "돌봄 할 시간이에요" alert is stale: mark it read for every member.
async function readDueAlerts(gid,tid,day){
 if(!tid || !/^\d{4}-\d{2}-\d{2}$/.test(day||''))return;
 const members=await db.collection(`groups/${gid}/members`).get();
 await Promise.all(members.docs.map(m=>db.runTransaction(async tx=>{
  const ref=notificationRef(m.id,`due:${tid}:${day}`),n=await tx.get(ref);
  if(n.exists && n.get('is_read')===false)tx.update(ref,{is_read:true});
 })));
}
exports.onCareMemberLeft=onDocumentDeleted({...options,document:'groups/{gid}/members/{uid}',retry:true},withinEventWindow(async event=>{
 const {gid,uid}=event.params,requests=db.collection(`groups/${gid}/requests`);
 await reconcile(gid,requests.where('from_user_id','==',uid));await reconcile(gid,requests.where('to_user_id','==',uid));
}));
exports.onCareLeaderChanged=onDocumentWritten({...options,document:'groups/{gid}',retry:true},withinEventWindow(async event=>{
 const before=event.data.before.data(),after=event.data.after.data(),{gid}=event.params;
 if(!before||!after?.leader_id||before.leader_id===after.leader_id)return;
 const pending=await db.collection(`groups/${gid}/changeRequests`).where('status','==','pending').get();
 // Deliver checks membership; the current role is also checked before sending a delayed transfer event.
 const current=await db.doc(`groups/${gid}`).get();if(current.get('leader_id')!==after.leader_id)return;
 for(const p of pending.docs)await deliver(gid,after.leader_id,`leader:${event.id}:${p.id}`,
  {type:'change_request',ref_id:p.id,title:'검토할 변경 제안이 있어요',body:'그룹장으로서 대기 중인 제안을 확인해 주세요.'},event.time);
}));
