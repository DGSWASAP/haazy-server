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
  let messageHandler;
  const popup = {};
  const context = {
    document: { getElementById: get, querySelector: get, head: { appendChild() {} }, createElement: () => ({ remove() {} }) },
    google: { accounts: { id: { initialize(options) { googleCallback = options.callback; }, renderButton() {} } } },
    AbortSignal, setTimeout, clearTimeout,
    location: { origin: 'http://localhost:8080' },
    open() { return popup; },
    addEventListener(type, fn) { if (type === 'message') messageHandler = fn; },
    fetch: async (url, options) => {
      requests.push({ url, options });
      if (url.endsWith('google-config')) return { ok: true, json: async () => config };
      if (url.endsWith('naver/config')) {
        return { ok: true, json: async () => ({ enabled: Boolean(config.naverEnabled) }) };
      }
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
    authenticate() { return googleCallback({ credential: 'google-test-token' }); },
    authenticateNaver(data) {
      return messageHandler({ origin: context.location.origin, source: popup,
        data: { type: 'haazy:naver-login', ...data } });
    }
  };
}

test('email code verification unlocks signup and sends the one-time token', async () => {
  const a = await app();
  a.get('signup-email').value = 'Person@Gmail.com';
  a.get('signup-email').handlers.input();
  await a.click('send-code');
  assert.ok(a.requests.some(request => request.url === '/auth/user/email-verification/send'));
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
  const signupRequest = a.requests.find(request => request.url === '/auth/user/signup');
  assert.deepEqual(JSON.parse(signupRequest.options.body), {
    email: 'person@gmail.com', emailVerificationToken: 'verification-token',
    password: 'Password1!', name: '이름', nickname: '별명'
  });
  assert.equal(a.get('login-panel').hidden, false);
});

test('Google credential is exchanged for the service access token', async () => {
  const a = await app();
  a.respond('/auth/user/google-login', { accessToken: 'service-token' });
  await a.authenticate();
  const loginRequest = a.requests.find(request => request.url === '/auth/user/google-login');
  assert.deepEqual(JSON.parse(loginRequest.options.body), { googleIdToken: 'google-test-token' });
  assert.equal(a.get('session').hidden, false);
  assert.match(a.get('message').textContent, /성공/);
});

test('Naver callback result completes the service login', async () => {
  const a = await app({ clientId: 'test.apps.googleusercontent.com', naverEnabled: true });
  await a.click('naver-login');
  a.authenticateNaver({ accessToken: 'naver-service-token', tokenType: 'Bearer', expiresIn: 3600 });
  assert.equal(a.get('session').hidden, false);
  assert.match(a.get('naver-status').textContent, /성공/);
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
