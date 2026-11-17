const { test } = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');
const source = fs.readFileSync(path.join(__dirname, '../../main/resources/static/account/auth.js'), 'utf8');

async function app(config = { clientId: 'test.apps.googleusercontent.com' }, search = '') {
  const elements = new Map();
  const get = id => {
    if (!elements.has(id)) elements.set(id, {
      _value: '', files: [], hidden: false, disabled: false, readOnly: false, textContent: '', className: '', handlers: {},
      get value() { return this._value; },
      set value(value) { this._value = value; if (id === 'draft-image' && value === '') this.files = []; },
      addEventListener(type, fn) { this.handlers[type] = fn; },
      setAttribute() {}, replaceChildren() {}, focus() {}, reset() {}, reportValidity() { return true; }
    });
    return elements.get(id);
  };
  const requests = [];
  const responses = new Map();
  const copies = [];
  const navigations = [];
  let googleCallback;
  const context = {
    document: { getElementById: get, querySelector: get, head: { appendChild() {} }, createElement: () => ({ remove() {} }) },
    google: { accounts: { id: { initialize(options) { googleCallback = options.callback; }, renderButton() {} } } },
    AbortSignal, AbortController, FormData, URLSearchParams, setTimeout, clearTimeout,
    location: { search, replace(url) { navigations.push(url); } },
    navigator: { clipboard: { async writeText(text) { copies.push(text); } } },
    fetch: async (url, options) => {
      requests.push({ url, options });
      if (url.endsWith('google-config')) return { ok: true, json: async () => config };
      const configured = responses.get(url) || { data: {}, ok: true };
      if (configured.error) throw configured.error;
      const result = configured.promise ? await configured.promise : configured;
      return { ok: result.ok, status: result.status || (result.ok ? 200 : 503), json: async () => result.data };
    }
  };
  context.window = context;
  vm.runInNewContext(source, context);
  await new Promise(resolve => setImmediate(resolve));
  return {
    get, requests, copies, navigations,
    respond(url, data, ok = true, status) { responses.set(url, { data, ok, status }); },
    fail(url, error) { responses.set(url, { error }); },
    defer(url) {
      let finish;
      const promise = new Promise(resolve => { finish = resolve; });
      responses.set(url, { promise });
      return (data, ok = true) => finish({ data, ok });
    },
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

test('password login remains available when Google is not configured', async () => {
  const a = await app({ clientId: '' });
  assert.equal(a.get('google-retry').hidden, false);
  a.get('email').value = 'person@gmail.com';
  a.get('login-password').value = 'Password1!';
  a.respond('/auth/user/login', { accessToken: 'service-token' });
  await a.submit('login-form');
  assert.equal(a.get('session').hidden, false);
});

test('Swagger uses the existing login to start a browser session before navigating', async () => {
  const a = await app({ clientId: '' }, '?view=swagger');
  assert.equal(a.get('login-panel').hidden, false);
  assert.equal(a.get('signup-panel').hidden, true);
  a.respond('/auth/user/login', { accessToken: 'admin-test-token', refreshToken: 'admin-refresh' });
  a.respond('/account/swagger-session', {}, true, 204);
  await a.submit('login-form');

  const { options } = a.requests.find(request => request.url === '/account/swagger-session');
  assert.equal(options.method, 'POST');
  assert.equal(options.headers.Authorization, 'Bearer admin-test-token');
  assert.equal(options.credentials, 'same-origin');
  assert.deepEqual(a.requests.map(request => request.url).slice(-3),
    ['/account/swagger-session', '/v3/api-docs/swagger-config', '/auth/user/logout']);
  assert.equal(a.requests.at(-2).options.credentials, 'same-origin');
  assert.deepEqual(JSON.parse(a.requests.at(-1).options.body), { refreshToken: 'admin-refresh' });
  assert.deepEqual(a.navigations, ['/swagger-ui/index.html']);
});

test('Swagger stays on the login page when the browser did not keep the Swagger cookie', async () => {
  const a = await app({ clientId: '' }, '?view=swagger');
  a.respond('/auth/user/login', { accessToken: 'admin-test-token', refreshToken: 'admin-refresh' });
  a.respond('/account/swagger-session', {}, true, 204);
  a.respond('/v3/api-docs/swagger-config', { code: 'UNAUTHORIZED' }, false, 401);
  await a.submit('login-form');
  assert.deepEqual(a.navigations, []);
  assert.match(a.get('message').textContent, /https/);
  assert.ok(a.requests.some(request => request.url === '/auth/user/logout'));
});

test('Swagger still opens when revoking the temporary login session fails', async () => {
  const a = await app({ clientId: '' }, '?view=swagger');
  a.respond('/auth/user/login', { accessToken: 'admin-test-token', refreshToken: 'admin-refresh' });
  a.respond('/account/swagger-session', {}, true, 204);
  a.fail('/auth/user/logout', new Error('offline'));
  await a.submit('login-form');
  assert.deepEqual(a.navigations, ['/swagger-ui/index.html']);
});

test('Swagger stays on the login page when the signed-in user is not an administrator', async () => {
  const a = await app({ clientId: 'test.apps.googleusercontent.com' }, '?view=swagger');
  a.respond('/auth/user/google-login', { accessToken: 'member-test-token', refreshToken: 'member-refresh' });
  a.respond('/account/swagger-session', { code: 'FORBIDDEN' }, false, 403);
  await a.authenticate();
  assert.match(a.get('google-status').textContent, /관리자/);
  assert.deepEqual(a.navigations, []);
  const logout = a.requests.find(request => request.url === '/auth/user/logout');
  assert.deepEqual(JSON.parse(logout.options.body), { refreshToken: 'member-refresh' });
});

async function signedInApp() {
  const a = await app();
  a.respond('/auth/user/google-login', { accessToken: 'service-token' });
  await a.authenticate();
  return a;
}

function photo(type = 'image/jpeg', size = 16) {
  return new File([new Uint8Array(size)], 'photo.jpg', { type });
}

test('photo draft sends the selected image, type and context with the in-memory token', async () => {
  const a = await signedInApp();
  const image = photo();
  a.get('draft-image').files = [image];
  a.get('draft-post-type').value = 'LOST';
  a.get('draft-context').value = ' 도서관에서 잃어버렸어요. ';
  a.respond('/api/ai/post-drafts', { title: '분실물을 찾습니다', content: '파란 물병을 찾습니다.' });
  await a.submit('draft-form');

  const { options } = a.requests.find(request => request.url === '/api/ai/post-drafts');
  assert.equal(options.method, 'POST');
  assert.equal(options.headers.Authorization, 'Bearer service-token');
  assert.equal(options.headers['Content-Type'], undefined, 'browser sets the multipart boundary');
  assert.equal(options.body.get('image'), image);
  assert.equal(options.body.get('postType'), 'LOST');
  assert.equal(options.body.get('context'), '도서관에서 잃어버렸어요.');
  assert.equal(a.get('draft-result').hidden, false);
  assert.equal(a.get('draft-title').value, '분실물을 찾습니다');
  assert.equal(a.get('draft-content').value, '파란 물병을 찾습니다.');
  assert.equal(a.get('draft-submit').disabled, false);

  a.get('draft-title').value = '제가 고친 제목';
  a.get('draft-content').value = '제가 확인하고 수정한 본문';
  await a.click('draft-copy');
  assert.deepEqual(a.copies, ['제가 고친 제목\n\n제가 확인하고 수정한 본문']);
  assert.equal(a.requests.filter(request => request.url.startsWith('/api/')).length, 1,
    'generating and copying a draft must not publish a post');
});

test('photo draft requires login', async () => {
  const a = await app();
  a.get('draft-image').files = [photo()];
  await a.submit('draft-form');
  assert.match(a.get('draft-status').textContent, /로그인/);
  assert.equal(a.requests.some(request => request.url === '/api/ai/post-drafts'), false);
});

test('photo draft validates missing, unsupported, empty and oversized images before upload', async () => {
  const a = await signedInApp();
  for (const [files, expected] of [
    [[], /사진을 촬영하거나 선택/],
    [[photo('image/gif')], /JPEG 또는 PNG/],
    [[photo('image/jpeg', 0)], /5MB 이하/],
    [[photo('image/png', 5 * 1024 * 1024 + 1)], /5MB 이하/]
  ]) {
    a.get('draft-image').files = files;
    await a.submit('draft-form');
    assert.match(a.get('draft-status').textContent, expected);
  }
  a.get('draft-image').files = [photo()];
  a.get('draft-context').value = '가'.repeat(1001);
  await a.submit('draft-form');
  assert.match(a.get('draft-status').textContent, /1000자/);
  assert.equal(a.requests.some(request => request.url === '/api/ai/post-drafts'), false);
});

test('photo draft accepts a PNG at the size limit and omits empty optional context', async () => {
  const a = await signedInApp();
  a.get('draft-image').files = [photo('image/png', 5 * 1024 * 1024)];
  a.respond('/api/ai/post-drafts', { title: '동네 이야기', content: '사진에서 본 이야기' });
  await a.submit('draft-form');
  const { options } = a.requests.find(request => request.url === '/api/ai/post-drafts');
  assert.equal(options.body.get('postType'), 'COMMUNITY');
  assert.equal(options.body.has('context'), false);
  assert.equal(a.get('draft-result').hidden, false);
});

test('photo draft prevents duplicate requests while generation is pending', async () => {
  const a = await signedInApp();
  a.get('draft-image').files = [photo()];
  const finish = a.defer('/api/ai/post-drafts');
  const first = a.submit('draft-form');
  assert.equal(a.get('draft-submit').disabled, true);
  assert.equal(a.get('draft-image').disabled, true);
  await a.submit('draft-form');
  assert.equal(a.requests.filter(request => request.url === '/api/ai/post-drafts').length, 1);
  finish({ title: '제목', content: '본문' });
  await first;
  assert.equal(a.get('draft-submit').disabled, false);
  assert.equal(a.get('draft-image').disabled, false);
});

test('photo draft displays API errors, restores controls, and permits retry', async () => {
  const a = await signedInApp();
  a.get('draft-image').files = [photo()];
  a.respond('/api/ai/post-drafts', { message: 'AI 기능 설정이 필요합니다.' }, false);
  await a.submit('draft-form');
  assert.equal(a.get('draft-status').textContent, 'AI 기능 설정이 필요합니다.');
  assert.equal(a.get('draft-submit').disabled, false);
  assert.equal(a.get('draft-result').hidden, true);
  a.respond('/api/ai/post-drafts', { title: '재시도 제목', content: '재시도 본문' });
  await a.submit('draft-form');
  assert.equal(a.get('draft-title').value, '재시도 제목');
});

test('expired login and malformed AI responses are shown without exposing an empty draft', async () => {
  const a = await signedInApp();
  a.get('draft-image').files = [photo()];
  a.respond('/api/ai/post-drafts', {}, false, 401);
  await a.submit('draft-form');
  assert.match(a.get('draft-status').textContent, /로그인이 만료/);
  a.respond('/api/ai/post-drafts', { title: '제목', content: ' ' });
  await a.submit('draft-form');
  assert.equal(a.get('draft-result').hidden, true);
  assert.match(a.get('draft-status').textContent, /올바른 초안/);
});

test('photo draft reports a connection failure and re-enables retry', async () => {
  const a = await signedInApp();
  a.get('draft-image').files = [photo()];
  a.fail('/api/ai/post-drafts', new TypeError('Failed to fetch'));
  await a.submit('draft-form');
  assert.match(a.get('draft-status').textContent, /서버에 연결할 수 없어요/);
  assert.equal(a.get('draft-submit').disabled, false);
  assert.equal(a.get('draft-result').hidden, true);
});

test('logout revokes the session, clears the draft, and ignores a late response', async () => {
  const a = await app();
  a.respond('/auth/user/google-login', { accessToken: 'service-token', refreshToken: 'refresh-token' });
  await a.authenticate();
  a.get('draft-image').files = [photo()];
  a.get('draft-context').value = '개인 메모';
  a.get('draft-title').value = '이전 제목';
  a.get('draft-content').value = '이전 본문';
  const finish = a.defer('/api/ai/post-drafts');
  const pending = a.submit('draft-form');
  const { options } = a.requests.find(request => request.url === '/api/ai/post-drafts');
  await a.click('logout');
  const logout = a.requests.find(request => request.url === '/auth/user/logout');
  assert.deepEqual(JSON.parse(logout.options.body), { refreshToken: 'refresh-token' });
  assert.equal(options.signal.aborted, true);
  assert.equal(a.get('session').hidden, true);
  assert.equal(a.get('draft-image').files.length, 0);
  assert.equal(a.get('draft-context').value, '');
  assert.equal(a.get('draft-title').value, '');
  assert.equal(a.get('draft-content').value, '');
  finish({ title: '늦게 도착한 제목', content: '늦게 도착한 본문' });
  await pending;
  assert.equal(a.get('draft-title').value, '');
  assert.equal(a.get('draft-content').value, '');
  assert.equal(a.get('draft-result').hidden, true);
  assert.equal(a.get('draft-status').textContent, '');
});
