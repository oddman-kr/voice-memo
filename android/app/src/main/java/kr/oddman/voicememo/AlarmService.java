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

    /** 같은 때 울릴 다른 알람들. 앞 알람을 끄면 바로 이어서 울려요 */
    private static final java.util.ArrayDeque<Long> QUEUE = new java.util.ArrayDeque<>();
    private static AlarmService self;
    private int lastStart = 0;

    static boolean holds(long id) { synchronized (QUEUE) { return id != 0 && (ringing == id || QUEUE.contains(id)); } }

    static int waiting() { synchronized (QUEUE) { return QUEUE.size(); } }

    /** 알람 하나를 끝내요. 기다리는 알람이 있으면 이어서 울리고, 없으면 멈춰요 (메인 스레드) */
    static void finish(android.content.Context c, long id) {
        synchronized (QUEUE) { QUEUE.remove(id); }
        if (ringing != id || self == null) {
            if (ringing == id) ringing = 0;
            if (ringing == 0) AlarmActivity.close(id);
            return;
        }
        Long next;
        do { synchronized (QUEUE) { next = QUEUE.poll(); } } while (next != null && Alarms.find(c, next) == null);
        if (next == null) self.halt(); else self.begin(next);
    }

    private void halt() {
        long id = ringing;
        quiet();
        AlarmActivity.close(id);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelfResult(lastStart); // 막 도착한 다음 알람이 있으면 멈추지 않아요
    }

    private void quiet() {
        h.removeCallbacksAndMessages(null);
        AlarmPlayer.stop(this);
        ringing = 0;
        if (wake != null && wake.isHeld()) wake.release();
    }

    private boolean front(long id) {
        Alarms.Alarm a = Alarms.find(this, id);
        if (a == null) a = Alarms.blank(id);
        try {
            android.app.Notification n = Alarms.ringNotification(this, a, Alarms.silentChannel(this));
            if (Build.VERSION.SDK_INT >= 34) startForeground(Alarms.notifId(id), n, 1024 /* systemExempted: 알람 앱용 */);
            else startForeground(Alarms.notifId(id), n);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        lastStart = startId;
        self = this;
        long id = i == null ? 0 : i.getLongExtra("id", 0);
        if (id == 0) { stopSelf(); return START_NOT_STICKY; }
        if (ringing != 0 && ringing != id) { // 울리는 중에 다른 알람: 줄 세워 두고 차례로
            synchronized (QUEUE) { if (!QUEUE.contains(id)) QUEUE.add(id); }
            front(ringing);
            AlarmActivity.redraw();
            return START_REDELIVER_INTENT;
        }
        begin(id);
        return START_REDELIVER_INTENT;
    }

    private void begin(long id) {
        Alarms.Alarm a = Alarms.find(this, id);
        if (a == null) a = Alarms.blank(id);
        if (!front(id)) {
            Alarms.ringByNotification(this, a);
            quiet();
            stopSelf();
            return;
        }
        ringing = id;
        // 폰을 쓰는 중이면 시스템은 작은 알림만 띄워요. 끄는 법을 바로 알 수 있게 알람 화면을 직접 열어요
        if (!AlarmActivity.switchTo(id)) try { startActivity(Alarms.screen(this, id)); } catch (Exception ignored) { }
        h.removeCallbacksAndMessages(null);
        if (wake == null) {
            wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "eumme:alarm");
            wake.setReferenceCounted(false);
        }
        wake.acquire(60 * 60_000L);
        AlarmPlayer.play(this, Alarms.sound(this, a), Alarms.vol(this, a), Alarms.vibrate(this, a));
        if (Alarms.times(this, a) > 0) h.postDelayed(() -> Alarms.timedOut(this, id), RING_MS);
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
        long id = ringing;
        quiet();
        AlarmActivity.close(id);
        if (self == this) self = null;
        super.onDestroy();
    }
}
