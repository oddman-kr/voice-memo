package kr.oddman.voicememo;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class RecordActivity extends Activity {
    public static final String EXTRA_TOGGLE = "toggle";
    public static final String EXTRA_MODE = "mode";

    private final Handler h = new Handler(Looper.getMainLooper());
    private static final int INK = 0xFF1E1E24;
    private TextView timer, title, hint, bubble;
    private CowView cow;
    private WaveView wave;
    private float peak = 0f;
    private int beat = 0;
    private boolean sawRecording = false;
    private boolean wantMeeting = false;
    private boolean cancelArmed = false;
    private long openedAt;
    private Typeface fM, fS, fB;

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (RecordService.recording) {
                if (!sawRecording) { sawRecording = true; applyMode(RecordService.meeting); }
                long s = (System.currentTimeMillis() - RecordService.startedAt) / 1000;
                long left = RecordService.maxMs() / 1000 - s;
                timer.setText(s >= 3600
                        ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
                        : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60));
                timer.setTextColor(left <= 15 ? 0xFFC2264B : INK);
            } else if (sawRecording || System.currentTimeMillis() - openedAt > 4000) {
                finish();
                return;
            }
            h.postDelayed(this, 250);
        }
    };

    /** 마이크 소리 크기를 젖소와 파형에 나눠 줘요 */
    private final Runnable listen = new Runnable() {
        @Override
        public void run() {
            float v = RecordService.level();
            cow.setLevel(v);
            peak = Math.max(peak, v);
            if (RecordService.recording && ++beat % 2 == 0) { wave.push(peak); peak = 0f; }
            h.postDelayed(this, 60);
        }
    };

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true);
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        fB = getResources().getFont(R.font.pretendard_bold);
        fM = getResources().getFont(R.font.pretendard_medium);
        fS = getResources().getFont(R.font.pretendard_semibold);
        openedAt = System.currentTimeMillis();
        wantMeeting = "meeting".equals(getIntent().getStringExtra(EXTRA_MODE));

        if (b != null && b.getBoolean("begun") && !RecordService.recording) { finish(); return; } // 녹음이 끝난 뒤 화면만 되살아난 경우
        // 화면이 다시 만들어진 것(회전 등)을 '한 번 더 누름'으로 여기지 않게 b == null 일 때만
        if (b == null && RecordService.recording && isToggle(getIntent())) {
            send(RecordService.ACT_STOP);
            finish();
            return;
        }
        buildUi();
        if (RecordService.recording) {
            applyMode(RecordService.meeting);
            h.post(tick);
            return;
        }
        applyMode(wantMeeting);
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !Prefs.sp(this).getBoolean("askedNotif", false)) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
            Prefs.sp(this).edit().putBoolean("askedNotif", true).apply();
        }
        if (need.isEmpty()) begin();
        else requestPermissions(need.toArray(new String[0]), 1);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            begin();
        } else {
            Toast.makeText(this, "마이크 권한을 허용해야 녹음할 수 있어요", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (RecordService.recording && isToggle(i)) {
            send(RecordService.ACT_STOP);
            finish();
        }
    }

    /** 위젯·빠른 설정·측면 버튼 아이콘은 한 번 더 누르면 저장 */
    private static boolean isToggle(Intent i) {
        if (i.getBooleanExtra(EXTRA_TOGGLE, false)) return true;
        return i.getComponent() != null && i.getComponent().getClassName().endsWith("QuickRecord");
    }

    private boolean begun = false;

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("begun", begun || RecordService.recording);
    }

    private void begin() {
        begun = true;
        openedAt = System.currentTimeMillis();
        Intent i = new Intent(this, RecordService.class)
                .setAction(RecordService.ACT_START)
                .putExtra(RecordService.EXTRA_MEETING, wantMeeting);
        startForegroundService(i);
        h.post(tick);
    }

    private void send(String action) {
        startService(new Intent(this, RecordService.class).setAction(action));
    }

    private TextView text(String s, float sp, int color, Typeface f) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(f);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        return t;
    }

    private void applyMode(boolean meeting) {
        title.setText(meeting ? "● 회의 녹음 중" : "● 녹음 중");
        bubble.setText("음메~ 듣고 있어요");
        hint.setText(meeting ? "휴대폰을 테이블 가운데에 두세요\n화면이 꺼져도 계속 녹음돼요"
                : "살 것, 할 일, 보낼 돈, 알람\n편하게 말해 주세요 (최대 3분)");
    }

    private TextView button(String s, int bg, boolean line, float sp) {
        TextView t = text(s, sp, INK, fB);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(dp(22));
        if (line) g.setStroke(dp(4), INK);
        t.setBackground(g);
        t.setClickable(true);
        return t;
    }

    @SuppressWarnings("deprecation")
    private void buildUi() {
        getWindow().setStatusBarColor(Color.WHITE);
        getWindow().setNavigationBarColor(Color.WHITE);

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.WHITE);
        frame.setFitsSystemWindows(true);
        ImageView art = new ImageView(this);
        art.setImageResource(R.drawable.art_rec);
        art.setScaleType(ImageView.ScaleType.FIT_XY);
        frame.addView(art, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(20), dp(24), dp(20), dp(24));
        frame.addView(root, new FrameLayout.LayoutParams(-1, -1));

        title = text("", 16, 0xFFC2264B, fB);
        root.addView(title);

        timer = text("0:00", 60, INK, fB);
        timer.setFontFeatureSettings("tnum");
        timer.setPadding(0, dp(6), 0, dp(12));
        root.addView(timer);

        bubble = text("", 19, Color.WHITE, fS);
        GradientDrawable bb = new GradientDrawable();
        bb.setColor(INK);
        bb.setCornerRadius(dp(24));
        bubble.setBackground(bb);
        bubble.setPadding(dp(22), dp(14), dp(22), dp(14));
        root.addView(bubble, new LinearLayout.LayoutParams(-2, -2));
        ImageView tail = new ImageView(this);
        tail.setImageResource(R.drawable.art_tail);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(dp(24), dp(14));
        tl.topMargin = -dp(1);
        root.addView(tail, tl);

        cow = new CowView(this);
        cow.setContentDescription("듣고 있는 젖소");
        root.addView(cow, new LinearLayout.LayoutParams(-1, 0, 1));

        wave = new WaveView(this);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-1, dp(64));
        wl.leftMargin = dp(20); wl.rightMargin = dp(20); wl.topMargin = dp(6);
        root.addView(wave, wl);

        hint = text("", 17, INK, fM);
        hint.setLineSpacing(dp(5), 1f);
        hint.setPadding(0, dp(16), 0, dp(24));
        root.addView(hint);

        LinearLayout btns = new LinearLayout(this);
        TextView cancel = button("취소", 0xFFEFEFF2, false, 18);
        cancel.setOnClickListener(v -> {
            if (RecordService.meeting && !cancelArmed) {
                cancelArmed = true;
                cancel.setText("정말요?");
                h.postDelayed(() -> { cancelArmed = false; cancel.setText("취소"); }, 3000);
                return;
            }
            send(RecordService.ACT_CANCEL);
            finish();
        });
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(dp(104), dp(64));
        cl.rightMargin = dp(10);
        btns.addView(cancel, cl);
        TextView done = button("다 말했어요", 0xFFFFB3C1, true, 20);
        done.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            send(RecordService.ACT_STOP);
            finish();
        });
        btns.addView(done, new LinearLayout.LayoutParams(0, dp(64), 1));
        root.addView(btns, new LinearLayout.LayoutParams(-1, -2));

        setContentView(frame);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getDecorView().getWindowInsetsController();
            int f = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if (c != null) c.setSystemBarsAppearance(f, f);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        h.post(listen);
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
