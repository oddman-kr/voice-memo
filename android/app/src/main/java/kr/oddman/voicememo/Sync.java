package kr.oddman.voicememo;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 폰과 서버 맞추기.
 * 고칠 때마다 표시를 남기는 대신, 마지막으로 맞춘 모습(sync.snap)과 지금 폰의 모습을 견줘서 달라진 칸만 올려요.
 * 내려받은 것은 폰에서 그 사이 고치지 않은 칸에만 넣어요.
 */
public class Sync {
    private static final Object LOCK = new Object();
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final int LONG = 30_000;
    private static long lastNet = 0;
    static volatile String error = null;

    static SharedPreferences sp(Context c) { return c.getSharedPreferences("sync", Context.MODE_PRIVATE); }
    static String token(Context c) { return sp(c).getString("token", null); }
    static boolean on(Context c) { return token(c) != null; }
    /** PC 연동까지 켰는지. 사람만 연결했으면 내 메모는 서버로 가지 않아요 */
    static boolean pc(Context c) { return on(c) && sp(c).getBoolean("pc", false); }
    static String myName(Context c) { return sp(c).getString("name", ""); }

    /** 연동 켜기: 이 폰의 자리를 서버에 만들어요 */
    static void enable(Context c, String name, boolean pc) throws Exception {
        synchronized (LOCK) {
            if (!on(c)) {
                JSONObject r = Net.call(null, "open", new JSONObject().put("name", name == null ? "" : name).put("label", Build.MANUFACTURER + " " + Build.MODEL));
                Db.get(c).clearSync();
                sp(c).edit().clear().putString("token", r.getString("token")).putString("acct", r.getString("acct")).putString("name", r.optString("name")).commit();
            }
            if (pc) sp(c).edit().putBoolean("pc", true).commit();
        }
        SyncJob.plan(c);
        now(c);
    }

    /** 서버에서 모두 지우고 끄기. 폰의 메모는 그대로 */
    static void wipe(Context c) throws Exception {
        synchronized (LOCK) {
            Net.call(token(c), "wipe", null);
            forget(c);
        }
    }

    private static void forget(Context c) {
        sp(c).edit().clear().commit();
        Db.get(c).clearSync();
        SyncJob.plan(c);
        UiBus.changed();
    }

    // ---------- 언제 맞출지 ----------

    private static Runnable later;

    /** 무언가 바뀐 것 같을 때. 잠깐 모았다가 한 번만 */
    static void touch(Context c) {
        if (!on(c)) return;
        Context app = c.getApplicationContext();
        synchronized (H) {
            if (later != null) H.removeCallbacks(later);
            later = () -> Att.IO.execute(() -> run(app, false));
            H.postDelayed(later, 1500);
        }
    }

    static void now(Context c) { run(c.getApplicationContext(), true); }

    /** force가 아니면, 바뀐 것도 없고 방금 받아왔을 때는 서버에 묻지 않아요 */
    private static void run(Context c, boolean force) {
        synchronized (LOCK) {
            if (!on(c)) return;
            try {
                outbox(c);
                List<JSONObject> push = diff(c);
                if (!push.isEmpty() || force || System.currentTimeMillis() - lastNet > 12_000) {
                    exchange(c, push);
                    lastNet = System.currentTimeMillis();
                }
                reports(c);
                if (files(c)) exchange(c, diff(c));
                error = null;
            } catch (Net.Bad e) {
                error = e.getMessage();
                if (e.status == 401) { // 다른 폰으로 옮겼거나 서버에서 지워진 경우
                    forget(c);
                    Classifier.toast(c, "서버 연결이 끊겼어요. 설정에서 다시 켜 주세요");
                }
            } catch (Exception e) {
                error = "맞추지 못했어요";
                android.util.Log.w("eumme", "sync", e);
            }
        }
    }

    // ---------- 폰 → 서버 ----------

    private static Object nn(Object v) { return v == null ? JSONObject.NULL : v; }

    private static String uid(Map<Long, String> m, long lid) { return lid <= 0 ? null : m.get(lid); }

    private static String cut(String s) { return s == null || s.length() <= LONG ? s : s.substring(0, LONG) + "\n(너무 길어서 나머지는 폰에서만 볼 수 있어요)"; }

