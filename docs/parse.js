// 한 줄을 읽어 날짜·금액·분류를 알아봐요 (AI 없이, PC에서 바로)
const DAY = '일월화수목금토';
const p2 = (n) => String(n).padStart(2, '0');
export const ymd = (d) => `${d.getFullYear()}-${p2(d.getMonth() + 1)}-${p2(d.getDate())}`;
export const addDays = (d, n) => new Date(d.getFullYear(), d.getMonth(), d.getDate() + n);

export function parse(line, cats = [], now = new Date()) {
  let s = ' ' + line.replace(/\s+/g, ' ').trim() + ' ';
  const out = { text: '', due: null, amount: null, category: null, repeat: null };
  const take = (re, fn) => {
    const m = re.exec(s);
    if (!m) return false;
    const v = fn(m);
    if (v === false) return false;
    s = s.slice(0, m.index) + ' ' + s.slice(m.index + m[0].length);
    return true;
  };
  const E = '(?:까지|에는|에|안에|전까지|날)?(?=[\\s,.]|$)';
  let day = null;
  // 반복
  take(new RegExp(`(?<=\\s)매주\\s*([${DAY}])요일(?:마다)?${E}`), (m) => { out.repeat = 'weekly'; day = next(now, DAY.indexOf(m[1]), true); });
  if (!day) take(new RegExp(`(?<=\\s)매(?:달|월)\\s*(\\d{1,2})일(?:마다)?${E}`), (m) => {
    const n = +m[1]; if (n < 1 || n > 31) return false;
    out.repeat = 'monthly';
    const last = (y, mo) => new Date(y, mo + 1, 0).getDate();
    day = new Date(now.getFullYear(), now.getMonth(), Math.min(n, last(now.getFullYear(), now.getMonth())));
    if (day < addDays(now, 0)) day = new Date(now.getFullYear(), now.getMonth() + 1, Math.min(n, last(now.getFullYear(), now.getMonth() + 1)));
  });
  if (!day) take(/(?<=\s)매일(?:마다)?(?=\s)/, () => { out.repeat = 'daily'; day = addDays(now, 0); });
  // 날짜
  if (!day) {
    const words = { 오늘: 0, 내일: 1, 낼: 1, 모레: 2, 내일모레: 2, 글피: 3 };
    take(new RegExp(`(?<=\\s)(내일모레|오늘|내일|낼|모레|글피)${E}`), (m) => { day = addDays(now, words[m[1]]); })
      || take(new RegExp(`(?<=\\s)(\\d{1,3})일\\s*(?:뒤|후)${E}`), (m) => { day = addDays(now, +m[1]); })
      || take(new RegExp(`(?<=\\s)(\\d)주\\s*(?:뒤|후)${E}`), (m) => { day = addDays(now, 7 * m[1]); })
      || take(new RegExp(`(?<=\\s)(?:(20\\d\\d)년\\s*)?(\\d{1,2})월\\s*(\\d{1,2})일${E}`), (m) => md(m[2], m[3], m[1]))
      || take(new RegExp(`(?<=\\s)(\\d{1,2})/(\\d{1,2})${E}`), (m) => md(m[1], m[2]))
      || take(new RegExp(`(?<=\\s)(이번\\s*주|다음\\s*주|담주)?\\s*([${DAY}])요일${E}`), (m) => {
        const w = DAY.indexOf(m[2]);
        if (!m[1]) { day = next(now, w, true); return; }
        const mon = addDays(now, -((now.getDay() + 6) % 7) + (/이번/.test(m[1]) ? 0 : 7));
        day = addDays(mon, (w + 6) % 7);
      })
      || take(new RegExp(`(?<=\\s)(주말|이번\\s*주말)${E}`), () => { day = next(now, 6, true); });
  }
  function md(mo, d, y) {
    mo = +mo; d = +d;
    const t = new Date(y ? +y : now.getFullYear(), mo - 1, d);
    if (t.getMonth() !== mo - 1 || t.getDate() !== d) return false;
    if (!y && t < addDays(now, -1)) t.setFullYear(t.getFullYear() + 1);
    day = t;
  }
  // 시각
  let time = null, bump = 0;
  take(new RegExp(`(?<=\\s)(오전|오후|아침|점심|저녁|밤|새벽)?\\s*(\\d{1,2})시(?:\\s*(\\d{1,2})분|\\s*(반))?${E}`), (m) => {
    let h = +m[2]; const mi = m[4] ? 30 : +(m[3] || 0);
    if (h > 24 || mi > 59) return false;
    const w = m[1];
    if (w === '밤' && h === 12) { h = 0; bump = 1; }
    else if (/오후|저녁|밤|점심/.test(w || '')) { if (h < 12 && !(w === '밤' && h < 5) && !(w === '점심' && h > 10)) h += 12; }
    else if (/오전|아침|새벽/.test(w || '')) { if (h === 12) h = 0; }
    else if (h >= 1 && h <= 7) h += 12; // '3시'는 보통 오후
    time = [h % 24, mi];
  }) || take(new RegExp(`(?<=\\s)(\\d{1,2}):(\\d{2})${E}`), (m) => { if (+m[1] > 23 || +m[2] > 59) return false; time = [+m[1], +m[2]]; });
  if (time && !day) { day = addDays(now, 0); if (!bump && time[0] * 60 + time[1] <= now.getHours() * 60 + now.getMinutes()) day = addDays(day, 1); }
  if (day && bump) day = addDays(day, 1);
  if (day) out.due = ymd(day) + (time ? ` ${p2(time[0])}:${p2(time[1])}` : '');
  // 금액은 글에 남겨 둬요
  const a = /(\d[\d,]*(?:\.\d+)?)\s*(만|천)?\s*(?:(\d)천)?\s*원/.exec(s);
  if (a) {
    const n = Math.round(parseFloat(a[1].replace(/,/g, '')) * (a[2] === '만' ? 1e4 : a[2] === '천' ? 1e3 : 1) + (a[3] ? a[3] * 1e3 : 0));
    if (n > 0) out.amount = n.toLocaleString('ko-KR') + '원';
  }
  // 분류: 이름이 그대로 나오거나 쓰임새로
  const by = (r) => cats.find((c) => c.role === r)?.name;
  for (const c of cats) {
    if (c.role === 'other' || c.role === 'todo') continue;
    const i = s.indexOf(c.name);
    if (i < 0) continue;
    out.category = c.name;
    const m = new RegExp(c.name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '(?:에서|에)\\s').exec(s);
    if (m) s = s.slice(0, m.index) + ' ' + s.slice(m.index + m[0].length);
    break;
  }
  if (!out.category && out.amount && /보내|송금|이체|입금|갚|부치/.test(s)) out.category = by('money') || null;
  out.text = s.replace(/\s+/g, ' ').replace(/^[\s,.·-]+|[\s,·-]+$/g, '').trim() || line.trim();
  return out;
}
function next(now, w, today) { let n = (w - now.getDay() + 7) % 7; if (!n && !today) n = 7; return addDays(now, n); }
