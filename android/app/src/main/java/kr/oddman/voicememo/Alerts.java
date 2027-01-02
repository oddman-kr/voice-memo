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
        else if (Sync.ACT_SEND.equals(a) || Sync.ACT_DROP.equals(a)) Sync.answer(c, i.getStringExtra("id"), Sync.ACT_SEND.equals(a));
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
