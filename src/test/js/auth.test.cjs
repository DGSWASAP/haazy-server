const { test } = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');
const source = fs.readFileSync(path.join(__dirname, '../../main/resources/static/account/auth.js'), 'utf8');

async function app(config = { clientId: 'test.apps.googleusercontent.com' }, hash = '') {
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
  let googleCallback;
  const context = {
    location: { hash },
    document: { getElementById: get, querySelector: get, head: { appendChild() {} }, createElement: () => ({ remove() {} }) },
    google: { accounts: { id: { initialize(options) { googleCallback = options.callback; }, renderButton() {} } } },
    AbortSignal, AbortController, FormData, TextEncoder, URL, setTimeout, clearTimeout,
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
    get, requests, copies,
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

const policy = (termsVersion) => ({
  terms: { status: 'CONFIGURED', url: 'https://example.invalid/terms#policy' }, termsVersion
});

async function verifiedSignup(guide) {
  const a = await app();
  if (guide instanceof Error) a.fail('/api/info/public', guide);
  else a.respond('/api/info/public', guide);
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
  return a;
}

test('verification keeps the address stable during delivery and confirmation and clears the used code', async () => {
  const a = await app();
  const email = a.get('signup-email');
  const code = a.get('verification-code');
  email.value = 'reader@example.com';
  email.handlers.input();
  const deliver = a.defer('/auth/user/email-verification/send');
  const sending = a.click('send-code');
  assert.equal(email.readOnly, true);
  deliver({});
  await sending;
  assert.equal(email.readOnly, false);
  assert.match(a.get('email-status').textContent, /요청/);
  assert.match(a.get('email-status').textContent, /1분/);
  assert.doesNotMatch(a.get('email-status').textContent, /보냈어요/);
  a.respond('/api/info/public', policy('test-v2'));
  const confirm = a.defer('/auth/user/email-verification/confirm');
  code.value = '123456';
  const confirming = a.click('confirm-code');
  assert.equal(email.readOnly, true);
  assert.equal(code.readOnly, true);
  confirm({ verificationToken: 'verification-token', expiresIn: 900 });
  await confirming;
  assert.equal(email.readOnly, true);
  assert.equal(code.value, '');
  assert.equal(a.get('code-area').hidden, true);
  assert.match(a.get('email-status').textContent, /15분/);
});

test('a successful login clears an unfinished signup, while switching tabs alone keeps it', async () => {
  const a = await verifiedSignup(policy('test-v2'));
  const consent = a.get('terms-consent');
  consent.checked = true;
  consent.handlers.change();
  let resets = 0;
  a.get('signup-form').reset = () => { resets++; };
  await a.click('login-tab');
  await a.click('signup-tab');
  assert.equal(resets, 0);
  assert.equal(a.get('signup-submit').disabled, false);
  await a.click('login-tab');
  a.fail('/auth/user/login', new Error('offline'));
  await a.submit('login-form');
  assert.equal(resets, 0);
  assert.equal(consent.checked, true);
  a.respond('/auth/user/login', { accessToken: 'signed-in', refreshToken: 'refresh' });
  await a.submit('login-form');
  assert.equal(resets, 1);
  assert.equal(consent.checked, false);
  assert.equal(a.get('profile-fields').disabled, true);
  await a.click('logout');
  await a.click('signup-tab');
  assert.equal(a.get('signup-email').readOnly, false);
  assert.equal(a.get('signup-submit').disabled, true);
  assert.equal(a.get('code-area').hidden, true);
});

test('an explicitly accepted current version is sent with the verified signup', async () => {
  const a = await verifiedSignup(policy('test-v2'));
  assert.equal(a.get('terms-link').href, policy().terms.url);
  assert.equal(a.get('terms-consent').checked, false);
  assert.equal(a.get('signup-submit').disabled, true);
  a.get('terms-consent').checked = true;
  a.get('terms-consent').handlers.change();
  assert.equal(a.get('signup-submit').disabled, false);
  await a.submit('signup-form');
  const request = a.requests.find(r => r.url === '/auth/user/signup');
  assert.equal(JSON.parse(request.options.body).termsVersion, 'test-v2');
  assert.equal(a.get('terms-consent').checked, false);
  assert.equal(a.get('login-panel').hidden, false);
});

test('signup explains the UTF-8 limit locally and accepts exactly 72 bytes', async () => {
  const a = await verifiedSignup(policy('test-v2'));
  a.get('terms-consent').checked = true;
  a.get('terms-consent').handlers.change();
  const boundary = '가'.repeat(23) + 'a1!';
  assert.equal(Buffer.byteLength(boundary), 72);
  const submit = async password => {
    a.get('signup-password').value = password;
    a.get('password-confirm').value = password;
    await a.submit('signup-form');
  };
  const previousCount = a.requests.length;
  await submit(boundary + 'b');
  assert.equal(a.requests.length, previousCount);
  assert.match(a.get('message').textContent, /72바이트/);
  assert.equal(a.get('terms-consent').checked, true);

  await submit(boundary);
  assert.equal(a.requests.at(-1).url, '/auth/user/signup');
  assert.equal(a.get('login-panel').hidden, false);
});

test('a changed version needs a new choice and keeps the verified signup available', async () => {
  const a = await verifiedSignup(policy('test-v1'));
  a.get('terms-consent').checked = true;
  a.respond('/api/info/public', policy('test-v2'));
  a.respond('/auth/user/signup', { code: 'VALIDATION_FAILED' }, false, 400);
  await a.submit('signup-form');
  assert.equal(a.get('terms-consent').checked, false);
  assert.equal(a.get('signup-submit').disabled, true);
  assert.match(a.get('message').textContent, /약관/);
  assert.equal(a.get('send-code').disabled, true);
  a.get('terms-consent').checked = true;
  a.get('terms-consent').handlers.change();
  a.respond('/auth/user/signup', { email: 'person@example.org' });
  await a.submit('signup-form');
  assert.deepEqual(a.requests.filter(r => r.url === '/auth/user/signup')
    .map(r => JSON.parse(r.options.body).termsVersion), ['test-v1', 'test-v2']);
  assert.equal(a.requests.filter(r => r.url.endsWith('/confirm')).length, 1);
});

test('a guide outage offers a retry and never counts as a legacy signup', async () => {
  const a = await verifiedSignup(new Error('offline'));
  assert.equal(a.get('terms-retry').hidden, false);
  assert.equal(a.get('signup-submit').disabled, true);
  a.respond('/api/info/public', policy('test-v2'));
  await a.click('terms-retry');
  assert.equal(a.get('terms-retry').hidden, true);
  assert.equal(a.get('terms-consent').checked, false);
  assert.equal(a.get('terms-panel').hidden, false);
  assert.equal(a.requests.filter(r => r.url.endsWith('/confirm')).length, 1);
});

test('a missing version after a validation error can be reloaded without losing verified input', async () => {
  const a = await verifiedSignup(policy(null));
  const name = a.get('name').value;
  a.respond('/auth/user/signup', { code: 'VALIDATION_FAILED' }, false, 400);
  a.respond('/api/info/public', policy(null));
  await a.submit('signup-form');
  assert.match(a.get('terms-status').textContent, /약관 버전/);
  assert.equal(a.get('terms-retry').hidden, false);
  assert.equal(a.get('signup-submit').disabled, false);

  a.respond('/api/info/public', policy(null));
  await a.click('terms-retry');
  assert.equal(a.get('terms-retry').hidden, false);
  a.respond('/api/info/public', policy('test-v2'));
  await a.click('terms-retry');
  assert.equal(a.get('terms-retry').hidden, true);
  assert.equal(a.get('name').value, name);
  assert.equal(a.get('terms-consent').checked, false);
  assert.equal(a.get('signup-submit').disabled, true);
  assert.equal(a.requests.filter(r => r.url.endsWith('/confirm')).length, 1);
  assert.equal(a.requests.filter(r => r.url.endsWith('/signup')).length, 1);
});

test('no version in public guides keeps the original signup body for compatibility mode', async () => {
  const a = await verifiedSignup(policy(null));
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

test('Swagger entry uses the login token and only shows the link after server approval', async () => {
  const a = await app({}, '#swagger');
  assert.equal(a.get('login-panel').hidden, false);
  a.respond('/auth/user/login', { accessToken: 'service-token' });
  await a.submit('login-form');
  assert.equal(a.get('swagger').hidden, false);
  a.respond('/auth/admin/swagger', {}, false, 403);
  await a.click('swagger');
  assert.equal(a.get('swagger-link').hidden, true);
  a.respond('/auth/admin/swagger', {}, true, 204);
  await a.click('swagger');
  const { url, options } = a.requests.at(-1);
  assert.equal(url, '/auth/admin/swagger');
  assert.equal(options.method, 'POST');
  assert.equal(options.headers.Authorization, 'Bearer service-token');
  assert.equal(options.credentials, 'same-origin');
  assert.equal(a.get('swagger-link').hidden, false);
});
