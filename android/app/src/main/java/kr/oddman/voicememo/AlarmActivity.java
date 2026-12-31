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
    static void switchTo(long id) {
        AlarmActivity a = open == null ? null : open.get();
        if (a == null || a.id == id || a.isFinishing() || a.isDestroyed()) return;
        a.runOnUiThread(() -> { a.setIntent(Alarms.screen(a, id)); a.build(); });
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
        root.setPadding((int) (28 * d), (int) (120 * d), (int) (28 * d), (int) (56 * d));

        ImageView cow = new ImageView(this);
        cow.setImageResource(R.drawable.ic_cow);
        root.addView(cow, new LinearLayout.LayoutParams((int) (96 * d), (int) (96 * d)));

        TextView t = new TextView(this);
        t.setText(Alarms.time(System.currentTimeMillis()));
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(56);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(bold);
        t.setPadding(0, (int) (24 * d), 0, 0);
        root.addView(t);

        TextView l = new TextView(this);
        l.setText(label.isEmpty() ? "음메 알람" : label);
        l.setTextColor(0xFFB0B8C1);
        l.setTextSize(20);
        l.setTypeface(med);
        l.setGravity(Gravity.CENTER);
        l.setPadding(0, (int) (10 * d), 0, 0);
        root.addView(l);

        LinearLayout gap = new LinearLayout(this);
        root.addView(gap, new LinearLayout.LayoutParams(1, 0, 1f));

        TextView snooze = button(mins + "분 뒤에 다시", 0xFF2A2E36, 0xFFFFFFFF, med, d);
        snooze.setOnClickListener(v -> { Alarms.snooze(this, id); finish(); });
        root.addView(snooze, lp(d, 0));

        TextView off = button("끄기", 0xFFFFFFFF, 0xFF15171C, bold, d);
        off.setOnClickListener(v -> { Alarms.off(this, id); finish(); });
        root.addView(off, lp(d, 12));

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
