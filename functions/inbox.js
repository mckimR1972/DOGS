// Server-owned personal inbox. Stable event IDs keep retries from resetting read state.
const {getFirestore, FieldValue}=require('firebase-admin/firestore');
const {createHash}=require('node:crypto');
const db=getFirestore();
const digest=s=>createHash('sha256').update(s).digest('hex');
function notificationRef(uid,key){return db.doc(`users/${uid}/notifications/${digest(key)}`)}
function notify(tx,uid,key,data){const ref=notificationRef(uid,key);tx.create(ref,{id:ref.id,user_id:uid,
  ...data,is_read:false,created_at:FieldValue.serverTimestamp()});}
async function deliver(gid,uid,key,data,eventTime){
  await db.runTransaction(async tx=>{
    const [old,g,m,u]=await tx.getAll(notificationRef(uid,key),db.doc(`groups/${gid}`),db.doc(`groups/${gid}/members/${uid}`),db.doc(`users/${uid}`));
    if(old.exists || !g.exists || g.get('status')==='closed' || !m.exists || u.get('active_group_id')!==gid)return;
    // Do not deliver an old event to someone who joined after it occurred.
    if(eventTime && m.get('joined_at')?.toMillis()>new Date(eventTime).getTime())return;
    notify(tx,uid,key,{group_id:gid,...data});
  });
}
module.exports={notify,deliver,notificationRef};
