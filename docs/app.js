import { parse, ymd, addDays } from './parse.js';

// ---------- 서버 ----------
const HOST = 'tognnsgghtmnwfwksegp.supabase.co';
const API = `https://${HOST}/functions/v1/eumme-sync`;
const PUB = 'sb_publishable_VaTsnqKViXWOaoh3SmTd3g_VceRqIa9'; // 공개 키(실시간 신호용). 메모는 기기 토큰 없이는 못 읽어요
const APK = 'https://github.com/oddman-kr/voice-memo/releases/latest';

const mem = {
  get(k) { try { return sessionStorage.getItem(k) ?? localStorage.getItem(k); } catch { return null; } },
  set(k, v, keep = true) { try { (keep ? localStorage : sessionStorage).setItem(k, v); } catch { /* 저장 안 되는 브라우저 */ } },
  del(k) { try { localStorage.removeItem(k); sessionStorage.removeItem(k); } catch { /* */ } },
};
let token = mem.get('eumme');

async function call(action, body = {}) {
  let r;
  try {
    r = await fetch(API, { method: 'POST', headers: { 'Content-Type': 'application/json', ...(token ? { 'x-eumme-token': token } : {}) }, body: JSON.stringify({ action, ...body }) });
  } catch { throw Object.assign(new Error('인터넷 연결을 확인해 주세요'), { net: true }); }
  const j = await r.json().catch(() => ({}));
  if (!r.ok) {
    const e = Object.assign(new Error(j.message || '잠깐 안 돼요. 다시 해 주세요'), { status: r.status, code: j.error, net: r.status >= 500 });
    if (r.status === 401 && token) signOut(true);
    throw e;
  }
  return j;
}

// ---------- 데이터 ----------
const recs = new Map();      // id → {type, data, seq}
const posts = new Map();
const urls = new Map();      // 첨부 작은 그림 주소
const local = new Map();     // 방금 이 PC에서 올린 파일 {url, thumb, p}
let friends = [], myName = '', chan = '', since = 0, psince = 0, loaded = false, state = 'busy';
let queue = new Map(), sending = null, timer = 0, retry = 0;

const uid = () => crypto.randomUUID();
const all = (type) => { const o = []; for (const [id, r] of recs) if (r.type === type) o.push({ id, ...r.data }); return o; };
const get = (id) => { const r = recs.get(id); return r ? { id, ...r.data } : null; };

function patch(id, type, p) {
  const r = recs.get(id);
  if (r) Object.assign(r.data, p); else recs.set(id, { type, data: { ...p }, seq: 0 });
  const q = queue.get(id) || { id, type, patch: {} };
  Object.assign(q.patch, p);
  queue.set(id, q);
  soon();
}
function drop(id, type) {
  recs.delete(id);
  queue.set(id, { id, type, del: true });
  soon();
}
function soon(ms = 250) { clearTimeout(timer); timer = setTimeout(pump, ms); }

async function pump() {
  if (!token) return;
  if (sending) { soon(200); return; }
  const out = [...queue.values()].slice(0, 400);
  for (const q of out) queue.delete(q.id);
  const slow = setTimeout(() => setState('busy'), state === 'on' ? 1500 : 0);
  sending = (async () => {
    let more = true, first = true, dirty = false;
    while (more) {
      const r = await call('sync', { since, psince, push: first ? out : [] });
      first = false;
      for (const x of r.recs) {
        const wait = queue.get(x.id);
        if (x.del) { if (!hold.has(x.id)) recs.delete(x.id); if (wait && !wait.del) queue.delete(x.id); }
        else if (!hold.has(x.id) && !wait?.del) recs.set(x.id, { type: x.type, seq: x.seq, data: { ...x.data, ...(wait?.patch || {}) } });
        dirty = true;
      }
      for (const p of r.posts) { posts.set(p.id, p); dirty = true; }
      since = Math.max(since, r.seq); psince = Math.max(psince, r.pseq); more = r.more;
      if (JSON.stringify(friends) !== JSON.stringify(r.friends)) { friends = r.friends; dirty = true; }
      myName = r.name;
      if (chan !== r.chan) { chan = r.chan; listen(); }
    }
    retry = 0;
    if (!loaded) { loaded = true; dirty = true; }
    setState('on');
    if (dirty) draw();
  })();
  try { await sending; } catch (e) {
    for (const q of out) { // 못 보낸 것은 다시. 그 사이 고친 것이 우선
      const n = queue.get(q.id);
      if (!n) queue.set(q.id, q); else if (!n.del && !q.del) n.patch = { ...q.patch, ...n.patch };
    }
    setState('off', e.message);
    if (e.net) soon(Math.min(60000, 2000 * 2 ** retry++)); else if (e.status !== 401) { queue.clear(); snack(e.message); since = 0; soon(1500); }
  } finally { clearTimeout(slow); sending = null; }
  if (queue.size && state === 'on') soon();
}

// 폰에서 바뀌면 바로 알려 주는 신호
let ws = null, beat = 0, wsTry = 0;
function listen() {
  ws?.close(); clearInterval(beat);
  if (!chan || !token) return;
  const s = ws = new WebSocket(`wss://${HOST}/realtime/v1/websocket?apikey=${PUB}&vsn=1.0.0`);
  let ref = 1;
  const send = (topic, event, payload) => s.readyState === 1 && s.send(JSON.stringify({ topic, event, payload, ref: String(ref++) }));
  s.onopen = () => {
    wsTry = 0;
    send('realtime:' + chan, 'phx_join', { config: { broadcast: { self: true, ack: false }, presence: { key: '' }, postgres_changes: [], private: false } });
    beat = setInterval(() => send('phoenix', 'heartbeat', {}), 25000);
    soon(100);
  };
  s.onmessage = (e) => { try { const m = JSON.parse(e.data); if (m.event === 'broadcast') soon(80); } catch { /* */ } };
  s.onclose = () => { if (ws === s) { clearInterval(beat); setTimeout(() => ws === s && listen(), Math.min(60000, 2000 * 2 ** wsTry++)); } };
}
setInterval(() => { if (token && document.visibilityState === 'visible') soon(0); }, 60000);
addEventListener('focus', () => token && soon(0));
addEventListener('online', () => token && soon(0));
addEventListener('beforeunload', (e) => {
  for (const h of [...hold.values()]) h.go();
  if (queue.size || sending || [...local.values()].some((x) => x.p < 1)) { pump(); e.preventDefault(); }
});
function setState(s, why = '') {
  state = s;
  const el = document.querySelector('.conn');
  if (el) { el.className = 'conn ' + (s === 'on' ? '' : s); el.textContent = connText(); el.title = why; }
}
const connText = () => state === 'on' ? '폰과 연결됨' : state === 'busy' ? '맞추는 중' : queue.size ? '연결 끊김 · 바뀐 내용 보관 중' : '연결 끊김 · 다시 시도 중';

function signOut(kicked) {
  token = null; mem.del('eumme'); ws?.close(); ws = null; chan = '';
  recs.clear(); posts.clear(); urls.clear(); local.clear(); queue.clear(); hold.clear(); since = psince = 0; loaded = false; openId = null;
  gate(kicked ? '폰에서 연결을 끊었어요. 다시 쓰려면 새 숫자로 연결해 주세요.' : '');
}

// ---------- 그리기 도구 ----------
function h(tag, a = {}, ...kids) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(a || {})) {
    if (v == null || v === false) continue;
    if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else if (k === 'class') e.className = v;
    else if (k === 'style') e.style.cssText = v;
    else if (k in e && !['list', 'form', 'type', 'role'].includes(k) && typeof v !== 'string') e[k] = v;
    else if (k === 'value') e.value = v;
    else e.setAttribute(k, v === true ? '' : v);
  }
  for (const c of kids.flat(3)) if (c != null && c !== false) e.append(c);
  return e;
}
const P = {
  task: 'M19 3h-4.2a3 3 0 0 0-5.6 0H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2zm-7 0a1 1 0 1 1 0 2 1 1 0 0 1 0-2zm-2 14-4-4 1.4-1.4L10 14.2l6.6-6.6L18 9z',
  send: 'M2 21 23 12 2 3v7l15 2-15 2z', bell: 'M12 22a2 2 0 0 0 2-2h-4a2 2 0 0 0 2 2zm6-6v-5c0-3.1-1.6-5.6-4.5-6.3V4a1.5 1.5 0 0 0-3 0v.7C7.6 5.4 6 7.9 6 11v5l-2 2v1h16v-1z',
  event: 'M17 12h-5v5h5zM16 1v2H8V1H6v2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2h-1V1zm3 18H5V8h14z',
  person: 'M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zm0 2c-2.7 0-8 1.3-8 4v2h16v-2c0-2.7-5.3-4-8-4z', play: 'M8 5v14l11-7z', more: 'M6 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4zm12 0a2 2 0 1 0 0 4 2 2 0 0 0 0-4zm-6 0a2 2 0 1 0 0 4 2 2 0 0 0 0-4z',
};
const L = {
  check: 'M4 12.5 9.5 18 20 6.5', plus: 'M12 5v14M5 12h14', x: 'M6 6l12 12M18 6 6 18', search: 'M11 18a7 7 0 1 0 0-14 7 7 0 0 0 0 14zM20 20l-4-4', pic: 'M4 5h16v14H4zM4 16l5-5 4 4 3-3 4 4M15.5 9.5h.01',
  copy: 'M9 9h11v11H9zM5 15H4V4h11v1', trash: 'M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13', day: 'M5 5h14v15H5zM5 9h14M9 3v4M15 3v4', all: 'M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01', memo: 'M6 3h9l4 4v14H6zM14 3v5h5M9 13h6M9 17h6',
  done: 'M4 12a8 8 0 1 0 16 0 8 8 0 1 0-16 0M8.5 12l2.5 2.5 4.5-5', gear: 'M12 15.5a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7zM12 3v2.5M12 18.5V21M3 12h2.5M18.5 12H21M5.6 5.6l1.8 1.8M16.6 16.6l1.8 1.8M18.4 5.6l-1.8 1.8M7.4 16.6l-1.8 1.8', back: 'M15 5l-7 7 7 7', fwd: 'M9 5l7 7-7 7', down: 'M12 4v11M7 11l5 5 5-5M5 20h14', repeat: 'M17 3l3 3-3 3M4 11V9a3 3 0 0 1 3-3h13M7 21l-3-3 3-3M20 13v2a3 3 0 0 1-3 3H4',
  later: 'M12 21a8 8 0 1 0 0-16 8 8 0 0 0 0 16zM12 9v4l3 2', menu: 'M4 7h16M4 12h16M4 17h16', clip: 'M20 11l-8.5 8.5a5 5 0 0 1-7-7L13 4a3.5 3.5 0 0 1 5 5l-8.5 8.5a2 2 0 0 1-3-3L14 7', moon: 'M20 14A8 8 0 1 1 10 4a6.5 6.5 0 0 0 10 10z', bill: 'M3 7h18v10H3zM12 14.5a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5z',
};
function icon(n) {
  const s = document.createElementNS('http://www.w3.org/2000/svg', 'svg'), p = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  s.setAttribute('viewBox', '0 0 24 24'); s.setAttribute('width', 20); s.setAttribute('height', 20); s.setAttribute('aria-hidden', 'true');
  if (!P[n]) s.setAttribute('class', 'ln');
  p.setAttribute('d', P[n] || L[n] || ''); s.append(p);
  return s;
}
const btn = (label, on, cls = '', ic) => h('button', { class: 'btn ' + cls, type: 'button', onclick: on }, ic && icon(ic), label);
const ib = (ic, label, on) => h('button', { class: 'ib', type: 'button', title: label, 'aria-label': label, onclick: on }, icon(ic));
const grow = (t) => { t.style.height = 'auto'; t.style.height = t.scrollHeight + 2 + 'px'; };

