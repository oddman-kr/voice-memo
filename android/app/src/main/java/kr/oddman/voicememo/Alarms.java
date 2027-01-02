package kr.oddman.voicememo;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** "2시간 있다 알람", "오전 3시 알람"처럼 말하면 맞추는 음메 알람 */
public class Alarms {
    static final String ACT_RING = "kr.oddman.voicememo.ALARM_RING";
    static final String ACT_OFF = "kr.oddman.voicememo.ALARM_OFF";
    static final String ACT_SNOOZE = "kr.oddman.voicememo.ALARM_SNOOZE";
    static final int[] SNOOZE_CHOICES = {5, 10, 15, 30};

    // ---------- 설정: 소리·미루기 ----------

    /** 고른 알람 소리. 비어 있으면 폰 기본 알람 소리 */
    public static Uri sound(Context c) {
        String s = sp(c).getString("sound", "");
        if (!s.isEmpty()) return Uri.parse(s);
        Uri d = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        return d != null ? d : RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
    }

    public static void setSound(Context c, Uri u) {
        sp(c).edit().putString("sound", u == null ? "" : u.toString()).apply();
    }

    public static String soundName(Context c) { return soundName(c, sound(c)); }

    public static String soundName(Context c, Uri u) {
        try {
            android.media.Ringtone r = RingtoneManager.getRingtone(c, u);
            if (r != null) return r.getTitle(c);
        } catch (Exception ignored) { }
        return "기본 알람 소리";
    }

    public static boolean vibrate(Context c) { return sp(c).getBoolean("vibrate", true); }
    public static void setVibrate(Context c, boolean on) { sp(c).edit().putBoolean("vibrate", on).apply(); }

    public static int snoozeMin(Context c) { return sp(c).getInt("snooze", 5); }
    public static void setSnoozeMin(Context c, int m) { sp(c).edit().putInt("snooze", m).apply(); }

    /** 알람을 따로 안 정했을 때의 크기(%). 0이면 폰 알람 음량 그대로 */
    public static int defVol(Context c) { return sp(c).getInt("vol", 100); }
    /** 울리는 횟수. 0이면 끌 때까지 계속 */
    public static int defTimes(Context c) { return sp(c).getInt("times", 3); }
    public static void setDefaults(Context c, Alarm a) {
        setSound(c, a.sound.isEmpty() ? null : Uri.parse(a.sound));
        sp(c).edit().putBoolean("vibrate", a.vib != 0).putInt("snooze", a.gap).putInt("vol", a.vol).putInt("times", a.times).apply();
    }

    // 알람마다 정한 값, 없으면 기본값
    static Uri sound(Context c, Alarm a) { return a.sound == null || a.sound.isEmpty() ? sound(c) : Uri.parse(a.sound); }
    static int vol(Context c, Alarm a) { return a.vol < 0 ? defVol(c) : a.vol; }
    static boolean vibrate(Context c, Alarm a) { return a.vib < 0 ? vibrate(c) : a.vib == 1; }
    static int gap(Context c, Alarm a) { return a.gap <= 0 ? snoozeMin(c) : a.gap; }
    static int times(Context c, Alarm a) { return a.times < 0 ? defTimes(c) : a.times; }

    /** 소리·진동이 바뀌면 알림 채널을 새로 만들어야 해요 (안드로이드는 만든 채널의 소리를 못 바꿔요) */
    static String channelId(Context c) {
        return "alarm_" + Integer.toHexString((sound(c).toString() + vibrate(c)).hashCode());
    }

    public static class Alarm {
        public long id, at, memoId;
        public String label = "";
        public String sound = "";
        /** 음수는 '기본값 따르기' */
        public int vol = -1, vib = -1, gap = -1, times = -1;
        /** 반복 요일 비트(월=1, 화=2 … 일=64). 0이면 한 번만 */
        public int days = 0;
        /** 요일 반복 알람의 원래 시각(자정부터 분). 미루면 at만 바뀌어요 */
        public int hm = 0;
        /** 이번에 몇 번 울렸는지 */
        public int round = 0;
        /** 지금 시각(at)이 미뤄 둔 것인지 */
        public boolean snoozed = false;
        /** 사용자가 상세 창에서 고쳤는지: 메모를 다시 정리해도 지켜요 */
        public boolean edited = false;
        /** 가까운 사람이 맞춰 준 알람이면 그 사람 */
        public String from = "";
    }