    /** 지금 폰에 있는 것을 모두 펼친 뒤, 지난번과 다른 칸만 */
    private static List<JSONObject> diff(Context c) throws Exception {
        if (!pc(c)) return new ArrayList<>();
        Db db = Db.get(c);
        Db.Links links = db.links();
        Map<Long, String> memos = new HashMap<>(), items = new HashMap<>(), alarms = new HashMap<>();
        List<Db.Memo> ml = db.memos();
        List<Db.Item> il = db.allItems();
        List<Alarms.Alarm> al = Alarms.list(c);
        List<Att> fl = db.allAtts();
        for (Db.Memo m : ml) memos.put(m.id, ensure(db, links, "memo", m.id));
        for (Db.Item i : il) items.put(i.id, ensure(db, links, "item", i.id));
        for (Alarms.Alarm a : al) alarms.put(a.id, ensure(db, links, "alarm", a.id));

        List<JSONObject> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        String cats = ensure(db, links, "cats", 1);
        JSONArray cl = new JSONArray();
        for (Prefs.Cat x : Prefs.catDefs(c)) cl.put(x.json());
        add(out, seen, links, cats, new JSONObject().put("list", cl));
        for (Db.Memo m : ml) add(out, seen, links, memos.get(m.id), memoJson(m));
        for (Db.Item i : il) add(out, seen, links, items.get(i.id), itemJson(i, uid(memos, i.memoId)));
        for (Alarms.Alarm a : al) add(out, seen, links, alarms.get(a.id), alarmJson(a, uid(memos, a.memoId)));
        for (Att a : fl) {
            String own = a.itemId > 0 ? items.get(a.itemId) : uid(memos, a.memoId);
            if (own == null) { if (links.containsKey(a.uid)) seen.add(a.uid); continue; } // 아직 저장 안 한 새 메모에 붙인 것
            if (!links.containsKey(a.uid)) db.link(links, a.uid, "att", a.id);
            add(out, seen, links, a.uid, attJson(a, own));
        }
        for (Db.Link l : links.values())
            if (!seen.contains(l.uid)) out.add(new JSONObject().put("id", l.uid).put("type", l.type).put("del", true));
        return out;
    }

    private static String ensure(Db db, Db.Links links, String type, long lid) {
        String u = links.rev.get(type + lid);
        if (u == null) db.link(links, u = UUID.randomUUID().toString(), type, lid);
        return u;
    }

    private static void add(List<JSONObject> out, java.util.Set<String> seen, Db.Links links, String uid, JSONObject now) throws Exception {
        seen.add(uid);
        Db.Link l = links.get(uid);
        JSONObject was = l.snap == null ? new JSONObject() : new JSONObject(l.snap), patch = new JSONObject();
        for (Iterator<String> k = now.keys(); k.hasNext(); ) {
            String f = k.next();
            if (!was.has(f) || !same(was.opt(f), now.opt(f))) patch.put(f, now.get(f));
        }
        if (patch.length() > 0 || l.snap == null) out.add(new JSONObject().put("id", uid).put("type", l.type).put("patch", patch));
    }

    static boolean same(Object a, Object b) {
        if (a == JSONObject.NULL) a = null;
        if (b == JSONObject.NULL) b = null;
        if (a instanceof Number && b instanceof Number) return ((Number) a).doubleValue() == ((Number) b).doubleValue();
        if (a instanceof JSONArray && b instanceof JSONArray) {
            JSONArray x = (JSONArray) a, y = (JSONArray) b;
            if (x.length() != y.length()) return false;
            for (int i = 0; i < x.length(); i++) if (!same(x.opt(i), y.opt(i))) return false;
            return true;
        }
        if (a instanceof JSONObject && b instanceof JSONObject) {
            JSONObject x = (JSONObject) a, y = (JSONObject) b;
            if (x.length() != y.length()) return false;
            for (Iterator<String> k = x.keys(); k.hasNext(); ) { String f = k.next(); if (!same(x.opt(f), y.opt(f))) return false; }
            return true;
        }
        return Objects.equals(a, b);
    }

    private static JSONObject memoJson(Db.Memo m) throws Exception {
        return new JSONObject().put("created", m.created).put("duration", m.duration).put("kind", m.kind).put("status", m.status)
                .put("transcript", nn(cut(m.transcript))).put("title", nn(m.title)).put("summary", nn(cut(m.summary)))
                .put("actions", nn(m.actions)).put("error", nn(m.error));
    }

