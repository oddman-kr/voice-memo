package kr.oddman.voicememo;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 알람이 울릴 때 잠금 화면 위에 뜨는 화면. 소리는 AlarmService가 내고, 여기선 끄기·미루기만 */
public class AlarmActivity extends Activity {
    private long id;
    private static java.lang.ref.WeakReference<AlarmActivity> open;

    /** 알림에서 끄거나 저절로 멈추면 이 화면도 닫아요 */
    static void close(long id) {
        AlarmActivity a = open == null ? null : open.get();
        if (a != null && a.id == id) a.runOnUiThread(a::finish);
    }

    /** 화면이 떠 있는 채로 다른 알람이 울리면 그 알람으로 바꿔요. 안 그러면 '끄기'가 앞 알람만 꺼요 */
    static boolean switchTo(long id) {
        AlarmActivity a = open == null ? null : open.get();
        if (a == null || a.isFinishing() || a.isDestroyed() || !a.shown) return false;
        a.runOnUiThread(() -> { a.setIntent(Alarms.screen(a, id)); a.build(); });
        return true;
    }

    private boolean shown = false;

    /** 기다리는 알람 수가 바뀌었을 때 */
    static void redraw() {
        AlarmActivity a = open == null ? null : open.get();
        if (a != null && !a.isFinishing() && !a.isDestroyed()) a.runOnUiThread(a::build);
    }

    @Override
    protected void onPause() {
        super.onPause();
        shown = false;
    }

    @Override
    protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        build();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        open = new java.lang.ref.WeakReference<>(this);
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        shown = true;
        long now = id;
        getWindow().getDecorView().postDelayed(() -> AlarmService.calm(this, now), 400);
    }

    private void build() {
        id = getIntent().getLongExtra("id", 0);
        Alarms.Alarm a = Alarms.find(this, id);
        String label = a == null ? "" : a.label;
        int mins = a == null ? Alarms.snoozeMin(this) : Alarms.gap(this, a);

        float d = getResources().getDisplayMetrics().density;
        Typeface bold = font(R.font.pretendard_bold), med = font(R.font.pretendard_medium);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(0xFF15171C);
        root.setPadding((int) (28 * d), (int) (96 * d), (int) (28 * d), (int) (44 * d));

        ImageView cow = new ImageView(this);
        cow.setImageResource(R.drawable.ic_cow);
        root.addView(cow, new LinearLayout.LayoutParams((int) (96 * d), (int) (96 * d)));

        TextView t = new TextView(this);
        t.setText(Alarms.time(System.currentTimeMillis()));
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(60);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(bold);
        t.setPadding(0, (int) (24 * d), 0, 0);
        root.addView(t);

        TextView l = new TextView(this);
        l.setText(label.isEmpty() ? "음메 알람" : label);
        l.setTextColor(0xFFB0B8C1);
        l.setTextSize(24);
        l.setTypeface(med);
        l.setGravity(Gravity.CENTER);
        l.setPadding(0, (int) (10 * d), 0, 0);
        root.addView(l);

        LinearLayout gap = new LinearLayout(this);
        root.addView(gap, new LinearLayout.LayoutParams(1, 0, 1f));

        int times = a == null ? Alarms.defTimes(this) : Alarms.times(this, a), n = a == null ? 1 : a.round + 1;
        TextView info = new TextView(this);
        int more = AlarmService.waiting();
        info.setText(more > 0 ? "끄면 이어서 알람 " + more + "개가 더 울려요" : times == 0 ? "'끄기'를 누를 때까지 울려요"
                : n < times ? "그냥 두면 " + mins + "분 뒤에 다시 울려요 (" + times + "번 중 " + n + "번째)"
                : "마지막 알람이에요. 1분 뒤 저절로 멈춰요");
        info.setTextColor(0xFFB0B8C1);
        info.setTextSize(16);
        info.setTypeface(med);
        info.setGravity(Gravity.CENTER);
        info.setPadding(0, 0, 0, (int) (18 * d));
        root.addView(info);

        TextView off = button("알람 끄기", 0xFFFFB3C1, 0xFF1E1E24, bold, d);
        off.setTextSize(26);
        off.setOnClickListener(v -> { Alarms.off(this, id); if (AlarmService.ringing == 0) finish(); });
        LinearLayout.LayoutParams ol = lp(d, 0);
        ol.height = (int) (92 * d);
        root.addView(off, ol);

        TextView snooze = button(mins + "분 뒤에 다시 울리기", 0xFF343944, 0xFFFFFFFF, bold, d);
        snooze.setTextSize(20);
        snooze.setOnClickListener(v -> { Alarms.snooze(this, id); if (AlarmService.ringing == 0) finish(); });
        LinearLayout.LayoutParams zl = lp(d, 14);
        zl.height = (int) (72 * d);
        root.addView(snooze, zl);

        setContentView(root);
    }

    private Typeface font(int res) {
        try { return getResources().getFont(res); } catch (Exception e) { return Typeface.DEFAULT_BOLD; }
    }

    private TextView button(String text, int bg, int fg, Typeface tf, float d) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextColor(fg);
        b.setTextSize(18);
        b.setTypeface(tf);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(20 * d);
        b.setBackground(g);
        return b;
    }

    private LinearLayout.LayoutParams lp(float d, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, (int) (60 * d));
        p.topMargin = (int) (top * d);
        return p;
    }

    @Override
    public void onBackPressed() {
        // 뒤로 가기로는 안 꺼져요. 끄기나 미루기를 눌러야 해요.
    }
}