let snackT = 0;
function snack(msg, undo) {
  document.querySelector('.snack')?.remove();
  clearTimeout(snackT);
  const s = h('div', { class: 'snack', role: 'status' }, msg, undo && h('button', { onclick: () => { s.remove(); undo(); } }, '되돌리기'));
  document.body.append(s);
  snackT = setTimeout(() => s.remove(), 6000);
}
function modal(title, body, acts) {
  const d = h('dialog', {}, h('h2', {}, title), body, h('div', { class: 'end' }, acts.map(([t, fn, c]) => btn(t, async (e) => { if (fn && (await fn(e)) === false) return; d.close(); }, c || ''))));
  d.addEventListener('close', () => d.remove());
  document.body.append(d); d.showModal();
  return d;
}
const ask = (title, text, yes, fn) => modal(title, h('p', {}, text), [['취소'], [yes, fn, 'danger']]);
async function copy(t, msg = '복사했어요') { try { await navigator.clipboard.writeText(t); snack(msg); } catch { snack('복사하지 못했어요'); } }

// ---------- 날짜 ----------
const W = '일월화수목금토';
const day0 = (d = new Date()) => new Date(d.getFullYear(), d.getMonth(), d.getDate());
const toDay = (s) => { const [y, m, d] = s.slice(0, 10).split('-').map(Number); return new Date(y, m - 1, d); };
const diff = (s) => Math.round((toDay(s) - day0()) / 864e5);
const clock = (hm) => { const [a, b] = hm.split(':').map(Number); return `${a < 12 ? '오전' : '오후'} ${a % 12 || 12}:${String(b).padStart(2, '0')}`; };
const hm = (ms) => { const d = new Date(ms); return clock(`${d.getHours()}:${d.getMinutes()}`); };
function dueText(s) {
  const n = diff(s), d = toDay(s), t = s.length > 10 ? ' ' + clock(s.slice(11)) : '';
  if (n < 0) return [`${-n}일 지남`, 'late'];
  if (n === 0) return ['오늘' + t, 'today'];
  if (n === 1) return ['내일' + t, ''];
  return [`${d.getFullYear() !== new Date().getFullYear() ? d.getFullYear() + '년 ' : ''}${d.getMonth() + 1}월 ${d.getDate()}일 (${W[d.getDay()]})${t}`, ''];
}
const dayOf = (ms) => { const s = ymd(new Date(ms)), n = diff(s), d = new Date(ms); return n === 0 ? '오늘' : n === -1 ? '어제' : `${d.getMonth() + 1}월 ${d.getDate()}일 (${W[d.getDay()]})`; };
const REP = { daily: '매일', weekly: '매주', monthly: '매달', yearly: '매년' };

// ---------- 분류 ----------
const COL = ['#6b5ce7', '#119e7a', '#f2633a', '#e0468a', '#6b7684', '#3182f6', '#d99a00', '#0098b3', '#8b5e3c'];
const BASE = [['할 일', 'todo', 0], ['송금', 'money', 1], ['쿠팡', 'coupang', 2], ['다이소', '', 3], ['기타', 'other', 4]].map(([name, role, color]) => ({ name, role, color }));
function cats() {
  const c = all('cats')[0]?.list, out = Array.isArray(c) && c.length ? c.slice() : BASE.slice();
  for (const i of all('item')) if (i.category && !out.some((x) => x.name === i.category)) out.push({ name: i.category, role: '', color: 5 });
  return out;
}
const color = (n) => COL[(cats().find((c) => c.name === n)?.color ?? 4) % COL.length];
const roleName = (r) => cats().find((c) => c.role === r)?.name;

// ---------- 화면 ----------
let view = 'today', query = '', openId = null, sel = new Set(), last = null, draft = { text: '', files: [], ai: false, cat: '' }, limit = 80;
const app = document.getElementById('app');
const hold = new Map(); // 지우기: 되돌릴 시간을 주고 나서 서버에서 지워요

const open = () => all('item').filter((i) => !i.done);
const order = (a, b) => (a.due || '9999').localeCompare(b.due || '9999') || b.created - a.created;
const attOf = (id) => all('att').filter((a) => a.owner === id).sort((a, b) => a.created - b.created);
let attIdx = new Map();
function indexAtts() { kidN = new Map(); for (const r of recs.values()) if (r.type === 'item' && r.data.memo) kidN.set(r.data.memo, kidsOf(r.data.memo) + 1); attIdx = new Map(); for (const a of all('att')) { if (!attIdx.has(a.owner)) attIdx.set(a.owner, []); attIdx.get(a.owner).push(a); } for (const l of attIdx.values()) l.sort((a, b) => a.created - b.created); }
let kidN = new Map();
const kidsOf = (m) => kidN.get(m) || 0;
const pics = (it) => [...(attIdx.get(it.id) || []), ...(it.memo ? attIdx.get(it.memo) || [] : [])];

function go(v) { view = v; sel.clear(); last = null; limit = 80; openId = null; document.querySelector('.side')?.classList.remove('show'); draw(); document.querySelector('.scroll')?.scrollTo(0, 0); }

function draw() {
  if (!token) return;
  const act = document.activeElement, keep = act?.dataset?.k, s0 = keep && 'selectionStart' in act ? [act.selectionStart, act.selectionEnd] : null;
  const y = document.querySelector('.scroll')?.scrollTop || 0, y2 = document.querySelector('.pane .in')?.scrollTop || 0;
  indexAtts();
  if (openId && !recs.has(openId)) openId = null;
  // 글을 치는 중인 칸은 지금 화면에 있는 값을 지켜요
  const typing = keep ? act.value : null;
  app.replaceChildren(h('div', { class: 'shell' + (openId ? ' open' : '') }, side(), main(), openId && pane(openId)));
  document.querySelector('.scroll').scrollTop = y;
  const pi = document.querySelector('.pane .in'); if (pi) pi.scrollTop = y2;
  for (const t of app.querySelectorAll('textarea.auto')) grow(t);
  if (keep) {
    const e = app.querySelector(`[data-k="${CSS.escape(keep)}"]`);
    if (e) { if (typing != null && e.value !== typing) e.value = typing; e.focus({ preventScroll: true }); if (s0) try { e.setSelectionRange(...s0); } catch { /* */ } if (e.classList.contains('auto')) grow(e); }
  }
  thumbs();
}

function side() {
  const o = open(), now = o.filter((i) => i.due && diff(i.due) <= 0), late = now.filter((i) => diff(i.due) < 0);
  const nav = (v, ic, label, n, hot) => h('button', { class: 'nav', 'aria-current': view === v ? 'page' : null, onclick: () => go(v) }, typeof ic === 'string' ? icon(ic) : ic, h('span', {}, label), n ? h('i', { class: hot ? 'hot' : '' }, String(n)) : null);
  const cnt = {}; for (const i of o) cnt[i.category] = (cnt[i.category] || 0) + 1;
  const inbox = [...posts.values()].filter((p) => !p.mine && p.state === 'sent').length;
  return h('nav', { class: 'side', 'aria-label': '메뉴' },
    h('div', { class: 'brand' }, h('img', { src: 'icon.svg', alt: '' }), '음메'),
    btn('메모 적기', () => { if (!['today', 'all'].includes(view) && !view.startsWith('c:')) go('all'); document.querySelector('.side').classList.remove('show'); app.querySelector('.comp textarea')?.focus(); }, 'primary', 'plus'),
    nav('today', 'day', '오늘', now.length, late.length), nav('all', 'all', '남은 것 모두', o.length), nav('memos', 'memo', '메모 기록'), nav('pics', 'pic', '사진·영상'), nav('alarms', 'bell', '알람', all('alarm').length), nav('done', 'done', '완료한 것'),
    h('h3', {}, '분류'),
    cats().map((c) => nav('c:' + c.name, h('b', { class: 'dot', style: 'background:' + COL[(c.color || 0) % COL.length] }), c.name, cnt[c.name])),
    h('h3', {}, '함께'), nav('people', 'person', '함께하는 사람', inbox),
    h('div', { class: 'foot' }, nav('set', 'gear', '설정'), h('div', { class: 'conn ' + (state === 'on' ? '' : state), role: 'status' }, connText())));
}

