package kr.oddman.voicememo;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Classifier {
    /** 방금 말한 메모. 밀린 메모 뒤에서 기다리지 않게 따로 돌려요 */
    private static final ExecutorService EX = Executors.newFixedThreadPool(2);
    /** 밀린 메모: 적은 순서대로 하나씩 ('건전지 사기' 다음에 '건전지 샀어') */
    private static final ExecutorService BACKLOG = Executors.newSingleThreadExecutor();
    /** 결과를 저장하는 동안은 한 메모씩 */
    static final Object APPLY = new Object();
    private static int batch = 0, batchOk = 0, batchBad = 0;
    private static final Set<Long> RUNNING = Collections.synchronizedSet(new HashSet<>());

    public static boolean isRunning(long id) { return RUNNING.contains(id); }

    public static int running() { return RUNNING.size(); }

    public static void enqueue(Context c, long memoId) { enqueue(c, memoId, EX); }

    /** 밀린 메모 여러 개를 오래된 것부터 */
    public static void enqueueAll(Context c, List<Db.Memo> memos) { for (Db.Memo m : memos) enqueue(c, m.id, BACKLOG); }

    private static void enqueue(Context c, long memoId, ExecutorService ex) {
        Context app = c.getApplicationContext();
        if (!RUNNING.add(memoId)) return;
        synchronized (RUNNING) { batch++; }
        UiBus.changed();
        ex.execute(() -> {
            boolean again = false;
            try {
                again = work(app, memoId);
            } finally {
                RUNNING.remove(memoId);
                if (again) enqueue(app, memoId, ex);
                int ok = 0, bad = 0;
                synchronized (RUNNING) {
                    if (RUNNING.isEmpty()) {
                        if (batch > 3) { ok = batchOk; bad = batchBad; }
                        batch = batchOk = batchBad = 0;
                    }
                }
                if (ok + bad > 0) toast(app, (ok > 0 ? "메모 " + ok + "개를 정리했어요" : "") + (ok > 0 && bad > 0 ? " · " : "") + (bad > 0 ? bad + "개는 정리하지 못했어요" : ""));
                MemoWidget.updateAll(app);
                UiBus.changed();
                Sync.touch(app);
            }
        });
    }

    /** 여러 개를 한꺼번에 정리할 땐 팝업·알림을 메모마다 띄우지 않고 마지막에 한 번만 */
    private static boolean quiet(boolean ok) {
        synchronized (RUNNING) {
            if (ok) batchOk++; else batchBad++;
            return batch > 3;
        }
    }

    /** 정리하는 사이 글이 바뀌어 다시 해야 하면 true */
    private static boolean work(Context app, long id) {
        Db db = Db.get(app);
        Db.Memo m = db.memo(id);
        if (m == null) return false;
        String key = Prefs.key(app);
        if (key.isEmpty()) {
            db.setStatus(id, "nokey", null);
            return false;
        }
        File f = null;
        String typed = null;
        if (m.typed()) {
            typed = m.transcript == null ? "" : m.transcript.trim();
            if (typed.isEmpty() && db.atts("memo_id", id).isEmpty()) {
                db.setStatus(id, "error", "메모 내용이 비어 있어요");
                return false;
            }
        } else {
            f = m.path == null ? null : new File(m.path);
            if (f == null || !f.exists()) {
                db.setStatus(id, "error", "녹음 파일이 없어요");
                return false;
            }
        }
        int reserved = Entitlement.reserve(app);
        if (reserved < 0) {
            // 녹음은 그대로 두고 정리만 이용권이 생길 때까지 기다려요
            db.setStatus(id, "waiting", null);
            notifyWaiting(app);
            return false;
        }
        boolean ok = false;
        try {
            // 이 녹음에서 나온 항목은 빼고, 나머지 남은 항목을 AI에게 알려줘요 (말로 완료·수정용)
            List<Db.Item> open = new ArrayList<>();
            if (!m.meeting()) {
                for (Db.Item it : db.allOpen()) if (it.memoId != id) open.add(it);
                Collections.sort(open, (a, b) -> Long.compare(b.created, a.created));
                if (open.size() > 300) open = new ArrayList<>(open.subList(0, 300));
            }
            List<Sync.Friend> friends = Sync.on(app) ? Sync.friends(app) : new ArrayList<>();
            Gemini.Result r = Gemini.analyze(key, Prefs.model(app), f, typed, Prefs.catDefs(app), m.created, m.meeting(), open, Alarms.upcoming(app), Att.forAi(app, id), friends);
            // 사진만 있는 메모는 AI가 아무것도 못 찾아도 목록에서 볼 수 있게
            if (typed != null && typed.isEmpty() && r.items.isEmpty() && r.alarms.isEmpty() && r.sends.isEmpty()) {
                Db.Item pi = new Db.Item();
                pi.category = Prefs.otherName(app);
                pi.text = "사진 메모";
                r.items.add(pi);
            }
            if (typed != null) r.transcript = typed; // 쓴 글은 그대로 남겨요

            StringBuilder done = new StringBuilder();
            synchronized (APPLY) {
                Db.Memo cur = db.memo(id);
                if (cur == null) return false; // 정리하는 사이 지운 메모
                if (typed != null && !typed.equals(cur.transcript == null ? "" : cur.transcript.trim())) return true; // 그 사이 고쳤으면 새 글로 다시

                // 말로 처리한 것은 한 번만. 다시 정리할 때 반복 항목이 또 넘어가지 않게 기록을 보고 건너뛰어요
                if (cur.actions != null) for (String ln : cur.actions.split("\n")) if (!ln.startsWith("알람")) raw(done, ln);
                boolean first = done.length() == 0;
                if (first) for (Gemini.Action a : r.actions) {
                    Db.Item it = db.item(a.itemId);
                    if (it == null || it.memoId == id) continue;
                    if ("complete".equals(a.type)) {
                        line(done, "완료", it.text);
                        db.setActions(id, done.toString());
                        if (!it.done) Ops.setDone(app, it, true);
                    } else if ("delete".equals(a.type)) {
                        line(done, "삭제", it.text);
                        db.setActions(id, done.toString());
                        Ops.delete(app, it);
                    } else if (a.due != null || a.text != null) {
                        String before = it.text;
                        line(done, "변경", before + (a.due != null ? " → " + a.due : "") + (a.text != null && !a.text.equals(before) ? " → " + a.text : ""));
                        db.setActions(id, done.toString());
                        Ops.update(app, it, a.due, a.text);
                    }
                }

                if (first) for (long aid : r.cancels) {
                    Alarms.Alarm x = Alarms.find(app, aid);
                    if (x == null || x.memoId == id) continue;
                    line(done, "취소", "알람 " + Alarms.when(x.at) + (x.label.isEmpty() ? "" : " · " + x.label));
                    Alarms.cancel(app, aid);
                }

                if (first) for (String[] sd : r.sends) {
                    int n = sd[0].matches("\\d{1,3}") ? Integer.parseInt(sd[0]) - 1 : -1;
                    if (n < 0 || n >= friends.size()) { line(done, "보내기", "누구에게 보낼지 알아듣지 못했어요 · " + sd[2]); continue; }
                    Sync.Friend to = friends.get(n);
                    boolean al = "alarm".equals(sd[1]);
                    long at = al ? Alarms.parse(sd[3]) : 0;
                    if (al && at <= System.currentTimeMillis()) { line(done, "보내기", to.nick + "님에게 맞출 알람 시각을 알아듣지 못했어요 · " + sd[2]); continue; }
                    boolean auto = Sync.auto(app, to.id);
                    Db.Post ps = Sync.make(app, to, al ? "alarm" : "todo", sd[2], at, al || sd[3].isEmpty() ? null : sd[3], null, !auto);
                    line(done, "보내기", to.nick + "님에게 " + Sync.what(ps) + (auto ? "" : " (확인을 기다려요)"));
                }

                List<String> kept = Alarms.clearForMemo(app, id); // 다시 정리할 때 겹치지 않게. 직접 고친 알람은 남겨요
                long now = System.currentTimeMillis();
                for (String[] al : r.alarms) {
                    long at = Alarms.parse(al[0]);
                    String what = al[1].isEmpty() ? "" : " · " + al[1];
                    if (at > 0 && at <= now && at > now - 90_000) at = now + 3_000; // '1분 뒤'가 정리하는 사이 지났으면 바로
                    int days = Norm.days(al[2]);
                    if (kept.contains(al[1])) {
                        line(done, "알람", "직접 바꾼 알람을 그대로 뒀어요" + what);
                    } else if (at > now || at > 0 && days != 0) {
                        Alarms.Alarm x = Alarms.add(app, at, al[1], id, days);
                        line(done, "알람", (days != 0 ? Alarms.daysText(days) + " " + Alarms.time(x.at) : Alarms.when(at)) + what);
                    } else if (at > 0) {
                        line(done, "알람", "시간이 지나서 못 맞췄어요 (" + Alarms.when(at) + ")" + what);
                    } else {
                        line(done, "알람", "시간을 알아듣지 못해 못 맞췄어요" + what);
                    }
                }
                List<Db.Item> gone = db.setResult(id, typed, r.transcript, r.title, r.summary, done.length() == 0 ? null : done.toString(), r.items);
                if (gone == null) return db.memo(id) != null;
                for (Db.Item g : gone) Cal.deleteEvent(app, g.eventId);
                if (Cal.active(app)) {
                    for (Db.Item it : r.items) {
                        if (it.done || it.due == null || it.eventId > 0 && it.touched()) continue;
                        long ev = Cal.addEvent(app, it, m.created);
                        if (ev <= 0) continue;
                        Cal.deleteEvent(app, it.eventId);
                        db.setEventId(it.id, ev);
                    }
                }
            }
            Places.refreshSoon(app);
            ok = true;
            if (!quiet(true)) notifyDone(app, id, summary(r.items, done));
        } catch (java.net.UnknownHostException | java.net.SocketTimeoutException | java.net.ConnectException e) {
            db.setStatus(id, "error", "인터넷 연결을 확인해 주세요");
            if (!quiet(false)) toast(app, "정리하지 못했어요 · 인터넷 연결을 확인해 주세요");
        } catch (Exception e) {
            String why = friendly(e);
            db.setStatus(id, "error", why);
            if (!quiet(false)) toast(app, "정리하지 못했어요 · " + why);
        } finally {
            if (!ok) Entitlement.refund(app, reserved);
        }
        return false;
    }

    /** "다이소 2개 · 할 일 1개 · 알람 오늘 오후 5:00" */
    static String summary(List<Db.Item> items, CharSequence done) {
        java.util.LinkedHashMap<String, Integer> n = new java.util.LinkedHashMap<>();
        for (Db.Item it : items) n.put(it.category, n.getOrDefault(it.category, 0) + 1);
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Integer> e : n.entrySet()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(e.getKey()).append(' ').append(e.getValue()).append("개");
        }
        if (done != null) {
            for (String ln : done.toString().split("\n")) {
                if (ln.trim().isEmpty()) continue;
                if (sb.length() > 0) sb.append(" · ");
                sb.append(ln.replaceFirst(": ", " "));
            }
        }
        return sb.toString();
    }

    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());

    static void toast(Context app, String msg) {
        MAIN.post(() -> android.widget.Toast.makeText(app, msg, android.widget.Toast.LENGTH_LONG).show());
    }

    /** 정리 결과를 바로 알려줘요: 짧은 팝업 + 앱이 안 보일 땐 알림도 남겨요 */
    private static void notifyDone(Context app, long id, String sum) {
        String msg = sum.isEmpty() ? "정리했어요 · 새로 넣을 건 없었어요" : "정리했어요 · " + sum;
        toast(app, msg);
        if (UiBus.listener != null) return; // 앱을 보고 있으면 화면이 바로 바뀌니까 알림은 생략
        android.app.NotificationManager nm = app.getSystemService(android.app.NotificationManager.class);
        android.app.NotificationChannel ch = new android.app.NotificationChannel("done", "정리 완료", android.app.NotificationManager.IMPORTANCE_DEFAULT);
        ch.setSound(null, null);
        ch.enableVibration(false);
        nm.createNotificationChannel(ch);
        android.app.PendingIntent pi = android.app.PendingIntent.getActivity(app, 0,
                new android.content.Intent(app, MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
                android.app.PendingIntent.FLAG_IMMUTABLE);
        android.app.Notification nt = new android.app.Notification.Builder(app, "done")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(sum.isEmpty() ? "정리했어요" : "정리했어요")
                .setContentText(sum.isEmpty() ? "새로 넣을 건 없었어요" : sum)
                .setStyle(new android.app.Notification.BigTextStyle().bigText(sum.isEmpty() ? "새로 넣을 건 없었어요" : sum.replace(" · ", "\n")))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setTimeoutAfter(6 * 3600_000L)
                .build();
        try { nm.notify((int) (800 + id % 1000), nt); } catch (SecurityException ignored) { }
    }

    /** 앱이 꺼져 있을 때만 조용히 알려요 */
    private static void notifyWaiting(Context app) {
        if (UiBus.listener != null) return;
        int n = 0;
        for (Db.Memo m : Db.get(app).unfinished()) if ("waiting".equals(m.status)) n++;
        android.app.NotificationManager nm = app.getSystemService(android.app.NotificationManager.class);
        if (nm == null) return;
        nm.createNotificationChannel(new android.app.NotificationChannel("waiting", "정리 대기", android.app.NotificationManager.IMPORTANCE_LOW));
        android.app.PendingIntent pi = android.app.PendingIntent.getActivity(app, 700,
                new android.content.Intent(app, MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
                android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
        android.app.Notification nt = new android.app.Notification.Builder(app, "waiting")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("녹음 저장됨 · 정리 대기 " + n + "개")
                .setContentText("앱을 열면 정리할 수 있어요")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        try { nm.notify(700, nt); } catch (SecurityException ignored) { }
    }

    /** 실패 이유를 알아듣기 쉬운 말로 */
    static String friendly(Exception e) {
        String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        String low = msg.toLowerCase(java.util.Locale.ROOT);
        if (low.contains("api key") || low.contains("api_key") || low.contains("permission_denied"))
            return "API 키를 확인해 주세요";
        if (low.contains("429") || low.contains("resource_exhausted") || low.contains("quota"))
            return "AI 사용량이 잠깐 몰렸어요. 앱을 다시 열면 다시 정리해요";
        if (low.contains("503") || low.contains("500") || low.contains("unavailable") || low.contains("overloaded") || low.contains("internal"))
            return "AI 서버가 잠깐 바빴어요. 앱을 다시 열면 다시 정리해요";
        if (low.contains("timeout") || low.contains("timed out") || low.contains("unable to resolve") || low.contains("failed to connect"))
            return "인터넷 연결을 확인해 주세요";
        return msg;
    }

    /** 인터넷 끊김·AI 서버 혼잡처럼 잠깐의 실패면 앱을 열 때 다시 시도해요 (최근 3일 것만) */
    public static boolean retryable(Db.Memo m) {
        if (!"error".equals(m.status)) return false;
        if (System.currentTimeMillis() - m.created > 3 * 86_400_000L) return false;
        String e = m.error == null ? "" : m.error;
        return !(e.contains("파일이 없") || e.contains("읽지 못") || e.contains("비어 있") || e.contains("API 키") || e.contains("API key") || e.contains("API_KEY"));
    }

    /** 대기 중인 녹음을 모두 다시 정리 시도 */
    public static void retryWaiting(Context c) {
        List<Db.Memo> l = Db.get(c).unfinished();
        l.removeIf(m -> !"waiting".equals(m.status) && !"pending".equals(m.status));
        enqueueAll(c, l);
    }

    private static void line(StringBuilder sb, String kind, String text) { raw(sb, kind + ": " + text); }

    private static void raw(StringBuilder sb, String ln) {
        if (sb.length() > 0) sb.append('\n');
        sb.append(ln);
    }
}
