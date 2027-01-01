package kr.oddman.voicememo;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

public class UiBus {
    public static volatile Runnable listener;
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final long GAP = 500;
    private static long last = 0;
    private static boolean queued = false;

    /** 화면 새로 그리기. 메모를 여러 개 정리할 때는 0.5초에 한 번으로 모아요 */
    public static void changed() {
        synchronized (H) {
            if (queued) return;
            queued = true;
            H.postDelayed(UiBus::run, Math.max(0, last + GAP - SystemClock.uptimeMillis()));
        }
    }

    private static void run() {
        synchronized (H) { queued = false; last = SystemClock.uptimeMillis(); }
        Runnable r = listener;
        if (r != null) r.run();
    }
}
