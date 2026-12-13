// Local profile photo + name integration (callable, Firestore and Storage rules). Emulator only.
const assert=require('node:assert/strict');
const {randomUUID}=require('node:crypto');
const {initializeApp,deleteApp}=require('firebase/app');
const {getAuth,connectAuthEmulator,signInAnonymously}=require('firebase/auth');
const {getFirestore,connectFirestoreEmulator,doc,setDoc,getDoc,updateDoc}=require('firebase/firestore');
const {getStorage,connectStorageEmulator,ref,uploadBytes,getBytes}=require('firebase/storage');
const {getFunctions,connectFunctionsEmulator,httpsCallable}=require('firebase/functions');
const admin=require('firebase-admin/app');const {getFirestore:adminDB}=require('firebase-admin/firestore');const {getStorage:adminStorage}=require('firebase-admin/storage');
const sharp=require('sharp');
const project='demo-dogs-onboarding',bucket=`${project}.firebasestorage.app`;
assert.equal(process.env.GCLOUD_PROJECT,project);assert.ok(process.env.FIREBASE_STORAGE_EMULATOR_HOST);
admin.initializeApp({projectId:project,storageBucket:bucket});const db=adminDB(),files=adminStorage().bucket(bucket),apps=[];let count=0;
const ok=s=>{count++;console.log('PASS',s)};
async function denied(p,s){await assert.rejects(p);ok(s)}
async function client(){const app=initializeApp({projectId:project,apiKey:'fake',appId:'profile-test',storageBucket:bucket},randomUUID());apps.push(app);
 const auth=getAuth(app);connectAuthEmulator(auth,'http://127.0.0.1:9099',{disableWarnings:true});await signInAnonymously(auth);
 const fs=getFirestore(app);connectFirestoreEmulator(fs,'127.0.0.1',8080);const st=getStorage(app);connectStorageEmulator(st,'127.0.0.1',9199);
 const fn=getFunctions(app,'asia-northeast3');connectFunctionsEmulator(fn,'127.0.0.1',5001);
 return {uid:auth.currentUser.uid,fs,st,call:async(n,d)=>(await httpsCallable(fn,n,{timeout:120000})(d)).data};}