    private static JSONObject itemJson(Db.Item i, String memo) throws Exception {
        return new JSONObject().put("memo", nn(memo)).put("category", i.category).put("text", cut(i.text)).put("due", nn(i.due)).put("amount", nn(i.amount))
                .put("person", nn(i.person)).put("done", i.done).put("created", i.created).put("repeat", nn(i.repeat)).put("place", nn(i.place))
                .put("note", nn(cut(i.note))).put("sender", nn(i.sender));
    }

    private static JSONObject alarmJson(Alarms.Alarm a, String memo) throws Exception {
        return new JSONObject().put("at", a.at).put("label", a.label).put("days", a.days).put("memo", nn(memo)).put("armed", true).put("sender", a.from.isEmpty() ? JSONObject.NULL : a.from);
    }

    private static JSONObject attJson(Att a, String own) throws Exception {
        return new JSONObject().put("owner", own).put("name", a.name).put("mime", a.mime).put("size", a.size).put("w", a.w).put("h", a.h)
                .put("dur", a.dur).put("created", a.created).put("up", a.up == 1).put("big", a.up == 2);
    }

    private static void exchange(Context c, List<JSONObject> push) throws Exception {
        Db db = Db.get(c);
        int from = 0;
        boolean more = true, got = false;
        while (more || from < push.size()) {
            JSONArray part = new JSONArray();
            int bytes = 0;
            List<JSONObject> sent = new ArrayList<>();
            while (from < push.size() && sent.size() < 300 && bytes < 600_000) {
                JSONObject p = push.get(from++);
                part.put(p);
                sent.add(p);
                bytes += p.toString().length();
            }
            JSONObject r = Net.call(token(c), "sync", new JSONObject().put("since", sp(c).getLong("since", 0)).put("psince", sp(c).getLong("psince", 0)).put("push", part));
            db.pushed(sent);
            JSONArray recs = r.getJSONArray("recs");
            for (int pass = 0; pass < 2; pass++) // 메모를 먼저 넣고, 거기에 딸린 것들
                for (int i = 0; i < recs.length(); i++) {
                    JSONObject x = recs.getJSONObject(i);
                    String t = x.getString("type");
                    boolean first = "memo".equals(t) || "item".equals(t) && x.optJSONObject("data") != null && x.getJSONObject("data").isNull("memo");
                    if (first == (pass == 0)) got |= apply(c, x);
                }
            JSONArray posts = r.getJSONArray("posts");
            for (int i = 0; i < posts.length(); i++) got |= post(c, posts.getJSONObject(i), r.getJSONArray("friends"));
            sp(c).edit().putLong("since", r.getLong("seq")).putLong("psince", r.getLong("pseq")).putString("friends", r.getJSONArray("friends").toString()).putString("name", r.optString("name")).commit();
            more = r.optBoolean("more");
        }
        if (got) {
            Cal.fill(c, null);
            Places.refreshSoon(c);
            MemoWidget.updateAll(c);
            UiBus.changed();
        }
    }

    // ---------- 서버 → 폰 ----------

    private static String s(JSONObject o, String k) { return o.isNull(k) ? null : o.optString(k, null); }

    /** 바뀐 게 있으면 true */
    private static boolean apply(Context c, JSONObject x) throws Exception {
        Db db = Db.get(c);
        String id = x.getString("id"), type = x.getString("type");
        synchronized (Classifier.APPLY) {
            Db.Link l = db.link(id);
            if (x.optBoolean("del")) {
                if (l == null) return false;
                switch (l.type) {
                    case "memo": { Db.Memo m = db.memo(l.lid); if (m != null) Ops.deleteMemo(c, m); break; }
                    case "item": { Db.Item i = db.item(l.lid); if (i != null) Ops.delete(c, i); break; }
                    case "alarm": Alarms.cancel(c, l.lid); break;
                    case "att": { Att a = db.att(l.lid); if (a != null) db.deleteAtt(c, a); break; }
                }
                db.unlink(id);
                return true;
            }
            JSONObject d = x.getJSONObject("data");
            if (l != null) {
                JSONObject was = l.snap == null ? new JSONObject() : new JSONObject(l.snap);
                boolean ch = change(c, l, was, d);
                db.snap(id, d);
                return ch;
            }
            long lid = create(c, id, type, d);
            if (lid == 0) return false;
            db.link(null, id, type, lid);
            db.snap(id, d);
            if (lid < 0) return true;
            if ("alarm".equals(type)) db.snap(id, new JSONObject(d.toString()).put("armed", false)); // 받았다고 알려주게
            if ("att".equals(type)) { // PC에서 붙인 사진
                Att a = db.att(lid);
                Att.IO.execute(() -> a.readyThumb(c));
                Db.Memo m = a.memoId > 0 ? db.memo(a.memoId) : null;
                if (m != null && m.typed() && !Prefs.key(c).isEmpty()) Classifier.enqueue(c, m.id); // 사진까지 보고 다시 정리
            }
            return true;
        }
    }

