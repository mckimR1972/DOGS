// Group membership and invitation mutations are server-owned.
const {getFirestore, FieldValue, Timestamp}=require('firebase-admin/firestore');
const {onCall,HttpsError}=require('firebase-functions/v2/https');
const {randomInt,randomUUID,createHash}=require('node:crypto');
const {authenticated}=require('./policy');
const db=getFirestore();
const options={region:'asia-northeast3',maxInstances:2,memory:'256MiB',timeoutSeconds:60};
const alphabet='ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const stamp=()=>FieldValue.serverTimestamp();
const fail=(code,message)=>{throw new HttpsError(code,message)};
const text=(v,max)=>typeof v==='string' && v.trim().length>0 && v.length<=max;
const id=v=>typeof v==='string' && /^[A-Za-z0-9_-]{1,128}$/.test(v);
const hash=v=>createHash('sha256').update(v).digest('hex');
const normalize=v=>typeof v==='string'?v.toUpperCase().replace(/[\s-]/g,''):'';
const unavailable=()=>fail('not-found','사용할 수 없는 초대 코드예요. 그룹장에게 새 코드를 요청해 주세요.');
function uidOf(r){
  const uid=authenticated(r.auth);
  if(!process.env.FUNCTIONS_EMULATOR && !['google.com','password'].includes(r.auth.token.firebase?.sign_in_provider))
    fail('unauthenticated','Google 또는 이메일로 로그인해 주세요.');
  return uid;
}
// Matches UUID.nameUUIDFromBytes in the existing Android setup, preserving local photo mappings.
function stableId(v){const b=createHash('md5').update(v).digest();b[6]=(b[6]&15)|48;b[8]=(b[8]&63)|128;
  const h=b.toString('hex');return `${h.slice(0,8)}-${h.slice(8,12)}-${h.slice(12,16)}-${h.slice(16,20)}-${h.slice(20)}`;}
