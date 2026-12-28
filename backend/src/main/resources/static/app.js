'use strict';
// ContriBox web app. Talks to the Spring Boot API on the same server. Money is always in paise.
(() => {
  const $ = s => document.querySelector(s);
  const app = $('#app'), top = $('#top'), sheet = $('#sheet'), panel = $('#panel'), toastEl = $('#toast');
  const esc = v => String(v ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const CURRENCIES = ['INR', 'USD', 'EUR', 'GBP', 'AED', 'SGD', 'CAD', 'AUD'];

  const store = {
    get(k) { try { return localStorage.getItem(k); } catch (e) { return null; } },
    set(k, v) { try { v == null ? localStorage.removeItem(k) : localStorage.setItem(k, v); } catch (e) { /* private mode */ } }
  };

  let token = store.get('hisaab-token');
  let me = null;
  try { me = JSON.parse(store.get('hisaab-user') || 'null'); } catch (e) { me = null; }
  let groups = null;      // list for the home screen
  let group = null;       // full detail of the open group
  let invite = null;      // preview of an invite link
  let claim = null;       // preview of a friend's private invite link
  let tab = 'exp';
  let authMode = 'login';
  let googleId = store.get('hisaab-gid');    // set when the server has Google sign-in switched on (remembered from last visit)
  let note = '';
  let busyTimer = null;

  // ---------- helpers ----------
  function money(paise, cur) {
    const v = (paise || 0) / 100;
    try { return new Intl.NumberFormat('en-IN', { style: 'currency', currency: cur || 'INR' }).format(v); }
    catch (e) { return (cur || '') + ' ' + v.toFixed(2); }
  }
  function toPaise(s) {
    const n = Math.round(parseFloat(String(s).replace(/,/g, '')) * 100);
    return Number.isFinite(n) ? n : NaN;
  }
  function today() {
    const d = new Date();
    return d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0');
  }
  const initial = s => (String(s || '?').trim()[0] || '?').toUpperCase();
  const fmtIn = p => p ? (p / 100).toFixed(2) : '';
  const mname = id => group?.members.find(m => m.id === Number(id))?.name || 'Someone';
  let toastTimer;
  function toast(msg) {
    toastEl.textContent = msg; toastEl.hidden = false;
    clearTimeout(toastTimer); toastTimer = setTimeout(() => { toastEl.hidden = true; }, 3500);
  }

  // ---------- API ----------
  class ApiError extends Error {
    constructor(status, code, message) { super(message); this.status = status; this.code = code; }
  }
  // True when an answer came from Render's "waking up" page, not from ContriBox itself.
  const fromRender = res => !res.headers.get('X-ContriBox');
  const wait = ms => new Promise(r => setTimeout(r, ms));
  // Asks the server whether it's up, until it is (the free server takes 1 to 2 minutes to wake).
  async function waitForServer() {
    const until = Date.now() + 180000;
    while (Date.now() < until) {
      try {
        const r = await fetch('/api/status', { cache: 'no-store' });
        if (r.ok && !fromRender(r)) return true;
      } catch (e) { /* still waking */ }
      await wait(3000);
    }
    return false;
  }
  async function api(path, { method = 'GET', body } = {}) {
    const headers = {};
    if (token) headers.Authorization = 'Bearer ' + token;
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    // The free server sleeps when idle; tell people why the first call is slow.
    clearTimeout(busyTimer);
    busyTimer = setTimeout(() => toast('Waking up the server… this can take up to a minute.'), 4000);
    let res;
    try {
      for (let tries = 0; ; tries++) {
        res = await fetch(path, { method, headers, body: body !== undefined ? JSON.stringify(body) : undefined });
        // Render's waking-up page means the request never reached ContriBox, so it's safe to send again.
        if (!fromRender(res) || tries >= 2) break;
        clearTimeout(busyTimer);
        toast('Waking up the server… this can take up to a minute.');
        if (!await waitForServer()) break;
      }
    } catch (e) {
      throw new ApiError(0, 'NETWORK', 'No connection. Check your internet and try again.');
    } finally {
      clearTimeout(busyTimer);
    }
    if (fromRender(res)) throw new ApiError(503, 'ASLEEP', 'The server is still waking up. Please try again in a minute.');
    if (res.status === 401 && token && !path.startsWith('/api/auth/')) {
      logout();
      throw new ApiError(401, 'LOGGED_OUT', 'Please log in again.');
    }
    if (res.status === 204) return null;
    let data = null;
    try { data = await res.json(); } catch (e) { data = null; }
    if (!res.ok) throw new ApiError(res.status, data?.code || 'ERROR', data?.message || 'Something went wrong. Try again.');
    return data;
  }

  function saveLogin(data) {
    if (!data?.accessToken) throw new ApiError(0, 'ERROR', 'Sign-in didn\'t finish. Please try again.');
    token = data.accessToken; me = data.user;
    store.set('hisaab-token', token); store.set('hisaab-user', JSON.stringify(me));
  }
  function logout() {
    token = null; me = null; groups = null; group = null;
    store.set('hisaab-token', null); store.set('hisaab-user', null);
    closeSheet(); render();
  }

  // ---------- Sign in with Google ----------
  // The Google script starts loading right away when we already know Google sign-in is on,
  // and the button's space is held by a placeholder until Google's own button has fully drawn,
  // so the page never shows a half-styled (huge) Google logo.
  let googleReady = null;
  function fetchGoogleScript() {
    if (googleReady) return googleReady;
    googleReady = new Promise(done => {
      const s = document.createElement('script');
      s.src = 'https://accounts.google.com/gsi/client'; s.async = true;
      s.onload = done; s.onerror = done;
      document.head.appendChild(s);
    });
    return googleReady;
  }
  let googleOn = false;
  // True in the app added to an iPhone or iPad home screen.
  const fullPageGoogle = window.navigator.standalone === true;
  async function loadGoogle() {
    if (googleId) fetchGoogleScript();
    const before = googleId;
    try { googleId = (await (await fetch('/api/auth/config')).json()).googleClientId || null; } catch (e) { /* offline: keep what we knew */ }
    store.set('hisaab-gid', googleId);
    if (!token && before !== googleId) render();
    if (!googleId) return;
    await fetchGoogleScript();
    if (!window.google?.accounts?.id) return;
    if (fullPageGoogle) {
      // Home-screen app on iPhone: Google's pop-up would open in a separate browser app and fail
      // ("400. That's an error"), so Google takes over this page instead and posts the sign-in
      // back to the server. The nonce cookie lets the server check it was started from here.
      const nonce = Array.from(crypto.getRandomValues(new Uint8Array(16)), b => b.toString(16).padStart(2, '0')).join('');
      document.cookie = `cb_gnonce=${nonce}; Path=/api/auth/google; Max-Age=900; Secure; SameSite=None`;
      google.accounts.id.initialize({ client_id: googleId, callback: onGoogle, ux_mode: 'redirect',
        login_uri: location.origin + '/api/auth/google/redirect', nonce });
    } else {
      google.accounts.id.initialize({ client_id: googleId, callback: onGoogle });
    }
    googleOn = true;
    if (!token) drawGoogle();
  }
  const darkMode = window.matchMedia('(prefers-color-scheme: dark)');
  darkMode.addEventListener?.('change', () => { if (!token) drawGoogle(); });
  function drawGoogle() {
    const el = document.getElementById('gbtn');
    if (!el || !googleOn) return;
    const box = el.querySelector('.gsi');
    el.classList.remove('ready');
    box.innerHTML = '';
    let shown = false;
    const show = () => { if (!shown) { shown = true; el.classList.add('ready'); } };
    const hook = () => { const f = box.querySelector('iframe'); if (f) { f.addEventListener('load', show, { once: true }); return true; } return false; };
    const mo = new MutationObserver(() => { if (hook()) mo.disconnect(); });
    mo.observe(box, { childList: true, subtree: true });
    // A full-page sign-in leaves this page, so remember where to come back to (like an invite link).
    if (fullPageGoogle) store.set('hisaab-after-google', location.hash);
    google.accounts.id.renderButton(box, {
      type: 'standard', theme: darkMode.matches ? 'filled_black' : 'outline', size: 'large',
      text: 'continue_with', shape: 'pill', logo_alignment: 'left', width: Math.min(el.clientWidth || 320, 400)
    });
    if (hook()) mo.disconnect();
    setTimeout(() => { mo.disconnect(); show(); }, 6000);
  }
  async function onGoogle(resp) {
    try {
      saveLogin(await api('/api/auth/google', { method: 'POST', body: { credential: resp.credential } }));
      load();
    } catch (e) { note = e.message; render(); }
  }

  // Back from a full-page Google sign-in: the server sent us to "#gdone-CODE" (or "#gfail").
  async function finishGoogleRedirect() {
    const h = location.hash.slice(1);
    if (!h.startsWith('gdone-') && h !== 'gfail') return false;
    const back = store.get('hisaab-after-google') || '';
    store.set('hisaab-after-google', null);
    history.replaceState(null, '', location.pathname + location.search + back);
    if (h === 'gfail') {
      note = 'Google sign-in didn\'t finish. Please try again, or use email and password.';
      return false;
    }
    try {
      saveLogin(await api('/api/auth/google/handoff', { method: 'POST', body: { code: h.slice(6) } }));
    } catch (e) { note = e.message; }
    return true;
  }

  // ---------- routing ----------
  function route() {
    const h = location.hash.slice(1);
    return h.startsWith('g-') ? { name: 'group', id: Number(h.slice(2)) }
      : h.startsWith('join-') ? { name: 'join', code: h.slice(5) }
      : h.startsWith('claim-') ? { name: 'claim', code: h.slice(6) }
      : { name: 'home' };
  }

  async function load() {
    note = '';
    const r = route();
    if (!token) { render(); return; }
    try {
      if (r.name === 'home') { groups = await api('/api/groups'); }
      else if (r.name === 'group') {
        if (group?.id !== r.id) { group = null; tab = 'exp'; render(); }
        group = await api('/api/groups/' + r.id);
      } else if (r.name === 'join') { invite = null; render(); invite = await api('/api/invites/' + encodeURIComponent(r.code)); }
      else if (r.name === 'claim') { claim = null; render(); claim = await api('/api/claims/' + encodeURIComponent(r.code)); }
    } catch (e) {
      if (e.code === 'LOGGED_OUT') return;
      note = e.message;
      if (r.name === 'group' && e.status === 404) group = null;
    }
    render();
  }
  window.addEventListener('hashchange', () => { closeSheet(); window.scrollTo(0, 0); load(); });
  document.addEventListener('visibilitychange', () => { if (!document.hidden && token && sheet.hidden) load(); });

  // ---------- rendering ----------
  function render() {
    const r = route();
    if (!token) { top.innerHTML = '<span class="logo"><i>₹</i>ContriBox</span>'; app.innerHTML = authView(r); drawGoogle(); return; }
    if (r.name === 'group') {
      top.innerHTML = `<button class="back" data-a="home" aria-label="Back to groups">‹</button><span class="ttl">${esc(group?.name || 'Group')}</span>${group ? '<button class="btn ghost sm" data-a="settings">Edit</button>' : ''}`;
      app.innerHTML = groupView();
    } else {
      top.innerHTML = `<span class="logo"><i>₹</i>ContriBox</span><button class="btn ghost sm" data-a="account">${esc(initial(me?.name))}</button>`;
      app.innerHTML = r.name === 'join' ? joinView() : r.name === 'claim' ? claimView() : homeView();
    }
  }

  function authView(r) {
    const joining = r.name === 'join' || r.name === 'claim';
    const reg = authMode === 'register';
    return `<section class="hero"><h1>${joining ? 'You’re invited to a group.' : 'Split bills with your friends.'}</h1><p>${joining ? 'Log in or make an account to join it.' : 'No ads, no limits. Make a group, add what you spend, see who owes whom.'}</p></section>
<section class="auth">${googleId ? '<div id="gbtn" class="gbtn"><div class="gsi"></div></div><p class="or">or use email</p>' : ''}<form id="authF" autocomplete="on">
${reg ? '<label>Your name<input name="name" required maxlength="60" autocomplete="name" placeholder="How friends know you"></label>' : ''}
<label>Email<input name="email" type="email" required autocomplete="email"></label>
<label>Password<input name="password" type="password" required minlength="${reg ? 8 : 1}" maxlength="72" autocomplete="${reg ? 'new-password' : 'current-password'}"${reg ? ' placeholder="At least 8 characters"' : ''}></label>
<p class="err" id="err">${esc(note)}</p>
<button class="btn wide">${reg ? 'Create account' : 'Log in'}</button>
<button type="button" class="link" data-a="authMode">${reg ? 'Already have an account? Log in' : 'New here? Create an account'}</button>
</form><p class="hint legal"><a href="/privacy.html">Privacy policy</a></p></section>`;
  }

  function homeView() {
    let h = `<section class="hero"><h1>Hi ${esc(me?.name?.split(' ')[0] || 'there')}.</h1><p>Make a group for a trip, your flat, or office lunches, then share the invite link.</p><button class="btn light" data-a="newGroup">+ New group</button></section><section class="wrap">`;
    if (note) h += `<p class="note">${esc(note)}</p>`;
    if (!groups) h += '<p class="mute">Loading…</p>';
    else if (!groups.length) h += '<div class="empty">No groups yet. Make one, or open an invite link a friend sent you.</div>';
    else {
      h += '<h3>Your groups</h3><ul class="list">' + groups.map(g => {
        const v = g.myBalancePaise;
        const amt = v > 0 ? `<small class="pos">you get back</small><b class="pos">${esc(money(v, g.currency))}</b>`
          : v < 0 ? `<small class="neg">you owe</small><b class="neg">${esc(money(-v, g.currency))}</b>` : '<small>settled up</small>';
        return `<li><a class="row" href="#g-${Number(g.id)}"><span class="av">${esc(initial(g.name))}</span><span class="grow"><b>${esc(g.name)}</b><small>${Number(g.memberCount)} members</small></span><span class="amt">${amt}</span></a></li>`;
      }).join('') + '</ul>';
    }
    return h + '</section>';
  }

  function claimView() {
    let h = '<section class="wrap">';
    if (note) return h + `<p class="note">${esc(note)}</p><p><a class="btn ghost" href="#">Go to my groups</a></p></section>`;
    if (!claim) return h + '<p class="mute">Opening your invite…</p></section>';
    if (!claim.available) {
      return h + '<h2>This invite was already used</h2><p>Ask the friend who invited you to send you a new one.</p><p><a class="btn ghost" href="#">Go to my groups</a></p></section>';
    }
    if (claim.alreadyMember) {
      return h + `<h2>${esc(claim.groupName)}</h2><p>You’re already in this group.</p><a class="btn" href="#g-${Number(claim.groupId)}">Open group</a></section>`;
    }
    return h + `<h2>Join “${esc(claim.groupName)}”</h2><p>You were added as <b>${esc(claim.memberName)}</b>. Any expenses already added for ${esc(claim.memberName)} will count for you.</p>
<p><button class="btn wide" data-a="claimIt">Join as ${esc(claim.memberName)}</button></p></section>`;
  }

  // A friend's private invite link, and a WhatsApp chat with it already typed.
  const privateLink = m => location.origin + '/#claim-' + m.claimCode;
  const waInvite = (m, g) => (m.phone ? 'https://wa.me/' + m.phone : 'https://wa.me/') + '?text=' +
    encodeURIComponent(`Hi ${m.name}! I added you to our "${g.name}" group on ContriBox to split expenses. This link is just for you: ${privateLink(m)}`);

  function joinView() {
    let h = '<section class="wrap">';
    if (note) return h + `<p class="note">${esc(note)}</p><p><a class="btn ghost" href="#">Go to my groups</a></p></section>`;
    if (!invite) return h + '<p class="mute">Opening the invite…</p></section>';
    if (invite.alreadyMember) {
      return h + `<h2>${esc(invite.name)}</h2><p>You’re already in this group.</p><a class="btn" href="#g-${Number(invite.groupId)}">Open group</a></section>`;
    }
    h += `<h2>Join “${esc(invite.name)}”</h2>`;
    if (invite.openSpots.length) {
      h += '<p>A spot was saved for your email. Tap it so the expenses already added count for you.</p><ul class="list">' +
        invite.openSpots.map(m => `<li><button class="row" data-a="joinAs" data-id="${Number(m.id)}"><span class="av">${esc(initial(m.name))}</span><span class="grow"><b>${esc(m.name)}</b></span><span class="mute">›</span></button></li>`).join('') + '</ul>';
    }
    h += `<p><button class="btn ${invite.openSpots.length ? 'ghost' : ''} wide" data-a="joinAs" data-id="">${invite.openSpots.length ? 'I’m not on the list. Add me as ' : 'Join as '}${esc(me?.name || 'me')}</button></p>`;
    return h + '</section>';
  }

  function groupView() {
    if (!group) {
      return `<section class="wrap">${note ? `<p class="note">${esc(note)}</p><p><a class="btn ghost" href="#">Back to my groups</a></p>` : '<p class="mute">Loading…</p>'}</section>`;
    }
    const g = group, C = g.currency, my = g.myMemberId, v = g.balances[my] || 0;
    const big = v === 0 ? 'All settled' : money(Math.abs(v), C);
    const sub = v > 0 ? 'you get back overall' : v < 0 ? 'you owe overall' : `total spent ${money(g.totalSpentPaise, C)}`;
    let h = `<section class="hero${v < 0 ? ' owe' : ''}"><div class="big">${esc(big)}</div><p>${esc(sub)}</p></section>`;
    h += '<nav class="tabs" role="tablist">' + [['exp', 'Expenses'], ['bal', 'Balances'], ['mem', 'Members']]
      .map(([k, l]) => `<button role="tab" aria-selected="${tab === k}" data-a="tab" data-k="${k}">${l}</button>`).join('') + '</nav><section class="wrap">';
    if (note) h += `<p class="note">${esc(note)}</p>`;

    if (tab === 'exp') {
      if (!g.expenses.length) h += '<div class="empty">No expenses yet. Tap “Add expense” below.</div>';
      else h += '<ul class="list">' + g.expenses.map(expenseRow).join('') + '</ul>';
    } else if (tab === 'bal') {
      h += '<h3>Each person</h3><ul class="list">' + g.members.map(m => {
        const b = g.balances[m.id] || 0;
        return `<li class="row still"><span class="av">${esc(initial(m.name))}</span><span class="grow"><b>${esc(m.name)}${m.me ? '<span class="tag">you</span>' : ''}</b></span><span class="amt ${b > 0 ? 'pos' : b < 0 ? 'neg' : 'mute'}">${b > 0 ? 'gets back ' + esc(money(b, C)) : b < 0 ? 'owes ' + esc(money(-b, C)) : 'settled'}</span></li>`;
      }).join('') + '</ul><h3>Simplest way to settle</h3>';
      h += g.settlements.length ? '<ul class="list">' + g.settlements.map(s =>
        `<li class="row still"><span class="grow"><b>${esc(mname(s.from))} pays ${esc(mname(s.to))}</b><small class="neg">${esc(money(s.amountPaise, C))}</small></span><button class="btn ghost sm" data-a="pay" data-f="${Number(s.from)}" data-t="${Number(s.to)}" data-amt="${Number(s.amountPaise)}">Record</button></li>`).join('') + '</ul>'
        : '<div class="empty">Everyone is settled up.</div>';
    } else {
      const link = location.origin + '/#join-' + g.inviteCode;
      const wa = 'https://wa.me/?text=' + encodeURIComponent(`Join our "${g.name}" group on ContriBox to split expenses: ${link}`);
      h += `<div class="invite"><b>Invite friends</b><small class="mute"> · people who open it join as themselves</small><code>${esc(link)}</code><div class="btns"><button class="btn sm" data-a="copyLink">Copy link</button><a class="btn ghost sm" href="${esc(wa)}" target="_blank" rel="noopener">Share on WhatsApp</a><button class="btn ghost sm" data-a="resetLink">New link</button></div></div>`;
      h += '<h3>Members</h3><ul class="list">' + g.members.map(m => {
        const tag = m.me ? '<span class="tag">you</span>' : m.joined ? '<span class="tag">joined</span>' : '<span class="tag off">not joined</span>';
        const sub = m.joined ? (!m.me && m.accountEmail ? `<small>${esc(m.accountEmail)}</small>` : '')
          : `<small>${m.invitedEmail ? esc(m.invitedEmail) : m.phone ? '+' + esc(m.phone) : ''}${m.invitedEmail || m.phone ? ' · ' : ''}hasn’t opened their invite yet</small>`;
        const waOne = !m.joined && m.claimCode ? `<a class="btn sm" href="${esc(waInvite(m, g))}" target="_blank" rel="noopener">Send on WhatsApp</a><button class="btn ghost sm" data-a="copyMine" data-id="${Number(m.id)}">Copy link</button>` : '';
        const rm = !m.joined ? `<button class="btn ghost sm danger" data-a="rmMem" data-id="${Number(m.id)}" aria-label="Remove ${esc(m.name)}">Remove</button>` : '';
        return `<li class="row still"><span class="av">${esc(initial(m.name))}</span><span class="grow"><b>${esc(m.name)}${tag}</b>${sub}</span><span class="rowbtns">${waOne}${rm}</span></li>`;
      }).join('') + '</ul>';
      h += '<p><button class="btn ghost wide" data-a="addFriend">+ Add friend</button></p><p class="hint">Each friend gets their own private invite link. Only the person who opens it joins as that friend, and it works once. Someone in an expense can’t be removed.</p>';
    }
    h += '</section>';
    h += '<div class="fab"><button class="btn ghost" data-a="pay">Settle up</button><button class="btn" data-a="addExp">+ Add expense</button></div>';
    return h;
  }

  function expenseRow(e) {
    const C = group.currency, my = group.myMemberId;
    const d = new Date(e.spentOn + 'T00:00');
    const dt = `<span class="date">${esc(d.toLocaleString('en-IN', { month: 'short' }))}<b>${d.getDate()}</b></span>`;
    if (e.kind === 'PAYMENT') {
      const to = Object.keys(e.splits)[0];
      return `<li><button class="row" data-a="editExp" data-id="${Number(e.id)}">${dt}<span class="grow"><b>${esc(mname(e.paidBy))} paid ${esc(mname(to))}</b><small>Settle-up payment</small></span><span class="amt pos">${esc(money(e.amountPaise, C))}</span></button></li>`;
    }
    const lent = (e.paidBy === my ? e.amountPaise : 0) - (e.splits[my] || 0);
    const mine = lent > 0 ? `<small class="pos">you lent</small><b class="pos">${esc(money(lent, C))}</b>`
      : lent < 0 ? `<small class="neg">you borrowed</small><b class="neg">${esc(money(-lent, C))}</b>` : '<small>not involved</small>';
    return `<li><button class="row" data-a="editExp" data-id="${Number(e.id)}">${dt}<span class="grow"><b>${esc(e.description)}</b><small>${esc(mname(e.paidBy))} paid ${esc(money(e.amountPaise, C))}</small></span><span class="amt">${mine}</span></button></li>`;
  }

  // ---------- sheets (forms) ----------
  function openSheet(title, body) {
    panel.innerHTML = `<div class="phead"><h2>${esc(title)}</h2><button class="btn ghost sm" data-a="close">Close</button></div>${body}`;
    sheet.hidden = false;
  }
  function closeSheet() { vStop(); clearTimeout(vTimer); sheet.hidden = true; panel.innerHTML = ''; }
  const opts = sel => group.members.map(m => `<option value="${Number(m.id)}"${m.id === sel ? ' selected' : ''}>${esc(m.name)}${m.me ? ' (you)' : ''}</option>`).join('');

  function expenseForm(e) {
    const ms = group.members, my = group.myMemberId;
    const x = e || { description: '', amountPaise: 0, paidBy: my, splits: null, spentOn: today(), splitMode: 'EQUAL' };
    const exact = x.splitMode === 'EXACT';
    const inc = x.splits ? Object.keys(x.splits).map(Number) : ms.map(m => m.id);
    const voice = e ? '' : `<div class="voice"><button type="button" class="mic" data-a="mic" aria-label="Speak the expense">🎤</button><input id="vText" type="text" maxlength="300" enterkeyhint="done" autocomplete="off" aria-label="Say or type the expense" placeholder="Rahul paid 1200 for dinner"><button type="button" class="vlang" data-a="vlang" aria-label="Voice language">${vLang === 'hi-IN' ? 'हिं' : 'EN'}</button></div><p class="hint vmsg" id="vMsg">Tap 🎤 and say how much, what for, who paid and who it’s split with.</p>`;
    openSheet(e ? 'Edit expense' : 'Add expense', `${voice}<form id="expF" data-id="${e ? Number(e.id) : ''}">
<label>What was it for?<input name="desc" required maxlength="80" value="${esc(x.description)}" placeholder="e.g. Dinner, cab, groceries"></label>
<div class="two"><label>Amount (${esc(group.currency)})<input name="amount" inputmode="decimal" required value="${fmtIn(x.amountPaise)}" placeholder="0.00"></label><label>Date<input type="date" name="date" value="${esc(x.spentOn)}"></label></div>
<label>Paid by<select name="paidBy">${opts(x.paidBy)}</select></label>
<fieldset id="splitBox" class="${exact ? 'exact' : ''}"><legend>Split between</legend><div class="seg"><label><input type="radio" name="mode" value="EQUAL"${exact ? '' : ' checked'}>Equally</label><label><input type="radio" name="mode" value="EXACT"${exact ? ' checked' : ''}>Exact amounts</label></div>
${ms.map(m => `<div class="srow"><label class="chk"><input type="checkbox" name="inc" value="${Number(m.id)}"${inc.includes(m.id) ? ' checked' : ''}>${esc(m.name)}</label><input class="ex" data-m="${Number(m.id)}" inputmode="decimal" placeholder="0.00" aria-label="${esc(m.name)}’s share" value="${exact && x.splits ? fmtIn(x.splits[m.id]) : ''}"><span class="share" data-m="${Number(m.id)}"></span></div>`).join('')}
<p class="hint" id="splitInfo"></p></fieldset>
<p class="err" id="err"></p>
<div class="actions">${e ? '<button type="button" class="btn ghost danger" data-a="delExp">Delete</button>' : ''}<button class="btn">Save</button></div></form>`);
    updSplit();
  }

  // ---------- voice entry ----------
  // Speaking (or typing) one line fills the Add expense form as a draft. Only Save saves.
  let vRec = null, vTimer = null, vLang = store.get('contribox-voice-lang') === 'hi-IN' ? 'hi-IN' : 'en-IN';
  function vMsg(t) { const m = $('#vMsg'); if (m) m.textContent = t || ''; }
  function vStop() {
    if (vRec) { const r = vRec; vRec = null; r.stop(); }
    const b = $('.mic'); if (b) { b.classList.remove('on'); b.setAttribute('aria-label', 'Speak the expense'); }
  }
  function vFill(text) {
    const f = $('#expF'); if (!f || !group) return;
    if (!text) { vMsg('I didn’t hear anything. Tap 🎤 and try again, or type it.'); return; }
    if (!window.VoiceSplit) { vMsg('Voice isn’t ready. Reload the page and try again.'); return; }
    const p = window.VoiceSplit.read(text, group.members, group.myMemberId, new Date());
    const C = group.currency;
    if (p.amt) f.amount.value = String(p.amt);
    if (p.note) f.desc.value = p.note.slice(0, 80);
    f.date.value = p.date || today();
    f.paidBy.value = String(p.payer);
    f.querySelector('input[name=mode][value=EQUAL]').checked = true;
    f.querySelectorAll('input[name=inc]').forEach(c => { c.checked = !p.people || p.people.includes(Number(c.value)); });
    f.querySelectorAll('.ex').forEach(i => { i.value = ''; });
    updSplit();
    const k = p.people ? p.people.length : group.members.length;
    let t;
    if (!p.amt) t = 'I didn’t catch an amount. Type it in the Amount box.';
    else if (!p.note) t = `${money(Math.round(p.amt * 100), C)}, paid by ${mname(p.payer)}. Add what it was for, then tap Save.`;
    else t = `${money(Math.round(p.amt * 100), C)} for ${p.note}, paid by ${mname(p.payer)}, split equally between ${k === group.members.length ? 'everyone' : k + (k > 1 ? ' people' : ' person')}. Check it, then tap Save.`;
    if (p.amt && p.amounts > 1) t = `I heard more than one amount and used ${money(Math.round(p.amt * 100), C)}. ` + t;
    vMsg(t);
  }
  function vListen(btn) {
    if (vRec) { vRec.stop(); return; } // stop early; what was heard still fills the draft
    const V = window.VoiceEntry;
    if (!V || !V.supported()) { vMsg('This browser can’t listen here. Tap the box, then the 🎤 on your keyboard, and speak.'); $('#vText')?.focus(); return; }
    if (document.activeElement && document.activeElement.blur) document.activeElement.blur();
    const job = { h: null, stop() { if (job.h) job.h.stop(); } }; vRec = job;
    btn.classList.add('on'); btn.setAttribute('aria-label', 'Stop listening'); vMsg('Listening…');
    const box = $('#vText'); if (box) box.value = '';
    job.h = V.listen({
      lang: vLang,
      onText(t) { if (vRec === job && $('#vText')) $('#vText').value = t; },
      onEnd(t) { if (vRec !== job) return; vRec = null; vStop(); vFill(t); },
      onError(c) {
        if (vRec !== job) return; vRec = null; vStop();
        vMsg(c === 'not-allowed' || c === 'service-not-allowed' ? 'The mic is blocked for this site. Allow it in your browser settings, or type in the box (your keyboard’s 🎤 works too).'
          : c === 'network' ? 'Voice needs internet. Type it in the box instead.' : 'Couldn’t listen just now. Tap 🎤 to try again, or type it.');
      }
    });
  }

  // Preview of each person's share, using the same rule as the server (leftover paise to the first people).
  function splitPreview(f) {
    const a = toPaise(f.amount.value);
    if (f.mode.value === 'EQUAL') {
      const ids = [...f.querySelectorAll('input[name=inc]:checked')].map(i => Number(i.value));
      if (!(a > 0) || !ids.length) return { ids, shares: {} };
      const base = Math.floor(a / ids.length); let rem = a - base * ids.length; const shares = {};
      ids.forEach(id => { shares[id] = base + (rem-- > 0 ? 1 : 0); });
      return { ids, shares };
    }
    const shares = {}; let sum = 0, bad = false;
    f.querySelectorAll('.ex').forEach(i => {
      if (!i.value.trim()) return;
      const v = toPaise(i.value);
      if (!(v >= 0)) { bad = true; return; }
      if (v > 0) { shares[i.dataset.m] = v; sum += v; }
    });
    return { shares, sum, bad, total: a };
  }
  function updSplit() {
    const f = $('#expF'); if (!f) return;
    const C = group.currency, p = splitPreview(f);
    $('#splitBox').className = f.mode.value === 'EXACT' ? 'exact' : '';
    f.querySelectorAll('.share').forEach(sp => { sp.textContent = p.shares[sp.dataset.m] ? money(p.shares[sp.dataset.m], C) : ''; });
    const info = $('#splitInfo');
    if (f.mode.value === 'EXACT') {
      const a = p.total > 0 ? p.total : 0;
      info.textContent = `${money(p.sum, C)} of ${money(a, C)} assigned · ${money(a - p.sum, C)} left`;
    } else {
      const k = p.ids.length; info.textContent = k ? `Split between ${k} ${k > 1 ? 'people' : 'person'}` : 'Nobody picked';
    }
  }

  function payForm(from, to, amt, e) {
    const ms = group.members, my = group.myMemberId;
    from = from || my; to = to || ms.find(m => m.id !== from)?.id;
    openSheet(e ? 'Edit payment' : 'Record a payment', `<form id="payF" data-id="${e ? Number(e.id) : ''}">
<div class="two"><label>Who paid<select name="from">${opts(from)}</select></label><label>To whom<select name="to">${opts(to)}</select></label></div>
<div class="two"><label>Amount (${esc(group.currency)})<input name="amount" inputmode="decimal" required value="${fmtIn(amt)}" placeholder="0.00"></label><label>Date<input type="date" name="date" value="${esc(e?.spentOn || today())}"></label></div>
<p class="hint">This only records that money changed hands (UPI, cash…). ContriBox never moves money.</p>
<p class="err" id="err"></p><div class="actions">${e ? '<button type="button" class="btn ghost danger" data-a="delExp">Delete</button>' : ''}<button class="btn">Save payment</button></div></form>`);
  }

  function groupForm(g) {
    openSheet(g ? 'Group settings' : 'New group', `<form id="grpF">
<label>Group name<input name="name" required maxlength="60" value="${esc(g?.name || '')}" placeholder="e.g. Goa trip, Flat 302"></label>
<label>Currency<select name="cur">${CURRENCIES.map(c => `<option${c === (g?.currency || 'INR') ? ' selected' : ''}>${c}</option>`).join('')}</select></label>
${g ? '' : '<p class="hint">You’re added automatically. After this, add friends with their email from the Members tab.</p>'}
<p class="err" id="err"></p><div class="actions">${g?.canDelete ? '<button type="button" class="btn ghost danger" data-a="delGrp">Delete group</button>' : ''}<button class="btn">${g ? 'Save' : 'Create group'}</button></div></form>`);
  }

  function friendForm() {
    openSheet('Add friend', `<form id="memF">
<label>Name<input name="name" required maxlength="40" placeholder="How the group knows them"></label>
<label>Phone or email<input name="contact" required maxlength="254" autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="98765 43210 or name@gmail.com"></label>
<p class="hint">We’ll give them a private invite link. Only the person who opens it joins as this friend.</p>
<p class="err" id="err"></p><div class="actions"><button class="btn">Add friend</button></div></form>`);
  }

  // Shown right after adding a friend, so the invite can go out at once.
  function sendInviteSheet(m) {
    openSheet(m.name + ' added', `<p>Send ${esc(m.name)} their private invite link. When they open it and sign in, they join the group as ${esc(m.name)}.</p>
<div class="actions"><button type="button" class="btn ghost" data-a="copyMine" data-id="${Number(m.id)}">Copy link</button><a class="btn" href="${esc(waInvite(m, group))}" target="_blank" rel="noopener" data-a="close">Send on WhatsApp</a></div>`);
  }

  function accountSheet() {
    openSheet('Account', `<p><b>${esc(me?.name)}</b><br><span class="mute">${esc(me?.email)}</span></p>
<p class="hint">To install ContriBox: on Android, open the browser menu and tap “Install app” or “Add to Home screen”. On iPhone, tap Share in Safari, then “Add to Home Screen”.</p>
<div class="actions"><button class="btn ghost danger" data-a="logout">Log out</button></div>`);
  }

  // Two taps to delete, so nothing goes by accident.
  function arm(btn, label) {
    if (btn.dataset.armed) return true;
    const orig = btn.textContent; btn.dataset.armed = '1'; btn.textContent = label;
    setTimeout(() => { if (btn.isConnected) { delete btn.dataset.armed; btn.textContent = orig; } }, 4000);
    return false;
  }

  async function run(btn, fn, okMsg) {
    if (btn) btn.disabled = true;
    try { await fn(); if (okMsg) toast(okMsg); return true; }
    catch (e) { const err = btn?.closest('form')?.querySelector('#err'); if (err) err.textContent = e.message; else toast(e.message); return false; }
    finally { if (btn && btn.isConnected) btn.disabled = false; }
  }
  const setGroup = d => { group = d; note = ''; render(); };

  // ---------- events ----------
  document.addEventListener('click', async ev => {
    if (ev.target === sheet) { closeSheet(); return; }
    const b = ev.target.closest('[data-a]'); if (!b) return;
    const a = b.dataset.a, gid = group?.id;
    if (a === 'home') location.hash = '';
    else if (a === 'close') closeSheet();
    else if (a === 'authMode') { authMode = authMode === 'login' ? 'register' : 'login'; note = ''; render(); }
    else if (a === 'account') accountSheet();
    else if (a === 'logout') logout();
    else if (a === 'tab') { tab = b.dataset.k; render(); }
    else if (a === 'newGroup') groupForm();
    else if (a === 'addFriend') friendForm();
    else if (a === 'copyMine') {
      const m = group?.members.find(x => x.id === Number(b.dataset.id)); if (!m?.claimCode) return;
      try { await navigator.clipboard.writeText(privateLink(m)); toast(`${m.name}’s invite link copied.`); } catch (e) { toast('Copy failed. Use Send on WhatsApp instead.'); }
    }
    else if (a === 'claimIt') {
      const r = route();
      await run(b, async () => { group = await api(`/api/claims/${encodeURIComponent(r.code)}`, { method: 'POST' }); location.hash = 'g-' + group.id; }, 'You joined the group.');
    }
    else if (a === 'settings' && group) groupForm(group);
    else if (a === 'addExp') expenseForm();
    else if (a === 'mic') vListen(b);
    else if (a === 'vlang') {
      vStop(); vLang = vLang === 'hi-IN' ? 'en-IN' : 'hi-IN'; store.set('contribox-voice-lang', vLang);
      b.textContent = vLang === 'hi-IN' ? 'हिं' : 'EN';
      vMsg(vLang === 'hi-IN' ? 'Listening in Hindi now. Names may not match in Hindi script, so check Paid by.' : 'Listening in English (India) now.');
    }
    else if (a === 'pay') payForm(Number(b.dataset.f) || null, Number(b.dataset.t) || null, Number(b.dataset.amt) || 0);
    else if (a === 'editExp') {
      const e = group.expenses.find(x => x.id === Number(b.dataset.id)); if (!e) return;
      if (e.kind === 'PAYMENT') payForm(e.paidBy, Number(Object.keys(e.splits)[0]), e.amountPaise, e); else expenseForm(e);
    }
    else if (a === 'copyLink') {
      const link = location.origin + '/#join-' + group.inviteCode;
      try { await navigator.clipboard.writeText(link); toast('Invite link copied.'); } catch (e) { toast('Copy failed. Press and hold the link to copy it.'); }
    }
    else if (a === 'resetLink') {
      if (!arm(b, 'Old link stops working. Tap again')) return;
      await run(b, async () => setGroup(await api(`/api/groups/${gid}/invite/reset`, { method: 'POST' })), 'New invite link made.');
    }
    else if (a === 'rmMem') {
      if (!arm(b, 'Sure?')) return;
      await run(b, async () => setGroup(await api(`/api/groups/${gid}/members/${Number(b.dataset.id)}`, { method: 'DELETE' })));
    }
    else if (a === 'delExp') {
      if (!arm(b, 'Tap again to delete')) return;
      const id = b.closest('form').dataset.id;
      if (await run(b, async () => setGroup(await api(`/api/groups/${gid}/expenses/${id}`, { method: 'DELETE' })), 'Deleted.')) closeSheet();
    }
    else if (a === 'delGrp') {
      if (!arm(b, 'Deletes everything. Tap again')) return;
      if (await run(b, () => api(`/api/groups/${gid}`, { method: 'DELETE' }), 'Group deleted.')) { closeSheet(); group = null; location.hash = ''; }
    }
    else if (a === 'joinAs') {
      const r = route(); const memberId = b.dataset.id ? Number(b.dataset.id) : null;
      await run(b, async () => { group = await api(`/api/invites/${encodeURIComponent(r.code)}/join`, { method: 'POST', body: { memberId } }); location.hash = 'g-' + group.id; }, 'You joined the group.');
    }
  });

  document.addEventListener('input', ev => {
    if (ev.target.id === 'vText') {
      clearTimeout(vTimer); const t = ev.target.value.trim();
      if (t && !vRec) vTimer = setTimeout(() => vFill(t), 600);
      return;
    }
    if (!ev.target.closest('#expF')) return;
    if (ev.target.classList.contains('ex') && ev.target.value) ev.target.closest('.srow').querySelector('input[name=inc]').checked = true;
    updSplit();
  });
  document.addEventListener('change', ev => { if (ev.target.closest('#expF')) updSplit(); });
  document.addEventListener('keydown', ev => {
    if (ev.key === 'Escape' && !sheet.hidden) closeSheet();
    // Enter in the voice box only fills the draft; it never saves.
    if (ev.key === 'Enter' && ev.target.id === 'vText') { ev.preventDefault(); clearTimeout(vTimer); vFill(ev.target.value.trim()); ev.target.blur(); }
  });

  document.addEventListener('submit', async ev => {
    ev.preventDefault();
    const f = ev.target, err = f.querySelector('#err'), btn = f.querySelector('button:not([type=button])');
    const fail = msg => { if (err) err.textContent = msg; };
    const gid = group?.id;

    if (f.id === 'authF') {
      const body = { email: f.email.value.trim(), password: f.password.value };
      if (authMode === 'register') body.name = f.name.value.trim();
      if (await run(btn, async () => { saveLogin(await api('/api/auth/' + (authMode === 'register' ? 'register' : 'login'), { method: 'POST', body })); })) load();
      return;
    }
    if (f.id === 'memF') {
      const name = f.elements.name.value.trim(), contact = f.elements.contact.value.trim();
      if (!name) return fail('Enter a name.');
      if (!contact) return fail('Enter their phone number or email.');
      const isEmail = contact.includes('@');
      const body = { name, email: isEmail ? contact : null, phone: isEmail ? null : contact };
      if (await run(btn, async () => setGroup(await api(`/api/groups/${gid}/members`, { method: 'POST', body })))) {
        const added = group.members.reduce((x, m) => (!x || m.id > x.id ? m : x), null);
        if (added && !added.joined && added.claimCode) sendInviteSheet(added);
        else { closeSheet(); toast(`${name} added. They’re already on ContriBox, so the group shows up for them.`); }
      }
      return;
    }
    if (f.id === 'grpF') {
      const name = f.name.value.trim(), currency = f.cur.value;
      if (!name) return fail('Give the group a name.');
      if (route().name === 'group' && group) {
        if (await run(btn, async () => setGroup(await api(`/api/groups/${gid}`, { method: 'PATCH', body: { name, currency } })), 'Saved.')) closeSheet();
        return;
      }
      await run(btn, async () => { group = await api('/api/groups', { method: 'POST', body: { name, currency } }); closeSheet(); tab = 'mem'; location.hash = 'g-' + group.id; }, 'Group made. Now add your friends by email.');
      return;
    }
    if (f.id === 'expF') {
      const p = splitPreview(f), amountPaise = toPaise(f.amount.value), description = f.desc.value.trim();
      if (!description) return fail('Say what it was for.');
      if (!(amountPaise > 0)) return fail('Enter an amount above zero.');
      const body = { kind: 'EXPENSE', description, amountPaise, paidBy: Number(f.paidBy.value), splitMode: f.mode.value, spentOn: f.date.value || today() };
      if (f.mode.value === 'EQUAL') {
        if (!p.ids.length) return fail('Pick at least one person to split with.');
        body.memberIds = p.ids;
      } else {
        if (p.bad) return fail('One of the amounts is not a number.');
        if (p.sum !== amountPaise) return fail(`Shares add up to ${money(p.sum, group.currency)}, but the total is ${money(amountPaise, group.currency)}.`);
        body.shares = p.shares;
      }
      const id = f.dataset.id;
      if (await run(btn, async () => setGroup(await api(`/api/groups/${gid}/expenses${id ? '/' + id : ''}`, { method: id ? 'PUT' : 'POST', body })), id ? 'Updated.' : 'Added.')) closeSheet();
      return;
    }
    if (f.id === 'payF') {
      const amountPaise = toPaise(f.amount.value), paidBy = Number(f.from.value), toMemberId = Number(f.to.value);
      if (!(amountPaise > 0)) return fail('Enter an amount above zero.');
      if (paidBy === toMemberId) return fail('Pick two different people.');
      const id = f.dataset.id;
      const body = { kind: 'PAYMENT', amountPaise, paidBy, toMemberId, spentOn: f.date.value || today() };
      if (await run(btn, async () => setGroup(await api(`/api/groups/${gid}/expenses${id ? '/' + id : ''}`, { method: id ? 'PUT' : 'POST', body })), 'Payment saved.')) closeSheet();
    }
  });

  if ('serviceWorker' in navigator) {
    window.addEventListener('load', () => { navigator.serviceWorker.register('/sw.js').catch(() => { /* app still works without it */ }); });
  }
  loadGoogle();
  finishGoogleRedirect().then(() => (token ? load() : render()), load);
})();