    static Alarm blank(long id) { Alarm a = new Alarm(); a.id = id; return a; }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("alarms", Context.MODE_PRIVATE); }

    public static synchronized List<Alarm> list(Context c) {
        List<Alarm> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp(c).getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Alarm x = new Alarm();
                x.id = o.getLong("id");
                x.at = o.getLong("at");
                x.memoId = o.optLong("memo", 0);
                x.label = o.optString("label", "");
                x.sound = o.optString("sound", "");
                x.vol = o.optInt("vol", -1);
                x.vib = o.optInt("vib", -1);
                x.gap = o.optInt("gap", -1);
                x.times = o.optInt("times", -1);
                x.days = o.optInt("days", 0);
                x.hm = o.optInt("hm", 0);
                x.round = o.optInt("round", 0);
                x.snoozed = o.optBoolean("snoozed", false);
                x.edited = o.optBoolean("edited", false);
                x.from = o.optString("from", "");
                out.add(x);
            }
        } catch (Exception ignored) { }
        out.sort((p, q) -> Long.compare(p.at, q.at));
        return out;
    }

    private static synchronized void save(Context c, List<Alarm> l) {
        JSONArray a = new JSONArray();
        try {
            for (Alarm x : l) a.put(new JSONObject().put("id", x.id).put("at", x.at).put("memo", x.memoId).put("label", x.label)
                    .put("sound", x.sound == null ? "" : x.sound).put("vol", x.vol).put("vib", x.vib).put("gap", x.gap)
                    .put("times", x.times).put("days", x.days).put("hm", x.hm).put("round", x.round).put("snoozed", x.snoozed).put("edited", x.edited).put("from", x.from));
        } catch (Exception ignored) { }
        sp(c).edit().putString("list", a.toString()).commit(); // 바로 꺼져도 남게
    }

    /** 예정된(아직 안 울린) 알람 */
    public static List<Alarm> upcoming(Context c) {
        List<Alarm> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Alarm a : list(c)) if (a.at > now - 60_000) out.add(a);
        return out;
    }

    public static Alarm add(Context c, long at, String label, long memoId) { return add(c, at, label, memoId, 0); }

    // 정리하는 스레드와 화면이 같이 고치니까 '읽기 → 고치기 → 저장'을 통째로 잠가요 (알람이 목록에서 빠지지 않게)
    public static synchronized Alarm add(Context c, long at, String label, long memoId, int days) {
        List<Alarm> l = list(c);
        Alarm a = new Alarm();
        a.id = sp(c).getLong("nextId", 1);
        sp(c).edit().putLong("nextId", a.id + 1).commit();
        a.at = at;
        a.label = label == null ? "" : label;
        a.memoId = memoId;
        if (days != 0) {
            java.util.Calendar k = java.util.Calendar.getInstance();
            k.setTimeInMillis(at);
            a.days = days;
            a.hm = k.get(java.util.Calendar.HOUR_OF_DAY) * 60 + k.get(java.util.Calendar.MINUTE);
            a.at = nextAt(a.hm, days, System.currentTimeMillis());
        }
        l.add(a);
        commit(c, l, a);
        return a;
    }

    public static synchronized void update(Context c, Alarm a) {
        List<Alarm> l = list(c);
        l.removeIf(x -> x.id == a.id);
        l.add(a);
        commit(c, l, a);
    }

    private static synchronized void remove(Context c, long id) {
        List<Alarm> l = list(c);
        if (!l.removeIf(a -> a.id == id)) return;
        commit(c, l, null);
        c.getSystemService(AlarmManager.class).cancel(ringIntent(c, id));
    }

    /** 폰에는 가까운 것부터 이만큼만 예약해요 (시스템 한도 500개). 나머지는 차례가 오면 */
    static final int ARMED = 50;

    private static void commit(Context c, List<Alarm> l, Alarm changed) {
        save(c, l);
        if (l.size() < ARMED) { if (changed != null) arm(c, changed); return; }
        l.sort((p, q) -> Long.compare(p.at, q.at));
        AlarmManager am = c.getSystemService(AlarmManager.class);
        for (int i = 0; i < l.size(); i++) {
            if (i < ARMED) arm(c, l.get(i));
            else am.cancel(ringIntent(c, l.get(i).id));
        }
    }

    /** hm(분)에 울릴 다음 시각. days가 0이면 요일 상관없이 가장 가까운 때 */
    static long nextAt(int hm, int days, long after) {
        java.util.Calendar k = java.util.Calendar.getInstance();
        k.setTimeInMillis(after);
        k.set(java.util.Calendar.HOUR_OF_DAY, hm / 60); k.set(java.util.Calendar.MINUTE, hm % 60);
        k.set(java.util.Calendar.SECOND, 0); k.set(java.util.Calendar.MILLISECOND, 0);
        for (int i = 0; i < 9; i++) {
            int bit = 1 << ((k.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7);
            if (k.getTimeInMillis() > after && (days == 0 || (days & bit) != 0)) return k.getTimeInMillis();
            k.add(java.util.Calendar.DATE, 1);
        }
        return k.getTimeInMillis();
    }

    static String daysText(int days) {
        if (days == 0) return "";
        if (days == 127) return "매일";
        if (days == 31) return "평일";
        if (days == 96) return "주말";
        StringBuilder sb = new StringBuilder("매주 ");
        for (int i = 0; i < 7; i++) if ((days & (1 << i)) != 0) {
            if (sb.length() > 3) sb.append("·");
            sb.append("월화수목금토일".charAt(i));
        }
        return sb.toString();
    }

    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());

    private static void silence(Context ctx, long id) {
        Context c = ctx.getApplicationContext();
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) { MAIN.post(() -> silence(c, id)); return; }
        c.getSystemService(NotificationManager.class).cancel(notifId(id));
        AlarmService.finish(c, id);
    }

    public static void cancel(Context c, long id) {
        remove(c, id);
        silence(c, id);
    }

    public static void cancelForMemo(Context c, long memoId) {
        for (Alarm a : list(c)) if (a.memoId == memoId) cancel(c, a.id);
    }

    /** 다시 정리하기 전: 직접 고친 알람만 남기고 지워요. 남긴 알람의 이름을 돌려줘요 */
    static List<String> clearForMemo(Context c, long memoId) {
        List<String> kept = new ArrayList<>();
        for (Alarm a : list(c)) {
            if (a.memoId != memoId) continue;
            if (a.edited) kept.add(a.label); else cancel(c, a.id);
        }
        return kept;
    }

    /** 재부팅·업데이트·시간대 변경·앱 열 때 다시 등록. 폰이 꺼져 있어 지나간 것은 알려줘요 */
    public static synchronized void rearmAll(Context c) {
        List<Alarm> keep = new ArrayList<>(), missed = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Alarm a : list(c)) {
            if (AlarmService.holds(a.id)) { keep.add(a); continue; }
            if (a.at <= now - 120_000) {
                missed.add(a);
                if (a.days == 0) continue;
                a.at = nextAt(a.hm, a.days, now);
                a.round = 0;
                a.snoozed = false;
            } else if (a.days != 0 && !a.snoozed && a.at > now) a.at = nextAt(a.hm, a.days, now); // 시간대가 바뀌었을 수 있어요
            keep.add(a);
        }
        save(c, keep);
        int n = 0;
        for (Alarm a : keep) if (!AlarmService.holds(a.id) && n++ < ARMED) arm(c, a);
        for (Alarm a : missed) missed(c, a.id, a.label, when(a.days == 0 ? a.at : now), "에 못 울렸어요");
    }

    /** 시각이 지난 뒤에야 도착한 알람 */
    static void late(Context c, String label, long at, String why) { missed(c, at, label, when(at), " · " + why); }

    private static void missed(Context c, long id, String label, String when, String tail) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("missed", "놓친 알람", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(c, 4998, new Intent(c, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            nm.notify(notifId(id), new Notification.Builder(c, "missed").setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle("놓친 알람" + (label.isEmpty() ? "" : " · " + label))
                    .setContentText(when + tail)
                    .setContentIntent(open).setAutoCancel(true).build());
        } catch (SecurityException ignored) { }
    }

    static int notifId(long id) { return (int) (5000 + id % 100000); }

    private static PendingIntent ringIntent(Context c, long id) {
        Intent i = new Intent(c, Alerts.class).setAction(ACT_RING).putExtra("id", id);
        return PendingIntent.getBroadcast(c, notifId(id), i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static boolean exactAllowed(Context c) {
        if (Build.VERSION.SDK_INT < 31) return true;
        return c.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    private static void arm(Context c, Alarm a) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = ringIntent(c, a.id);
        try {
            if (exactAllowed(c)) {
                Intent show = new Intent(c, MainActivity.class);
                PendingIntent showPi = PendingIntent.getActivity(c, 4999, show, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(a.at, showPi), pi);
                return;
            }
        } catch (RuntimeException ignored) { }
        try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, a.at, pi); } catch (RuntimeException ignored) { } // 시스템 한도에 걸려도 메모 정리는 계속
    }

    static Alarm find(Context c, long id) {
        for (Alarm a : list(c)) if (a.id == id) return a;
        return null;
    }

    static String channel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        String id = channelId(c);
        for (NotificationChannel old : nm.getNotificationChannels())
            if ((old.getId().startsWith("alarm") && !old.getId().equals(id))) nm.deleteNotificationChannel(old.getId());
        if (nm.getNotificationChannel(id) != null) return id;
        NotificationChannel ch = new NotificationChannel(id, "알람", NotificationManager.IMPORTANCE_HIGH);
        ch.setSound(sound(c), new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        ch.enableVibration(vibrate(c));
        if (vibrate(c)) ch.setVibrationPattern(new long[]{0, 800, 600, 800, 600});
        ch.setBypassDnd(true);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
        return id;
    }

    /** 소리는 AlarmService가 내니까 알림 자체는 조용해요 */
    static String silentChannel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel("ring_silent", "알람 울림", NotificationManager.IMPORTANCE_HIGH);
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
        return "ring_silent";
    }

    /** 알람 시각: 서비스가 소리를 내고 잠금 화면 위에 알람 화면을 띄워요 */
    static void ring(Context c, long id) {
        try {
            c.getSystemService(android.os.PowerManager.class)
                    .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "eumme:ring").acquire(10_000L);
            c.startForegroundService(new Intent(c, AlarmService.class).putExtra("id", id));
        } catch (Exception e) { // 서비스가 막힌 폰에서도 알람은 꼭 울려야 해요
            Alarm a = find(c, id);
            ringByNotification(c, a == null ? blank(id) : a);
        }
    }

    /** 예비 방법: 알림이 기본 소리로 계속 울려요 */
    static void ringByNotification(Context c, Alarm a) {
        Notification n = ringNotification(c, a, channel(c));
        n.flags |= Notification.FLAG_INSISTENT;
        try { c.getSystemService(NotificationManager.class).notify(notifId(a.id), n); } catch (SecurityException ignored) { }
    }

    static Intent screen(Context c, long id) {
        return new Intent(c, AlarmActivity.class).putExtra("id", id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
    }

    /** 폰을 쓰는 중에도 알람 화면이 바로 뜰 수 있는지 */
    static boolean canPopUp(Context c) { return android.provider.Settings.canDrawOverlays(c) && fullScreenOk(c); }

    static boolean fullScreenOk(Context c) {
        return Build.VERSION.SDK_INT < 34 || c.getSystemService(NotificationManager.class).canUseFullScreenIntent();
    }

    /** 알람 화면이 떠 있을 땐 위에 겹치는 알림 팝업을 내려요 */
    static String calmChannel(Context c) {
        NotificationChannel ch = new NotificationChannel("ring_calm", "알람 울림 (화면이 떠 있을 때)", NotificationManager.IMPORTANCE_LOW);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
        return "ring_calm";
    }

    static Notification ringNotification(Context c, Alarm a, String chId) {
        long id = a.id;
        PendingIntent fullPi = PendingIntent.getActivity(c, notifId(id), screen(c, id), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent off = PendingIntent.getBroadcast(c, notifId(id) + 1,
                new Intent(c, Alerts.class).setAction(ACT_OFF).putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent snooze = PendingIntent.getBroadcast(c, notifId(id) + 2,
                new Intent(c, Alerts.class).setAction(ACT_SNOOZE).putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c, chId)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(a.label.isEmpty() ? "음메 알람" : a.label)
                .setContentText("여기를 누르면 끄거나 미룰 수 있어요")
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setFullScreenIntent(fullPi, true)
                .setContentIntent(fullPi)
                .setDeleteIntent(off)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, gap(c, a) + "분 뒤 다시", snooze).build())
                .addAction(new Notification.Action.Builder(null, "끄기", off).build())
                .build();
    }

    /** 끄기: 한 번짜리는 지우고, 요일 반복은 다음 날짜로 넘겨요 */
    static void off(Context c, long id) {
        settle(c, id);
        silence(c, id);
        UiBus.changed();
    }

    private static synchronized void settle(Context c, long id) {
        Alarm a = find(c, id);
        if (a == null) return;
        if (a.days == 0) { remove(c, id); return; }
        a.round = 0;
        a.snoozed = false;
        a.at = nextAt(a.hm, a.days, System.currentTimeMillis());
        update(c, a);
    }

    private static void later(Context c, Alarm a) {
        a.at = System.currentTimeMillis() + gap(c, a) * 60_000L;
        a.snoozed = true;
        update(c, a);
    }

    static void snooze(Context c, long id) {
        synchronized (Alarms.class) {
            Alarm a = find(c, id);
            if (a == null) add(c, System.currentTimeMillis() + snoozeMin(c) * 60_000L, "", 0);
            else later(c, a);
        }
        silence(c, id);
        UiBus.changed();
    }

    /** 1분 동안 안 껐을 때: 횟수가 남았으면 간격 뒤에 다시, 다 울렸으면 놓친 알람으로 남겨요 */
    static void timedOut(Context c, long id) {
        String label = null;
        synchronized (Alarms.class) {
            Alarm a = find(c, id);
            if (a != null && ++a.round < times(c, a)) later(c, a);
            else if (a != null) { label = a.label; settle(c, id); }
        }
        silence(c, id);
        if (label != null) missed(c, id, label, time(System.currentTimeMillis()), "까지 울리고 멈췄어요");
        UiBus.changed();
    }

    static String time(long ms) {
        return new SimpleDateFormat("a h:mm", Locale.KOREAN).format(new Date(ms));
    }

    /** 카드·기록에 보이는 말: "오늘 오후 5:30", "내일 오전 3:00", "1월 2일 오전 9:00" */
    public static String when(long ms) {
        java.util.Calendar m = java.util.Calendar.getInstance();
        m.set(java.util.Calendar.HOUR_OF_DAY, 0); m.set(java.util.Calendar.MINUTE, 0);
        m.set(java.util.Calendar.SECOND, 0); m.set(java.util.Calendar.MILLISECOND, 0);
        long dd = Math.floorDiv(ms - m.getTimeInMillis(), 86_400_000L);
        String day = dd == 0 ? "오늘" : dd == 1 ? "내일" : dd == 2 ? "모레"
                : new SimpleDateFormat("M월 d일", Locale.KOREAN).format(new Date(ms));
        return day + " " + time(ms);
    }

    /** "YYYY-MM-DD HH:mm" → ms (기기 시간대) */
    public static long parse(String s) {
        if (s == null) return 0;
        try {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).parse(s.trim()).getTime();
        } catch (Exception e) {
            return 0;
        }
    }
}
