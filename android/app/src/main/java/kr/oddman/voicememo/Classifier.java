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
    private static final ExecutorService EX = Executors.newFixedThreadPool(3);
    private static final Set<Long> RUNNING = Collections.synchronizedSet(new HashSet<>());

    public static boolean isRunning(long id) { return RUNNING.contains(id); }

    public static void enqueue(Context c, long memoId) {
        Context app = c.getApplicationContext();
        if (!RUNNING.add(memoId)) return;
        UiBus.changed();
        EX.execute(() -> {
            try {
                work(app, memoId);
            } finally {
                RUNNING.remove(memoId);
                MemoWidget.updateAll(app);
                UiBus.changed();
            }
        });
    }

    private static void work(Context app, long id) {
        Db db = Db.get(app);
        Db.Memo m = db.memo(id);
        if (m == null) return;
        String key = Prefs.key(app);
        if (key.isEmpty()) {
            db.setStatus(id, "nokey", null);
            return;
        }
        File f = null;
        String typed = null;
        if (m.typed()) {
            typed = m.transcript == null ? "" : m.transcript.trim();
            if (typed.isEmpty()) {
                db.setStatus(id, "error", "메모 내용이 비어 있어요");
                return;
            }
        } else {
            f = m.path == null ? null : new File(m.path);
            if (f == null || !f.exists()) {
                db.setStatus(id, "error", "녹음 파일이 없어요");
                return;
            }
        }
        int reserved = Entitlement.reserve(app);
        if (reserved < 0) {
            // 녹음은 그대로 두고 정리만 이용권이 생길 때까지 기다려요
            db.setStatus(id, "waiting", null);
            notifyWaiting(app);
            return;
        }
        boolean ok = false;
        try {
            // 이 녹음에서 나온 항목은 빼고, 나머지 남은 항목을 AI에게 알려줘요 (말로 완료·수정용)
            List<Db.Item> open = new ArrayList<>();
            if (!m.meeting()) {
                for (Db.Item it : db.allOpen()) if (it.memoId != id) open.add(it);
                Collections.sort(open, (a, b) -> Long.compare(b.created, a.created));
                if (open.size() > 80) open = new ArrayList<>(open.subList(0, 80));
            }
            Gemini.Result r = Gemini.analyze(key, Prefs.model(app), f, typed, Prefs.catDefs(app), m.created, m.meeting(), open);
            if (typed != null) r.transcript = typed; // 쓴 글은 그대로 남겨요

            StringBuilder done = new StringBuilder();
            for (Gemini.Action a : r.actions) {
                Db.Item it = db.item(a.itemId);
                if (it == null || it.memoId == id) continue;
                if ("complete".equals(a.type)) {
                    if (!it.done) Ops.setDone(app, it, true);
                    line(done, "완료", it.text);
                } else if ("delete".equals(a.type)) {
                    Ops.delete(app, it);
                    line(done, "삭제", it.text);
                } else if ("update".equals(a.type)) {
                    String before = it.text;
                    Ops.update(app, it, a.due, a.text);
                    line(done, "변경", before + (a.due != null ? " → " + a.due : "") + (a.text != null && !a.text.equals(before) ? " → " + a.text : ""));
                }
            }

            for (Db.Item old : db.itemsOfMemo(id)) Cal.deleteEvent(app, old.eventId);
            Alarms.cancelForMemo(app, id); // 다시 정리할 때 겹치지 않게
            for (String[] al : r.alarms) {
                long at = Alarms.parse(al[0]);
                String what = al[1].isEmpty() ? "" : " · " + al[1];
                if (at > System.currentTimeMillis() + 30_000) {
                    Alarms.add(app, at, al[1], id);
                    line(done, "알람", Alarms.when(at) + what);
                } else if (at > 0) {
                    line(done, "알람", "시간이 지나서 못 맞췄어요 (" + Alarms.when(at) + ")" + what);
                }
            }
            db.setResult(id, r.transcript, r.title, r.summary, done.length() == 0 ? null : done.toString(), r.items);
            if (Cal.active(app)) {
                for (Db.Item it : r.items) {
                    long ev = Cal.addEvent(app, it, m.created);
                    if (ev > 0) db.setEventId(it.id, ev);
                }
            }
            Places.refreshSoon(app);
            ok = true;
            notifyDone(app, id, summary(r.items, done));
        } catch (java.net.UnknownHostException | java.net.SocketTimeoutException | java.net.ConnectException e) {
            db.setStatus(id, "error", "인터넷 연결을 확인해 주세요");
            toast(app, "정리하지 못했어요 · 인터넷 연결을 확인해 주세요");
        } catch (Exception e) {
            String why = friendly(e);
            db.setStatus(id, "error", why);
            toast(app, "정리하지 못했어요 · " + why);
        } finally {
            if (!ok) Entitlement.refund(app, reserved);
        }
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
                new android.content.Intent(app, MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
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
        for (Db.Memo m : Db.get(app).memos()) if ("waiting".equals(m.status)) n++;
        android.app.NotificationManager nm = app.getSystemService(android.app.NotificationManager.class);
        if (nm == null) return;
        nm.createNotificationChannel(new android.app.NotificationChannel("waiting", "정리 대기", android.app.NotificationManager.IMPORTANCE_LOW));
        android.app.PendingIntent pi = android.app.PendingIntent.getActivity(app, 700,
                new android.content.Intent(app, MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP),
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
        return !(e.contains("파일이 없") || e.contains("비어 있") || e.contains("API 키") || e.contains("API key") || e.contains("API_KEY"));
    }

    /** 대기 중인 녹음을 모두 다시 정리 시도 */
    public static void retryWaiting(Context c) {
        for (Db.Memo m : Db.get(c).memos())
            if ("waiting".equals(m.status) || "pending".equals(m.status)) enqueue(c, m.id);
    }

    private static void line(StringBuilder sb, String kind, String text) {
        if (sb.length() > 0) sb.append('\n');
        sb.append(kind).append(": ").append(text);
    }
}
