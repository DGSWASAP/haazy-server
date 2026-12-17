(() => {
  'use strict';
  const $ = (id) => document.getElementById(id);
  const special = /[!@#$%^&*(),.?":{}|<>_+\-=/;'\[\]\\`~]/;
  let verificationToken = '';
  let verifiedEmail = '';
  let signupTerms = null;
  let accessToken = '';
  let refreshToken = '';
  let busy = false;
  let googleLoading = false;
  let draftController = null;
  let draftRequestId = 0;
  let draftBusy = false;
  const maxImageBytes = 5 * 1024 * 1024;
  const imageTypes = new Set(['image/jpeg', 'image/png']);

  function message(text, error = false) {
    $('message').textContent = text;
    $('message').className = text ? (error ? 'error' : 'success') : '';
  }

  function emailStatus(text, error = false) {
    $('email-status').textContent = text;
    $('email-status').className = error ? 'inline-status error' : 'inline-status success';
  }

  function draftStatus(text, error = false) {
    $('draft-status').textContent = text;
    $('draft-status').className = error ? 'inline-status error' : 'inline-status success';
  }

  function syncDraft() {
    $('draft-form').setAttribute('aria-busy', String(draftBusy));
    ['draft-image', 'draft-post-type', 'draft-context', 'draft-submit'].forEach((id) => {
      $(id).disabled = draftBusy;
    });
    $('draft-submit').textContent = draftBusy ? '초안을 만들고 있어요…' : '사진으로 초안 만들기';
  }

  function resetDraft() {
    draftRequestId += 1;
    draftController?.abort();
    draftController = null;
    draftBusy = false;
    $('draft-image').value = '';
    $('draft-post-type').value = 'COMMUNITY';
    $('draft-context').value = '';
    $('draft-title').value = '';
    $('draft-content').value = '';
    $('draft-result').hidden = true;
    draftStatus('');
    syncDraft();
  }

  function sync() {
    $('signup-submit').disabled = busy || !canSignUp();
    $('signup-email').readOnly = busy || !!verificationToken;
    $('verification-code').readOnly = busy || !!verificationToken;
    $('send-code').disabled = busy || !!verificationToken;
    $('confirm-code').disabled = busy || !!verificationToken;
    $('terms-retry').disabled = busy;
    $('terms-consent').disabled = busy || !signupTerms?.version;
    $('login-submit').disabled = busy;
    $('swagger').disabled = busy;
    $('logout').disabled = busy;
    $('signup-tab').disabled = busy;
    $('login-tab').disabled = busy;
  }

  function canSignUp() {
    return verificationToken && signupTerms && (!signupTerms.version || $('terms-consent').checked);
  }

  function clearTerms() {
    signupTerms = null;
    $('terms-panel').hidden = true;
    $('terms-consent').checked = false;
    $('terms-retry').hidden = true;
    $('terms-status').textContent = '';
  }

  async function loadTerms({ offerVersionRetry = false } = {}) {
    const previous = signupTerms;
    const accepted = $('terms-consent').checked;
    clearTerms();
    $('terms-status').textContent = '가입 안내를 확인하고 있어요…';
    try {
      const { terms, termsVersion } = await request('/api/info/public');
      if (!['CONFIGURED', 'UNCONFIGURED', 'INVALID_CONFIGURATION'].includes(terms?.status)) {
        throw new Error();
      }
      if (termsVersion != null) {
        const url = new URL(terms.url);
        if (terms.status !== 'CONFIGURED' || url.protocol !== 'https:' || url.username || url.password
            || typeof termsVersion !== 'string' || !/^[A-Za-z0-9._-]{1,64}$/.test(termsVersion)) {
          throw new Error();
        }
        $('terms-link').href = url.href;
        $('terms-panel').hidden = false;
        $('terms-consent').checked = accepted && previous?.version === termsVersion && previous.url === url.href;
        signupTerms = { version: termsVersion, url: url.href };
      } else {
        // Only a successful guide response can select the existing versionless request.
        // The server decides whether compatibility mode permits it.
        signupTerms = { version: null };
      }
      if (!signupTerms.version && offerVersionRetry) {
        $('terms-status').textContent = '현재 안내에 약관 버전이 없어요. 잠시 후 약관을 다시 불러올 수 있어요.';
        $('terms-retry').hidden = false;
      } else {
        $('terms-status').textContent = '';
      }
    } catch {
      $('terms-status').textContent = '약관을 확인할 수 없어요. 잠시 후 다시 시도해주세요.';
      $('terms-retry').hidden = false;
    }
  }

  function resetEmailVerification() {
    verificationToken = '';
    verifiedEmail = '';
    clearTerms();
    $('profile-fields').disabled = true;
    $('verification-code').value = '';
    emailStatus('');
    sync();
  }

  function clearSignup() {
    $('signup-form').reset();
    resetEmailVerification();
    $('code-area').hidden = true;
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
    clearSignup();
    resetDraft();
    accessToken = result.accessToken;
    refreshToken = result.refreshToken || '';
    $('login-password').value = '';
    $('login-panel').hidden = true;
    $('signup-panel').hidden = true;
    document.querySelector('.tabs').hidden = true;
    $('session').hidden = false;
    $('swagger-link').hidden = true;
    $('swagger').hidden = window.location?.hash !== '#swagger';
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

  $('signup-tab').addEventListener('click', () => show('signup'));
  $('login-tab').addEventListener('click', () => show('login'));
  $('google-retry').addEventListener('click', loadGoogle);
  $('signup-email').addEventListener('input', resetEmailVerification);
  $('terms-consent').addEventListener('change', sync);
  $('terms-retry').addEventListener('click', async () => {
    if (busy || !verificationToken) return;
    busy = true;
    sync();
    message('');
    try { await loadTerms({ offerVersionRetry: true }); }
    finally { busy = false; sync(); }
  });

  $('send-code').addEventListener('click', async () => {
    const emailInput = $('signup-email');
    if (!emailInput.reportValidity()) return;
    busy = true;
    resetEmailVerification();
    sync();
    emailStatus('인증번호를 요청하고 있어요…');
    try {
      await request('/auth/user/email-verification/send', { email: emailInput.value.trim() });
      $('code-area').hidden = false;
      emailStatus('인증번호를 요청했어요. 메일로 받은 6자리를 1분 안에 입력해주세요. 재발송 대기 중이거나 이미 인증했다면 새 메일은 오지 않아요.');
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
      $('verification-code').value = '';
      $('code-area').hidden = true;
      const minutes = Math.floor(result.expiresIn / 60);
      emailStatus(minutes > 0
        ? `이메일 인증이 완료됐어요. ${minutes}분 안에 이 화면에서 가입을 마쳐주세요.`
        : '이메일 인증이 완료됐어요.');
      $('name').focus();
      await loadTerms();
    } catch (error) { emailStatus(error.message, true); }
    finally {
      busy = false;
      sync();
    }
  });

  $('signup-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    if (busy || !canSignUp()) return;
    const password = $('signup-password').value;
    if (!/[A-Za-z]/.test(password) || !/\d/.test(password) || !special.test(password)) {
      return message('비밀번호에 영문, 숫자, 특수문자를 각각 포함해주세요.', true);
    }
    if (new TextEncoder().encode(password).byteLength > 72) {
      $('signup-password').focus();
      return message('비밀번호를 UTF-8 기준 72바이트 이하로 줄여주세요. 한글 한 글자는 보통 3바이트예요.', true);
    }
    if (password !== $('password-confirm').value) return message('비밀번호 확인이 일치하지 않아요.', true);
    busy = true;
    sync();
    message('가입을 진행하고 있어요…');
    try {
      const result = await request('/auth/user/signup', {
        email: verifiedEmail, emailVerificationToken: verificationToken, password,
        name: $('name').value.trim(), nickname: $('nickname').value.trim(),
        ...(signupTerms.version ? { termsVersion: signupTerms.version } : {})
      });
      clearSignup();
      $('email').value = result.email;
      show('login');
      message(`${result.email} 계정으로 가입했어요. 이제 이메일과 비밀번호로 로그인할 수 있어요.`);
    } catch (error) {
      if (error.code === 'EMAIL_VERIFICATION_REQUIRED') resetEmailVerification();
      if (error.code === 'VALIDATION_FAILED') {
        await loadTerms({ offerVersionRetry: true });
        if (signupTerms?.version && !$('terms-consent').checked) {
          return message('약관이 변경됐어요. 새 약관을 확인하고 다시 동의해주세요.', true);
        }
      }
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

  $('swagger').addEventListener('click', async () => {
    if (busy || !accessToken) return;
    $('swagger-link').hidden = true;
    busy = true;
    sync();
    try {
      const response = await fetch('/auth/admin/swagger', {
        method: 'POST', credentials: 'same-origin', redirect: 'error',
        headers: { Authorization: 'Bearer ' + accessToken },
        signal: AbortSignal.timeout(20000)
      });
      if (!response.ok) {
        message('관리자 계정으로 다시 로그인해주세요.', true);
        return;
      }
      $('swagger-link').hidden = false;
      message('아래 링크에서 문서를 열고 사용 후 이 화면에서 로그아웃해주세요.');
    } catch {
      message('문서를 열 수 없어요. 잠시 후 다시 시도해주세요.', true);
    } finally {
      busy = false;
      sync();
    }
  });

  $('logout').addEventListener('click', async () => {
    if (busy) return;
    busy = true;
    sync();
    try {
      if (refreshToken) await request('/auth/user/logout', { refreshToken });
      accessToken = '';
      resetDraft();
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

  $('draft-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    if (busy || draftBusy) return;
    if (!accessToken) return draftStatus('로그인한 뒤 사진으로 초안을 만들 수 있어요.', true);
    const image = $('draft-image').files?.[0];
    if (!image) return draftStatus('사진을 촬영하거나 선택해주세요.', true);
    if (!imageTypes.has(image.type)) return draftStatus('JPEG 또는 PNG 사진을 선택해주세요.', true);
    if (image.size === 0 || image.size > maxImageBytes) {
      return draftStatus('비어 있지 않은 5MB 이하의 사진을 선택해주세요.', true);
    }
    const context = $('draft-context').value.trim();
    if (context.length > 1000) return draftStatus('추가 메모는 1000자 이하로 입력해주세요.', true);

    const body = new FormData();
    body.append('image', image);
    body.append('postType', $('draft-post-type').value || 'COMMUNITY');
    if (context) body.append('context', context);

    const requestId = ++draftRequestId;
    const token = accessToken;
    const controller = new AbortController();
    draftController = controller;
    draftBusy = true;
    $('draft-result').hidden = true;
    $('draft-title').value = '';
    $('draft-content').value = '';
    syncDraft();
    draftStatus('사진을 보고 초안을 만들고 있어요. 잠시만 기다려주세요.');
    const timer = setTimeout(() => controller.abort(), 65000);
    try {
      const response = await fetch('/api/ai/post-drafts', {
        method: 'POST', credentials: 'omit', cache: 'no-store',
        headers: { Authorization: `Bearer ${token}` }, body, signal: controller.signal
      });
      const data = await response.json().catch(() => ({}));
      if (requestId !== draftRequestId || accessToken !== token) return;
      if (!response.ok) {
        throw new Error(response.status === 401
          ? '로그인이 만료되었어요. 로그아웃한 뒤 다시 로그인해주세요.'
          : data.message || '초안을 만들지 못했어요. 잠시 후 다시 시도해주세요.');
      }
      if (typeof data.title !== 'string' || !data.title.trim()
          || typeof data.content !== 'string' || !data.content.trim()) {
        throw new Error('AI가 올바른 초안을 보내지 못했어요. 다시 시도해주세요.');
      }
      // AI output is editable text and is never inserted as HTML.
      $('draft-title').value = data.title;
      $('draft-content').value = data.content;
      $('draft-result').hidden = false;
      draftStatus('초안을 만들었어요. 내용을 확인하고 수정한 뒤 복사해주세요.');
      $('draft-title').focus();
    } catch (error) {
      if (requestId !== draftRequestId || accessToken !== token) return;
      draftStatus(controller.signal.aborted
        ? '초안 생성 시간이 초과됐어요. 잠시 후 다시 시도해주세요.'
        : error.name === 'TypeError'
          ? '서버에 연결할 수 없어요. 잠시 후 다시 시도해주세요.'
          : error.message || '초안을 만들지 못했어요. 잠시 후 다시 시도해주세요.', true);
    } finally {
      clearTimeout(timer);
      if (requestId === draftRequestId) {
        draftController = null;
        draftBusy = false;
        syncDraft();
      }
    }
  });

  $('draft-copy').addEventListener('click', async () => {
    if (!accessToken || $('draft-result').hidden) return;
    const requestId = draftRequestId;
    try {
      await navigator.clipboard.writeText(`${$('draft-title').value}\n\n${$('draft-content').value}`);
      if (requestId === draftRequestId) draftStatus('제목과 본문을 복사했어요.');
    } catch {
      if (requestId === draftRequestId) {
        draftStatus('자동 복사를 사용할 수 없어요. 제목과 본문을 선택해서 직접 복사해주세요.', true);
      }
    }
  });

  if (window.location?.hash === '#swagger') show('login');
  loadGoogle();
})();
