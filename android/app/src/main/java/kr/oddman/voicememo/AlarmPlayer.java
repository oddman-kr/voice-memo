package kr.oddman.voicememo;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.VibrationEffect;
import android.os.Vibrator;

/** 알람 소리·진동을 직접 내요. 알람마다 크기를 다르게 하려고 폰의 알람 음량을 잠깐 바꿨다가 되돌려요 */
class AlarmPlayer {
    private static MediaPlayer mp;
    private static AudioFocusRequest focus;
    private static boolean active;

    private static final AudioAttributes ATTR = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("alarms", Context.MODE_PRIVATE); }

    /** 지금 폰의 알람 음량(%) */
    static int phoneVolume(Context c) {
        AudioManager am = c.getSystemService(AudioManager.class);
        int now = sp(c).getInt("prevVol", am.getStreamVolume(AudioManager.STREAM_ALARM));
        return Math.round(now * 100f / Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_ALARM)));
    }

    /** vol: 10~100(%), 0이면 폰 알람 음량 그대로 */
    static synchronized void play(Context ctx, Uri sound, int vol, boolean vibrate) {
        Context c = ctx.getApplicationContext();
        stop(c);
        active = true;
        AudioManager am = c.getSystemService(AudioManager.class);
        if (vol > 0) {
            try {
                int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
                sp(c).edit().putInt("prevVol", am.getStreamVolume(AudioManager.STREAM_ALARM)).commit();
                am.setStreamVolume(AudioManager.STREAM_ALARM, Math.max(1, Math.round(vol * max / 100f)), 0);
            } catch (Exception ignored) { }
        }
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(ATTR).build();
        try { am.requestAudioFocus(focus); } catch (Exception ignored) { }
        Uri[] tries = {sound, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_RINGTONE),
                RingtoneManager.getValidRingtoneUri(c)};
        for (Uri u : tries) if (u != null && open(c, u)) break; // 고른 소리가 지워졌어도 꼭 울리게
        if (vibrate || mp == null) {
            try {
                c.getSystemService(Vibrator.class).vibrate(
                        VibrationEffect.createWaveform(new long[]{0, 800, 600}, 0), ATTR);
            } catch (Exception ignored) { }
        }
    }

    private static boolean open(Context c, Uri u) {
        MediaPlayer p = new MediaPlayer();
        try {
            p.setAudioAttributes(ATTR);
            p.setDataSource(c, u);
            p.setLooping(true);
            p.prepare();
            p.start();
            mp = p;
            return true;
        } catch (Exception e) {
            p.release();
            return false;
        }
    }

    static synchronized void stop(Context ctx) {
        Context c = ctx.getApplicationContext();
        active = false;
        if (mp != null) {
            try { mp.stop(); } catch (Exception ignored) { }
            mp.release();
            mp = null;
        }
        try { c.getSystemService(Vibrator.class).cancel(); } catch (Exception ignored) { }
        AudioManager am = c.getSystemService(AudioManager.class);
        if (focus != null) {
            try { am.abandonAudioFocusRequest(focus); } catch (Exception ignored) { }
            focus = null;
        }
        restoreVolume(c);
    }

    private static void restoreVolume(Context c) {
        int prev = sp(c).getInt("prevVol", -1);
        if (prev < 0) return;
        try { c.getSystemService(AudioManager.class).setStreamVolume(AudioManager.STREAM_ALARM, prev, 0); } catch (Exception ignored) { }
        sp(c).edit().remove("prevVol").commit();
    }

    /** 울리던 중 앱이 강제로 꺼졌으면 남은 음량을 되돌려요 */
    static synchronized void recover(Context c) { if (!active) restoreVolume(c); }
}
