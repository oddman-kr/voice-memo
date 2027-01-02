package kr.oddman.voicememo;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 장소 알림, 아침 요약, 음메 알람, 재부팅 후 다시 등록 */
public class Alerts extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (Places.ACT_NEAR.equals(a)) Places.onNear(c, i);
        else if (Sync.ACT_SEND.equals(a) || Sync.ACT_DROP.equals(a) || Sync.ACT_CHECK.equals(a)) {
            PendingResult pr = goAsync(); // 앱이 닫혀 있어도 다 보낼 때까지 살아 있게
            Context app = c.getApplicationContext();
            new Thread(() -> {
                try {
                    String id = i.getStringExtra("id");
                    if (Sync.ACT_CHECK.equals(a)) Sync.check(app, id);
                    else { Sync.answer(app, id, Sync.ACT_SEND.equals(a)); if (Sync.ACT_SEND.equals(a)) Sync.now(app); }
                } finally { pr.finish(); }
            }, "post").start();
        }
        else if (Brief.ACT_BRIEF.equals(a)) Brief.fire(c);
        else if (Alarms.ACT_RING.equals(a)) Alarms.ring(c, i.getLongExtra("id", 0));
        else if (Alarms.ACT_OFF.equals(a)) Alarms.off(c, i.getLongExtra("id", 0));
        else if (Alarms.ACT_SNOOZE.equals(a)) Alarms.snooze(c, i.getLongExtra("id", 0));
        else {
            Alarms.rearmAll(c);
            Brief.schedule(c);
            Places.registerAll(c);
            SyncJob.plan(c);
        }
    }
}