const title = () => query ? `‘${query}’ 찾기` : { today: '오늘', all: '남은 것 모두', memos: '메모 기록', pics: '사진·영상', alarms: '알람', done: '완료한 것', people: '함께하는 사람', set: '설정' }[view] || view.slice(2);

function main() {
  const body = h('div', { class: 'wrap' });
  const canWrite = !query && (view === 'today' || view === 'all' || view.startsWith('c:'));
  if (canWrite) body.append(composer());
  if (!loaded) body.append(h('div', { class: 'none' }, '폰의 메모를 불러오고 있어요'));
  else if (query) body.append(...found());
  else if (view === 'people') body.append(...people());
  else if (view === 'alarms') body.append(...alarms());
  else if (view === 'memos') body.append(...memos(all('memo')));
  else if (view === 'pics') body.append(...gallery());
  else if (view === 'set') body.append(...settings());
  else body.append(...items());
  const sc = h('div', { class: 'scroll' }, body);
  sc.addEventListener('scroll', () => { if (sc.scrollTop + sc.clientHeight > sc.scrollHeight - 400 && more) { more = false; limit += 120; draw(); } });
  const q = h('input', { class: 'fld', type: 'search', placeholder: '메모 찾기', 'aria-label': '메모 찾기', 'data-k': 'find', value: query, oninput: (e) => { query = e.target.value.trim(); limit = 80; draw(); }, onkeydown: (e) => { if (e.key === 'Escape') { query = ''; e.target.value = ''; e.target.blur(); draw(); } } });
  return h('main', { class: 'main' },
    h('div', { class: 'top' }, h('button', { class: 'ib only-m', 'aria-label': '메뉴', onclick: () => document.querySelector('.side').classList.add('show') }, icon('menu')), h('h1', {}, title()), h('div', { class: 'find' }, icon('search'), q, !query && h('kbd', {}, '/'))),
    sc, sel.size > 1 && bulk());
}
document.addEventListener('pointerdown', (e) => { const s = document.querySelector('.side.show'); if (s && !s.contains(e.target)) s.classList.remove('show'); });

// ---------- 적는 칸 ----------
const SEE = (t) => t.split('\n').map((x) => x.trim()).filter(Boolean);
function composer() {
  const here = view.startsWith('c:') ? view.slice(2) : '';
  const see = h('div', { class: 'see' }), hint = h('div', { class: 'gap' });
  const ta = h('textarea', { rows: 1, class: 'auto', 'data-k': 'comp', placeholder: here ? `${here}에 넣을 것을 적어 보세요` : '예: 금요일까지 보고서 내기', 'aria-label': '메모 적기', value: draft.text });
  const box = h('div', { class: 'comp' + (draft.files.length ? ' on' : '') });
  const show = () => {
    const ls = SEE(draft.text);
    see.replaceChildren();
    if (!draft.ai && ls.length === 1) {
      const p = parse(ls[0], cats());
      if (p.due) see.append(h('span', { class: 'chip date' }, icon('event'), dueText(p.due)[0] + (p.repeat ? ` · ${REP[p.repeat]} 반복` : '')));
      if (p.amount) see.append(h('span', { class: 'chip' }, icon('bill'), p.amount));
      const c = here || draft.cat || p.category || roleName('todo') || cats()[0].name;
      see.append(h('span', { class: 'chip' }, h('b', { class: 'dot', style: 'background:' + color(c) }), c));
    }
    see.hidden = !see.childNodes.length;
    hint.textContent = draft.ai ? '폰이 받으면 AI가 나눠 줘요' : ls.length > 1 ? `한 줄에 하나씩 ${ls.length}개로 저장돼요` : '';
    add.disabled = !ls.length && !draft.files.length;
  };
  const add = btn('저장', submit, 'primary sm');
  ta.addEventListener('input', () => { draft.text = ta.value; grow(ta); show(); });
  ta.addEventListener('keydown', (e) => { if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) { e.preventDefault(); if (!add.disabled) submit(); } else if (e.key === 'Escape') ta.blur(); });
  const ai = h('button', { class: 'btn sm', type: 'button', 'aria-pressed': String(draft.ai), title: '긴 글을 폰의 AI가 할 일·살 것으로 나눠요', onclick: () => { draft.ai = !draft.ai; draw(); app.querySelector('.comp textarea')?.focus(); } }, draft.ai ? icon('check') : null, 'AI로 나누기');
  const sl = !here && h('select', { class: 'btn sm', 'aria-label': '분류', onchange: (e) => { draft.cat = e.target.value; show(); } }, h('option', { value: '' }, '분류 자동'), cats().map((c) => h('option', { value: c.name, selected: draft.cat === c.name }, c.name)));
  box.append(ta, see, draft.files.length ? h('div', { class: 'see' }, draft.files.map((f, i) => h('div', { class: 'pic' }, f.thumbUrl ? h('img', { src: f.thumbUrl, alt: f.name }) : h('span', { class: 'wait' }, f.name), f.video && h('span', { class: 'pl' }, icon('play')), h('button', { class: 'x', 'aria-label': '빼기', onclick: () => { draft.files.splice(i, 1); draw(); } }, icon('x'))))) : '',
    h('div', { class: 'row' }, ib('pic', '사진·영상 넣기 (끌어다 놓거나 Ctrl+V로 붙여넣어도 돼요)', () => choose(pick)), ai, sl, hint, add));
  show();
  return box;
}
function choose(fn) { const i = h('input', { type: 'file', multiple: true, accept: 'image/*,video/*' }); i.onchange = () => i.files.length && fn([...i.files]); i.click(); }
async function pick(files) {
  for (const f of files) { const a = await prepare(f); if (a) draft.files.push(a); }
  draw(); app.querySelector('.comp textarea')?.focus();
}
function submit() {
  const text = draft.text.trim(), files = draft.files, now = Date.now();
  if (!text && !files.length) return;
  const here = view.startsWith('c:') ? view.slice(2) : draft.cat;
  let first = null;
  if (draft.ai) {
    first = uid();
    patch(first, 'memo', { transcript: text, created: now, duration: 0, kind: 'text', status: 'pending', title: null, summary: null, actions: null, error: null });
  } else {
    const ls = SEE(text);
    if (!ls.length) ls.push(files.every((f) => f.video) ? '영상 메모' : '사진 메모');
    ls.forEach((l, n) => {
      const p = parse(l, cats()), id = uid();
      if (!n) first = id;
      patch(id, 'item', { memo: null, category: here || p.category || (text ? roleName('todo') : roleName('other')) || cats()[0].name, text: p.text, due: p.due || (view === 'today' ? ymd(new Date()) : null), amount: p.amount, person: null, done: false, created: now - n, repeat: p.repeat, place: null, note: null });
    });
    if (ls.length > 1) snack(`${ls.length}개를 저장했어요`);
  }
  for (const f of files) upload(first, f);
  if (draft.ai) snack('메모 기록에 저장했어요. 폰의 음메를 열면 바로 나눠져요');
  draft = { text: '', files: [], ai: false, cat: '' };
  draw();
  const t = app.querySelector('.comp textarea'); if (t) { t.value = ''; grow(t); t.focus(); }
}

