const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const test = require('node:test');

const functionsDir = join(__dirname, '..');
const serverMessagesPath = join(functionsDir,
    '../app/src/main/java/com/teamdogs/dogs/group/ServerMessages.kt');
const serverFiles = ['care-requests.js', 'todo-changes.js', 'reminder-core.js'];

test('Android can translate Korean system copy sent by the care functions', () => {
  const androidSource = readFileSync(serverMessagesPath, 'utf8');
  const branches = androidSource.matchAll(/^\s*((?:"[^"\r\n]+"\s*,\s*)*"[^"\r\n]+")\s*->/gm);
  const keys = new Set(Array.from(branches).flatMap(([, branch]) =>
    Array.from(branch.matchAll(/"([^"]+)"/g), ([, key]) => key)));
  const missing = [];

  for (const file of serverFiles) {
    const source = readFileSync(join(functionsDir, file), 'utf8');
    // Match comments or quoted literals. The capture contains only literal text.
    const tokens = source.matchAll(/\/\/[^\r\n]*|\/\*[\s\S]*?\*\/|(['"\x60])((?:\\[\s\S]|(?!\1)[^\\])*)\1/g);
    const messages = new Set(Array.from(tokens, ([,, value]) => value).filter(value => /[가-힣]/.test(value)));
    assert.ok(messages.size, 'No Korean system text found in ' + file);
    for (const message of messages) {
      if (!keys.has(message)) missing.push(file + ': ' + message);
    }
  }

  assert.deepEqual(missing, [], 'Update ServerMessages.kt for the changed server copy');
});
