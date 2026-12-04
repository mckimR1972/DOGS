// Interrupted profile uploads are removed by the daily cleanup; fresh and published files stay. Emulator only.
const assert=require('node:assert/strict');
const {randomUUID}=require('node:crypto');
const {initializeApp}=require('firebase-admin/app');
const {getFirestore}=require('firebase-admin/firestore');
const {getStorage}=require('firebase-admin/storage');
const project='demo-dogs-onboarding';assert.equal(process.env.GCLOUD_PROJECT,project);assert.ok(process.env.FIREBASE_STORAGE_EMULATOR_HOST);
initializeApp({projectId:project});
const db=getFirestore(),bucket=getStorage().bucket(`${project}.firebasestorage.app`);
const {cleanProfileUploads}=require('../profile-cleanup');
let count=0;const ok=s=>{console.log('PASS',++count,s)};
const exists=async p=>(await bucket.file(p).exists())[0];
(async()=>{
 const gid='cleanup-'+randomUUID();await db.doc(`groups/${gid}`).set({leader_id:'x'});
 const staging=`groups/${gid}/profileUploads/u1/${randomUUID()}.jpg`,published=`groups/${gid}/profiles/${randomUUID()}.jpg`;
 for(const p of [staging,published])await bucket.file(p).save(Buffer.from('jpeg'),{contentType:'image/jpeg'});

 await cleanProfileUploads();
 assert.equal(await exists(staging),true);ok('upload younger than a day is kept');

 const later=Date.now()+25*60*60*1000;
 assert.ok(await cleanProfileUploads({now:later})>=1);
 assert.equal(await exists(staging),false);ok('upload older than a day is removed');
 assert.equal(await exists(published),true);ok('published profile photo is never touched');
 console.log(`PROFILE UPLOAD CLEANUP: ${count} checks passed`);process.exit(0);
})().catch(e=>{console.error(e);process.exit(1)});