// ---------- 목록 ----------
let more = false, shownIds = [];
function items() {
  let l = view === 'done' ? all('item').filter((i) => i.done) : open();
  if (view.startsWith('c:')) l = l.filter((i) => i.category === view.slice(2));
  if (view === 'today') l = l.filter((i) => i.due && diff(i.due) <= 0);
  l = l.filter((i) => !hold.has(i.id));
  if (!l.length) return [empty()];
  l.sort(view === 'done' ? (a, b) => b.created - a.created : order);
  return grouped(l, view === 'done' ? (i) => dayOf(i.created) : bucket);
}
function bucket(i) {
  if (!i.due) return '날짜 없음';
  const n = diff(i.due);
  return n < 0 ? '기한 지남' : n === 0 ? '오늘' : n === 1 ? '내일' : n < 7 ? '7일 안' : '그 뒤';
}
function grouped(l, by) {
  const out = []; let cur = null, box = null;
  shownIds = [];
  more = l.length > limit;
  const num = {}; for (const i of l) { const b = by(i); num[b] = (num[b] || 0) + 1; }
  for (const i of l.slice(0, limit)) {
    const b = by(i);
    if (b !== cur) { cur = b; box = h('div', { class: 'list' }); out.push(h('h2', { class: 'sec' + (b === '기한 지남' ? ' late' : '') }, b, h('small', {}, String(num[b]))), box); }
    box.append(row(i)); shownIds.push(i.id);
  }
  return out;
}
function mark(t) {
  if (!query) return [t];
  const i = t.toLowerCase().indexOf(query.toLowerCase());
  return i < 0 ? [t] : [t.slice(0, i), h('mark', {}, t.slice(i, i + query.length)), t.slice(i + query.length)];
}
function row(i) {
  const own = attIdx.get(i.id) || [], ph = i.memo && !own.length && kidsOf(i.memo) > 1 ? [] : pics(i), d = i.due && !i.done ? dueText(i.due) : null;
  const note = (i.note || '').split('\n').find((x) => x.trim());
  return h('div', { class: 'it' + (i.done ? ' done' : '') + (i.id === openId || sel.has(i.id) ? ' sel' : ''), 'data-id': i.id, tabindex: -1, onclick: (e) => { if (!e.target.closest('button')) clickRow(e, i.id); } },
    h('button', { class: 'ck', 'aria-label': i.done ? '다시 남은 것으로' : '완료', title: i.done ? '다시 남은 것으로' : '완료', onclick: () => setDone([i.id], !i.done) }, h('b', {}, icon('check'))),
    h('div', { class: 'bd' }, h('div', { class: 'tt' }, mark(i.text || '(제목 없음)')), note && h('div', { class: 'nt' }, mark(note)),
      h('div', { class: 'mt' }, !view.startsWith('c:') && h('span', {}, h('b', { class: 'dot', style: 'background:' + color(i.category) }), i.category), d && h('span', { class: d[1] }, icon('event'), d[0]), i.repeat && h('span', {}, icon('repeat'), REP[i.repeat]), i.sender && h('span', {}, icon('person'), i.sender + '님이 보냄'), ph.length > 4 && h('span', {}, icon('clip'), `${ph.length}개`)),
      ph.length > 0 && h('div', { class: 'th' }, ph.slice(0, 4).map((a) => pic(a, ph)))),
    !i.done && h('div', { class: 'act' }, i.amount && ib('bill', '금액 복사', () => copy(String(won(i.amount)), `${i.amount} 복사했어요`)), ib('copy', '글 복사', () => copy(i.text)), ib('later', '내일로 미루기', () => setDue([i.id], 1)), ib('trash', '지우기', () => remove([i.id]))),
    i.amount && h('div', { class: 'amt' }, i.amount));
}
const won = (a) => { const m = /([\d,.]+)\s*(억|만|천)?\s*(?:(\d+)천)?/.exec(a); return m ? Math.round(parseFloat(m[1].replace(/,/g, '')) * ({ 억: 1e8, 만: 1e4, 천: 1e3 }[m[2]] || 1) + (m[3] ? m[3] * 1e3 : 0)) : a; };
function clickRow(e, id) {
  if (e.shiftKey && last && shownIds.includes(last)) {
    const a = shownIds.indexOf(last), b = shownIds.indexOf(id);
    for (const x of shownIds.slice(Math.min(a, b), Math.max(a, b) + 1)) sel.add(x);
    getSelection()?.removeAllRanges(); openId = null;
  } else if (e.ctrlKey || e.metaKey) { if (openId) { sel.add(openId); openId = null; } sel.has(id) ? sel.delete(id) : sel.add(id); last = id; }
  else { sel.clear(); last = id; openId = openId === id ? null : id; }
  draw();
}
function bulk() {
  const ids = [...sel];
  return h('div', { class: 'bulk' }, h('b', {}, `${ids.length}개 고름`), btn('완료', () => setDone(ids, true), 'sm primary', 'check'),
    h('select', { class: 'btn sm', 'aria-label': '옮기기', onchange: (e) => { for (const x of ids) patch(x, 'item', { category: e.target.value }); sel.clear(); snack(`${e.target.value}(으)로 옮겼어요`); draw(); } }, h('option', { value: '' }, '옮기기'), cats().map((c) => h('option', { value: c.name }, c.name))),
    btn('내일로', () => setDue(ids, 1), 'sm'), btn('복사', () => copy(ids.map((x) => get(x)?.text).filter(Boolean).join('\n')), 'sm'), btn('지우기', () => remove(ids), 'sm danger'), ib('x', '고르기 끝내기', () => { sel.clear(); draw(); }));
}
function setDone(ids, done) {
  for (const x of ids) patch(x, 'item', { done });
  sel.clear(); draw();
  snack(done ? (ids.length > 1 ? `${ids.length}개를 완료했어요` : '완료했어요') : '남은 것으로 되돌렸어요', () => { for (const x of ids) patch(x, 'item', { done: !done }); draw(); });
}
function setDue(ids, n) {
  const was = ids.map((x) => [x, get(x)?.due || null]);
  for (const [x, d] of was) patch(x, 'item', { due: ymd(addDays(new Date(), n)) + (d && d.length > 10 ? d.slice(10) : '') });
  sel.clear(); draw(); snack('내일로 미뤘어요', () => { for (const [x, d] of was) patch(x, 'item', { due: d }); draw(); });
}
function remove(ids, type = 'item') {
  const t = setTimeout(() => go_(), 6000), was = ids.map((x) => [x, recs.get(x)]);
  const go_ = () => { clearTimeout(t); for (const [x] of was) { if (!hold.has(x)) continue; hold.delete(x); for (const a of attOf(x)) drop(a.id, 'att'); drop(x, type); } };
  for (const x of ids) hold.set(x, { go: go_ });
  if (ids.includes(openId)) openId = null;
  sel.clear(); draw();
  snack(ids.length > 1 ? `${ids.length}개를 지웠어요` : '지웠어요', () => { clearTimeout(t); for (const x of ids) hold.delete(x); draw(); });
}
function empty() {
  const t = { today: ['오늘은 급한 게 없어요', '날짜가 오늘인 것과 지난 것이 여기에 모여요.'], all: ['남은 게 없어요', '위에 적거나, 폰에서 말해 보세요.'], done: ['아직 완료한 게 없어요', ''] }[view] || ['여기는 비어 있어요', '위에 적으면 이 분류에 바로 들어가요.'];
  shownIds = [];
  return h('div', { class: 'none' }, h('img', { src: 'icon.svg', alt: '' }), h('b', {}, t[0]), t[1]);
}
function found() {
  const q = query.toLowerCase(), hit = (...s) => s.some((x) => (x || '').toLowerCase().includes(q));
  const l = all('item').filter((i) => !hold.has(i.id) && hit(i.text, i.note, i.category, i.amount, i.sender)).sort((a, b) => a.done - b.done || order(a, b));
  const m = all('memo').filter((x) => hit(x.transcript, x.title, x.summary));
  if (!l.length && !m.length) return [h('div', { class: 'none' }, h('b', {}, '찾는 메모가 없어요'), '다른 말로 찾아보세요.')];
  return [...(l.length ? grouped(l, (i) => i.done ? '완료한 것' : '남은 것') : []), ...(m.length ? [h('h2', { class: 'sec' }, '메모 기록', h('small', {}, String(m.length))), ...memos(m, true)] : [])];
}

// ---------- 메모 기록·사진·알람 ----------
function memoState(m, n) {
  if (m.status === 'error') return m.error || '정리하지 못했어요';
  if (m.status !== 'done') return '폰에서 정리를 기다려요';
  return n ? `${n}개 정리됨` : '정리할 내용 없음';
}
function memos(l, flat) {
  l = l.filter((m) => !hold.has(m.id)).sort((a, b) => b.created - a.created);
  if (!l.length) return [h('div', { class: 'none' }, h('b', {}, '아직 메모가 없어요'), '폰에서 말한 메모와 글로 쓴 메모가 여기에 쌓여요.')];
  const n = {}; for (const i of all('item')) if (i.memo) (n[i.memo] = n[i.memo] || []).push(i);
  const out = []; let cur = null, box = null;
  more = l.length > limit;
  for (const m of l.slice(0, limit)) {
    const d = dayOf(m.created), kids = n[m.id] || [], ph = attIdx.get(m.id) || [];
    if (!box || (!flat && d !== cur)) { cur = d; box = h('div', { class: 'list memo' }); if (!flat) out.push(h('h2', { class: 'sec' }, d)); out.push(box); }
    const t = m.transcript || m.title || (kids.length ? kids.map((k) => k.text).join(', ') : ph.length ? '사진 메모' : '녹음');
    box.append(h('div', { class: 'it' + (m.id === openId ? ' sel' : ''), onclick: (e) => { if (!e.target.closest('button')) { openId = openId === m.id ? null : m.id; draw(); } } }, h('span', { style: 'color:var(--muted);padding-top:1px' }, icon(m.kind === 'text' ? 'memo' : 'play')),
      h('div', { class: 'bd' }, h('div', { class: 'tt' }, mark(t.slice(0, 400))), h('div', { class: 'mt' }, h('span', {}, hm(m.created)), m.kind !== 'text' && h('span', {}, `녹음 ${Math.max(1, Math.round((m.duration || 0) / 1000))}초`), h('span', { class: m.status === 'error' ? 'late' : '' }, memoState(m, kids.length))), ph.length > 0 && h('div', { class: 'th' }, ph.slice(0, 6).map((a) => pic(a, ph))))));
  }
  return out;
}
function gallery() {
  const l = all('att').filter((a) => recs.has(a.owner)).sort((a, b) => b.created - a.created);
  if (!l.length) return [h('div', { class: 'none' }, h('b', {}, '아직 사진이 없어요'), '메모에 사진이나 영상을 넣으면 여기에 모여요.')];
  const out = []; let cur = null, box = null;
  more = l.length > limit;
  for (const a of l.slice(0, limit)) { const d = dayOf(a.created); if (d !== cur) { cur = d; box = h('div', { class: 'pics' }); out.push(h('h2', { class: 'sec' }, d), box); } box.append(pic(a, l)); }
  return out;
}
function alarms() {
  const l = all('alarm').sort((a, b) => a.at - b.at);
  const when = (a) => a.days ? [...'월화수목금토일'].filter((_, i) => a.days & 1 << i).join('').replace('월화수목금토일', '매일').replace(/^월화수목금$/, '평일') + ' ' + hm(a.at) : `${dayOf(a.at)} ${hm(a.at)}`;
  const t = h('input', { class: 'fld', placeholder: '알람 이름 (예: 약 먹기)', maxlength: 60, 'aria-label': '알람 이름' });
  const at = h('input', { class: 'fld', type: 'datetime-local', 'aria-label': '알람 시각' });
  const d = new Date(Date.now() + 36e5); at.value = `${ymd(d)}T${String(d.getHours()).padStart(2, '0')}:00`;
  return [h('div', { class: 'card' }, h('b', {}, '폰에 알람 맞추기'), h('p', { style: 'color:var(--muted)' }, '폰이 받아야 울려요. 음메가 닫혀 있으면 받는 데 15분쯤 걸릴 수 있어요.'), h('div', { class: 'form' }, h('div', { class: 'ln2' }, t, at, btn('맞추기', () => {
    const ms = new Date(at.value).getTime();
    if (!(ms > Date.now())) return snack('지금보다 뒤 시각을 골라 주세요');
    patch(uid(), 'alarm', { at: ms, label: t.value.trim(), days: 0, memo: null, armed: false }); draw(); snack('폰으로 보냈어요');
  }, 'primary')))), h('h2', { class: 'sec' }, '맞춰 둔 알람'), l.length ? h('div', { class: 'list' }, l.map((a) => h('div', { class: 'it' }, h('span', { style: 'color:var(--muted)' }, icon('bell')), h('div', { class: 'bd' }, h('div', { class: 'tt' }, when(a)), h('div', { class: 'mt' }, a.label && h('span', {}, a.label), a.sender && h('span', {}, a.sender + '님이 맞춤'), !a.armed && h('span', { class: 'today' }, '폰이 아직 안 받았어요'))), ib('trash', '알람 지우기', () => { drop(a.id, 'alarm'); draw(); snack('알람을 지웠어요'); })))) : h('div', { class: 'none' }, '맞춰 둔 알람이 없어요')];
}