function setupData(d){
  if(!d || !text(d.name,20) || !text(d.groupName,30) || !Array.isArray(d.pets) || d.pets.length<1 || d.pets.length>20 ||
    !Array.isArray(d.tasks) || d.tasks.length>100)fail('invalid-argument','초기 설정을 확인해 주세요.');
  const ids=new Set(d.pets.map(p=>p.id));
  if(ids.size!==d.pets.length || d.pets.some(p=>!id(p.id)||!text(p.name,20)) ||
    new Set(d.tasks.map(t=>t.id)).size!==d.tasks.length || d.tasks.some(t=>!id(t.id)||!text(t.title,100)||!ids.has(t.petId)||
      typeof t.time!=='string'||!(t.time===''||/^([01][0-9]|2[0-3]):[0-5][0-9]$/.test(t.time))||typeof t.note!=='string'||t.note.length>1000))
    fail('invalid-argument','반려견과 할 일 입력을 확인해 주세요.');
  return d;
}
async function limit(uid,kind,max){
  const ref=db.doc(`groupRateLimits/${uid}_${kind}`),now=Date.now();
  const allowed=await db.runTransaction(async tx=>{const s=await tx.get(ref),d=s.data();
    const fresh=!d || d.until.toMillis()<=now;
    if(!fresh && d.count>=max)return false;
    tx.set(ref,{count:fresh?1:d.count+1,until:Timestamp.fromMillis(fresh?now+600000:d.until.toMillis())});return true;});
  if(!allowed)fail('resource-exhausted','시도가 너무 많아요. 잠시 후 다시 시도해 주세요.');
}
async function leader(tx,gid,uid){
  const [g,m,u]=await tx.getAll(db.doc(`groups/${gid}`),db.doc(`groups/${gid}/members/${uid}`),db.doc(`users/${uid}`));
  if(!g.exists || !m.exists || g.get('leader_id')!==uid || u.get('active_group_id')!==gid)
    fail('permission-denied','현재 그룹장만 초대 코드를 관리할 수 있어요.');
  return g;
}
exports.createCareGroup=onCall(options,async r=>{
  const uid=uidOf(r),d=setupData(r.data),u=db.doc(`users/${uid}`),firstId=stableId(`first-group:${uid}`),replacementId=randomUUID();
  await limit(uid,'create',20);
  return db.runTransaction(async tx=>{
    const user=await tx.get(u);
    if(user.get('active_group_id')) {
      const existing=user.get('active_group_id');
      if(!(await tx.get(db.doc(`groups/${existing}/members/${uid}`))).exists)fail('failed-precondition','그룹 소속 확인이 필요해요.');
      return {groupId:existing}; // Response loss / racing join: never overwrite an existing group.
    }
    const first=await tx.get(db.doc(`groups/${firstId}`));
    const gid=first.exists?replacementId:firstId,g=db.doc(`groups/${gid}`);
    tx.set(u,{id:uid,email:r.auth.token.email||'',name:d.name.trim(),profile_img:user.get('profile_img')||'',active_group_id:gid,schema_version:2});
    tx.create(g,{id:gid,name:d.groupName.trim(),leader_id:uid,invite_code:null,timezone:'Asia/Seoul',created_at:stamp()});
    tx.create(g.collection('members').doc(uid),{group_id:gid,user_id:uid,role:'leader',display_name:d.name.trim(),joined_at:stamp()});
    const dogs=Object.fromEntries(d.pets.map(p=>[p.id,stableId(`${gid}:dog:${p.id}`)]));
    for(const p of d.pets)tx.create(g.collection('dogs').doc(dogs[p.id]),{id:dogs[p.id],group_id:gid,name:p.name.trim(),breed:'',birth:null,weight:null,photo:''});
    for(const t of d.tasks){const tid=stableId(`${gid}:todo:${t.id}`);tx.create(g.collection('todos').doc(tid),{id:tid,group_id:gid,dog_id:dogs[t.petId],title:t.title.trim(),repeat_rule:{frequency:'daily',weekdays:[]},due_at:t.time,created_by:uid,note:t.note});}
    return {groupId:gid};
  });
});
exports.manageGroupInvite=onCall(options,async r=>{
  const uid=uidOf(r),{groupId:gid,action,operationId}=r.data||{};
  if(!id(gid)||!['get','issue','rotate','revoke'].includes(action)||!id(operationId))fail('invalid-argument','초대 요청을 확인해 주세요.');
  await limit(uid,'manage',60);
  const ref=db.doc(`groupInvites/${gid}`);
  // Retry collisions without ever reusing an old code.
  for(let attempt=0;attempt<5;attempt++){
    const code=Array.from({length:8},()=>alphabet[randomInt(alphabet.length)]).join(''),codeHash=hash(code),index=db.doc(`inviteCodeIndex/${codeHash}`);
    const result=await db.runTransaction(async tx=>{
      await leader(tx,gid,uid);
      const snap=await tx.get(ref),old=snap.data(),now=Date.now();
      const valid=old?.status==='active' && old.expires_at.toMillis()>now;
      const output=d=>({code:d.code,expiresAt:d.expires_at.toMillis()});
      if(action==='get')return valid?output(old):{code:null};
      if(old?.operation_id===operationId)return valid?output(old):{code:null};
      if(action==='issue' && valid)return output(old);
      if(action==='revoke'){
        if(old)tx.update(ref,{status:'revoked',operation_id:operationId,updated_at:stamp()});
        return {code:null};
      }
      if((await tx.get(index)).exists)return null;
      const next={code,code_hash:codeHash,group_id:gid,status:'active',expires_at:Timestamp.fromMillis(now+86400000),created_by:uid,operation_id:operationId,updated_at:stamp()};
      tx.set(ref,next);tx.create(index,{group_id:gid,created_at:stamp()});
      return output(next);
    });
    if(result)return result;
  }
  fail('unavailable','코드를 발급하지 못했어요. 다시 시도해 주세요.');
});
async function lookup(tx,code){
  if(!/^[A-HJ-NP-Z2-9]{8}$/.test(code))return unavailable();
  const index=await tx.get(db.doc(`inviteCodeIndex/${hash(code)}`));
  if(!index.exists)return unavailable();
  const gid=index.get('group_id');
  const [invite,group]=await tx.getAll(db.doc(`groupInvites/${gid}`),db.doc(`groups/${gid}`));
  if(!group.exists || group.get('status')==='closed' || invite.get('code_hash')!==hash(code)||invite.get('status')!=='active'||invite.get('expires_at').toMillis()<=Date.now())return unavailable();
  return {gid,group};
}
exports.previewGroupInvite=onCall(options,async r=>{
  const uid=uidOf(r);await limit(uid,'lookup',20);
  return db.runTransaction(async tx=>{
    const {gid,group}=await lookup(tx,normalize(r.data?.code)),user=await tx.get(db.doc(`users/${uid}`));
    const current=user.get('active_group_id');
    if(current && current!==gid)fail('failed-precondition','이미 다른 그룹에 소속되어 있어요.');
    return {groupId:gid,groupName:group.get('name')};
  });
});
exports.joinCareGroup=onCall(options,async r=>{
  const uid=uidOf(r),{groupId:gid,name,operationId}=r.data||{};
  if(!id(gid)||!text(name,20)||!id(operationId))fail('invalid-argument','이름과 참여할 그룹을 확인해 주세요.');
  await limit(uid,'lookup',20);
  const userRef=db.doc(`users/${uid}`),memberRef=db.doc(`groups/${gid}/members/${uid}`);
  return db.runTransaction(async tx=>{
    const [user,member]=await tx.getAll(userRef,memberRef);
    const current=user.get('active_group_id');
    if(current){
      if(current===gid && member.exists)return {groupId:gid};
      fail('failed-precondition','이미 다른 그룹에 소속되어 있어요.');
    }
    const valid=await lookup(tx,normalize(r.data?.code));
    if(valid.gid!==gid)return unavailable();
    if(member.exists)fail('failed-precondition','그룹 소속 정보 확인이 필요해요.');
    const leaderId=valid.group.get('leader_id');
    const leaderMember=db.doc(`groups/${gid}/members/${leaderId}`);
    const [leaderProfile,leaderMembership]=await tx.getAll(db.doc(`users/${leaderId}`),leaderMember);
    if(leaderMembership.exists && !leaderMembership.get('display_name') && text(leaderProfile.get('name'),20))
      tx.update(leaderMember,{display_name:leaderProfile.get('name')});
    tx.set(userRef,{id:uid,email:r.auth.token.email||'',name:name.trim(),profile_img:user.get('profile_img')||'',active_group_id:gid,schema_version:2});
    tx.delete(db.doc(`groups/${gid}/formerMembers/${uid}`));
    tx.create(memberRef,{group_id:gid,user_id:uid,role:'member',display_name:name.trim(),joined_at:stamp()});
    return {groupId:gid};
  });
});

