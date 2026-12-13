// Proposal creation and resolution are server-owned; approval and Todo mutation commit together.
const {getFirestore, FieldValue, Timestamp}=require('firebase-admin/firestore');
const {onCall,HttpsError}=require('firebase-functions/v2/https');
const {isDeepStrictEqual}=require('node:util');
const {authenticated}=require('./policy');
const {notify}=require('./inbox');
const db=getFirestore();
const options={region:'asia-northeast3',maxInstances:2,memory:'256MiB',timeoutSeconds:60};
const id=v=>typeof v==='string' && /^[A-Za-z0-9_-]{1,128}$/.test(v);
const fail=(c,m)=>{throw new HttpsError(c,m)};
const stamp=()=>FieldValue.serverTimestamp();
function fields(d){
  if(!d || typeof d!=='object' || Array.isArray(d) ||
    Object.keys(d).sort().join(',')!=='dog_id,due_at,note,repeat_rule,title' ||
    typeof d.title!=='string' || !d.title.trim() || d.title.length>100 ||
    typeof d.note!=='string' || d.note.length>1000 || typeof d.due_at!=='string' ||
    !(d.due_at==='' || /^([01][0-9]|2[0-3]):[0-5][0-9]$/.test(d.due_at)) ||
    !(d.dog_id===null || id(d.dog_id)))fail('invalid-argument','변경할 일정 정보를 확인해 주세요.');
  const rule=d.repeat_rule;
  if(!rule || Object.keys(rule).sort().join(',')!=='frequency,weekdays' || !Array.isArray(rule.weekdays) ||
    rule.weekdays.some(x=>!Number.isInteger(x)||x<1||x>7) || new Set(rule.weekdays).size!==rule.weekdays.length ||
    !((rule.frequency==='daily' && rule.weekdays.length===0) || (rule.frequency==='weekly' && rule.weekdays.length>0)))
    fail('invalid-argument','반복 요일을 확인해 주세요.');
  return {title:d.title,due_at:d.due_at,dog_id:d.dog_id,note:d.note,
    repeat_rule:{frequency:rule.frequency,weekdays:[...rule.weekdays].sort((a,b)=>a-b)}};
}
function todoFields(todo){return fields({title:todo.title,due_at:todo.due_at,dog_id:todo.dog_id??null,
  note:todo.note||'',repeat_rule:todo.repeat_rule});}
