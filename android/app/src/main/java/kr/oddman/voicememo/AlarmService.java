package kr.oddman.voicememo;

import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/** 알람이 울리는 동안만 도는 서비스. 정한 횟수가 있으면 1분씩 울리고 쉬어요 */
public class AlarmService extends Service {
    static final long RING_MS = 60_000L;
    /** 지금 울리는 알람. 없으면 0 */
    static volatile long ringing = 0;

    private final Handler h = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wake;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        long id = i == null ? 0 : i.getLongExtra("id", 0);
        if (id == 0) { stopSelf(); return START_NOT_STICKY; }
        long before = ringing;
        Alarms.Alarm a = Alarms.find(this, id);
        if (a == null) a = Alarms.blank(id);
        try {
            android.app.Notification n = Alarms.ringNotification(this, a, Alarms.silentChannel(this));
            if (Build.VERSION.SDK_INT >= 34) startForeground(Alarms.notifId(id), n, 1024 /* systemExempted: 알람 앱용 */);
            else startForeground(Alarms.notifId(id), n);
        } catch (Exception e) {
            Alarms.ringByNotification(this, a);
            stopSelf();
            return START_NOT_STICKY;
        }
        ringing = id;
        // 폰을 쓰는 중이면 시스템은 작은 알림만 띄워요. 끄는 법을 바로 알 수 있게 알람 화면을 직접 열어요
        try { startActivity(Alarms.screen(this, id)); } catch (Exception ignored) { }
        h.removeCallbacksAndMessages(null);
        AlarmActivity.switchTo(id);
        if (before != 0 && before != id) Alarms.again(this, before); // 울리는 중에 다른 알람: 앞 것은 잠시 뒤 다시
        if (wake == null) {
            wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "eumme:alarm");
            wake.setReferenceCounted(false);
        }
        wake.acquire(60 * 60_000L);
        AlarmPlayer.play(this, Alarms.sound(this, a), Alarms.vol(this, a), Alarms.vibrate(this, a));
        final long rid = id;
        if (Alarms.times(this, a) > 0) h.postDelayed(() -> Alarms.timedOut(this, rid), RING_MS);
        return START_REDELIVER_INTENT;
    }

    static void calm(android.content.Context c, long id) {
        if (ringing != id) return;
        Alarms.Alarm a = Alarms.find(c, id);
        if (a == null) a = Alarms.blank(id);
        try {
            c.getSystemService(android.app.NotificationManager.class)
                    .notify(Alarms.notifId(id), Alarms.ringNotification(c, a, Alarms.calmChannel(c)));
        } catch (Exception ignored) { }
    }

    @Override
    public void onDestroy() {
        h.removeCallbacksAndMessages(null);
        AlarmPlayer.stop(this);
        long id = ringing;
        ringing = 0;
        if (wake != null && wake.isHeld()) wake.release();
        AlarmActivity.close(id);
        super.onDestroy();
    }
}