// ---------- 오른쪽 창 ----------
function pane(id) {
  const r = recs.get(id), it = { id, ...r.data };
  const shut = () => { openId = null; draw(); };
  const body = h('div', { class: 'in' });
  const head = h('header');
  const files = (own, list, label) => h('div', {}, h('div', { class: 'sub', style: 'margin-bottom:8px' }, label, btn('넣기', () => choose((f) => attach(own, f)), 'sm', 'pic')), list.length ? h('div', { class: 'pics' }, list.map((a) => pic(a, list, a.owner === own))) : null);
  if (r.type === 'memo') {
    const kids = all('item').filter((i) => i.memo === id), ph = attIdx.get(id) || [];
    head.append(h('b', { style: 'padding-left:8px' }, `${dayOf(it.created)} ${hm(it.created)} 메모`), h('span', { class: 'gap' }), ib('trash', '메모 지우기', () => ask('이 메모를 지울까요?', `${it.kind === 'text' ? '' : '폰에 있는 녹음과 '}여기서 나온 항목 ${kids.length}개, 첨부한 사진도 함께 지워져요.`, '지우기', () => { for (const k of kids) drop(k.id, 'item'); for (const a of [...ph, ...kids.flatMap((k) => attOf(k.id))]) drop(a.id, 'att'); drop(id, 'memo'); openId = null; draw(); })), ib('x', '닫기', shut));
    body.append(it.status === 'error' ? h('p', { style: 'color:var(--danger)' }, memoState(it)) : '', it.transcript ? h('div', { class: 'src' }, it.transcript) : h('p', { style: 'color:var(--muted)' }, it.kind === 'text' ? '글이 없는 메모예요.' : '녹음은 폰에서 들을 수 있어요. PC에는 정리된 글만 와요.'), it.actions ? h('div', { class: 'src' }, h('small', {}, '말로 처리한 것'), it.actions) : '', files(id, ph, '사진·영상'));
    if (kids.length) body.append(h('div', { class: 'sub' }, '여기서 나온 것'), h('div', { class: 'list' }, kids.map(row)));
    if (it.transcript) body.append(h('div', { class: 'quick' }, btn('글 복사', () => copy(it.transcript), 'sm', 'copy')));
    return h('aside', { class: 'pane', 'aria-label': '메모' }, head, body);
  }
  head.append(btn(it.done ? '다시 남은 것으로' : '완료', () => setDone([id], !it.done), it.done ? 'sm' : 'sm primary', it.done ? null : 'check'), h('span', { class: 'gap' }), friends.length ? ib('send', '다른 사람에게 보내기', () => sendBox(null, it)) : '', ib('trash', '지우기', () => remove([id])), ib('x', '닫기 (Esc)', shut));
  const save = (k) => (e) => { const v = e.target.value; patch(id, 'item', { [k]: k === 'text' ? v.replace(/\n/g, ' ').trim() || it.text : v.trim() ? v : null }); light(); };
  const ti = h('textarea', { class: 'title auto', rows: 1, 'data-k': 't' + id, placeholder: '제목', 'aria-label': '제목', value: it.text, oninput: (e) => { grow(e.target); save('text')(e); }, onkeydown: (e) => { if (e.key === 'Enter' && !e.isComposing) { e.preventDefault(); body.querySelector('.note').focus(); } } });
  const nt = h('textarea', { class: 'note auto', 'data-k': 'n' + id, placeholder: '자세한 내용을 적어 보세요', 'aria-label': '자세한 내용', value: it.note || '', oninput: (e) => { grow(e.target); save('note')(e); } });
  const due = (d, t) => { patch(id, 'item', { due: d ? d + (t ? ' ' + t : '') : null, ...(d ? {} : { repeat: null }) }); draw(); };
  const dd = (it.due || '').slice(0, 10), tt = (it.due || '').slice(11, 16);
  const src = it.memo && get(it.memo);
  body.append(ti,
    h('div', { class: 'quick' }, [['오늘', 0], ['내일', 1], ['다음 주', 7]].map(([t, n]) => btn(t, () => due(ymd(addDays(new Date(), n)), tt), 'sm')), it.amount && btn(it.amount + ' 복사', () => copy(String(won(it.amount)), '금액을 복사했어요'), 'sm', 'bill'), cats().find((c) => c.name === it.category)?.role === 'coupang' && btn('쿠팡에서 찾기', () => window.open('https://www.coupang.com/np/search?q=' + encodeURIComponent(it.text), '_blank', 'noopener'), 'sm', 'search'), btn('글 복사', () => copy(it.text + (it.note ? '\n\n' + it.note : '')), 'sm', 'copy')),
    h('div', { class: 'props' },
      h('label', { for: 'f-cat' }, '분류'), h('select', { id: 'f-cat', class: 'fld', onchange: (e) => { patch(id, 'item', { category: e.target.value }); draw(); } }, cats().map((c) => h('option', { value: c.name, selected: c.name === it.category }, c.name))),
      h('label', { for: 'f-due' }, '날짜'), h('div', { class: 'two' }, h('input', { id: 'f-due', class: 'fld', type: 'date', value: dd, onchange: (e) => due(e.target.value, tt) }), h('input', { class: 'fld', type: 'time', 'aria-label': '시각', value: tt, disabled: !dd, onchange: (e) => due(dd, e.target.value) })),
      h('label', { for: 'f-rep' }, '반복'), h('select', { id: 'f-rep', class: 'fld', disabled: !dd, onchange: (e) => { patch(id, 'item', { repeat: e.target.value || null }); draw(); } }, h('option', { value: '' }, '안 함'), Object.entries(REP).map(([k, v]) => h('option', { value: k, selected: it.repeat === k }, v))),
      h('label', { for: 'f-amt' }, '금액'), h('input', { id: 'f-amt', class: 'fld', placeholder: '예: 50,000원', value: it.amount || '', onchange: (e) => { const n = won(e.target.value.trim()); patch(id, 'item', { amount: e.target.value.trim() ? (Number.isFinite(n) && n > 0 ? n.toLocaleString('ko-KR') + '원' : e.target.value.trim()) : null }); draw(); } })),
    nt, files(id, pics(it), '사진·영상'), it.sender ? h('div', { class: 'src' }, h('small', {}, '보낸 사람'), it.sender) : '',
    src && (src.transcript || src.kind !== 'text') ? h('button', { class: 'src', style: 'border:0;text-align:left', onclick: () => { openId = src.id; draw(); } }, h('small', {}, `${dayOf(src.created)} ${hm(src.created)} 원래 메모`), (src.transcript || '녹음한 메모').slice(0, 300)) : '');
  return h('aside', { class: 'pane', 'aria-label': '자세히' }, head, body);
}
// 글자를 칠 때마다 전체를 다시 그리지 않고 목록의 그 줄만
let lightT = 0;
function light() { clearTimeout(lightT); lightT = setTimeout(() => { const e = openId && app.querySelector(`.main .it[data-id="${openId}"]`), i = openId && get(openId); if (e && i) { e.replaceWith(row(i)); thumbs(); } }, 120); }

