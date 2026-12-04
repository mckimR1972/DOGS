const {createHash, randomUUID} = require('node:crypto');
const {Timestamp, FieldValue} = require('firebase-admin/firestore');
const {HttpsError} = require('firebase-functions/v2/https');
const {authenticated} = require('./policy');
const WINDOW_MS = 600000;
const TYPES = new Set(['care_request','care_result','change_request','change_result','todo_created','todo_changed','todo_due']);
// Only time reminders carry display text (ToDo title and time); other pushes stay content-free.
const displayFields = n => n.type === 'todo_due' && typeof n.body === 'string' && n.body.trim()
  ? {kind:'todo_due', text:n.body.slice(0,120)} : {};
const hash = value => createHash('sha256').update(value).digest('hex');
const idOK = value => typeof value === 'string' && /^[A-Za-z0-9_-]{1,128}$/.test(value);
const invalidToken = code => ['messaging/registration-token-not-registered','messaging/invalid-registration-token'].includes(code);
const permanentError = code => invalidToken(code) || ['messaging/invalid-argument','messaging/mismatched-credential','messaging/invalid-package-name'].includes(code);
function checkDeviceInput(data) {
  if (!data || !idOK(data.installationId) || !idOK(data.bindingId) ||
      typeof data.secret !== 'string' || !/^[a-f0-9]{64}$/.test(data.secret) ||
      !Number.isSafeInteger(data.revision) || data.revision < 1 || typeof data.enabled !== 'boolean' ||
      typeof data.token !== 'string' || data.token.length < 20 || data.token.length > 4096)
    throw new HttpsError('invalid-argument','기기 알림 등록 정보를 확인해 주세요.');
}
function createPushEngine(db, send, {now = Date.now, warn = () => {}} = {}) {
  const stamp = () => FieldValue.serverTimestamp();
  async function register(request) {
    const uid = authenticated(request.auth), d = request.data;
    checkDeviceInput(d);
    const ref = db.doc(`pushDevices/${d.installationId}`), secretHash = hash(d.secret), tokenHash = hash(d.token);
    return db.runTransaction(async tx => {
      const old = await tx.get(ref), p = old.data();
      if (p && p.secret_hash !== secretHash) throw new HttpsError('permission-denied','기기 등록을 확인할 수 없어요.');
      if (p && d.revision <= p.revision) {
        if (d.revision === p.revision && p.user_id === uid && p.binding_id === d.bindingId && p.token === d.token && p.enabled === d.enabled)
          return {bindingId:p.binding_id, revision:p.revision};
        throw new HttpsError('failed-precondition','더 최신 기기 설정이 있어요. 다시 시도해 주세요.');
      }
      const index = db.doc(`pushTokenIndex/${tokenHash}`), indexed = await tx.get(index);
      if (indexed.exists && indexed.get('installation_id') !== d.installationId)
        throw new HttpsError('already-exists','다른 앱 설치에 연결된 토큰이에요.');
      // Bound authenticated registration abuse; tokens and secrets are never logged.
      const rate = db.doc(`groupRateLimits/${uid}_push`), rateSnap = await tx.get(rate);
      const fresh = !rateSnap.exists || rateSnap.get('until').toMillis() <= now();
      if (!fresh && rateSnap.get('count') >= 60) throw new HttpsError('resource-exhausted','잠시 후 다시 시도해 주세요.');
      tx.set(rate,{count:fresh?1:rateSnap.get('count')+1,until:Timestamp.fromMillis(fresh?now()+WINDOW_MS:rateSnap.get('until').toMillis())});
      if (p?.token_hash && p.token_hash !== tokenHash) tx.delete(db.doc(`pushTokenIndex/${p.token_hash}`));
      const sameBinding = p?.user_id === uid && p?.binding_id === d.bindingId;
      tx.set(ref,{user_id:uid,token:d.token,token_hash:tokenHash,secret_hash:secretHash,binding_id:d.bindingId,
        revision:d.revision,enabled:d.enabled,registered_at:sameBinding?p.registered_at:stamp(),updated_at:stamp()});
      tx.set(index,{installation_id:d.installationId});
      return {bindingId:d.bindingId,revision:d.revision};
    });
  }
  async function unregister(request) {
    const uid = authenticated(request.auth), d = request.data || {};
    if (!idOK(d.installationId) || typeof d.secret !== 'string' || !Number.isSafeInteger(d.revision) || d.revision < 1)
      throw new HttpsError('invalid-argument','기기 정보를 확인해 주세요.');
    await db.runTransaction(async tx => {
      const ref=db.doc(`pushDevices/${d.installationId}`), snap=await tx.get(ref), p=snap.data();
      if (!p) return;
      if (p.secret_hash !== hash(d.secret)) throw new HttpsError('permission-denied','기기 등록을 확인할 수 없어요.');
      // A delayed logout from account A must never unregister the new account B.
      if (p.user_id !== uid || d.revision <= p.revision) return;
      tx.update(ref,{user_id:null,enabled:false,binding_id:'',revision:d.revision,updated_at:stamp()});
    });
    return {disabled:true};
  }
  function eligible(n,g,m,u,device,uid) {
    const created = n?.created_at?.toMillis();
    return n?.user_id === uid && TYPES.has(n.type) && !n.is_read && Number.isFinite(created) &&
      now() < created + WINDOW_MS && g && g.status !== 'closed' && (n.type !== 'change_request' || g.leader_id === uid) && m && u?.active_group_id === n.group_id &&
      device?.user_id === uid && device.enabled === true && !!device.token &&
      device.registered_at?.toMillis() <= created && m.joined_at?.toMillis() <= created;
  }
  async function dispatch(uid,nid) {
    if (!idOK(uid) || !idOK(nid)) return;
    const noticeRef=db.doc(`users/${uid}/notifications/${nid}`), initial=(await noticeRef.get()).data();
    if (!initial || !idOK(initial.group_id) || !TYPES.has(initial.type)) return;
    const devices=await db.collection('pushDevices').where('user_id','==',uid).get();
    let retry=false;
    for (const device of devices.docs) {
      const leaseId=randomUUID(), stateRef=db.doc(`pushDeliveries/${hash(`${uid}:${nid}:${device.id}:${device.get('binding_id')}`)}`);
      const claim=await db.runTransaction(async tx => {
        const [notice,group,member,user,current,state]=await tx.getAll(noticeRef,db.doc(`groups/${initial.group_id}`),
          db.doc(`groups/${initial.group_id}/members/${uid}`),db.doc(`users/${uid}`),device.ref,stateRef);
        const n=notice.data(), d=current.data(), s=state.data();
        if (d?.binding_id !== device.get('binding_id') || !eligible(n,group.data(),member.data(),user.data(),d,uid)) return null;
        if (['sent','permanent_failure'].includes(s?.status)) return null;
        if (s?.status==='sending' && s.lease_until.toMillis()>now()) return {busy:true};
        tx.set(stateRef,{status:'sending',lease_id:leaseId,lease_until:Timestamp.fromMillis(now()+180000),updated_at:stamp()});
        return {token:d.token,binding:d.binding_id,expires:n.created_at.toMillis()+WINDOW_MS,groupId:n.group_id,display:displayFields(n)};
      });
      if (!claim) continue;
      if (claim.busy) {retry=true;continue;}
      if(now()>=claim.expires)continue;
      // External FCM calls must stay outside transactions, which Firestore may repeat.
      try {
        await send({token:claim.token,data:{recipient_uid:uid,notification_id:nid,group_id:claim.groupId,
          binding_id:claim.binding,expires_at:String(claim.expires),...claim.display},android:{priority:'high',ttl:Math.max(0,claim.expires-now())}});
      } catch (error) {
        await db.runTransaction(async tx => {
          const [state,current]=await tx.getAll(stateRef,device.ref);
          if (state.get('lease_id')!==leaseId) return;
          const code=typeof error.code==='string'?error.code:'unknown';
          tx.update(stateRef,{status:permanentError(code)?'permanent_failure':'retry',error_code:code,updated_at:stamp()});
          if (invalidToken(code) && current.get('token')===claim.token && current.get('binding_id')===claim.binding)
            tx.update(device.ref,{enabled:false,updated_at:stamp()});
        });
        if (!permanentError(error.code)) retry=true;
        else warn('push_permanent_failure',{code:error.code});
        continue;
      }
      // A crash here may cause a later duplicate send: the device also deduplicates notification IDs.
      await db.runTransaction(async tx => {
        const state=await tx.get(stateRef);
        if(state.get('lease_id')===leaseId)tx.update(stateRef,{status:'sent',sent_at:stamp()});
      });
    }
    if(retry && now()<initial.created_at.toMillis()+WINDOW_MS)throw new Error('push_retry_pending');
  }
  return {register,unregister,dispatch};
}
module.exports={createPushEngine,WINDOW_MS,checkDeviceInput};