    private static long create(Context c, String id, String type, JSONObject d) throws Exception {
        Db db = Db.get(c);
        switch (type) {
            case "memo": {
                if (!"text".equals(s(d, "kind"))) return 0;
                long lid = db.addTextMemo(s(d, "transcript") == null ? "" : s(d, "transcript"), d.optLong("created", System.currentTimeMillis()));
                if (Prefs.key(c).isEmpty()) db.setStatus(lid, "nokey", null);
                else if (!"".equals(d.optString("transcript"))) Classifier.enqueue(c, lid);
                return lid;
            }
            case "item": {
                Db.Item i = new Db.Item();
                i.memoId = lidOf(db, d, "memo");
                i.category = s(d, "category") == null ? Prefs.otherName(c) : s(d, "category");
                i.text = s(d, "text") == null ? "" : s(d, "text");
                i.due = date(d);
                i.amount = s(d, "amount");
                i.person = s(d, "person");
                i.done = d.optBoolean("done");
                i.created = d.optLong("created", System.currentTimeMillis());
                i.repeat = i.due == null ? null : s(d, "repeat");
                i.place = s(d, "place");
                i.note = s(d, "note");
                i.sender = s(d, "sender");
                i.edited = true;
                return db.insertItem(i);
            }
            case "alarm": {
                long at = d.optLong("at");
                if (at < System.currentTimeMillis() - 60_000 && d.optInt("days") == 0) {
                    Alarms.late(c, d.optString("label", ""), at, "PC에서 맞췄는데 늦게 받았어요");
                    return -1; // 서버에서도 지우게
                }
                Alarms.Alarm a = Alarms.add(c, Math.max(at, System.currentTimeMillis() + 2000), d.isNull("label") ? "" : d.optString("label"), 0, d.optInt("days"));
                a.edited = true;
                Alarms.update(c, a);
                return a.id;
            }
            case "att": {
                Att a = new Att();
                Db.Link own = db.link(d.optString("owner"));
                if (own == null) return 0;
                if ("memo".equals(own.type)) a.memoId = own.lid; else a.itemId = own.lid;
                a.uid = id;
                a.name = s(d, "name") == null ? "" : s(d, "name");
                a.mime = d.optString("mime", "image/jpeg");
                a.size = d.optLong("size");
                a.w = d.optInt("w");
                a.h = d.optInt("h");
                a.dur = d.optLong("dur");
                a.created = d.optLong("created");
                a.up = 1;
                return db.insertAtt(a);
            }
        }
        return 0;
    }

    private static long lidOf(Db db, JSONObject d, String k) {
        Db.Link l = d.isNull(k) ? null : db.link(d.optString(k));
        return l == null ? 0 : l.lid;
    }

    private static String date(JSONObject d) {
        String v = s(d, "due");
        return v != null && v.matches("\\d{4}-\\d{2}-\\d{2}( \\d{2}:\\d{2})?") ? v : null;
    }

