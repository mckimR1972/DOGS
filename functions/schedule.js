// Shared ToDo occurrence rules. Weekdays use ISO numbering: Monday=1 ... Sunday=7.
const DEFAULT_ZONE = 'Asia/Seoul';

function dueOn(todo, day) {
  return todo.repeat_rule?.frequency === 'daily' ||
    todo.repeat_rule?.weekdays?.includes(new Date(day + 'T12:00:00Z').getUTCDay() || 7);
}

// Calendar day (YYYY-MM-DD) and wall-clock minute (HH:mm) of an instant in a time zone.
function localMinute(ms, zone = DEFAULT_ZONE) {
  const parts = Object.fromEntries(new Intl.DateTimeFormat('en-CA', {
    timeZone: zone, year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
  }).formatToParts(new Date(ms)).map(p => [p.type, p.value]));
  return {day: `${parts.year}-${parts.month}-${parts.day}`, time: `${parts.hour}:${parts.minute}`};
}

module.exports = {DEFAULT_ZONE, dueOn, localMinute};
