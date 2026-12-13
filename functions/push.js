const {getFirestore} = require('firebase-admin/firestore');
const {getMessaging} = require('firebase-admin/messaging');
const {onCall} = require('firebase-functions/v2/https');
const {onDocumentCreated} = require('firebase-functions/v2/firestore');
const logger = require('firebase-functions/logger');
const {withinEventWindow} = require('./event-retry');
const {createPushEngine} = require('./push-core');
const options={region:'asia-northeast3',maxInstances:2,memory:'256MiB',timeoutSeconds:60};
// FCM has no local emulator. Integration tests inject a fake sender into push-core;
// emulator triggers explicitly do not contact the production messaging service.
const send = process.env.FUNCTIONS_EMULATOR === 'true'
  ? async () => {throw Object.assign(new Error('FCM disabled in emulator'),{code:'messaging/invalid-argument'})}
  : message => getMessaging().send(message);
const engine=createPushEngine(getFirestore(),send,{warn:logger.warn});
exports.registerPushDevice=onCall(options,engine.register);
exports.unregisterPushDevice=onCall(options,engine.unregister);
exports.onInboxNotificationCreated=onDocumentCreated({...options,document:'users/{uid}/notifications/{nid}',retry:true},
  withinEventWindow(event=>engine.dispatch(event.params.uid,event.params.nid)));
