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

    public static String soundName(Context c) {
        try {
            android.media.Ringtone r = RingtoneManager.getRingtone(c, sound(c));
            if (r != null) return r.getTitle(c);
        } catch (Exception ignored) { }
        return "기본 알람 소리";
    }

    public static boolean vibrate(Context c) { return sp(c).getBoolean("vibrate", true); }
    public static void setVibrate(Context c, boolean on) { sp(c).edit().putBoolean("vibrate", on).apply(); }

    public static int snoozeMin(Context c) { return sp(c).getInt("snooze", 10); }
    public static void setSnoozeMin(Context c, int m) { sp(c).edit().putInt("snooze", m).apply(); }

    /** 소리·진동이 바뀌면 알림 채널을 새로 만들어야 해요 (안드로이드는 만든 채널의 소리를 못 바꿔요) */
    static String channelId(Context c) {
        return "alarm_" + Integer.toHexString((sound(c).toString() + vibrate(c)).hashCode());
    }

    public static class Alarm {
        public long id, at, memoId;
        public String label;
    }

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
                out.add(x);
            }
        } catch (Exception ignored) { }
        out.sort((p, q) -> Long.compare(p.at, q.at));
        return out;
    }

    private static synchronized void save(Context c, List<Alarm> l) {
        JSONArray a = new JSONArray();
        try {
            for (Alarm x : l) a.put(new JSONObject().put("id", x.id).put("at", x.at).put("memo", x.memoId).put("label", x.label));
        } catch (Exception ignored) { }
        sp(c).edit().putString("list", a.toString()).apply();
    }

    /** 예정된(아직 안 울린) 알람 */
    public static List<Alarm> upcoming(Context c) {
        List<Alarm> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Alarm a : list(c)) if (a.at > now - 60_000) out.add(a);
        return out;
    }

    public static Alarm add(Context c, long at, String label, long memoId) {
        List<Alarm> l = list(c);
        Alarm a = new Alarm();
        a.id = System.currentTimeMillis() % 1_000_000_000L + l.size();
        a.at = at;
        a.label = label == null ? "" : label;
        a.memoId = memoId;
        l.add(a);
        save(c, l);
        arm(c, a);
        return a;
    }

    public static void cancel(Context c, long id) {
        List<Alarm> l = list(c);
        l.removeIf(a -> a.id == id);
        save(c, l);
        AlarmManager am = c.getSystemService(AlarmManager.class);
        am.cancel(ringIntent(c, id));
        c.getSystemService(NotificationManager.class).cancel(notifId(id));
    }

    public static void cancelForMemo(Context c, long memoId) {
        for (Alarm a : list(c)) if (a.memoId == memoId) cancel(c, a.id);
    }

    /** 재부팅·업데이트 뒤 다시 등록, 지난 것은 정리 */
    public static void rearmAll(Context c) {
        List<Alarm> keep = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Alarm a : list(c)) {
            if (a.at > now) { keep.add(a); arm(c, a); }
        }
        save(c, keep);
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
        } catch (SecurityException ignored) { }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, a.at, pi);
    }

    private static Alarm find(Context c, long id) {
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

    /** 알람 시각: 계속 울리는 알림 + 잠금 화면 위 알람 화면 */
    static void ring(Context c, long id) {
        Alarm a = find(c, id);
        String label = a == null || a.label.isEmpty() ? "음메 알람" : a.label;
        String chId = channel(c);
        Intent full = new Intent(c, AlarmActivity.class).putExtra("id", id).putExtra("label", label)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        PendingIntent fullPi = PendingIntent.getActivity(c, notifId(id), full, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent off = PendingIntent.getBroadcast(c, notifId(id) + 1,
                new Intent(c, Alerts.class).setAction(ACT_OFF).putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent snooze = PendingIntent.getBroadcast(c, notifId(id) + 2,
                new Intent(c, Alerts.class).setAction(ACT_SNOOZE).putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(c, chId)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(label)
                .setContentText(time(System.currentTimeMillis()) + " 알람이에요")
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setFullScreenIntent(fullPi, true)
                .setContentIntent(fullPi)
                .setDeleteIntent(off)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, snoozeMin(c) + "분 뒤", snooze).build())
                .addAction(new Notification.Action.Builder(null, "끄기", off).build())
                .build();
        n.flags |= Notification.FLAG_INSISTENT; // 끌 때까지 계속 울려요
        try { c.getSystemService(NotificationManager.class).notify(notifId(id), n); } catch (SecurityException ignored) { }
    }

    static void off(Context c, long id) {
        c.getSystemService(NotificationManager.class).cancel(notifId(id));
        List<Alarm> l = list(c);
        l.removeIf(a -> a.id == id);
        save(c, l);
        UiBus.changed();
    }

    static void snooze(Context c, long id) {
        Alarm a = find(c, id);
        String label = a == null ? "" : a.label;
        long memo = a == null ? 0 : a.memoId;
        off(c, id);
        add(c, System.currentTimeMillis() + snoozeMin(c) * 60_000L, label, memo);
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
