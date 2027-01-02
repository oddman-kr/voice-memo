package kr.oddman.voicememo;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/** 앱이 닫혀 있을 때 15분마다 PC·가까운 사람이 보낸 것을 받아와요 */
public class SyncJob extends JobService {
    private static final int ID = 41, WIFI = 42;

    static void plan(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        if (!Sync.on(c)) { js.cancel(ID); js.cancel(WIFI); return; }
        Push.register(c);
        ComponentName me = new ComponentName(c, SyncJob.class);
        if (js.getPendingJob(ID) == null)
            js.schedule(new JobInfo.Builder(ID, me).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(15 * 60_000L).setPersisted(true).build());
    }

    /** 영상은 와이파이에서 올려요 */
    static void wifi(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js != null && js.getPendingJob(WIFI) == null)
            js.schedule(new JobInfo.Builder(WIFI, new ComponentName(c, SyncJob.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setPersisted(true).build());
    }

    @Override
    public boolean onStartJob(JobParameters p) {
        new Thread(() -> {
            try { Sync.now(getApplicationContext()); } finally { jobFinished(p, false); }
        }, "sync-job").start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) { return true; }
}