function input(r){
  const uid=authenticated(r.auth),d=r.data||{};
  if(!id(d.groupId)||!id(d.todoId)||!id(d.requestId))fail('invalid-argument','제안 정보를 확인해 주세요.');
  return {uid,d,group:db.doc(`groups/${d.groupId}`),ref:db.doc(`groups/${d.groupId}/changeRequests/${d.requestId}`)};
}
async function member(tx,group,uid){
  const [g,m,u]=await tx.getAll(group,group.collection('members').doc(uid),db.doc(`users/${uid}`));
  if(!g.exists || g.get('status')==='closed' || !m.exists || u.get('active_group_id')!==group.id)
    fail('permission-denied','현재 그룹 구성원만 사용할 수 있어요.');
  return g.data();
}
exports.proposeTodoChange=onCall(options,async r=>{
  const {uid,d,group,ref}=input(r),base=fields(d.base),payload=fields(d.payload),reason=d.reason??'';
  if(typeof reason!=='string'||reason.length>500)fail('invalid-argument','제안 이유는 500자까지 입력해 주세요.');
  if(isDeepStrictEqual(base,payload))fail('invalid-argument','변경할 내용을 입력해 주세요.');
  return db.runTransaction(async tx=>{
    const g=await member(tx,group,uid),old=await tx.get(ref);
    if(old.exists){
      const p=old.data();
      if(p.proposer_id!==uid || p.todo_id!==d.todoId || !isDeepStrictEqual(p.base,base) ||
        !isDeepStrictEqual(p.payload,payload) || p.reason!==reason)fail('already-exists','다른 제안에 사용된 요청 번호예요.');
      return {status:p.status};
    }
    if(g.leader_id===uid)fail('permission-denied','그룹장은 일정을 직접 수정해 주세요.');
    const todo=await tx.get(group.collection('todos').doc(d.todoId));
    if(!todo.exists)fail('not-found','이미 삭제된 일정이에요.');
    if(!isDeepStrictEqual(todoFields(todo.data()),base))fail('failed-precondition','일정이 변경됐어요. 닫고 최신 일정으로 다시 제안해 주세요.');
    if(payload.dog_id && !(await tx.get(group.collection('dogs').doc(payload.dog_id))).exists)
      fail('invalid-argument','현재 그룹의 반려견을 선택해 주세요.');
    const rate=db.doc(`groupRateLimits/${uid}_todoChange`),limit=await tx.get(rate),now=Date.now();
    const fresh=!limit.exists || limit.get('until').toMillis()<=now;
    if(!fresh && limit.get('count')>=60)fail('resource-exhausted','제안이 너무 많아요. 잠시 후 다시 시도해 주세요.');
    tx.set(rate,{count:fresh?1:limit.get('count')+1,until:Timestamp.fromMillis(fresh?now+600000:limit.get('until').toMillis())});
    tx.create(ref,{id:d.requestId,todo_id:d.todoId,proposer_id:uid,base,payload,reason,status:'pending',created_at:stamp()});
    notify(tx,g.leader_id,`change:${group.id}:${d.requestId}:new`,{group_id:group.id,type:'change_request',ref_id:d.requestId,title:'ToDo 변경 제안이 도착했어요',body:payload.title});
    return {status:'pending'};
  });
});
exports.resolveTodoChange=onCall(options,async r=>{
  const {uid,d,group,ref}=input(r);
  if(!['approve','reject'].includes(d.decision))fail('invalid-argument','승인 또는 거절을 선택해 주세요.');
  return db.runTransaction(async tx=>{
    const g=await member(tx,group,uid);
    if(g.leader_id!==uid)fail('permission-denied','현재 그룹장만 제안을 처리할 수 있어요.');
    const snap=await tx.get(ref),p=snap.data();
    if(!p || p.todo_id!==d.todoId)fail('not-found','제안을 찾을 수 없어요.');
    if(p.status!=='pending'){
      if(p.decision===d.decision)return {status:p.status};
      fail('failed-precondition','이미 처리된 제안이에요.');
    }
    let status='rejected',resolution='';
    const todoRef=group.collection('todos').doc(p.todo_id);
    let proposed;
    const proposerCurrent=await tx.get(group.collection('members').doc(p.proposer_id));
    if(d.decision==='approve'){
      const [todo,proposer]=await tx.getAll(todoRef,group.collection('members').doc(p.proposer_id));
      if(!todo.exists)resolution='일정이 삭제되어 적용하지 않았어요.';
      else if(!proposer.exists)resolution='제안자가 그룹을 탈퇴하여 적용하지 않았어요.';
      else {
        try {
          proposed=fields(p.payload);
          if(!isDeepStrictEqual(fields(p.base),todoFields(todo.data())))resolution='제안 후 일정이 변경되어 적용하지 않았어요. 최신 일정으로 다시 제안해 주세요.';
        } catch { resolution='이전 형식의 제안이에요. 최신 일정으로 다시 제안해 주세요.'; }
        if(!resolution && proposed.dog_id && !(await tx.get(group.collection('dogs').doc(proposed.dog_id))).exists)
          resolution='반려견 정보가 변경되어 적용하지 않았어요.';
      }
      status=resolution?'conflict':'approved';
    }
    // All reads precede all writes. A racing edit/delete/transfer forces transaction retry.
    if(status==='approved')tx.update(todoRef,{...proposed,updated_by:uid,last_change_request_id:ref.id});
    tx.update(ref,{status,decision:d.decision,resolution,resolved_by:uid,resolved_at:stamp()});
    if(proposerCurrent.exists)notify(tx,p.proposer_id,`change:${group.id}:${ref.id}:result`,{group_id:group.id,type:'change_result',ref_id:ref.id,title:status==='approved'?'변경 제안이 승인됐어요':status==='rejected'?'변경 제안이 거절됐어요':'변경 제안을 적용할 수 없어요',body:resolution||p.payload?.title||'처리 결과를 확인해 주세요.'});
    return {status};
  });
});
