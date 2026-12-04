// Daily removal of interrupted profile photo uploads (called from cleanAbandonedPhotos).
const {getFirestore}=require('firebase-admin/firestore');
const {getStorage}=require('firebase-admin/storage');
const db=getFirestore();
const bucketName=process.env.PHOTO_BUCKET || `${process.env.GCLOUD_PROJECT || 'dogs-dev-f9a4e'}.firebasestorage.app`;
const bucket=()=>getStorage().bucket(bucketName);
// Staging files are consumed by setProfilePhoto. Ones left behind by an interrupted upload are
// removed once they are older than a day, so an upload still in progress is never touched.
async function cleanProfileUploads({olderThanMs=24*60*60*1000,now=Date.now()}={}){
  const groups=await db.collection('groups').select().get();
  let removed=0;
  for(const g of groups.docs){
    const [list]=await bucket().getFiles({prefix:`groups/${g.id}/profileUploads/`});
    for(const f of list){
      const created=Date.parse(f.metadata.timeCreated);
      if(Number.isFinite(created) && now-created>=olderThanMs){await f.delete({ignoreNotFound:true});removed++;}
    }
  }
  return removed;
}
module.exports={cleanProfileUploads};