// ---------- 사진·영상 ----------
const MAX = 50 * 1024 * 1024;
function pic(a, list, canDel) {
  const l = local.get(a.id), v = (a.mime || '').startsWith('video/');
  const src = l?.thumb || urls.get(a.id);
  const wait = !a.up && !l;
  return h('button', { class: 'pic', type: 'button', title: a.name || '', 'aria-label': (v ? '영상' : '사진') + (a.name ? ' ' + a.name : ''), 'data-att': a.up && !src ? a.id : null, onclick: () => wait ? snack(a.big ? '50MB가 넘는 영상이라 폰에서만 볼 수 있어요' : v ? '영상은 폰이 와이파이에 연결되면 올라와요' : '폰에서 아직 올리는 중이에요') : viewer(a, list) },
    src ? h('img', { src, alt: '', loading: 'lazy' }) : h('span', { class: 'wait' }, wait ? (a.big ? '폰에서만 보여요' : v ? '와이파이를 기다려요' : '올리는 중') : ''), v && !wait && h('span', { class: 'pl' }, icon('play')), l && l.p < 1 && h('span', { class: 'bar', 'data-up': a.id, style: `width:${l.p * 100}%` }),
    canDel && h('span', { class: 'x', role: 'button', 'aria-label': '지우기', onclick: (e) => { e.stopPropagation(); ask('이 첨부를 지울까요?', '폰에서도 함께 지워져요.', '지우기', () => { drop(a.id, 'att'); draw(); }); } }, icon('x')));
}
let thumbT = 0;
function thumbs() {
  clearTimeout(thumbT);
  thumbT = setTimeout(async () => {
    const ids = [...new Set([...document.querySelectorAll('[data-att]')].map((e) => e.dataset.att))].filter((x) => !urls.has(x)).slice(0, 100);
    if (!ids.length) return;
    try { const r = await call('down', { ids, thumb: true }); for (const x of ids) urls.set(x, r.urls[x] || 'icon.svg'); draw(); } catch { /* 다음에 */ }
  }, 30);
}
setInterval(() => { urls.clear(); if (token && loaded && !document.hidden) thumbs(); }, 50 * 60000); // 주소는 한 시간만 열려요

