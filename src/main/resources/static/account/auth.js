(() => {
  'use strict';
  const $ = (id) => document.getElementById(id);
  const special = /[!@#$%^&*(),.?":{}|<>_+\-=/;'\[\]\\`~]/;
  let verificationToken = '';
  let verifiedEmail = '';
  let accessToken = '';
  let refreshToken = '';
  let busy = false;
  let googleLoading = false;
  let naverEnabled = false;
  let naverPopup = null;

  function message(text, error = false) {
    $('message').textContent = text;
    $('message').className = text ? (error ? 'error' : 'success') : '';
  }

  function emailStatus(text, error = false) {
    $('email-status').textContent = text;
    $('email-status').className = error ? 'inline-status error' : 'inline-status success';
  }

  function sync() {
    $('signup-submit').disabled = busy || !verificationToken;
    $('send-code').disabled = busy;
    $('confirm-code').disabled = busy;
    $('login-submit').disabled = busy;
    $('logout').disabled = busy;
    $('naver-login').disabled = busy || !naverEnabled;
    $('signup-tab').disabled = busy;
    $('login-tab').disabled = busy;
  }

  function resetEmailVerification() {
    verificationToken = '';
    verifiedEmail = '';
    $('profile-fields').disabled = true;
    $('verification-code').value = '';
    $('signup-email').readOnly = false;
    emailStatus('');
    sync();
  }

  function show(mode) {
    $('signup-panel').hidden = mode !== 'signup';
    $('login-panel').hidden = mode !== 'login';
    $('signup-tab').setAttribute('aria-pressed', String(mode === 'signup'));
    $('login-tab').setAttribute('aria-pressed', String(mode === 'login'));
    message('');
  }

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
      throw new Error('서버에 연결할 수 없어요. 서버 실행 상태를 확인하고 다시 시도해주세요.');
    }
    const data = await response.json().catch(() => ({}));
    if (!response.ok) {
      const error = new Error(data.message || '요청을 처리하지 못했어요. 잠시 후 다시 시도해주세요.');
      error.code = data.code;
      throw error;
    }
    return data;
  }

  function completeLogin(result) {
    if (!result.accessToken) throw new Error('로그인 응답을 확인할 수 없어요. 다시 시도해주세요.');
    accessToken = result.accessToken;
    refreshToken = result.refreshToken || '';
    $('login-password').value = '';
    $('login-panel').hidden = true;
    $('signup-panel').hidden = true;
    document.querySelector('.tabs').hidden = true;
    $('session').hidden = false;
    message('로그인에 성공했어요.');
  }

  async function googleLogin(credential) {
    if (busy || accessToken || !credential) return;
    busy = true;
    sync();
    $('google-status').textContent = 'Google 계정으로 로그인하고 있어요…';
    try {
      completeLogin(await request('/auth/user/google-login', { googleIdToken: credential }));
    } catch (error) {
      $('google-status').textContent = error.code === 'GOOGLE_ACCOUNT_NOT_REGISTERED'
        ? '연결된 Google 계정이 없어요. Haazy 계정에 로그인해 먼저 연결해 주세요.' : error.message;
    } finally { busy = false; sync(); }
  }

  async function loadGoogle() {
    if (googleLoading) return;
    googleLoading = true;
    $('google-retry').hidden = true;
    $('google-status').textContent = 'Google 로그인을 준비하고 있어요…';
    try {
      const { clientId } = await request('/auth/user/google-config');
      if (!clientId) throw new Error('서버의 Google Client ID 설정을 확인해주세요.');
      if (!window.google?.accounts?.id) {
        await new Promise((resolve, reject) => {
          const script = document.createElement('script');
          const timer = setTimeout(() => {
            script.remove();
            reject(new Error('Google 로그인을 불러오지 못했어요. 연결 상태를 확인해주세요.'));
          }, 12000);
          script.src = 'https://accounts.google.com/gsi/client';
          script.async = true;
          script.onload = () => { clearTimeout(timer); resolve(); };
          script.onerror = () => { clearTimeout(timer); reject(new Error('Google 로그인을 불러오지 못했어요.')); };
          document.head.appendChild(script);
        });
      }
      google.accounts.id.initialize({ client_id: clientId, callback: ({ credential }) => googleLogin(credential) });
      $('google-button').replaceChildren();
      google.accounts.id.renderButton($('google-button'), {
        type: 'standard', text: 'signin_with', size: 'large', locale: 'ko', width: 330
      });
      $('google-status').textContent = '가입할 때 인증한 이메일과 같은 Google 계정을 선택해주세요.';
    } catch (error) {
      $('google-status').textContent = error.message;
      $('google-retry').hidden = false;
    } finally { googleLoading = false; }
  }

  async function loadNaver() {
    try {
      const { enabled } = await request('/auth/user/naver/config');
      naverEnabled = Boolean(enabled);
      $('naver-status').textContent = naverEnabled
        ? '가입할 때 인증한 이메일과 같은 네이버 계정을 선택해주세요.'
        : '서버의 네이버 로그인 설정이 필요합니다.';
    } catch (error) {
      naverEnabled = false;
      $('naver-status').textContent = error.message;
    }
    sync();
  }

  $('signup-tab').addEventListener('click', () => show('signup'));
  $('login-tab').addEventListener('click', () => show('login'));
  $('google-retry').addEventListener('click', loadGoogle);
  $('naver-login').addEventListener('click', () => {
    if (!naverEnabled || busy) return;
    naverPopup = window.open('/auth/user/naver/start', 'haazy-naver-login',
      'popup,width=500,height=720');
    if (!naverPopup) {
      $('naver-status').textContent = '팝업이 차단됐습니다. 이 사이트의 팝업을 허용해주세요.';
    }
  });
  window.addEventListener('message', (event) => {
    if (event.origin !== window.location.origin || event.source !== naverPopup
        || event.data?.type !== 'haazy:naver-login') return;
    naverPopup = null;
    if (event.data.accessToken) {
      completeLogin(event.data);
      $('naver-status').textContent = '네이버 로그인에 성공했어요.';
    } else {
      $('naver-status').textContent = event.data.message || '네이버 로그인에 실패했습니다.';
    }
  });
  $('signup-email').addEventListener('input', resetEmailVerification);

  $('send-code').addEventListener('click', async () => {
    const emailInput = $('signup-email');
    if (!emailInput.reportValidity()) return;
    busy = true;
    resetEmailVerification();
    sync();
    emailStatus('인증번호를 보내고 있어요…');
    try {
      await request('/auth/user/email-verification/send', { email: emailInput.value.trim() });
      $('code-area').hidden = false;
      emailStatus('인증번호를 보냈어요. 이메일에서 숫자 6자리를 확인해주세요.');
      $('verification-code').focus();
    } catch (error) { emailStatus(error.message, true); }
    finally { busy = false; sync(); }
  });

  $('confirm-code').addEventListener('click', async () => {
    const email = $('signup-email').value.trim();
    const code = $('verification-code').value.trim();
    if (!/^\d{6}$/.test(code)) return emailStatus('숫자 6자리 인증번호를 입력해주세요.', true);
    busy = true;
    sync();
    emailStatus('인증번호를 확인하고 있어요…');
    try {
      const result = await request('/auth/user/email-verification/confirm', { email, code });
      verificationToken = result.verificationToken;
      verifiedEmail = email.toLowerCase();
      $('profile-fields').disabled = false;
      $('signup-email').readOnly = true;
      emailStatus('이메일 인증이 완료됐어요.');
      $('name').focus();
    } catch (error) { emailStatus(error.message, true); }
    finally {
      busy = false;
      sync();
      if (verificationToken) {
        $('send-code').disabled = true;
        $('confirm-code').disabled = true;
      }
    }
  });

  $('signup-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    if (busy || !verificationToken) return;
    const password = $('signup-password').value;
    if (!/[A-Za-z]/.test(password) || !/\d/.test(password) || !special.test(password)) {
      return message('비밀번호에 영문, 숫자, 특수문자를 각각 포함해주세요.', true);
    }
    if (password !== $('password-confirm').value) return message('비밀번호 확인이 일치하지 않아요.', true);
    busy = true;
    sync();
    message('가입을 진행하고 있어요…');
    try {
      const result = await request('/auth/user/signup', {
        email: verifiedEmail, emailVerificationToken: verificationToken, password,
        name: $('name').value.trim(), nickname: $('nickname').value.trim()
      });
      verificationToken = '';
      verifiedEmail = '';
      $('signup-form').reset();
      $('signup-email').readOnly = false;
      $('profile-fields').disabled = true;
      $('code-area').hidden = true;
      $('email').value = result.email;
      show('login');
      message(`${result.email} 계정으로 가입했어요. 이제 Google 또는 네이버로 간편 로그인할 수 있어요.`);
    } catch (error) {
      if (error.code === 'EMAIL_VERIFICATION_REQUIRED') resetEmailVerification();
      message(error.message, true);
    } finally { busy = false; sync(); }
  });

  $('login-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    if (busy) return;
    busy = true;
    sync();
    message('로그인하고 있어요…');
    try {
      completeLogin(await request('/auth/user/login', {
        email: $('email').value.trim(), password: $('login-password').value
      }));
    } catch (error) { message(error.message, true); }
    finally { busy = false; sync(); }
  });

  $('logout').addEventListener('click', async () => {
    if (busy) return;
    busy = true;
    sync();
    try {
      if (refreshToken) await request('/auth/user/logout', { refreshToken });
      accessToken = '';
      refreshToken = '';
      $('session').hidden = true;
      document.querySelector('.tabs').hidden = false;
      show('login');
      message('로그아웃했어요.');
    } catch (error) {
      message(error.message, true);
    } finally {
      busy = false;
      sync();
    }
  });

  loadGoogle();
  loadNaver();
})();