    /** 서버에서 바뀌었고 폰에서는 안 바뀐 칸만 */
    private static boolean change(Context c, Db.Link l, JSONObject was, JSONObject d) throws Exception {
        Db db = Db.get(c);
        if ("alarm".equals(l.type)) {
            Alarms.Alarm a = Alarms.find(c, l.lid);
            if (a == null) return false;
            JSONObject me = alarmJson(a, null);
            boolean ch = false;
            if (take(was, me, d, "label")) { a.label = d.optString("label"); ch = true; }
            if (take(was, me, d, "at") && d.optLong("at") > System.currentTimeMillis()) { a.at = d.optLong("at"); ch = true; }
            if (ch) { a.edited = true; Alarms.update(c, a); }
            return ch;
        }
        if (!"item".equals(l.type)) return false;
        Db.Item it = db.item(l.lid);
        if (it == null) return false;
        JSONObject me = itemJson(it, null);
        boolean ch = false, rep = false;
        if (take(was, me, d, "category") && s(d, "category") != null) { db.moveItem(it.id, s(d, "category")); ch = true; }
        if (take(was, me, d, "amount")) { db.setField(it.id, "amount", s(d, "amount")); ch = true; }
        if (take(was, me, d, "repeat")) { db.setField(it.id, "repeat", s(d, "repeat")); rep = true; }
        if (take(was, me, d, "note") && (it.note == null || it.note.length() <= LONG)) { db.setNote(it.id, s(d, "note")); ch = true; }
        boolean t = take(was, me, d, "text") && s(d, "text") != null, due = take(was, me, d, "due");
        if (due && date(d) == null) {
            Cal.deleteEvent(c, it.eventId);
            db.setDue(it.id, null);
            db.setEventId(it.id, 0);
            due = false;
            ch = true;
        }
        if (t || due || rep) { it = db.item(l.lid); Ops.update(c, it, due ? date(d) : null, t ? s(d, "text") : null); ch = true; }
        if (take(was, me, d, "done")) { Ops.setDone(c, db.item(l.lid), d.optBoolean("done")); ch = true; }
        return ch;
    }

    private static boolean take(JSONObject was, JSONObject me, JSONObject d, String f) {
        return d.has(f) && !same(was.opt(f), d.opt(f)) && !same(me.opt(f), d.opt(f)) && (!was.has(f) || same(was.opt(f), me.opt(f)));
    }

    // ---------- 첨부 올리기 ----------

    private static boolean files(Context c) throws Exception {
        if (!pc(c)) return false;
        boolean any = false;
        for (Att a : Db.get(c).allAtts()) {
            if (a.up != 0 || a.memoId == Att.DRAFT || !a.file(c).exists()) continue;
            if (a.video() && !wifiNow(c)) { SyncJob.wifi(c); continue; }
            try {
                JSONObject r = Net.call(token(c), "up", new JSONObject().put("id", a.uid).put("size", a.size));
                if (a.thumb(c).exists()) Net.put(r.getString("thumb"), a.thumb(c), "image/jpeg");
                Net.put(r.getString("file"), a.file(c), a.mime);
                Db.get(c).setUp(a.id, 1);
                any = true;
            } catch (Net.Bad e) {
                if (e.status == 413) { // 너무 크거나 자리가 없으면 폰에만
                    Db.get(c).setUp(a.id, 2);
                    any = true;
                    if ("full".equals(e.code)) Classifier.toast(c, e.getMessage() + " · 폰에는 그대로 있어요");
                } else if (e.status == 401) throw e;
                else { error = e.getMessage(); break; }
            } catch (Exception e) { error = "사진을 올리지 못했어요"; break; }
        }
        return any;
    }

    private static boolean wifiNow(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        return cm != null && cm.getActiveNetwork() != null && !cm.isActiveNetworkMetered();
    }

    // ---------- 가까운 사람 ----------

    static class Friend {
        String id, nick, rel, name;
        boolean allowTodo, allowAlarm, canTodo, canAlarm;
    }

    static List<Friend> friends(Context c) {
        try { return friends(new JSONArray(sp(c).getString("friends", "[]"))); } catch (Exception e) { return new ArrayList<>(); }
    }

