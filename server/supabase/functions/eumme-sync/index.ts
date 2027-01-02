// 음메 연동 서버: 요청마다 하는 일
import { Bad, CORS, FILE_MAX, json, limit, newDevice, pickCode, ping, QUOTA, REC_MAX, removeFiles, sha, rnd, sql, store, str, TYPES, URL_, uuid, wake } from "./lib.ts";

const friendRows = (acct: string) => sql`
  select f.peer id, f.nick, f.rel, f.allow_todo, f.allow_alarm, a.name,
    coalesce(b.allow_todo, false) can_todo, coalesce(b.allow_alarm, false) can_alarm
  from eumme.friend f join eumme.acct a on a.id=f.peer left join eumme.friend b on b.acct=f.peer and b.peer=f.acct
  where f.acct=${acct} order by f.created`;

// deno-lint-ignore no-explicit-any
type Any = any;

/** DB가 못 담는 글자(빈 글자, 반쪽짜리 이모지)는 빼요 */
const tidy = (o: Any): Any => JSON.parse(JSON.stringify(o), (_k, v) => typeof v === "string" ? (v as Any).replaceAll("\u0000", "").toWellFormed() : v);
/** 열쇠 순서와 상관없이 같은지 보려고 */
const canon = (v: Any): string => Array.isArray(v) ? `[${v.map(canon).join()}]`
  : v && typeof v === "object" ? `{${Object.keys(v).sort().map((k) => JSON.stringify(k) + ":" + canon(v[k])).join()}}` : JSON.stringify(v ?? null);

async function sync(me: Any, body: Any) {
  const push: Any[] = Array.isArray(body.push) ? body.push.slice(0, 500) : [];
  const gone: string[] = [];
  let changed = false, urgent = false;
  if (push.length) {
    // 수백 개가 한꺼번에 와도 빠르게: 한 번에 읽고, 여기서 합치고, 한 번에 써요
    const clean = push.filter((p) => TYPES.includes(String(p?.type))).map((p) => ({
      id: uuid(p.id), type: String(p.type), del: p.del === true,
      patch: p.patch && typeof p.patch === "object" && !Array.isArray(p.patch) ? tidy(p.patch) : {},
    }));
    for (const p of clean) if (JSON.stringify(p.patch).length > REC_MAX * 4) throw new Bad(413, "too_big", "글이 너무 길어 PC와 맞출 수 없어요");
    await sql.begin(async (tx: Any) => {
      const [a] = await tx`select seq from eumme.acct where id=${me.acct} for update`;
      let seq = Number(a.seq);
      const have = new Map<string, Any>();
      for (const r of await tx`select id, type, data, deleted from eumme.rec where acct=${me.acct} and id = any(${clean.map((p) => p.id)}::uuid[])`) have.set(r.id, r);
      const out = new Map<string, Any>();
      for (const p of clean) {
        const old = have.get(p.id);
        if (old?.deleted || p.del && !old) continue; // 지운 것은 되살아나지 않아요
        // 이미 같은 값이면 번호를 올리지 않아요 (주고받기가 끝없이 돌지 않게)
        if (old && !p.del && Object.entries(p.patch).every(([k, v]) => k in old.data && canon(old.data[k]) === canon(v))) continue;
        const now = { id: p.id, type: old?.type ?? p.type, data: p.del ? {} : { ...(old?.data ?? {}), ...p.patch }, deleted: p.del, seq: ++seq };
        if (p.del && now.type === "att") gone.push(p.id);
        have.set(p.id, now);
        out.set(p.id, now);
        if (now.type === "alarm") urgent = true;
      }
      if (!out.size) return;
      await tx`insert into eumme.rec(acct, id, type, data, deleted, seq)
        select ${me.acct}::uuid, x.id, x.type, x.data, x.deleted, x.seq from jsonb_to_recordset(${tx.json([...out.values()])}::jsonb) x(id uuid, type text, data jsonb, deleted boolean, seq bigint)
        on conflict (acct, id) do update set data=excluded.data, deleted=excluded.deleted, seq=excluded.seq, updated=now()`;
      await tx`update eumme.acct set seq=${seq}, seen=now() where id=${me.acct}`;
      changed = true;
    });
    if (gone.length) await removeFiles(me.acct, gone);
  }
  const since = Math.max(0, Number(body.since) || 0), psince = Math.max(0, Number(body.psince) || 0);
  const [recs, posts, mates] = await Promise.all([sql`select id, type, data, seq, deleted from eumme.rec where acct=${me.acct} and seq > ${since} order by seq limit 500`,
    sql`select id, src, dst, kind, data, state, touched, (extract(epoch from created)*1000)::bigint created
    from eumme.post where (src=${me.acct} or dst=${me.acct}) and touched > ${psince} order by touched limit 200`, friendRows(me.acct)]);
  if (changed) ping([me.chan]);
  if (changed && me.kind === "web") wake(me.acct, urgent);
  return {
    recs: recs.map((r: Any) => ({ id: r.id, type: r.type, seq: Number(r.seq), ...(r.deleted ? { del: true } : { data: r.data }) })),
    seq: recs.length ? Number(recs[recs.length - 1].seq) : since, more: recs.length === 500 || posts.length === 200,
    posts: posts.map((p: Any) => ({ ...p, touched: Number(p.touched), created: Number(p.created), mine: p.src === me.acct })),
    pseq: posts.length ? Number(posts[posts.length - 1].touched) : psince,
    friends: mates, name: me.name, chan: me.chan,
  };
}