const exists=async p=>(await files.file(p).exists())[0];
(async()=>{
 const [leader,member,outsider]=await Promise.all([client(),client(),client()]);
 const gid=(await leader.call('createCareGroup',{name:'그룹장',groupName:'프로필 가족',pets:[{id:'p1',name:'모카'},{id:'p2',name:'보리'}],tasks:[]})).groupId;
 const invite=await leader.call('manageGroupInvite',{groupId:gid,action:'issue',operationId:randomUUID()});
 await member.call('joinCareGroup',{groupId:gid,code:invite.code,name:'가족',operationId:randomUUID()});
 const dogs=(await db.collection(`groups/${gid}/dogs`).get()).docs.map(d=>d.data()),moka=dogs.find(d=>d.name==='모카'),bori=dogs.find(d=>d.name==='보리');
 const image=await sharp({create:{width:900,height:600,channels:3,background:'#c08040'}}).jpeg().toBuffer();
 const staging=(c,u)=>`groups/${gid}/profileUploads/${c.uid}/${u}.jpg`;
 const up=(c,u,path=staging(c,u))=>uploadBytes(ref(c.st,path),image,{contentType:'image/jpeg'});

 await denied(up(outsider,'x'),'outsider cannot stage');
 await denied(up(leader,'x',staging(member,'x')),'cannot stage into another member folder');
 await denied(uploadBytes(ref(member.st,staging(member,'png')),image,{contentType:'image/png'}),'non-jpeg staging rejected');
 await denied(uploadBytes(ref(member.st,`groups/${gid}/profiles/forged.jpg`),image,{contentType:'image/jpeg'}),'direct publish blocked');

 const u1=randomUUID();await up(member,u1);
 await denied(getBytes(ref(leader.st,staging(member,u1))),'staging not readable by others');
 const r1=await member.call('setProfilePhoto',{groupId:gid,target:'dog',dogId:moka.id,uploadId:u1});
 assert.equal(r1.photo,`groups/${gid}/profiles/${u1}.jpg`);
 assert.equal((await db.doc(`groups/${gid}/dogs/${moka.id}`).get()).get('photo'),r1.photo);ok('member sets dog photo');
 const meta=await sharp(Buffer.from(await getBytes(ref(leader.st,r1.photo)))).metadata();
 assert.deepEqual([meta.width,meta.height,meta.format],[512,512,'jpeg']);ok('family reads re-encoded 512px square');
 assert.equal(await exists(staging(member,u1)),false);ok('staging removed after publish');
 assert.equal((await member.call('setProfilePhoto',{groupId:gid,target:'dog',dogId:moka.id,uploadId:u1})).photo,r1.photo);
 assert.equal(await exists(r1.photo),true);ok('response-loss retry keeps live photo');
 await denied(getBytes(ref(outsider.st,r1.photo)),'outsider cannot read profile photo');

 const u2=randomUUID();await up(member,u2);
 const r2=await member.call('setProfilePhoto',{groupId:gid,target:'dog',dogId:moka.id,uploadId:u2});
 assert.equal(await exists(r1.photo),false);assert.equal(await exists(r2.photo),true);ok('replacing deletes previous file');

 await denied(updateDoc(doc(member.fs,`groups/${gid}/dogs/${moka.id}`),{photo:'groups/x/profiles/evil.jpg'}),'client cannot write dog photo');
 await updateDoc(doc(member.fs,`groups/${gid}/dogs/${moka.id}`),{name:'모카2'});ok('other dog fields still editable');
 const newDog=randomUUID();
 await denied(setDoc(doc(member.fs,`groups/${gid}/dogs/${newDog}`),{id:newDog,group_id:gid,name:'콩',breed:'',birth:null,weight:null,photo:'x'}),'new dog cannot carry photo');

 await member.call('setProfilePhoto',{groupId:gid,target:'dog',dogId:moka.id,uploadId:null});
 assert.equal((await db.doc(`groups/${gid}/dogs/${moka.id}`).get()).get('photo'),'');assert.equal(await exists(r2.photo),false);ok('remove clears field and file');

 const u3=randomUUID();await up(member,u3);
 const me=await member.call('setProfilePhoto',{groupId:gid,target:'me',uploadId:u3});
 assert.equal((await getDoc(doc(leader.fs,`groups/${gid}/members/${member.uid}`))).get('photo'),me.photo);
 assert.equal((await db.doc(`users/${member.uid}`).get()).get('profile_img'),me.photo);ok('member photo visible to family and mirrored to profile');
 await denied(outsider.call('setProfilePhoto',{groupId:gid,target:'me',uploadId:null}),'outsider cannot set member photo');
 await denied(member.call('setProfilePhoto',{groupId:gid,target:'dog',dogId:'../x',uploadId:null}),'malformed dog id rejected');
 await denied(member.call('setProfilePhoto',{groupId:gid,target:'dog',dogId:moka.id,uploadId:randomUUID()}),'missing upload rejected');

 await member.call('updateMyName',{groupId:gid,name:'  새이름  '});
 assert.equal((await getDoc(doc(leader.fs,`groups/${gid}/members/${member.uid}`))).get('display_name'),'새이름');
 assert.equal((await db.doc(`users/${member.uid}`).get()).get('name'),'새이름');ok('name synced to family list');
 await denied(member.call('updateMyName',{groupId:gid,name:'가'.repeat(21)}),'long name rejected');
 await denied(outsider.call('updateMyName',{groupId:gid,name:'침입'}),'outsider cannot rename in group');

 const u4=randomUUID();await up(leader,u4);
 const boriPhoto=(await leader.call('setProfilePhoto',{groupId:gid,target:'dog',dogId:bori.id,uploadId:u4})).photo;
 await leader.call('deleteDog',{groupId:gid,dogId:bori.id});
 assert.equal(await exists(boriPhoto),false);ok('deleting a dog removes its profile photo');
 console.log(`PROFILES: ${count} checks passed`);
})().then(async()=>{await Promise.all(apps.map(deleteApp));process.exit(0)}).catch(e=>{console.error(e);process.exit(1)});
