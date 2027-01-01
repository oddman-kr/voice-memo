package kr.oddman.voicememo;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/** 아침 요약 알림 */
public class Brief {
    public static final String ACT_BRIEF = "kr.oddman.voicememo.BRIEF";

    private static PendingIntent pi(Context c) {
        Intent i = new Intent(c, Alerts.class).setAction(ACT_BRIEF);
        return PendingIntent.getBroadcast(c, 500, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    public static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent p = pi(c);
        if (!Prefs.briefOn(c)) { am.cancel(p); return; }
        int min = Prefs.briefMinutes(c);
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, min / 60);
        cal.set(Calendar.MINUTE, min % 60);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long now = System.currentTimeMillis();
        boolean sent = Prefs.sp(c).getString("briefSent", "").equals(today());
        // 폰이 조금 늦게 보낼 수 있어요. 막 지난 시각이고 오늘 아직 안 보냈으면 내일로 넘기지 않아요
        if (!sent && cal.getTimeInMillis() <= now && cal.getTimeInMillis() > now - 30 * 60_000L) cal.setTimeInMillis(now + 1_000);
        else if (cal.getTimeInMillis() <= now || sent && MainActivity.dayStart(cal.getTimeInMillis()) == MainActivity.dayStart(now)) cal.add(Calendar.DAY_OF_MONTH, 1);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), p);
    }

    private static String today() { return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(new java.util.Date()); }

    public static void fire(Context c) {
        Prefs.sp(c).edit().putString("briefSent", today()).commit();
        schedule(c);
        List<Db.Item> open = new ArrayList<>(Db.get(c).allOpen());
        int waiting = 0;
        for (Db.Memo m : Db.get(c).unfinished()) if ("waiting".equals(m.status)) waiting++;
        if (open.isEmpty() && waiting == 0) return;
        int overdue = 0, today = 0, money = 0;
        String moneyCat = Prefs.nameOfRole(c, "money");
        List<Db.Item> dated = new ArrayList<>();
        for (Db.Item it : open) {
            if (moneyCat != null && moneyCat.equals(it.category)) money++;
            if (it.due == null) continue;
            long d = daysOf(it.due);
            if (d < 0) overdue++;
            else if (d == 0) today++;
            if (d <= 1) dated.add(it);
        }
        Collections.sort(dated, (a, b) -> a.due.compareTo(b.due));

        StringBuilder head = new StringBuilder();
        if (overdue > 0) head.append("지난 것 ").append(overdue);
        if (today > 0) { if (head.length() > 0) head.append(" · "); head.append("오늘까지 ").append(today); }
        if (money > 0) { if (head.length() > 0) head.append(" · "); head.append("보낼 돈 ").append(money); }
        if (waiting > 0) { if (head.length() > 0) head.append(" · "); head.append("정리 대기 ").append(waiting); }
        if (head.length() == 0) head.append("기한 급한 건 없어요");

        StringBuilder body = new StringBuilder();
        List<Db.Item> show = dated.isEmpty() ? open : dated;
        for (int i = 0; i < Math.min(5, show.size()); i++) {
            Db.Item it = show.get(i);
            if (body.length() > 0) body.append('\n');
            body.append("• ").append(it.text);
            if (it.due != null) {
                long d = daysOf(it.due);
                body.append(d < 0 ? "  (" + (-d) + "일 지남)" : d == 0 ? "  (오늘)" : d == 1 ? "  (내일)" : "");
            }
        }

        if (waiting > 0) {
            if (body.length() > 0) body.append('\n');
            body.append("• 정리를 기다리는 녹음 ").append(waiting).append("개 · 앱을 열면 정리할 수 있어요");
        }
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("brief", "아침 요약", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open2 = PendingIntent.getActivity(c, 501, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(c, "brief")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle((open.isEmpty() ? "" : "오늘 남은 것 " + open.size() + "개 · ") + head)
                .setContentText(body.toString().replace('\n', ' '))
                .setStyle(new Notification.BigTextStyle().bigText(body.toString()))
                .setContentIntent(open2)
                .setAutoCancel(true)
                .build();
        try { nm.notify(500, n); } catch (SecurityException ignored) { }
    }

    static long daysOf(String due) {
        try {
            java.util.Date d = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).parse(due.substring(0, 10));
            return MainActivity.daysFromToday(d.getTime());
        } catch (Exception e) {
            return 99;
        }
    }
}
