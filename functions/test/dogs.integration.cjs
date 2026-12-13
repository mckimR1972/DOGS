// Local dog add/delete integration (callable + rules). Emulator only, no production data.
const assert=require('node:assert/strict');
const {randomUUID}=require('node:crypto');
const {initializeApp,deleteApp}=require('firebase/app');
const {getAuth,connectAuthEmulator,signInAnonymously}=require('firebase/auth');
const {getFirestore,connectFirestoreEmulator,doc,setDoc,deleteDoc}=require('firebase/firestore');
const {getFunctions,connectFunctionsEmulator,httpsCallable}=require('firebase/functions');
const admin=require('firebase-admin/app');const {getFirestore:adminDB,Timestamp}=require('firebase-admin/firestore');
const project='demo-dogs-onboarding';assert.equal(process.env.GCLOUD_PROJECT,project);assert.ok(process.env.FIRESTORE_EMULATOR_HOST);
admin.initializeApp({projectId:project});const db=adminDB(),apps=[];let count=0;
const ok=s=>{count++;console.log('PASS',s)};
async function denied(p,code,s){await assert.rejects(p,e=>e.code===code);ok(s)}
async function client(){const app=initializeApp({projectId:project,apiKey:'fake',appId:'dogs-test'},randomUUID());apps.push(app);
 const auth=getAuth(app);connectAuthEmulator(auth,'http://127.0.0.1:9099',{disableWarnings:true});await signInAnonymously(auth);
 const fs=getFirestore(app);connectFirestoreEmulator(fs,'127.0.0.1',8080);const fn=getFunctions(app,'asia-northeast3');connectFunctionsEmulator(fn,'127.0.0.1',5001);
 return {uid:auth.currentUser.uid,fs,call:async(n,d)=>(await httpsCallable(fn,n)(d)).data};}
const seed={name:'그룹장',groupName:'반려견 테스트 가족',pets:[{id:'pet-1',name:'모카'},{id:'pet-2',name:'보리'}],
 tasks:[{id:'t1',title:'모카 산책',time:'19:00',petId:'pet-1',note:''},{id:'t2',title:'모카 밥',time:'',petId:'pet-1',note:''},{id:'t3',title:'보리 산책',time:'',petId:'pet-2',note:''}]};
const del=(c,gid,dogId)=>c.call('deleteDog',{groupId:gid,dogId});
(async()=>{
 const [leader,member,outsider]=await Promise.all([client(),client(),client()]);
 const gid=(await leader.call('createCareGroup',seed)).groupId,g=db.doc(`groups/${gid}`);
 const invite=await leader.call('manageGroupInvite',{groupId:gid,action:'issue',operationId:randomUUID()});
 await member.call('joinCareGroup',{groupId:gid,code:invite.code,name:'가족',operationId:randomUUID()});
 const dogs=(await g.collection('dogs').get()).docs.map(d=>d.data());
 const moka=dogs.find(d=>d.name==='모카').id,bori=dogs.find(d=>d.name==='보리').id;

 const added=randomUUID();
 await setDoc(doc(member.fs,`groups/${gid}/dogs/${added}`),{id:added,group_id:gid,name:'콩이',breed:'',birth:null,weight:null,photo:''});
 assert.equal((await g.collection('dogs').get()).size,3);ok('member can add a dog');
 await denied(setDoc(doc(member.fs,`groups/${gid}/dogs/${randomUUID()}`),{id:'x',group_id:gid,name:'',breed:'',birth:null,weight:null,photo:''}),'permission-denied','invalid dog rejected');
 await denied(deleteDoc(doc(leader.fs,`groups/${gid}/dogs/${added}`)),'permission-denied','direct client delete stays blocked');

 await denied(del(member,gid,moka),'functions/permission-denied','member cannot delete dog');
 await denied(del(outsider,gid,moka),'functions/permission-denied','outsider cannot delete dog');
 await denied(leader.call('deleteDog',{groupId:gid,dogId:'../x'}),'functions/invalid-argument','malformed id rejected');

 const mokaTodo=(await g.collection('todos').where('dog_id','==',moka).get()).docs[0];
 await g.collection('todoLogs').doc(`${mokaTodo.id}_2026-12-04`).set({id:`${mokaTodo.id}_2026-12-04`,todo_id:mokaTodo.id,done_by:leader.uid,
  done_at:Timestamp.now(),occurrence_day:'2026-12-04',title:'모카 산책',dog_id:moka});
 await g.collection('photos').doc('p1').set({id:'p1',group_id:gid,dog_id:moka,uploader_id:leader.uid,status:'ready',created_at:Timestamp.now()});
 await g.collection('photos').doc('p2').set({id:'p2',group_id:gid,dog_id:bori,uploader_id:leader.uid,status:'ready',created_at:Timestamp.now()});

 const result=await del(leader,gid,moka);
 assert.deepEqual(result,{deleted:true,todos:2,photos:1});
 assert.equal((await g.collection('dogs').doc(moka).get()).exists,false);ok('leader deletes dog');
 const left=(await g.collection('todos').get()).docs.map(d=>d.get('title'));
 assert.deepEqual(left,['보리 산책']);ok('only that dog\'s todos are deleted');
 assert.equal((await g.collection('photos').doc('p1').get()).get('dog_id'),null);
 assert.equal((await g.collection('photos').doc('p2').get()).get('dog_id'),bori);ok('tagged photos become common, others untouched');
 assert.equal((await g.collection('todoLogs').doc(`${mokaTodo.id}_2026-12-04`).get()).exists,true);ok('completion history kept');
 assert.deepEqual(await del(leader,gid,moka),{deleted:false,todos:0,photos:0});ok('retry after delete is harmless');

 const tid=randomUUID();
 await denied(setDoc(doc(leader.fs,`groups/${gid}/todos/${tid}`),{id:tid,group_id:gid,dog_id:moka,title:'유령',repeat_rule:{frequency:'daily',weekdays:[]},
  due_at:'',created_by:leader.uid,note:'',updated_by:leader.uid}),'permission-denied','todo cannot reference deleted dog');

 await del(leader,gid,added);
 await denied(del(leader,gid,bori),'functions/failed-precondition','last dog cannot be deleted');
 assert.equal((await g.collection('dogs').get()).size,1);ok('one dog remains');
 console.log(`DOG MANAGEMENT: ${count} checks passed`);
})().then(async()=>{await Promise.all(apps.map(deleteApp));process.exit(0)}).catch(e=>{console.error(e);process.exit(1)});