async function inviteOf(code: unknown) {
  const c = String(code ?? "").toUpperCase().replace(/[^A-Z0-9]/g, "");
  if (c.length !== 8) throw new Bad(404, "no_invite", "초대 코드를 다시 확인해 주세요");
  const h = await sha("inv:" + c);
  const [i] = await sql`select i.*, a.name from eumme.invite i join eumme.acct a on a.id=i.acct where code_hash=${h} and expires > now()`;
  if (!i) throw new Bad(404, "no_invite", "초대가 끝났거나 코드가 달라요. 새 초대를 받아 주세요");
  return i;
}

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });
  if (req.method !== "POST") return json(405, { error: "method" });
  try {
    let b: Any;
    try { b = await req.json(); } catch { throw new Bad(400, "bad_request", "잘못된 요청이에요"); }
    const ip = (req.headers.get("x-forwarded-for") ?? "").split(",")[0].trim() || "?";

    if (b.action === "open") {
      await limit("open:" + ip, 200, 86400);
      return json(200, await sql.begin(async (tx: Any) => {
        const [a] = await tx`insert into eumme.acct(name, chan) values(${str(b.name, 20)}, ${"eumme-" + rnd(20)}) returning id, chan, name`;
        return { acct: a.id, chan: a.chan, name: a.name, ...await newDevice(tx, a.id, "phone", str(b.label, 40)) };
      }));
    }
    if (b.action === "pair_claim") {
      await limit("claim:" + ip, 10, 600);
      await limit("claim:all", 300, 600);
      const code = String(b.code ?? "").replace(/\D/g, "");
      if (code.length !== 8) throw new Bad(400, "bad_code", "폰에 보이는 숫자 8자리를 넣어 주세요");
      const h = await sha("pair:" + code);
      const r = await sql.begin(async (tx: Any) => {
        const [p] = await tx`delete from eumme.pair where code_hash=${h} and expires > now() returning acct`;
        if (!p) return null;
        const [a] = await tx`select id, chan, name from eumme.acct where id=${p.acct}`;
        return { acct: a.id, chan: a.chan, name: a.name, ...await newDevice(tx, a.id, "web", str(b.label, 40)) };
      });
      if (!r) throw new Bad(404, "bad_code", "숫자가 다르거나 시간이 지났어요. 폰에서 새 숫자를 확인해 주세요");
      ping([r.chan]);
      return json(200, r);
    }
    if (b.action === "invite_peek") {
      await limit("peek:" + ip, 30, 600);
      const i = await inviteOf(b.code);
      return json(200, { name: i.name, rel: i.rel });
    }

    const token = req.headers.get("x-eumme-token") ?? "";
    if (!/^[0-9a-f]{64}$/.test(token)) throw new Bad(401, "signed_out", "연결이 끊겼어요. 다시 연결해 주세요");
    const [me] = await sql`select d.id dev, d.kind, d.seen < now() - interval '10 minutes' old, a.id acct, a.chan, a.name
      from eumme.dev d join eumme.acct a on a.id=d.acct where token_hash=${await sha("dev:" + token)}`;
    if (!me) throw new Bad(401, "signed_out", "연결이 끊겼어요. 다시 연결해 주세요");
    if (me.old) await sql`update eumme.dev set seen=now() where id=${me.dev}`;
    const phoneOnly = () => { if (me.kind !== "phone") throw new Bad(403, "phone_only", "이건 폰에서만 할 수 있어요"); };

    switch (b.action) {
      case "sync": return json(200, await sync(me, b));
      case "name": {
        await sql`update eumme.acct set name=${str(b.name, 20)} where id=${me.acct}`;
        return json(200, { ok: true });
      }
      case "push_set": {
        phoneOnly();
        const t = String(b.token ?? "");
        if (!/^[\w:.-]{20,1000}$/.test(t)) throw new Bad(400, "bad_request", "잘못된 요청이에요");
        await sql`update eumme.dev set push=null where push=${t} and id<>${me.dev}`;
        await sql`update eumme.dev set push=${t} where id=${me.dev}`;
        return json(200, { ok: true });
      }
      case "pair_new": {
        phoneOnly();
        await limit("pair:" + me.acct, 20, 3600);
        const code = pickCode("0123456789", 8);
        await sql`delete from eumme.pair where acct=${me.acct} or expires < now()`;
        await sql`insert into eumme.pair values(${await sha("pair:" + code)}, ${me.acct}, now() + interval '10 minutes')`;
        return json(200, { code, minutes: 10 });
      }
      case "devices":
        return json(200, { devices: await sql`select id, kind, label, (extract(epoch from seen)*1000)::float8 seen, id=${me.dev} me from eumme.dev where acct=${me.acct} order by created` });
      case "device_drop": {
        const id = b.id ? uuid(b.id) : me.dev;
        if (id !== me.dev) phoneOnly();
        await sql`delete from eumme.dev where id=${id} and acct=${me.acct}`;
        ping([me.chan]);
        return json(200, { ok: true });
      }
      case "up": {
        const id = uuid(b.id), size = Number(b.size) || 0;
        if (size <= 0 || size > FILE_MAX) throw new Bad(413, "file_big", "50MB가 넘는 파일은 PC로 보낼 수 없어요");
        const [u] = await sql`select coalesce(sum((metadata->>'size')::bigint),0)::float8 n from storage.objects where bucket_id='eumme' and name like ${me.acct + "/%"}`;
        if (u.n + size > QUOTA) throw new Bad(413, "full", "사진·영상 저장 공간 500MB가 가득 찼어요");
        const out: Record<string, string> = {};
        for (const [k, name] of [["file", id], ["thumb", id + ".t"]]) {
          const r = await store(`/object/upload/sign/eumme/${me.acct}/${name}`, {}, "POST", { "x-upsert": "true" });
          const j = await r.json();
          if (!r.ok) throw new Error("sign " + JSON.stringify(j));
          out[k] = `${URL_}/storage/v1${j.url}`;
        }
        return json(200, out);
      }
      case "down": {
        const ids = (Array.isArray(b.ids) ? b.ids : []).slice(0, 100).map(uuid);
        if (!ids.length) return json(200, { urls: {} });
        const r = await store("/object/sign/eumme", { expiresIn: 3600, paths: ids.map((x: string) => `${me.acct}/${x}${b.thumb ? ".t" : ""}`) });
        const j = await r.json();
        if (!r.ok) throw new Error("down " + JSON.stringify(j));
        const urls: Record<string, string> = {};
        j.forEach((x: Any, i: number) => { if (x.signedURL) urls[ids[i]] = `${URL_}/storage/v1${x.signedURL}`; });
        return json(200, { urls });
      }
      case "invite_new": {
        await limit("inv:" + me.acct, 30, 86400);
        if (b.name) await sql`update eumme.acct set name=${str(b.name, 20)} where id=${me.acct}`;
        const code = pickCode("ABCDEFGHJKMNPQRSTUVWXYZ23456789", 8);
        await sql`delete from eumme.invite where expires < now()`;
        await sql`insert into eumme.invite(code_hash, acct, nick, rel, allow_todo, allow_alarm, expires)
          values(${await sha("inv:" + code)}, ${me.acct}, ${str(b.nick, 20)}, ${str(b.rel, 10)}, ${b.allow_todo !== false}, ${b.allow_alarm !== false}, now() + interval '3 days')`;
        return json(200, { code, days: 3 });
      }
      case "invite_accept": {
        await limit("peek:" + ip, 30, 600);
        const i = await inviteOf(b.code);
        if (i.acct === me.acct) throw new Bad(400, "self", "내가 만든 초대예요. 상대 폰에서 열어 주세요");
        const name = str(b.name, 20) || me.name || "이름 없음";
        await sql.begin(async (tx: Any) => {
          const [d] = await tx`delete from eumme.invite where code_hash=${i.code_hash} returning acct`;
          if (!d) throw new Bad(404, "no_invite", "이미 쓴 초대예요");
          await tx`update eumme.acct set name=${name} where id=${me.acct}`;
          await tx`insert into eumme.friend(acct, peer, nick, rel, allow_todo, allow_alarm) values
            (${me.acct}, ${i.acct}, ${str(b.nick, 20) || i.name || "이름 없음"}, ${str(b.rel, 10)}, ${b.allow_todo !== false}, ${b.allow_alarm === true}),
            (${i.acct}, ${me.acct}, ${i.nick || name}, ${i.rel}, ${i.allow_todo}, ${i.allow_alarm}) on conflict do nothing`;
        });
        const [p] = await sql`select chan from eumme.acct where id=${i.acct}`;
        ping([p?.chan, me.chan]);
        wake(i.acct, true);
        return json(200, { ok: true, friends: await friendRows(me.acct) });
      }
      case "friend_set": {
        const id = uuid(b.id);
        await sql`update eumme.friend set nick=coalesce(nullif(${str(b.nick, 20)}, ''), nick), rel=coalesce(${b.rel == null ? null : str(b.rel, 10)}, rel),
          allow_todo=coalesce(${typeof b.allow_todo === "boolean" ? b.allow_todo : null}::boolean, allow_todo),
          allow_alarm=coalesce(${typeof b.allow_alarm === "boolean" ? b.allow_alarm : null}::boolean, allow_alarm) where acct=${me.acct} and peer=${id}`;
        ping([me.chan]);
        return json(200, { friends: await friendRows(me.acct) });
      }
      case "friend_drop": {
        const id = uuid(b.id);
        await sql`delete from eumme.friend where (acct=${me.acct} and peer=${id}) or (acct=${id} and peer=${me.acct})`;
        const [p] = await sql`select chan from eumme.acct where id=${id}`;
        ping([p?.chan, me.chan]);
        return json(200, { friends: await friendRows(me.acct) });
      }
      case "send": {
        const to = uuid(b.to), id = uuid(b.id), kind = b.kind === "alarm" ? "alarm" : "todo", d = b.data ?? {};
        const text = str(d.text, 300);
        if (!text && kind === "todo") throw new Bad(400, "empty", "보낼 내용을 적어 주세요");
        const [f] = await sql`select f.allow_todo, f.allow_alarm, f.nick, a.chan from eumme.friend f join eumme.acct a on a.id=f.acct
          where f.acct=${to} and f.peer=${me.acct} and exists(select 1 from eumme.friend g where g.acct=${me.acct} and g.peer=${to})`;
        if (!f) throw new Bad(403, "not_linked", "연결이 끊긴 사람이에요");
        if (kind === "todo" && !f.allow_todo) throw new Bad(403, "off", "상대가 할 일 받기를 꺼 뒀어요");
        if (kind === "alarm" && !f.allow_alarm) throw new Bad(403, "off", "상대가 알람 받기를 꺼 뒀어요");
        const data: Any = { text };
        if (kind === "alarm") {
          data.at = Number(d.at);
          if (!Number.isFinite(data.at) || data.at < Date.now() - 60_000 || data.at > Date.now() + 366 * 86_400_000) throw new Bad(400, "bad_time", "알람 시각을 다시 정해 주세요");
        } else {
          data.due = /^\d{4}-\d{2}-\d{2}( \d{2}:\d{2})?$/.test(String(d.due ?? "")) ? d.due : null;
          data.note = str(d.note, 2000) || null;
        }
        await limit("send:" + me.acct + to, 100, 86400);
        await sql`insert into eumme.post(id, src, dst, kind, data) values(${id}, ${me.acct}, ${to}, ${kind}, ${sql.json(data)}) on conflict (id) do nothing`;
        ping([f.chan, me.chan]);
        wake(to, true);
        return json(200, { ok: true });
      }
      case "post_set": {
        const st = ["got", "done", "declined"].includes(b.state) ? b.state : null;
        if (!st) throw new Bad(400, "bad_request", "잘못된 요청이에요");
        const [p] = await sql`update eumme.post set state=${st}, touched=nextval('eumme.post_seq') where id=${uuid(b.id)} and dst=${me.acct} and state<>${st} returning src`;
        if (p) { const [a] = await sql`select chan from eumme.acct where id=${p.src}`; ping([a?.chan]); wake(p.src, true); }
        return json(200, { ok: true });
      }
      case "wipe": {
        phoneOnly();
        const ids = await sql`select id from eumme.rec where acct=${me.acct} and type='att'`;
        const objs = await sql`select name from storage.objects where bucket_id='eumme' and name like ${me.acct + "/%"}`;
        const all = new Set<string>([...ids.map((x: Any) => x.id), ...objs.map((o: Any) => o.name.split("/")[1].replace(/\.t$/, ""))]);
        await removeFiles(me.acct, [...all]);
        await sql`delete from eumme.acct where id=${me.acct}`;
        ping([me.chan]);
        return json(200, { ok: true });
      }
    }
    throw new Bad(400, "unknown_action", "앱을 최신 버전으로 바꿔 주세요");
  } catch (e) {
    if (e instanceof Bad) return json(e.status, { error: e.code, message: e.message });
    console.error("eumme-sync", e);
    return json(500, { error: "server_error", message: "서버가 잠깐 안 돼요. 나중에 다시 해 주세요" });
  }
});
