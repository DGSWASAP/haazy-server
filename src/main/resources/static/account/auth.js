(() => {
  'use strict';
  const $ = (id) => document.getElementById(id);
  let googleIdToken = '';
  let accessToken = '';
  let busy = false;
  let googleLoading = false;
  const special = /[!@#$%^&*(),.?":{}|<>_+\-=/;'\[\]\\`~]/;
  function message(text, error = false) {
    $('message').textContent = text;
    $('message').className = error ? 'error' : 'success';
  }
  function sync() {
    $('signup-submit').disabled = busy || !googleIdToken;
    $('login-submit').disabled = busy;
    $('signup-tab').disabled = busy;
    $('login-tab').disabled = busy;
  }
  function show(mode) {
    $('signup-panel').hidden = mode !== 'signup';
    $('login-panel').hidden = mode !== 'login';
    $('signup-tab').setAttribute('aria-pressed', String(mode === 'signup'));
    $('login-tab').setAttribute('aria-pressed', String(mode === 'login'));
    message('');
  }
  $('signup-tab').addEventListener('click', () => show('signup'));
  $('login-tab').addEventListener('click', () => show('login'));
  async function request(url, body) {
    let response;
    try {
      response = await fetch(url, {
        method: body ? 'POST' : 'GET',
        credentials: 'omit', cache: 'no-store',
        headers: body ? { 'Content-Type': 'application/json' } : {},
        body: body ? JSON.stringify(body) : undefined,
        signal: AbortSignal.timeout(20000)
      });
    } catch {
      throw new Error(body
        ? '서버 응답을 확인하지 못했어요. 가입 요청이었다면 로그인으로 가입 여부를 먼저 확인해주세요.'
        : '서버에 연결할 수 없어요. 서버 실행 상태를 확인하고 다시 시도해주세요.');
    }
    const data = await response.json().catch(() => ({}));
    if (!response.ok) {
      const error = new Error(data.message || '요청을 처리하지 못했어요. 잠시 후 다시 시도해주세요.');
      error.code = data.code;
      throw error;
    }
    return data;
  }
  async function loadGoogle() {
    if (googleLoading) return;
    googleLoading = true;
    $('google-retry').hidden = true;
    $('google-status').textContent = 'Google 인증을 준비하고 있어요…';
    try {
      const { clientId } = await request('/auth/user/google-config');
      if (!clientId) throw new Error('Google 인증 설정이 아직 준비되지 않았어요. 서버의 GOOGLE_CLIENT_ID 설정 후 다시 시도해주세요.');
      if (!window.google?.accounts?.id) {
        await new Promise((resolve, reject) => {
          const script = document.createElement('script');
          const timer = setTimeout(() => { script.remove(); reject(new Error('Google 인증을 불러오지 못했어요. 연결 상태를 확인하고 다시 시도해주세요.')); }, 12000);
          script.src = 'https://accounts.google.com/gsi/client';
          script.async = true;
          script.onload = () => { clearTimeout(timer); resolve(); };
          script.onerror = () => { clearTimeout(timer); script.remove(); reject(new Error('Google 인증을 불러오지 못했어요. 연결 상태를 확인하고 다시 시도해주세요.')); };
          document.head.appendChild(script);
        });
      }
      google.accounts.id.initialize({
        client_id: clientId,
        callback: ({ credential }) => {
          if (busy || accessToken) return;
          googleIdToken = credential || '';
          $('google-status').textContent = googleIdToken
            ? 'Google 인증 정보를 받았어요. 아래 정보를 입력하면 가입 시 이메일을 확인합니다.'
            : '인증을 완료하지 못했어요. Google 버튼을 다시 눌러주세요.';
          sync();
        }
      });
      $('google-button').replaceChildren();
      google.accounts.id.renderButton($('google-button'), {
        type: 'standard', text: 'signup_with', size: 'large', locale: 'ko'
      });
      $('google-status').textContent = '먼저 Google 계정을 선택해주세요.';
    } catch (error) {
      $('google-status').textContent = error.message;
      $('google-retry').hidden = false;
    } finally { googleLoading = false; }
  }
  $('google-retry').addEventListener('click', loadGoogle);
  $('signup-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    if (busy || !googleIdToken) return;
    const password = $('signup-password').value;
    const name = $('name').value.trim();
    const nickname = $('nickname').value.trim();
    if (!name || !nickname) return message('이름과 닉네임을 입력해주세요.', true);
    if (!/[A-Za-z]/.test(password) || !/\d/.test(password) || !special.test(password)) {
      return message('비밀번호에 영문, 숫자, 특수문자를 각각 포함해주세요.', true);
    }
    if (password !== $('password-confirm').value) return message('비밀번호 확인이 일치하지 않아요.', true);
    busy = true; sync(); message('가입을 진행하고 있어요…');
    try {
      const result = await request('/auth/user/signup', { googleIdToken, password, name, nickname });
      googleIdToken = '';
      $('signup-form').reset();
      $('google-status').textContent = '가입이 완료되었어요. 새로 가입하려면 Google 계정을 다시 선택해주세요.';
      $('email').value = result.email;
      show('login');
      message(`${result.email} 계정으로 가입했어요. 정한 서비스 비밀번호로 로그인해주세요.`);
      $('login-password').focus();
    } catch (error) {
      if (error.code === 'INVALID_GOOGLE_TOKEN') {
        googleIdToken = '';
        $('google-status').textContent = 'Google 버튼을 눌러 다시 인증해주세요.';
      }
      message(error.code === 'DUPLICATE_EMAIL' ? '이미 가입된 계정이에요. 로그인 탭에서 로그인해주세요.' : error.message, true);
    } finally { busy = false; sync(); }
  });
  $('login-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    if (busy) return;
    busy = true; sync(); message('로그인하고 있어요…');
    try {
      const result = await request('/auth/user/login', { email: $('email').value.trim(), password: $('login-password').value });
      if (!result.accessToken) throw new Error('로그인 응답을 확인할 수 없어요. 다시 시도해주세요.');
      accessToken = result.accessToken;
      googleIdToken = '';
      $('signup-form').reset();
      $('google-status').textContent = '새로 가입하려면 Google 계정을 다시 선택해주세요.';
      $('login-password').value = '';
      $('login-panel').hidden = true;
      $('signup-panel').hidden = true;
      document.querySelector('.tabs').hidden = true;
      $('session').hidden = false;
      message('로그인에 성공했어요.');
    } catch (error) { message(error.message, true); }
    finally { busy = false; sync(); }
  });
  $('logout').addEventListener('click', () => {
    accessToken = '';
    $('session').hidden = true;
    document.querySelector('.tabs').hidden = false;
    show('login');
    message('로그아웃했어요.');
  });
  loadGoogle();
})();
