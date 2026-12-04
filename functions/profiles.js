// Shared profile photos (dogs and members) and the member display name.
// Clients upload to a private staging path; the server re-encodes and publishes, so other
// devices only ever read server-made JPEGs through authenticated Storage reads.
const {getFirestore,FieldValue}=require('firebase-admin/firestore');
const {getStorage}=require('firebase-admin/storage');
const {onCall,HttpsError}=require('firebase-functions/v2/https');
const sharp=require('sharp');
const {authenticated}=require('./policy');
const db=getFirestore();
const bucketName=process.env.PHOTO_BUCKET || `${process.env.GCLOUD_PROJECT || 'dogs-dev-f9a4e'}.firebasestorage.app`;
const bucket=()=>getStorage().bucket(bucketName);
const options={region:'asia-northeast3',maxInstances:2,memory:'512MiB',timeoutSeconds:120};
const fail=(code,message)=>{throw new HttpsError(code,message)};
const id=v=>typeof v==='string' && /^[A-Za-z0-9_-]{1,128}$/.test(v);
const profilePaths=(gid,uid,uploadId)=>({staging:`groups/${gid}/profileUploads/${uid}/${uploadId}.jpg`,
  published:`groups/${gid}/profiles/${uploadId}.jpg`});
const isProfilePath=(gid,p)=>typeof p==='string' && new RegExp(`^groups/${gid}/profiles/[A-Za-z0-9_-]+\\.jpg$`).test(p);

async function member(tx,gid,uid){
  const g=db.doc(`groups/${gid}`);
  const [group,m,user]=await tx.getAll(g,g.collection('members').doc(uid),db.doc(`users/${uid}`));
  if(!group.exists || group.get('status')==='closed' || !m.exists || user.get('active_group_id')!==gid)
    fail('permission-denied','현재 그룹 구성원만 사용할 수 있어요.');
  return {g,m,user};
}
async function publish(gid,uid,uploadId){
  const {staging,published}=profilePaths(gid,uid,uploadId),file=bucket().file(staging);
  let image;
  try {
    const [meta]=await file.getMetadata();
    if(meta.contentType!=='image/jpeg' || Number(meta.size)>5*1024*1024)throw Error('invalid-image');
    const [input]=await file.download({validation:'crc32c'});
    const decoded=sharp(input,{limitInputPixels:24_000_000,failOn:'error'}),m=await decoded.metadata();
    if(m.format!=='jpeg' || !m.width || !m.height)throw Error('invalid-image');
    // Square avatar, metadata stripped. Never publish user-supplied bytes as-is.
    image=await decoded.rotate().resize({width:512,height:512,fit:'cover'}).jpeg({quality:82}).toBuffer();
  } catch(e) {
    if(e.code===404){
      // Response-loss retry: staging was already consumed after a successful publish.
      if((await bucket().file(published).exists())[0])return published;
      fail('failed-precondition','사진 업로드를 먼저 완료해 주세요.');
    }
    if(e.message==='invalid-image' || /image|jpeg|corrupt|pixel|unsupported/i.test(e.message))
      fail('invalid-argument','올바른 JPEG 사진을 선택해 주세요.');
    fail('unavailable','사진을 확인하지 못했어요. 다시 시도해 주세요.');
  }
  await bucket().file(published).save(image,{resumable:false,metadata:{contentType:'image/jpeg',cacheControl:'private,max-age=0'}});
  return published;
}
const remove=async p=>{if(p)await bucket().file(p).delete({ignoreNotFound:true})};

// target: 'dog' (any member, like other dog fields) or 'me'. uploadId null removes the photo.
exports.setProfilePhoto=onCall(options,async r=>{
  const uid=authenticated(r.auth),{groupId:gid,target,dogId,uploadId}=r.data||{};
  if(!id(gid) || !['dog','me'].includes(target) || (target==='dog' && !id(dogId)) || (uploadId!=null && !id(uploadId)))
    fail('invalid-argument','프로필 사진 요청을 확인해 주세요.');
  await db.runTransaction(async tx=>{await member(tx,gid,uid)}); // Check before touching Storage.
  const published=uploadId?await publish(gid,uid,uploadId):'';
  let old;
  try {
    old=await db.runTransaction(async tx=>{
      const {g,m}=await member(tx,gid,uid);
      if(target==='dog'){
        const dog=await tx.get(g.collection('dogs').doc(dogId));
        if(!dog.exists)fail('not-found','삭제된 반려견이에요.');
        tx.update(dog.ref,{photo:published});return dog.get('photo');
      }
      tx.update(m.ref,{photo:published});tx.update(db.doc(`users/${uid}`),{profile_img:published});return m.get('photo');
    });
  } catch(e) { if(published)await remove(published); throw e; }
  // A retry of the same upload republishes to the same path; never delete what is now live.
  if(isProfilePath(gid,old) && old!==published)await remove(old);
  if(uploadId)await remove(profilePaths(gid,uid,uploadId).staging);
  return {photo:published};
});

// Keeps the private profile and the family-visible member name in step.
exports.updateMyName=onCall(options,async r=>{
  const uid=authenticated(r.auth),{groupId:gid,name}=r.data||{};
  if(!id(gid) || typeof name!=='string' || !name.trim() || name.trim().length>20)fail('invalid-argument','이름은 1~20자로 입력해 주세요.');
  await db.runTransaction(async tx=>{
    const {m}=await member(tx,gid,uid);
    tx.update(db.doc(`users/${uid}`),{name:name.trim()});tx.update(m.ref,{display_name:name.trim()});
  });
  return {name:name.trim()};
});