    static List<Friend> friends(JSONArray a) {
        List<Friend> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            Friend f = new Friend();
            f.id = o.optString("id");
            f.nick = o.optString("nick");
            f.rel = o.optString("rel");
            f.name = o.optString("name");
            f.allowTodo = o.optBoolean("allow_todo");
            f.allowAlarm = o.optBoolean("allow_alarm");
            f.canTodo = o.optBoolean("can_todo");
            f.canAlarm = o.optBoolean("can_alarm");
            out.add(f);
        }
        return out;
    }

    static void keepFriends(Context c, JSONObject r) {
        JSONArray a = r.optJSONArray("friends");
        if (a != null) sp(c).edit().putString("friends", a.toString()).commit();
    }

    static Friend friend(Context c, String id) {
        for (Friend f : friends(c)) if (f.id.equals(id)) return f;
        return null;
    }

    /** 확인 없이 바로 보내도 되는 사람인지 (사람마다 켜요) */
    static boolean auto(Context c, String id) { return sp(c).getBoolean("auto_" + id, false); }

    private static boolean post(Context c, JSONObject p, JSONArray fr) throws Exception {
        Db db = Db.get(c);
        boolean mine = p.getBoolean("mine");
        JSONObject d = p.getJSONObject("data");
        String id = p.getString("id"), st = p.getString("state"), peer = p.getString(mine ? "dst" : "src");
        Db.Post old = db.post(id);
        Db.Post n = old != null ? old : new Db.Post();
        String nick = "연결된 사람";
        for (Friend f : friends(fr)) if (f.id.equals(peer)) nick = f.nick;
        if (old == null) {
            n.id = id;
            n.mine = mine;
            n.peer = peer;
            n.nick = nick;
            n.kind = p.getString("kind");
            n.text = d.optString("text", "");
            n.at = d.optLong("at");
            n.due = date(d);
            n.note = s(d, "note");
            n.created = p.getLong("created");
        }
        if (mine) {
            boolean done = "done".equals(st) && !"done".equals(n.state);
            boolean ch = !st.equals(n.state);
            n.state = st;
            db.savePost(n);
            if (done && old != null) note(c, n, nick + "님이 완료했어요", n.text);
            if ("got".equals(st) && sp(c).contains("warn_" + id)) {
                sp(c).edit().remove("warn_" + id).apply();
                note(c, n, "이제 " + nick + "님 폰에 들어갔어요", what(n));
            }
            return ch;
        }
        if (n.lid == 0 && old == null) {
            if ("alarm".equals(n.kind)) {
                long now = System.currentTimeMillis();
                if (n.at < now && n.at > now - 3_600_000) { // 조금 늦게 왔으면 놓치지 않게 지금 울려요
                    Alarms.Alarm a = Alarms.add(c, now + 3000, n.text, 0);
                    a.from = nick;
                    a.edited = true;
                    Alarms.update(c, a);
                    n.lid = a.id;
                    note(c, n, nick + "님이 맞춘 알람이 늦게 왔어요", "원래 시각 " + Alarms.when(n.at) + (n.text.isEmpty() ? "" : " · " + n.text));
                } else if (n.at < now) {
                    Alarms.late(c, n.text, n.at, nick + "님이 보냈는데 늦게 받았어요");
                    n.lid = -1;
                } else {
                    Alarms.Alarm a = Alarms.add(c, n.at, n.text, 0);
                    a.from = nick;
                    a.edited = true;
                    Alarms.update(c, a);
                    n.lid = a.id;
                    note(c, n, nick + "님이 알람을 맞췄어요", Alarms.when(n.at) + (n.text.isEmpty() ? "" : " · " + n.text));
                }
            } else {
                Db.Item i = new Db.Item();
                String todo = Prefs.nameOfRole(c, "todo");
                i.category = todo == null ? Prefs.cats(c).get(0) : todo;
                i.text = n.text;
                i.due = n.due;
                i.note = n.note;
                i.sender = nick;
                i.edited = true;
                i.created = System.currentTimeMillis();
                n.lid = db.insertItem(i);
                note(c, n, nick + "님이 할 일을 보냈어요", n.text);
            }
            n.state = "sent";
            db.savePost(n);
        }
        return true;
    }

    /** 받았다·끝냈다를 보낸 사람에게 알려줘요 */
    private static void reports(Context c) throws Exception {
        Db db = Db.get(c);
        for (Db.Post p : db.posts(300)) {
            if (p.mine) continue;
            String want = "got";
            if ("todo".equals(p.kind)) { Db.Item i = db.item(p.lid); if (i != null && i.done) want = "done"; }
            if (want.equals(p.state) || "done".equals(p.state)) continue;
            Net.call(token(c), "post_set", new JSONObject().put("id", p.id).put("state", want));
            p.state = want;
            db.savePost(p);
        }
    }

    /** 보내기로 한 것들. 인터넷이 없으면 다음에 */
    private static void outbox(Context c) throws Exception {
        Db db = Db.get(c);
        for (Db.Post p : db.posts(300)) {
            if (!p.mine || !"queue".equals(p.state)) continue;
            JSONObject d = new JSONObject().put("text", p.text);
            if ("alarm".equals(p.kind)) d.put("at", p.at); else d.put("due", nn(p.due)).put("note", nn(p.note));
            try {
                Net.call(token(c), "send", new JSONObject().put("to", p.peer).put("id", p.id).put("kind", p.kind).put("data", d));
                p.state = "sent";
                if ("alarm".equals(p.kind)) checkLater(c, p.id);
                Classifier.toast(c, p.nick + "님에게 보냈어요");
            } catch (Net.Bad e) {
                if (e.status == 401 || e.later()) throw e;
                p.state = "fail";
                Classifier.toast(c, p.nick + "님에게 보내지 못했어요 · " + e.getMessage());
            }
            db.savePost(p);
            UiBus.changed();
        }
    }

    /** 보낼 것을 만들어요. ask면 사용자가 한 번 눌러야 나가요 */
    static Db.Post make(Context c, Friend f, String kind, String text, long at, String due, String note, boolean ask) {
        Db.Post p = new Db.Post();
        p.id = UUID.randomUUID().toString();
        p.mine = true;
        p.peer = f.id;
        p.nick = f.nick;
        p.kind = kind;
        p.text = text == null ? "" : text;
        p.at = at;
        p.due = due;
        p.note = note;
        p.created = System.currentTimeMillis();
        p.state = ask ? "ask" : "queue";
        Db.get(c).savePost(p);
        if (ask && UiBus.listener == null) askNote(c, p);
        if (!ask) touch(c);
        return p;
    }

    static final String ACT_SEND = "kr.oddman.voicememo.POST_SEND", ACT_DROP = "kr.oddman.voicememo.POST_DROP", ACT_CHECK = "kr.oddman.voicememo.POST_CHECK";

    /** 알람은 시간이 중요하니까, 1분 뒤에도 상대 폰에 안 들어갔으면 보낸 사람에게 알려줘요 */
    private static void checkLater(Context c, String id) {
        android.app.AlarmManager am = c.getSystemService(android.app.AlarmManager.class);
        am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 60_000, act(c, ACT_CHECK, id));
    }

    static void check(Context c, String id) {
        now(c);
        Db.Post p = Db.get(c).post(id);
        if (p == null || !"sent".equals(p.state)) return;
        sp(c).edit().putBoolean("warn_" + id, true).apply();
        note(c, p, "아직 " + p.nick + "님 폰에 안 들어갔어요", what(p) + "\n상대 폰이 꺼졌거나 인터넷이 끊겼을 수 있어요. 급하면 전화해 주세요.");
    }

    static void answer(Context c, String id, boolean send) {
        Db.Post p = Db.get(c).post(id);
        c.getSystemService(NotificationManager.class).cancel(("ask" + id).hashCode());
        if (p == null || !"ask".equals(p.state)) return;
        if (send && "alarm".equals(p.kind) && p.at < System.currentTimeMillis()) { Classifier.toast(c, "알람 시각이 이미 지났어요"); send = false; }
        if (send) { p.state = "queue"; Db.get(c).savePost(p); touch(c); } else Db.get(c).deletePost(id);
        UiBus.changed();
    }

    static String what(Db.Post p) {
        return ("alarm".equals(p.kind) ? "알람 " + Alarms.when(p.at) + (p.text.isEmpty() ? "" : " · " + p.text) : p.text + (p.due == null ? "" : " · " + MainActivity.dueLabel(p.due)[0]));
    }

    private static PendingIntent act(Context c, String action, String id) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, Alerts.class).setAction(action).setData(android.net.Uri.parse("eumme:post/" + id)).putExtra("id", id),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static Notification.Builder nb(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("people", "가까운 사람", NotificationManager.IMPORTANCE_HIGH));
        return new Notification.Builder(c, "people").setSmallIcon(R.drawable.ic_stat).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, 4990, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE));
    }

    private static void askNote(Context c, Db.Post p) {
        Notification n = nb(c).setContentTitle(p.nick + "님에게 보낼까요?").setContentText(what(p)).setStyle(new Notification.BigTextStyle().bigText(what(p)))
                .addAction(new Notification.Action.Builder(null, "보내기", act(c, ACT_SEND, p.id)).build())
                .addAction(new Notification.Action.Builder(null, "취소", act(c, ACT_DROP, p.id)).build()).build();
        try { c.getSystemService(NotificationManager.class).notify(("ask" + p.id).hashCode(), n); } catch (SecurityException ignored) { }
    }

    private static void note(Context c, Db.Post p, String title, String body) {
        Notification n = nb(c).setContentTitle(title).setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body)).build();
        try { c.getSystemService(NotificationManager.class).notify(("post" + p.id).hashCode(), n); } catch (SecurityException ignored) { }
    }
}