const canvasBlob = (src, w, h0, max, q = 0.86) => new Promise((ok) => {
  const k = Math.min(1, max / Math.max(w, h0)), c = document.createElement('canvas');
  c.width = Math.max(1, Math.round(w * k)); c.height = Math.max(1, Math.round(h0 * k));
  const g = c.getContext('2d'); g.fillStyle = '#fff'; g.fillRect(0, 0, c.width, c.height); g.drawImage(src, 0, 0, c.width, c.height);
  c.toBlob((b) => ok({ b, w: c.width, h: c.height }), 'image/jpeg', q);
});
async function prepare(f) {
  const video = f.type.startsWith('video/');
  if (!video && !f.type.startsWith('image/')) { snack('사진과 영상만 넣을 수 있어요'); return null; }
  if (video && f.size > MAX) { snack(`${f.name}은(는) 50MB가 넘어서 넣을 수 없어요`); return null; }
  try {
    if (video) {
      const v = document.createElement('video'), url = URL.createObjectURL(f);
      v.muted = true; v.preload = 'auto'; v.src = url;
      await new Promise((ok, no) => { v.onloadeddata = ok; v.onerror = no; setTimeout(no, 15000); });
      v.currentTime = Math.min(0.5, (v.duration || 1) / 2);
      await new Promise((ok) => { v.onseeked = ok; setTimeout(ok, 3000); });
      const t = await canvasBlob(v, v.videoWidth, v.videoHeight, 480, 0.8);
      return { video, name: f.name, mime: f.type, blob: f, url, thumb: t.b, thumbUrl: URL.createObjectURL(t.b), w: v.videoWidth, h: v.videoHeight, dur: Math.round((v.duration || 0) * 1000) };
    }
    const im = await createImageBitmap(f, { imageOrientation: 'from-image' });
    const gif = f.type === 'image/gif' && f.size < 10e6;
    const full = gif ? { b: f, w: im.width, h: im.height } : await canvasBlob(im, im.width, im.height, 2048);
    const t = await canvasBlob(im, im.width, im.height, 480, 0.8);
    return { video, name: f.name || '붙여넣은 사진', mime: gif ? f.type : 'image/jpeg', blob: full.b, url: URL.createObjectURL(full.b), thumb: t.b, thumbUrl: URL.createObjectURL(t.b), w: full.w, h: full.h, dur: 0 };
  } catch { snack(`${f.name}을(를) 열 수 없어요. 다른 형식으로 바꿔 주세요`); return null; }
}
async function attach(owner, files) { for (const f of files) { const a = await prepare(f); if (a) upload(owner, a); } draw(); }
function put(url, blob, mime, on) {
  return new Promise((ok, no) => {
    const x = new XMLHttpRequest(); x.open('PUT', url); x.setRequestHeader('Content-Type', mime); x.setRequestHeader('x-upsert', 'true');
    x.upload.onprogress = (e) => e.lengthComputable && on?.(e.loaded / e.total);
    x.onload = () => x.status < 300 ? ok() : no(new Error('올리지 못했어요')); x.onerror = () => no(new Error('인터넷 연결을 확인해 주세요')); x.send(blob);
  });
}
async function upload(owner, f) {
  const id = uid(), l = { url: f.url, thumb: f.thumbUrl, p: 0 };
  const data = { owner, name: f.name, mime: f.mime, size: f.blob.size, w: f.w, h: f.h, dur: f.dur, created: Date.now(), up: false };
  local.set(id, l); recs.set(id, { type: 'att', data, seq: 0 });
  const run = async () => {
    const u = await call('up', { id, size: f.blob.size });
    await put(u.thumb, f.thumb, 'image/jpeg');
    await put(u.file, f.blob, f.mime, (p) => { l.p = Math.min(0.99, p); for (const b of document.querySelectorAll(`[data-up="${id}"]`)) b.style.width = p * 100 + '%'; });
  };
  for (let n = 0; ; n++) {
    try { await run(); break; } catch (e) {
      if (n >= 2 || (e.status && !e.net)) { recs.delete(id); local.delete(id); draw(); snack('첨부하지 못했어요 · ' + e.message); return; }
      await new Promise((ok) => setTimeout(ok, 2000 * (n + 1)));
    }
  }
  l.p = 1; patch(id, 'att', { ...data, up: true }); draw();
}
async function viewer(a, list) {
  const l = list.filter((x) => x.up || local.has(x.id)); let n = Math.max(0, l.findIndex((x) => x.id === a.id));
  const st = h('div', { class: 'st' }), nm = h('span');
  let cur = null;
  const show = async () => {
    const x = l[n]; nm.textContent = `${x.name || ''}  ${l.length > 1 ? `${n + 1} / ${l.length}` : ''}`;
    st.replaceChildren('여는 중');
    let url = local.get(x.id)?.url;
    if (!url) try { url = (await call('down', { ids: [x.id] })).urls[x.id]; } catch (e) { st.replaceChildren(e.message); return; }
    if (l[n] !== x) return;
    cur = url;
    st.replaceChildren(!url ? '파일을 찾을 수 없어요' : x.mime.startsWith('video/') ? h('video', { src: url, controls: true, autoplay: true }) : h('img', { src: url, alt: x.name || '', onclick: (e) => e.target.classList.toggle('z') }));
  };
  const mv = (d) => { n = (n + d + l.length) % l.length; show(); };
  const close = () => { v.remove(); removeEventListener('keydown', key, true); };
  const key = (e) => { if (['Escape', 'ArrowLeft', 'ArrowRight'].includes(e.key)) { e.preventDefault(); e.stopPropagation(); e.key === 'Escape' ? close() : mv(e.key === 'ArrowLeft' ? -1 : 1); } };
  const save = async () => { if (!cur) return; try { const b = await (await fetch(cur)).blob(), u = URL.createObjectURL(b); h('a', { href: u, download: l[n].name || (l[n].mime.startsWith('video/') ? '음메 영상.mp4' : '음메 사진.jpg') }).click(); setTimeout(() => URL.revokeObjectURL(u), 9000); } catch { snack('내려받지 못했어요'); } };
  const v = h('div', { class: 'view', role: 'dialog', 'aria-label': '크게 보기' }, h('header', {}, nm, ib('down', '내려받기', save), ib('x', '닫기', close)), st, l.length > 1 && [h('button', { class: 'ib side-b', style: 'left:8px', 'aria-label': '이전', onclick: () => mv(-1) }, icon('back')), h('button', { class: 'ib side-b', style: 'right:8px', 'aria-label': '다음', onclick: () => mv(1) }, icon('fwd'))]);
  st.addEventListener('click', (e) => e.target === st && close());
  addEventListener('keydown', key, true);
  document.body.append(v); show();
}
// 붙여넣기: 파일을 복사한 것, 화면 캡처, 웹·카톡에서 '이미지 복사'한 것 모두. 화면 어디서든 Ctrl+V
function clipFiles(d) {
  const out = [...(d?.files || [])];
  if (!out.length) for (const i of d?.items || []) if (i.kind === 'file') { const f = i.getAsFile(); if (f) out.push(f); }
  const html = d?.getData('text/html') || '';
  if (!out.length) for (const m of html.matchAll(/<img[^>]+src=["'](data:image\/(\w+)[^;,]*;base64,([^"']+))["']/gi)) { // 그림이 글 속에 든 채로 복사된 것
    try { out.push(new File([Uint8Array.from(atob(m[3]), (c) => c.charCodeAt(0))], '', { type: 'image/' + m[2].toLowerCase() })); } catch { /* 깨진 그림 */ }
  }
  return out.filter((f) => /^(image|video)\//.test(f.type));
}
addEventListener('paste', (e) => {
  if (!token || e.target.closest?.('dialog') || document.querySelector('.view')) return;
  const files = clipFiles(e.clipboardData), text = (e.clipboardData?.getData('text/plain') || '').trim();
  if (!files.length) return;
  // 엑셀·워드는 글과 그림을 같이 복사해요. 글을 적는 칸이면 글을 넣어요
  if (text && e.target.closest?.('input,textarea') && !/^(https?|file):\S+$/.test(text)) return;
  e.preventDefault();
  const n = new Date(), nm = `캡처 ${n.getMonth() + 1}월 ${n.getDate()}일 ${clock(`${n.getHours()}:${n.getMinutes()}`).replace(':', '시 ')}분`;
  const named = files.map((f, i) => !f.name || /^image\.\w+$/i.test(f.name) ? new File([f], nm + (files.length > 1 ? ` (${i + 1})` : '') + '.png', { type: f.type }) : f);
  const inComp = e.target.closest?.('.comp');
  if (openId && !inComp) { attach(openId, named); snack('열어 둔 메모에 붙여넣었어요'); }
  else { if (!app.querySelector('.comp')) { query = ''; go('all'); } pick(named); }
});
// 끌어다 놓기
let dragN = 0;
const isFile = (e) => token && [...(e.dataTransfer?.types || [])].includes('Files');
addEventListener('dragenter', (e) => { if (isFile(e) && !dragN++) document.body.append(h('div', { class: 'drop' }, openId ? '놓으면 열어 둔 메모에 들어가요' : '놓으면 새 메모에 들어가요')); });
const undrag = () => { dragN = 0; document.querySelector('.drop')?.remove(); };
addEventListener('dragleave', (e) => { if (isFile(e) && --dragN <= 0) undrag(); });
addEventListener('dragover', (e) => isFile(e) && e.preventDefault());
addEventListener('drop', (e) => { if (!isFile(e)) return; e.preventDefault(); undrag(); const f = [...e.dataTransfer.files]; if (openId) attach(openId, f); else { if (!app.querySelector('.comp')) go('all'); pick(f); } });

// ---------- 함께하는 사람 ----------
const RELS = ['배우자', '부모님', '자녀', '가족', '친구', '동료'];
const STATE = { sent: '아직 안 받음', got: '받음', done: '완료', declined: '받지 않음' };
function people() {
  const hist = [...posts.values()].sort((a, b) => b.created - a.created);
  const nameOf = (x) => friends.find((f) => f.id === x)?.nick || '연결이 끊긴 사람';
  return [h('div', { class: 'card person' }, h('div', { class: 'gr' }, h('b', {}, '가까운 사람과 연결하기'), h('small', {}, '초대 링크를 카톡으로 보내고, 상대가 수락하면 연결돼요. 내 메모는 보이지 않고, 내가 보낸 것만 가요.')), btn('초대하기', inviteBox, 'primary', 'plus')),
    friends.length ? h('h2', { class: 'sec' }, '연결된 사람', h('small', {}, String(friends.length))) : '',
    ...friends.map((f) => h('div', { class: 'card person' }, h('div', { class: 'ava' }, [...f.nick][0]), h('div', { class: 'gr' }, h('b', {}, f.nick), h('small', {}, [f.rel, f.can_todo ? null : '할 일 받기 꺼 둠', f.can_alarm ? null : '알람 받기 꺼 둠'].filter(Boolean).join(' · ') || '연결됨')), btn('보내기', () => sendBox(f), '', 'send'), ib('gear', f.nick + ' 설정', () => friendBox(f)))),
    hist.length ? h('h2', { class: 'sec' }, '주고받은 것') : '',
    hist.length ? h('div', { class: 'list' }, hist.slice(0, 100).map((p) => h('div', { class: 'it' }, h('span', { style: 'color:var(--muted)' }, icon(p.kind === 'alarm' ? 'bell' : 'task')), h('div', { class: 'bd' }, h('div', { class: 'tt' }, p.data.text || '알람'), h('div', { class: 'mt' }, h('span', {}, p.mine ? `${nameOf(p.dst)}에게 보냄` : `${nameOf(p.src)}이(가) 보냄`), p.data.at && h('span', {}, `${dayOf(p.data.at)} ${hm(p.data.at)}`), p.data.due && h('span', {}, dueText(p.data.due)[0]), h('span', { class: p.state === 'declined' ? 'late' : '' }, !p.mine && p.state === 'sent' ? '폰이 받는 중' : STATE[p.state])))))) : ''];
}
const field = (label, el) => h('label', {}, h('small', { style: 'display:block;margin-bottom:4px;color:var(--muted)' }, label), el);
const sw = (label, on) => { const i = h('input', { type: 'checkbox', role: 'switch', checked: on }); return { i, el: h('label', { class: 'sw' }, i, label) }; };
const relPick = (v) => h('select', { class: 'fld' }, h('option', { value: '' }, '고르지 않음'), RELS.map((r) => h('option', { value: r, selected: r === v }, r)));
const inviteText = (code) => `${myName || '친구'}님이 음메로 초대했어요.\n아래 링크를 열면 연결돼요. (3일 동안 쓸 수 있어요)\n${location.origin}${location.pathname}#i=${code}`;
function inviteBox() {
  const me = h('input', { class: 'fld', maxlength: 20, value: myName, placeholder: '예: 정열' }), nick = h('input', { class: 'fld', maxlength: 20, placeholder: '예: 엄마, 지훈이' }), rel = relPick('');
  const a = sw('이 사람이 내게 할 일을 보낼 수 있어요', true), b = sw('이 사람이 내 폰에 알람을 맞출 수 있어요', true);
  modal('초대하기', h('div', { class: 'form' }, field('상대에게 보일 내 이름', me), h('div', { class: 'ln2' }, field('내가 부르는 이름', nick), field('관계 (이름표)', rel)), a.el, b.el), [['취소'], ['초대 만들기', async () => {
    if (!me.value.trim() || !nick.value.trim()) { snack('이름 두 칸을 적어 주세요'); return false; }
    try {
      const r = await call('invite_new', { name: me.value, nick: nick.value, rel: rel.value, allow_todo: a.i.checked, allow_alarm: b.i.checked });
      myName = me.value.trim();
      modal('초대를 보내 주세요', h('div', { class: 'form' }, h('div', { class: 'code' }, r.code.slice(0, 4) + '-' + r.code.slice(4)), h('p', {}, '링크를 복사해 카톡에 붙여넣으세요. 상대가 음메 앱에서 이 코드를 직접 넣어도 돼요. 한 사람만, 3일 동안 쓸 수 있어요.')), [['닫기'], ['링크 복사', () => { copy(inviteText(r.code), '초대 글을 복사했어요'); return false; }, 'primary']]);
    } catch (e) { snack(e.message); return false; }
  }, 'primary']]);
}
function friendBox(f) {
  const nick = h('input', { class: 'fld', maxlength: 20, value: f.nick }), rel = relPick(f.rel), a = sw('내게 할 일을 보낼 수 있어요', f.allow_todo), b = sw('내 폰에 알람을 맞출 수 있어요', f.allow_alarm);
  modal(f.nick, h('div', { class: 'form' }, h('div', { class: 'ln2' }, field('부르는 이름', nick), field('관계', rel)), a.el, b.el), [['연결 끊기', () => { ask(`${f.nick}와(과) 연결을 끊을까요?`, '서로 할 일과 알람을 보낼 수 없게 돼요. 이미 받은 것은 남아요.', '연결 끊기', async () => { try { friends = (await call('friend_drop', { id: f.id })).friends; draw(); } catch (e) { snack(e.message); } }); }, 'danger'], ['저장', async () => { try { friends = (await call('friend_set', { id: f.id, nick: nick.value, rel: rel.value, allow_todo: a.i.checked, allow_alarm: b.i.checked })).friends; draw(); } catch (e) { snack(e.message); return false; } }, 'primary']]);
}
function sendBox(f, it) {
  let kind = 'todo';
  const who = h('select', { class: 'fld' }, friends.map((x) => h('option', { value: x.id, selected: x.id === f?.id }, x.nick)));
  const t = h('input', { class: 'fld', maxlength: 300, value: it?.text || '', placeholder: '예: 우유 사 오기' });
  const d = h('input', { class: 'fld', type: 'date', value: (it?.due || '').slice(0, 10) }), at = h('input', { class: 'fld', type: 'datetime-local' });
  const n = new Date(Date.now() + 36e5); at.value = `${ymd(n)}T${String(n.getHours()).padStart(2, '0')}:00`;
  const fd = field('날짜 (없어도 돼요)', d), fa = field('울릴 시각', at);
  fa.hidden = true;
  const b1 = h('button', { type: 'button', 'aria-pressed': 'true' }, '할 일'), b2 = h('button', { type: 'button', 'aria-pressed': 'false' }, '알람');
  const set = (k) => { kind = k; b1.setAttribute('aria-pressed', k === 'todo'); b2.setAttribute('aria-pressed', k === 'alarm'); fd.hidden = k !== 'todo'; fa.hidden = k !== 'alarm'; };
  b1.onclick = () => set('todo'); b2.onclick = () => set('alarm');
  modal('보내기', h('div', { class: 'form' }, field('받는 사람', who), h('div', { class: 'seg' }, b1, b2), field('내용', t), fd, fa), [['취소'], ['보내기', async () => {
    if (kind === 'todo' && !t.value.trim()) { snack('내용을 적어 주세요'); return false; }
    const ms = new Date(at.value).getTime();
    if (kind === 'alarm' && !(ms > Date.now())) { snack('지금보다 뒤 시각을 골라 주세요'); return false; }
    try { await call('send', { to: who.value, id: uid(), kind, data: kind === 'alarm' ? { text: t.value, at: ms } : { text: t.value, due: d.value || null, note: it?.note || null } }); snack(`${who.selectedOptions[0].textContent}에게 보냈어요`); soon(100); } catch (e) { snack(e.message); return false; }
  }, 'primary']]);
  t.focus();
}

// ---------- 설정 ----------
function settings() {
  const th = mem.get('theme') || 'auto';
  return [h('div', { class: 'card' }, h('b', {}, '화면 밝기'), h('div', { class: 'seg', style: 'margin-top:10px' }, [['auto', '컴퓨터 따라가기'], ['light', '밝게'], ['dark', '어둡게']].map(([k, t]) => h('button', { 'aria-pressed': String(th === k), onclick: () => { mem.set('theme', k); theme(); draw(); } }, t)))),
    h('div', { class: 'card' }, h('b', {}, '바탕화면에 음메 놓기'), h('p', { style: 'color:var(--muted)' }, installer ? '아이콘을 누르면 프로그램처럼 따로 열려요.' : '크롬이나 엣지의 메뉴에서 ‘앱 설치’를 누르면 프로그램처럼 쓸 수 있어요.'), installer && h('div', { style: 'margin-top:10px' }, btn('설치하기', async () => { installer.prompt(); await installer.userChoice; installer = null; draw(); }, '', 'down'))),
    h('div', { class: 'card' }, h('b', {}, '단축키'), h('div', { class: 'keys' }, [['N', '메모 적기'], ['/', '찾기'], ['Ctrl + V', '캡처한 화면이나 복사한 사진 붙여넣기'], ['↑ ↓', '목록에서 움직이기'], ['Enter', '열기'], ['E', '완료'], ['Delete', '지우기'], ['Ctrl + 클릭', '여러 개 고르기'], ['Esc', '닫기']].map(([k, t]) => [h('kbd', {}, k), h('span', {}, t)]))),
    h('div', { class: 'card' }, h('b', {}, '이 PC 연결 끊기'), h('p', { style: 'color:var(--muted)' }, '폰의 메모는 그대로 남아요. 함께 쓰는 PC라면 다 쓰고 꼭 끊어 주세요.'), h('div', { style: 'margin-top:10px' }, btn('연결 끊기', () => ask('이 PC의 연결을 끊을까요?', '다시 쓰려면 폰에서 새 숫자를 받아야 해요.', '연결 끊기', async () => { try { for (const x of [...hold.values()]) x.go(); await pump(); await call('device_drop'); } catch { /* 이미 끊겼을 수 있어요 */ } signOut(); }), 'danger')))];
}
function theme() { const t = mem.get('theme') || 'auto'; document.documentElement.dataset.theme = t === 'auto' ? (matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light') : t; }
matchMedia('(prefers-color-scheme: dark)').addEventListener('change', theme);
let installer = null;
addEventListener('beforeinstallprompt', (e) => { e.preventDefault(); installer = e; if (view === 'set' && token) draw(); });

// ---------- 단축키 ----------
addEventListener('keydown', (e) => {
  if (!token || document.querySelector('dialog[open],.view')) return;
  const inField = e.target.closest?.('input,textarea,select');
  if (e.key === 'Escape') { if (inField && e.target.dataset.k !== 'find') e.target.blur(); else if (sel.size) { sel.clear(); draw(); } else if (openId) { openId = null; draw(); } return; }
  if (inField || e.ctrlKey || e.metaKey || e.altKey || e.isComposing) return;
  const k = e.code === 'KeyN' ? 'n' : e.code === 'KeyE' ? 'e' : e.key;
  if (k === 'n') { e.preventDefault(); app.querySelector('.side .btn.primary').click(); }
  else if (k === '/') { e.preventDefault(); app.querySelector('[data-k=find]').focus(); }
  else if (k === 'ArrowDown' || k === 'ArrowUp') {
    if (!shownIds.length) return; e.preventDefault();
    const at = shownIds.indexOf(last), n = Math.max(0, Math.min(shownIds.length - 1, at < 0 ? 0 : at + (k === 'ArrowDown' ? 1 : -1)));
    last = shownIds[n]; sel = new Set([last]); if (openId) { openId = last; sel.clear(); } draw(); app.querySelector(`.main .it[data-id="${last}"]`)?.scrollIntoView({ block: 'nearest' });
  } else if (k === 'Enter' && sel.size === 1 && !e.target.closest('button')) { openId = [...sel][0]; sel.clear(); draw(); }
  else if (k === 'e' || k === 'Delete') { const ids = sel.size ? [...sel] : openId && recs.get(openId)?.type === 'item' ? [openId] : []; if (!ids.length) return; e.preventDefault(); if (k === 'e') setDone(ids, !get(ids[0]).done); else remove(ids); }
});

// ---------- 처음 연결·초대 ----------
function gate(msg = '') {
  const err = h('div', { class: 'err', role: 'alert' }, msg);
  const num = h('input', { class: 'num', inputmode: 'numeric', autocomplete: 'off', placeholder: '0000 0000', 'aria-label': '연결 숫자 8자리', maxlength: 9 });
  const keep = sw('이 PC에서 계속 연결해 두기', true);
  const go_ = btn('연결하기', async () => {
    const sent = num.value; err.textContent = '연결하는 중'; go_.disabled = true;
    try {
      const ua = navigator.userAgent, r = await call('pair_claim', { code: sent, label: `${/Edg/.test(ua) ? '엣지' : /Whale/.test(ua) ? '웨일' : /Chrome/.test(ua) ? '크롬' : /Firefox/.test(ua) ? '파이어폭스' : /Safari/.test(ua) ? '사파리' : '브라우저'} · ${/Windows/.test(ua) ? '윈도우' : /Android/.test(ua) ? '안드로이드' : /iPhone|iPad/.test(ua) ? '아이폰' : /Mac/.test(ua) ? '맥' : 'PC'}` });
      token = r.token; mem.set('eumme', token, keep.i.checked); chan = ''; state = 'busy'; view = 'all'; draw(); pump();
    } catch (e) { err.textContent = e.message; go_.disabled = false; if (num.value !== sent && num.value.length === 9) go_.click(); else num.select(); }
  }, 'primary big');
  num.addEventListener('input', () => { const d = num.value.replace(/\D/g, '').slice(0, 8); num.value = d.length > 4 ? d.slice(0, 4) + ' ' + d.slice(4) : d; if (d.length === 8 && !go_.disabled) go_.click(); });
  num.addEventListener('keydown', (e) => e.key === 'Enter' && go_.click());
  app.replaceChildren(h('div', { class: 'gate' }, h('div', { class: 'box' }, h('img', { class: 'cow', src: 'icon.svg', alt: '' }), h('h1', {}, '폰의 메모를 PC에서 이어서 쓰세요'), h('p', {}, '회원가입 없이 숫자 8자리로 연결해요.'),
    h('div', { class: 'card' }, h('ol', {}, h('li', {}, '폰에서 ', h('b', {}, '음메 → 설정 → PC에서 보기'), '를 눌러요'), h('li', {}, '폰에 보이는 숫자를 여기에 넣어요')), num, err, go_, keep.el), h('p', { style: 'margin-top:18px;font-size:13px' }, '아직 앱이 없나요? ', h('a', { href: APK, style: 'color:var(--link)' }, '안드로이드 앱 받기')))));
  num.focus();
}
async function invite(code) {
  code = code.toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 8);
  const box = h('div', { class: 'box' }, h('img', { class: 'cow', src: 'icon.svg', alt: '' }), h('h1', {}, '초대를 확인하고 있어요'));
  app.replaceChildren(h('div', { class: 'gate' }, box));
  const droid = /Android/.test(navigator.userAgent);
  try {
    const r = await call('invite_peek', { code });
    box.replaceChildren(h('img', { class: 'cow', src: 'icon.svg', alt: '' }), h('h1', {}, `${r.name || '친구'}님이 음메로 초대했어요`), h('p', {}, '연결하면 서로 할 일과 알람을 보낼 수 있어요. 내 메모는 상대에게 보이지 않아요.'),
      h('div', { class: 'card' }, droid ? h('a', { class: 'btn primary big', style: 'width:100%;text-decoration:none', href: `intent://invite/${code}#Intent;scheme=eumme;package=kr.oddman.voicememo;S.browser_fallback_url=${encodeURIComponent(APK)};end` }, '음메 앱에서 열기') : h('p', {}, '안드로이드 폰의 음메 앱에서 연결할 수 있어요. 폰에서 이 링크를 열거나, 앱에 아래 코드를 넣어 주세요.'),
        h('div', { class: 'code', style: 'margin:18px 0 6px' }, code.slice(0, 4) + '-' + code.slice(4)), h('p', { style: 'text-align:center;font-size:13px' }, '음메 → 설정 → 함께하는 사람 → 초대 코드 넣기')), h('p', { style: 'margin-top:18px;font-size:14px' }, '앱이 없다면 ', h('a', { href: APK, style: 'color:var(--link)' }, '먼저 설치'), '하고 이 링크를 다시 열어 주세요.'));
  } catch (e) { box.replaceChildren(h('img', { class: 'cow', src: 'icon.svg', alt: '' }), h('h1', {}, '초대를 열 수 없어요'), h('p', {}, e.message)); }
}

// ---------- 시작 ----------
theme();
const inv = /^#i=([\w-]+)/.exec(location.hash);
if (inv) invite(inv[1]);
else if (token) { view = 'all'; draw(); pump(); }
else gate();
addEventListener('hashchange', () => location.reload());
if ('serviceWorker' in navigator && location.protocol === 'https:') navigator.serviceWorker.register('sw.js').catch(() => {});
