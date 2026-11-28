const logger = require('firebase-functions/logger');
const EVENT_WINDOW_MS = 10 * 60 * 1000;

// Bound processing by the original CloudEvent time, not the time of each attempt.
// Returning successfully acknowledges expired events. This is not a platform timeout.
function withinEventWindow(handler, {now = Date.now, warn = logger.warn} = {}) {
  return async event => {
    const timestamp = typeof event.time === 'string' ? Date.parse(event.time) : NaN;
    const ageMs = now() - timestamp;
    if (!Number.isFinite(timestamp) || ageMs >= EVENT_WINDOW_MS) {
      warn('care_event_skipped', {
        eventId: event.id ?? null,
        eventType: event.type ?? null,
        reason: Number.isFinite(timestamp) ? 'expired' : 'invalid_event_time',
        ageMs: Number.isFinite(ageMs) ? ageMs : null,
      });
      return;
    }
    // Small clock skew is allowed; a retry still uses the same original timestamp.
    // Do not catch errors: failures within the window must reach the retry system.
    return handler(event);
  };
}
module.exports = {withinEventWindow, EVENT_WINDOW_MS};
