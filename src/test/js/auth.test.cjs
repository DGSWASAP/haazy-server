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
      value: '', hidden: false, disabled: false, readOnly: false, textContent: '', className: '', handlers: {},
      addEventListener(type, fn) { this.handlers[type] = fn; },
      setAttribute() {}, replaceChildren() {}, focus() {}, reset() {}, reportValidity() { return true; }
    });
    return elements.get(id);
  };
  const requests = [];
  const responses = new Map();
  let googleCallback;
  const context = {
    document: { getElementById: get, querySelector: get, head: { appendChild() {} }, createElement: () => ({ remove() {} }) },
    google: { accounts: { id: { initialize(options) { googleCallback = options.callback; }, renderButton() {} } } },
    AbortSignal, setTimeout, clearTimeout,
    fetch: async (url, options) => {
      requests.push({ url, options });
      if (url.endsWith('google-config')) return { ok: true, json: async () => config };
      const result = responses.get(url) || { data: {}, ok: true };
      return { ok: result.ok, json: async () => result.data };
    }
  };
  context.window = context;
  vm.runInNewContext(source, context);
  await new Promise(resolve => setImmediate(resolve));
  return {
    get, requests,
    respond(url, data, ok = true) { responses.set(url, { data, ok }); },
    click(id) { return get(id).handlers.click(); },
    submit(id) { return get(id).handlers.submit({ preventDefault() {} }); },
    authenticate() { return googleCallback({ credential: 'google-test-token' }); }
  };
}

test('email code verification unlocks signup and sends the one-time token', async () => {
  const a = await app();
  a.get('signup-email').value = 'Person@Gmail.com';
  a.get('signup-email').handlers.input();
  await a.click('send-code');
  assert.equal(a.requests[1].url, '/auth/user/email-verification/send');
  assert.equal(a.get('code-area').hidden, false);

  a.respond('/auth/user/email-verification/confirm', { verificationToken: 'verification-token', expiresIn: 900 });
  a.get('verification-code').value = '123456';
  await a.click('confirm-code');
  assert.equal(a.get('profile-fields').disabled, false);

  a.get('name').value = ' 이름 ';
  a.get('nickname').value = '별명';
  a.get('signup-password').value = 'Password1!';
  a.get('password-confirm').value = 'Password1!';
  a.respond('/auth/user/signup', { email: 'person@gmail.com' });
  await a.submit('signup-form');
  assert.deepEqual(JSON.parse(a.requests[3].options.body), {
    email: 'person@gmail.com', emailVerificationToken: 'verification-token',
    password: 'Password1!', name: '이름', nickname: '별명'
  });
  assert.equal(a.get('login-panel').hidden, false);
});

test('Google credential is exchanged for the service access token', async () => {
  const a = await app();
  a.respond('/auth/user/google-login', { accessToken: 'service-token' });
  await a.authenticate();
  assert.deepEqual(JSON.parse(a.requests[1].options.body), { googleIdToken: 'google-test-token' });
  assert.equal(a.get('session').hidden, false);
  assert.match(a.get('message').textContent, /성공/);
});

test('password login remains available when Google is not configured', async () => {
  const a = await app({ clientId: '' });
  assert.equal(a.get('google-retry').hidden, false);
  a.get('email').value = 'person@gmail.com';
  a.get('login-password').value = 'Password1!';
  a.respond('/auth/user/login', { accessToken: 'service-token' });
  await a.submit('login-form');
  assert.equal(a.get('session').hidden, false);
});