// Permanent operation receipts prevent an old retry from leaving a later rejoined membership.
exports.changeGroupMembership=onCall(options,async r=>{
  const uid=uidOf(r),{groupId:gid,action,targetUid,operationId,closeIfLast}=r.data||{};
  if(!id(gid)||!id(operationId)||!['transfer','leave'].includes(action)||
     (action==='transfer' && (!id(targetUid)||targetUid===uid)))
    fail('invalid-argument','그룹 관리 요청을 확인해 주세요.');
  await limit(uid,'membership',30);
  const receipt=db.doc(`groupOperations/${uid}_${operationId}`),g=db.doc(`groups/${gid}`),u=db.doc(`users/${uid}`),m=g.collection('members').doc(uid);
  const signature={group_id:gid,action,target_uid:targetUid||null,close_if_last:closeIfLast===true};
  return db.runTransaction(async tx=>{
    const [done,group,user,member,invite]=await tx.getAll(receipt,g,u,m,db.doc(`groupInvites/${gid}`));
    if(done.exists){
      if(Object.entries(signature).some(([k,v])=>done.get(k)!==v))fail('invalid-argument','이전 요청과 내용이 달라요. 새로 시도해 주세요.');
      return done.get('result');
    }
    if(!group.exists || group.get('status')==='closed' || !member.exists || user.get('active_group_id')!==gid)
      fail('permission-denied','현재 그룹 구성원만 관리할 수 있어요.');
    let closed=false;
    if(action==='transfer'){
      if(group.get('leader_id')!==uid)fail('permission-denied','현재 그룹장만 위임할 수 있어요.');
      const next=g.collection('members').doc(targetUid),nextUser=db.doc(`users/${targetUid}`);
      const [target,profile]=await tx.getAll(next,nextUser);
      if(!target.exists || profile.get('active_group_id')!==gid)fail('failed-precondition','현재 그룹의 구성원을 선택해 주세요.');
      tx.update(g,{leader_id:targetUid});
      tx.update(m,{role:'member',display_name:user.get('name')});
      tx.update(next,{role:'leader',display_name:profile.get('name')});
      if(invite.exists)tx.update(invite.ref,{status:'revoked',updated_at:stamp()});
    } else {
      if(group.get('leader_id')===uid){
        const members=await tx.get(g.collection('members').limit(2));
        if(members.size!==1)fail('failed-precondition','다른 가족에게 그룹장을 먼저 위임해 주세요.');
        if(closeIfLast!==true)fail('failed-precondition','마지막 구성원은 그룹 종료를 확인한 뒤 탈퇴해 주세요.');
        closed=true;
      }
      // Preserve attribution, not access: formerMembers never qualifies as membership.
      tx.set(g.collection('formerMembers').doc(uid),{user_id:uid,display_name:user.get('name'),left_at:stamp()});
      tx.delete(m);tx.update(u,{active_group_id:null});
      if(closed){tx.update(g,{status:'closed',closed_at:stamp(),leader_id:null});
        if(invite.exists)tx.update(invite.ref,{status:'revoked',updated_at:stamp()});}
    }
    const result={groupId:gid,action,closed};
    tx.create(receipt,{...signature,actor_id:uid,result,created_at:stamp()});
    return result;
  });
});

