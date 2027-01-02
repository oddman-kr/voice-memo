// 음메 연동 서버 (Supabase Edge Function: eumme-sync)
// - 로그인 대신 기기마다 긴 비밀 토큰(x-eumme-token). 서버에는 해시만 저장해요.
// - 표는 모두 eumme 스키마. 정책 없는 RLS라 이 함수 말고는 아무도 못 읽어요.
// - 파일은 비공개 버킷 eumme/<계정>/<파일>. 잠깐만 열리는 주소를 줘요.
import postgres from "https://deno.land/x/postgresjs@v3.4.5/mod.js";

export const URL_ = Deno.env.get("SUPABASE_URL")!;
const SRV = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
export const sql = postgres(Deno.env.get("SUPABASE_DB_URL")!, { prepare: false, max: 3 });

export const FILE_MAX = 50 * 1024 * 1024, QUOTA = 500 * 1024 * 1024, REC_MAX = 30_000;
export const TYPES = ["memo", "item", "att", "alarm", "cats"];
export const CORS = {
  "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Access-Control-Allow-Headers": "content-type, x-eumme-token, apikey, authorization", "Access-Control-Max-Age": "86400",
};

export class Bad extends Error { constructor(public status: number, public code: string, msg: string) { super(msg); } }
export const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { ...CORS, "Content-Type": "application/json; charset=utf-8" } });
export const hex = (b: ArrayBuffer | Uint8Array) => [...new Uint8Array(b as ArrayBuffer)].map((x) => x.toString(16).padStart(2, "0")).join("");
export const sha = async (s: string) => hex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s)));
export const rnd = (n: number) => hex(crypto.getRandomValues(new Uint8Array(n)));
export function pickCode(alphabet: string, n: number) {
  let out = "";
  while (out.length < n) for (const b of crypto.getRandomValues(new Uint8Array(n * 2)))
    if (b < 256 - 256 % alphabet.length && out.length < n) out += alphabet[b % alphabet.length];
  return out;
}
export const str = (v: unknown, n: number) => String(v ?? "").replace(/[\u0000-\u001f]+/g, " ").trim().slice(0, n);
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
export const uuid = (v: unknown) => { const s = String(v ?? "").toLowerCase(); if (!UUID.test(s)) throw new Bad(400, "bad_id", "잘못된 요청이에요"); return s; };

/** 같은 곳에서 너무 많이 부르지 못하게. sec초 동안 max번 */
export async function limit(k: string, max: number, sec: number) {
  const key = await sha("hit:" + k);
  const [r] = await sql`select count(*)::int n from eumme.hit where k=${key} and at > now() - make_interval(secs => ${sec})`;
  if (r.n >= max) throw new Bad(429, "slow_down", "너무 많이 시도했어요. 잠시 뒤에 다시 해 주세요");
  await sql`insert into eumme.hit(k) values(${key})`;
  if (Math.random() < 0.02) await sql`delete from eumme.hit where at < now() - interval '2 days'`;
}

export function ping(chans: string[]) {
  const list = [...new Set(chans.filter(Boolean))];
  if (!list.length) return;
  const p = fetch(`${URL_}/realtime/v1/api/broadcast`, {
    method: "POST", headers: { apikey: SRV, Authorization: `Bearer ${SRV}`, "Content-Type": "application/json" },
    body: JSON.stringify({ messages: list.map((c) => ({ topic: c, event: "ping", payload: {}, private: false })) }),
  }).then((r) => r.body?.cancel()).catch(() => {});
  // deno-lint-ignore no-explicit-any
  (globalThis as any).EdgeRuntime?.waitUntil?.(p);
}

// ---------- 닫힌 앱 깨우기 (FCM). 비밀값 EUMME_FCM(서비스 계정 JSON)이 없으면 아무 일도 안 해요 ----------
const b64 = (x: string | Uint8Array) => btoa(typeof x === "string" ? x : String.fromCharCode(...x)).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
let fcm: { at: number; token: string; project: string } | null = null;
async function fcmToken() {
  if (fcm && fcm.at > Date.now()) return fcm;
  const raw = Deno.env.get("EUMME_FCM");
  if (!raw) return null;
  const k = JSON.parse(raw), now = Math.floor(Date.now() / 1000);
  const head = b64(JSON.stringify({ alg: "RS256", typ: "JWT" })) + "." +
    b64(JSON.stringify({ iss: k.client_email, scope: "https://www.googleapis.com/auth/firebase.messaging", aud: "https://oauth2.googleapis.com/token", iat: now, exp: now + 3600 }));
  const der = Uint8Array.from(atob(k.private_key.replace(/-----[^-]+-----|\s/g, "")), (c) => c.charCodeAt(0));
  const key = await crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const sig = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(head)));
  const r = await fetch("https://oauth2.googleapis.com/token", { method: "POST", body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion: head + "." + b64(sig) }) });
  const j = await r.json();
  if (!r.ok) throw new Error("fcm token " + j.error);
  return fcm = { at: Date.now() + 50 * 60_000, token: j.access_token, project: k.project_id };
}

/** 폰을 바로 깨워 받아가게 해요. 내용은 싣지 않아요. 급하지 않으면 8초 모았다가, 그 사이 이미 깨웠으면 넘어가요 */
export function wake(acct: string, urgent: boolean) {
  const from = new Date();
  const p = (async () => {
    if (!urgent) await new Promise((ok) => setTimeout(ok, 8000));
    const f = await fcmToken();
    if (!f) return;
    const list = await sql`update eumme.dev set pushed=now() where acct=${acct} and kind='phone' and push is not null
      and (${urgent} or pushed is null or pushed < ${from}) returning id, push`;
    for (const d of list) {
      const r = await fetch(`https://fcm.googleapis.com/v1/projects/${f.project}/messages:send`, {
        method: "POST", headers: { Authorization: `Bearer ${f.token}`, "Content-Type": "application/json" },
        body: JSON.stringify({ message: { token: d.push, data: { t: "sync" }, android: { priority: urgent ? "HIGH" : "NORMAL", ttl: "86400s", collapse_key: "sync" } } }),
      });
      const t = await r.text();
      if (r.status === 404 || t.includes("UNREGISTERED")) await sql`update eumme.dev set push=null where id=${d.id} and push=${d.push}`;
      else if (!r.ok) console.error("fcm", r.status, t.slice(0, 300));
    }
  })().catch((e) => console.error("wake", e));
  // deno-lint-ignore no-explicit-any
  (globalThis as any).EdgeRuntime?.waitUntil?.(p);
}

export const store = (path: string, body: unknown, method = "POST", extra: Record<string, string> = {}) =>
  fetch(`${URL_}/storage/v1${path}`, {
    method, headers: { Authorization: `Bearer ${SRV}`, apikey: SRV, "Content-Type": "application/json", ...extra }, body: JSON.stringify(body),
  });
export async function removeFiles(acct: string, ids: string[]) {
  for (let i = 0; i < ids.length; i += 200) {
    const part = ids.slice(i, i + 200);
    const r = await store("/object/eumme", { prefixes: part.flatMap((x) => [`${acct}/${x}`, `${acct}/${x}.t`]) }, "DELETE");
    await r.body?.cancel();
  }
}

export async function newDevice(tx: any, acct: string, kind: string, label: string) {
  const token = rnd(32);
  const [d] = await tx`insert into eumme.dev(acct, token_hash, kind, label) values(${acct}, ${await sha("dev:" + token)}, ${kind}, ${label}) returning id`;
  return { token, device: d.id };
}
