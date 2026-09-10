const { test } = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');
const source = fs.readFileSync(path.join(__dirname, '../../main/resources/static/account/auth.js'), 'utf8');
async function app(config = { clientId: 'test.apps.googleusercontent.com' }) {
  const elements = new Map();
  const get = id => {
    if (!elements.has(id)) elements.set(id, {
      value: '', hidden: false, disabled: false, textContent: '', handlers: {},
      addEventListener(type, fn) { this.handlers[type] = fn; },
      setAttribute() {}, replaceChildren() {}, focus() {}, reset() {}
    });
    return elements.get(id);
  };
  const requests = [];
  let callback;
  let response = { email: 'person@gmail.com' };
  let ok = true;
  const context = {
    document: { getElementById: get, querySelector: get },
    google: { accounts: { id: { initialize(options) { callback = options.callback; }, renderButton() {} } } },
    AbortSignal, setTimeout, clearTimeout,
    fetch: async (url, options) => {
      requests.push({ url, options });
      return { ok: url.endsWith('google-config') || ok, json: async () => url.endsWith('google-config') ? config : response };
    }
  };
  context.window = context;
  vm.runInNewContext(source, context);
  await new Promise(resolve => setImmediate(resolve));
  return { get, requests, authenticate() { callback({ credential: 'google-test-token' }); },
    respond(data, success = true) { response = data; ok = success; },
    submit(id) { return get(id).handlers.submit({ preventDefault() {} }); } };
}
function fill(a) {
  a.get('name').value = ' 이름 ';
  a.get('nickname').value = '별명';
  a.get('signup-password').value = 'Password1!';
  a.get('password-confirm').value = 'Password1!';
}
test('signup requires Google credential and sends it to signup API automatically', async () => {
  const a = await app(); fill(a);
  await a.submit('signup-form');
  assert.equal(a.requests.length, 1);
  a.authenticate();
  await a.submit('signup-form');
  assert.deepEqual(JSON.parse(a.requests[1].options.body), {
    googleIdToken: 'google-test-token', password: 'Password1!', name: '이름', nickname: '별명'
  });
  assert.equal(a.get('email').value, 'person@gmail.com');
  assert.equal(a.get('signup-panel').hidden, true);
  assert.equal(a.get('login-panel').hidden, false);
  assert.equal(a.get('signup-submit').disabled, true);
});
test('password mismatch blocks request; expired Google token requires reauthentication', async () => {
  const a = await app(); fill(a); a.authenticate();
  a.get('password-confirm').value = 'Different1!';
  await a.submit('signup-form');
  assert.equal(a.requests.length, 1);
  a.get('password-confirm').value = 'Password1!';
  a.respond({ code: 'INVALID_GOOGLE_TOKEN', message: '다시 인증해주세요.' }, false);
  await a.submit('signup-form');
  assert.equal(a.get('signup-submit').disabled, true);
  assert.match(a.get('google-status').textContent, /다시 인증/);
});
test('missing Google configuration still permits password login and logout', async () => {
  const a = await app({ clientId: '' });
  assert.equal(a.get('google-retry').hidden, false);
  a.get('email').value = 'person@gmail.com';
  a.get('login-password').value = 'Password1!';
  a.respond({ accessToken: 'local-test-token' });
  await a.submit('login-form');
  assert.equal(a.get('session').hidden, false);
  assert.equal(a.get('login-password').value, '');
  a.get('logout').handlers.click();
  assert.equal(a.get('session').hidden, true);
  assert.equal(a.get('login-panel').hidden, false);
});