// Dog deletion cascades in one transaction: its own ToDos go with it, tagged photos become "공통".
// Completion logs and manual care records keep their old dog_id as history.
exports.deleteDog=onCall(options,async r=>{
  const uid=uidOf(r),{groupId:gid,dogId}=r.data||{};
  if(!id(gid)||!id(dogId))fail('invalid-argument','삭제할 반려견을 확인해 주세요.');
  await limit(uid,'dog',30);
  const g=db.doc(`groups/${gid}`),dog=g.collection('dogs').doc(dogId);
  const out=await db.runTransaction(async tx=>{
    const [group,member,user,current]=await tx.getAll(g,g.collection('members').doc(uid),db.doc(`users/${uid}`),dog);
    if(!group.exists || group.get('status')==='closed' || !member.exists || user.get('active_group_id')!==gid)
      fail('permission-denied','현재 그룹 구성원만 관리할 수 있어요.');
    if(group.get('leader_id')!==uid)fail('permission-denied','그룹장만 반려견을 삭제할 수 있어요.');
    if(!current.exists)return {deleted:false,todos:0,photos:0}; // Response-loss retry.
    const [dogs,todos,photos]=await Promise.all([tx.get(g.collection('dogs').limit(2)),
      tx.get(g.collection('todos').where('dog_id','==',dogId)),tx.get(g.collection('photos').where('dog_id','==',dogId))]);
    if(dogs.size<2)fail('failed-precondition','마지막 반려견은 삭제할 수 없어요.');
    if(todos.size+photos.size>450)fail('failed-precondition','연결된 일정·사진이 너무 많아요. 일부를 정리한 뒤 다시 시도해 주세요.');
    for(const t of todos.docs)tx.delete(t.ref);
    for(const p of photos.docs)tx.update(p.ref,{dog_id:null,updated_at:stamp()});
    tx.delete(dog);
    return {deleted:true,todos:todos.size,photos:photos.size,profile:current.get('photo')||''};
  });
  const {profile,...result}=out;
  if(/^groups\/[A-Za-z0-9_-]+\/profiles\/[A-Za-z0-9_-]+\.jpg$/.test(profile||'') && profile.startsWith(`groups/${gid}/`))
    await require('firebase-admin/storage').getStorage().bucket(process.env.PHOTO_BUCKET || `${process.env.GCLOUD_PROJECT || 'dogs-dev-f9a4e'}.firebasestorage.app`)
      .file(profile).delete({ignoreNotFound:true});
  return result;
});
