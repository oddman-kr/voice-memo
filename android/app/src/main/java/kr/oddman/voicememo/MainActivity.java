package kr.oddman.voicememo;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    static final int REQ_ALARM_SOUND = 731;
    private FrameLayout frame;
    // 체크: 첫 번째 누름은 '완료할까요?' 표시, 두 번째에 완료 (실수 방지)
    private long pendingId = -1;
    private boolean pendingFresh = false;
    final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable pendingClear = () -> { pendingId = -1; refresh(); };
    private View snack;
    static final int HOME = 0, CAT = 1, HIST = 2;
    static final int REQ_CAL = 7, REQ_LOC = 8, REQ_BG = 9;
    static final Pattern PHONE = Pattern.compile("(?<![\\d-])0\\d{1,2}-?\\d{3,4}-?\\d{4}(?![\\d-])");
    private String pendingPlaceCat = null;

    static final int BG = 0xFFF2F3F5, WHITE = 0xFFFFFFFF, T1 = 0xFF191F28, T2 = 0xFF4E5968, T3 = 0xFF8B95A1,
            T4 = 0xFFB0B8C1, DIV = 0xFFF2F3F5, NAVLINE = 0xFFEEF0F2, CHECK = 0xFFD1D6DB,
            RED = 0xFFF04452, ORANGE = 0xFFFF8A00, AMBER_BG = 0xFFFFF6E5, AMBER_T = 0xFF8A5A00;
    static final int[][] EXTRA = {{0xFF3182F6, 0xFFE8F3FF}, {0xFFD99A00, 0xFFFFF6E0}, {0xFF0098B3, 0xFFE3F6FA}, {0xFF8B5E3C, 0xFFF5EEE8}};

    private int screen = HOME;
    private String catName = null;
    private LinearLayout list, navHome, navHist;
    private View statusBg;
    private int insetTop = 0, insetBottom = 0;
    /** 홈에서 고른 분류 칩. null이면 전체 */
    private String homeCat = null;
    private boolean homeRows = false;
    static final int INK = 0xFF1E1E24, PINK = 0xFFFFB3C1, SUB = 0xFF5F6470;
    private final Together together = new Together(this);
    private ScrollView scroll;
    private MediaPlayer player;
    private long playingMemo = -1;
    private Typeface fR, fM, fS, fB;

    // ---------- 도구 ----------

    /** 화면 크기 설정: 작게·보통·크게. 글씨와 간격이 같이 바뀌어요 */
    static final float[] SIZES = {0.8f, 0.9f, 1.15f};
    static final String[] SIZE_NAMES = {"작게", "보통", "크게"};
    private float k = SIZES[1];
    private static boolean reopenSettings = false;
    private static String keyDraft;

    private int sizeIdx() { return Math.max(0, Math.min(2, getSharedPreferences("ui", MODE_PRIVATE).getInt("size", 1))); }

    int dp(float v) { return Math.round(v * k * getResources().getDisplayMetrics().density); }

    /** 손가락으로 누르는 곳은 '작게'여도 44dp보다 작아지지 않게 */
    int touch(float v) { return Math.max(dp(v), Math.round(44 * getResources().getDisplayMetrics().density)); }

    private float fs(float sp) { return Math.max(Math.min(sp, 12), sp * k); }

    /** w: 0=보통 1=중간 2=약간굵게 3=굵게 */
    TextView tv(String s, float sp, int color, int w) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(fs(sp));
        t.setTextColor(color);
        t.setTypeface(w == 3 ? fB : w == 2 ? fS : w == 1 ? fM : fR);
        t.setLetterSpacing(-0.01f);
        t.setIncludeFontPadding(false);
        return t;
    }

    GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    private GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1); }

    private View iconBox(int res, int fg, int bg, int box, int icon, float r) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(r < 0 ? oval(bg) : round(bg, r));
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        iv.setColorFilter(fg);
        f.addView(iv, new FrameLayout.LayoutParams(dp(icon), dp(icon), Gravity.CENTER));
        f.setLayoutParams(lp(dp(box), dp(box)));
        return f;
    }

    private LinearLayout group() {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setBackground(round(WHITE, 20));
        LinearLayout.LayoutParams l = lp(-1, -2);
        l.bottomMargin = dp(12);
        g.setLayoutParams(l);
        return g;
    }

    private View divider(int leftDp) {
        View v = new View(this);
        v.setBackgroundColor(DIV);
        LinearLayout.LayoutParams l = lp(-1, dp(1));
        l.leftMargin = dp(leftDp);
        v.setLayoutParams(l);
        return v;
    }

    private TextView section(String s) {
        TextView t = tv(s, 14, T3, 2);
        t.setPadding(dp(6), dp(14), 0, dp(10));
        return t;
    }

    // ---------- 카테고리 색과 아이콘 ----------

    int[] catColors(String cat) {
        Prefs.Cat c = Prefs.cat(this, cat);
        if (c != null) return Prefs.PALETTE[Math.max(0, c.color) % Prefs.PALETTE.length];
        List<String> cats = allCats();
        return EXTRA[Math.max(0, cats.indexOf(cat)) % EXTRA.length];
    }

    int catIcon(String cat) {
        Prefs.Cat c = Prefs.cat(this, cat);
        return iconRes(c == null ? "label" : c.icon);
    }

    static int iconRes(String key) {
        switch (key) {
            case "task": return R.drawable.ic_task;
            case "send": return R.drawable.ic_send;
            case "cart": return R.drawable.ic_cart;
            case "basket": return R.drawable.ic_basket;
            case "place": return R.drawable.ic_place;
            case "person": return R.drawable.ic_person;
            case "event": return R.drawable.ic_event;
            case "bell": return R.drawable.ic_bell;
            case "phone": return R.drawable.ic_phone;
            case "more": return R.drawable.ic_more;
        }
        return R.drawable.ic_label;
    }

    private List<String> allCats() {
        List<String> cats = new ArrayList<>(Prefs.cats(this));
        for (String c : Db.get(this).usedCategories()) if (!cats.contains(c)) cats.add(cats.size() - 1, c);
        return cats;
    }

    // ---------- 시간 ----------

    static long dayStart(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static long daysFromToday(long ms) {
        return Math.round((dayStart(ms) - dayStart(System.currentTimeMillis())) / 86_400_000.0);
    }

    static String dayName(long ms) {
        long d = daysFromToday(ms);
        if (d == 0) return "오늘";
        if (d == -1) return "어제";
        return new SimpleDateFormat("M월 d일 (E)", Locale.KOREAN).format(new Date(ms));
    }

    static String clock(long ms) { return new SimpleDateFormat("a h:mm", Locale.KOREAN).format(new Date(ms)); }

    static String when(long ms) {
        long diff = System.currentTimeMillis() - ms;
        if (diff < 60_000) return "방금";
        if (diff < 3_600_000) return (diff / 60_000) + "분 전";
        long d = daysFromToday(ms);
        if (d == 0) return "오늘 " + clock(ms);
        if (d == -1) return "어제 " + clock(ms);
        return new SimpleDateFormat("M월 d일", Locale.KOREAN).format(new Date(ms));
    }

    static String dur(long ms) {
        long s = Math.max(1, Math.round(ms / 1000.0));
        if (s >= 3600) return String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    /** 기한 → {글자, 색} */
    static Object[] dueLabel(String due) {
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(due.substring(0, 10));
            long days = daysFromToday(d.getTime());
            String time = "";
            if (due.length() >= 16) {
                Date t = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).parse(due.substring(0, 16));
                time = " " + clock(t.getTime());
            }
            if (days < 0) return new Object[]{(-days) + "일 지남", RED};
            if (days == 0) return new Object[]{"오늘" + time + "까지", ORANGE};
            if (days == 1) return new Object[]{"내일" + time + "까지", T2};
            return new Object[]{new SimpleDateFormat("M월 d일 (E)", Locale.KOREAN).format(d) + time + "까지", T3};
        } catch (Exception e) {
            return new Object[]{due, T3};
        }
    }

    // ---------- 화면 뼈대 ----------

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        k = SIZES[sizeIdx()];
        fR = getResources().getFont(R.font.pretendard_regular);
        fM = getResources().getFont(R.font.pretendard_medium);
        fS = getResources().getFont(R.font.pretendard_semibold);
        fB = getResources().getFont(R.font.pretendard_bold);
        if (b != null) {
            screen = b.getInt("screen", HOME);
            catName = b.getString("cat");
            homeCat = b.getString("homeCat");
            pickMemo = b.getLong("pickMemo");
            pickItem = b.getLong("pickItem");
            camPath = b.getString("camPath");
        }

        Window w = getWindow();
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);

        frame = new FrameLayout(this);
        frame.setBackgroundColor(BG);

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipToPadding(false);
        list.setClipChildren(false);
        scroll.addView(list);
        frame.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        statusBg = new View(this);
        frame.addView(statusBg, new FrameLayout.LayoutParams(-1, 0, Gravity.TOP));

        // 떠 있는 아래 메뉴
        LinearLayout nav = new LinearLayout(this);
        nav.setBackground(round(WHITE, 30));
        nav.setElevation(dp(8));
        nav.setClickable(true);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        navHome = navItem(R.drawable.ic_list, "정리", () -> go(HOME, null));
        navHist = navItem(R.drawable.ic_history, "기록", () -> go(HIST, null));
        nav.addView(navHome, new LinearLayout.LayoutParams(0, -1, 1));
        View say = new View(this); // 젖소 버튼은 메뉴 안에 쏙 들어가고, 누르는 자리는 넓게
        say.setContentDescription("눌러서 말하기");
        say.setOnClickListener(v -> startActivity(new Intent(this, RecordActivity.class)));
        nav.addView(say, new LinearLayout.LayoutParams(dp(96), -1));
        nav.addView(navHist, new LinearLayout.LayoutParams(0, -1, 1));
        FrameLayout.LayoutParams nl = new FrameLayout.LayoutParams(-1, dp(60), Gravity.BOTTOM);
        nl.leftMargin = dp(16); nl.rightMargin = dp(16);
        frame.addView(nav, nl);

        // 뿔 달린 녹음 버튼
        ImageView horns = new ImageView(this);
        horns.setImageResource(R.drawable.art_horns);
        horns.setElevation(dp(9));
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(dp(52), dp(32), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        frame.addView(horns, hl);
        FrameLayout mic = new FrameLayout(this);
        GradientDrawable mg = oval(PINK);
        mg.setStroke(dp(2.5f), INK);
        mic.setBackground(mg);
        mic.setElevation(dp(10));
        mic.setOutlineProvider(null);
        ImageView mi = new ImageView(this);
        mi.setImageResource(R.drawable.ic_mic);
        mi.setColorFilter(INK);
        mic.addView(mi, new FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER));
        FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        frame.addView(mic, ml);

        Runnable place = () -> {
            FrameLayout.LayoutParams sl = (FrameLayout.LayoutParams) statusBg.getLayoutParams();
            sl.height = insetTop;
            statusBg.setLayoutParams(sl);
            nl.bottomMargin = insetBottom + dp(14);
            hl.bottomMargin = insetBottom + dp(14 + 26);
            ml.bottomMargin = insetBottom + dp(14 + 3);
            nav.setLayoutParams(nl);
            horns.setLayoutParams(hl);
            mic.setLayoutParams(ml);
            list.setPadding(dp(16), insetTop + dp(20), dp(16), insetBottom + dp(100));
        };
        place.run();
        frame.setOnApplyWindowInsetsListener((v, in) -> {
            insetTop = in.getSystemWindowInsetTop();
            insetBottom = in.getSystemWindowInsetBottom();
            place.run();
            return in;
        });

        setContentView(frame);
        lightBars();
        if (b == null) handleIntent(getIntent()); // 되살아난 화면이면 위젯 동작을 되풀이하지 않아요
        else if (b.getLong("writing", -1) >= 0) {
            long wid = b.getLong("writing");
            frame.post(() -> { if (!isFinishing()) textMemoSheet(wid == 0 ? null : Db.get(this).memo(wid)); });
        }
        noteFirst = b == null ? null : b.getString("noteFirst");
        scroll.getViewTreeObserver().addOnScrollChangedListener(this::loadMore);
        long nid = b == null ? 0 : b.getLong("note", 0);
        if (reopenSettings) {
            reopenSettings = false;
            frame.post(() -> { if (!isFinishing()) openSettings(); });
        }
        if (nid > 0) frame.post(() -> { if (!isFinishing()) noteScreen(nid); });
    }

    @SuppressWarnings("deprecation")
    private void lightBars() {
        Window w = getWindow();
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController c = w.getDecorView().getWindowInsetsController();
                if (c != null) {
                    int f = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    c.setSystemBarsAppearance(f, f);
                }
            } else {
                w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            }
        } catch (Exception ignored) { }
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handleIntent(i);
    }

    private void handleIntent(Intent i) {
        String cat = i == null ? null : i.getStringExtra("cat");
        if (cat != null) { screen = CAT; catName = cat; i.removeExtra("cat"); }
        Uri u = i == null || !Intent.ACTION_VIEW.equals(i.getAction()) ? null : i.getData();
        if (u != null && "eumme".equals(u.getScheme()) && "invite".equals(u.getHost()) && u.getLastPathSegment() != null) {
            String code = u.getLastPathSegment();
            i.setData(null);
            frame.post(() -> { if (!isFinishing()) together.accept(code); });
        }
        if (i != null && i.getBooleanExtra("write", false)) {
            i.removeExtra("write");
            frame.post(() -> { if (!isFinishing()) textMemoSheet(null); });
        }
    }

    private LinearLayout navItem(int icon, String label, Runnable onClick) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        l.addView(iv, lp(dp(24), dp(24)));
        TextView t = tv(label, 14, SUB, 2);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(4), 0, 0);
        l.addView(t, lp(-1, -2));
        l.setOnClickListener(v -> onClick.run());
        return l;
    }

    private void paintNav(LinearLayout item, boolean on) {
        ((ImageView) item.getChildAt(0)).setColorFilter(on ? INK : SUB);
        ((TextView) item.getChildAt(1)).setTextColor(on ? INK : SUB);
        ((TextView) item.getChildAt(1)).setTypeface(on ? fB : fM);
    }

    private void go(int s, String cat) {
        screen = s;
        catName = cat;
        stopPlayer();
        refresh();
        shown = PAGE;
        scroll.scrollTo(0, 0);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (screen == CAT) go(HOME, null);
        else if (screen == HIST) go(HOME, null);
        else super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("screen", screen);
        out.putString("cat", catName);
        out.putString("homeCat", homeCat);
        out.putLong("pickMemo", pickMemo);
        out.putLong("pickItem", pickItem);
        out.putString("camPath", camPath);
        out.putLong("writing", writing);
        out.putString("noteFirst", noteId == 0 ? null : noteFirst);
        out.putLong("note", noteId);
    }

    @Override
    protected void onResume() {
        super.onResume();
        UiBus.listener = this::refresh;
        if (!Prefs.key(this).isEmpty()) {
            List<Db.Memo> late = Db.get(this).unfinished();
            late.removeIf(m -> !("pending".equals(m.status) || "nokey".equals(m.status) || "waiting".equals(m.status) || Classifier.retryable(m)));
            Classifier.enqueueAll(this, late);
        }
        Ads.init(this);
        MemoWidget.updateAll(this);
        Brief.schedule(this);
        Places.registerAll(this);
        AlarmPlayer.recover(this);
        Cal.fill(this, null);
        new Thread(() -> Alarms.rearmAll(getApplicationContext()), "rearm").start(); // 강제 종료 뒤에는 폰이 예약을 지워요
        // 알림이 꺼져 있어 알람 화면이 못 떴어도, 앱을 열면 끌 수 있게
        SyncJob.plan(this);
        ui.removeCallbacks(poll);
        poll.run();
        if (AlarmService.ringing != 0) startActivity(Alarms.screen(this, AlarmService.ringing));
        refresh();
    }

    /** 앱을 보고 있는 동안에는 PC에서 고친 것이 금방 보이게 */
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!Sync.on(MainActivity.this)) return;
            Att.IO.execute(() -> Sync.now(MainActivity.this));
            ui.postDelayed(this, 15_000);
        }
    };

    // ---------- 사진·영상 붙이기 ----------

    static final int REQ_PICK = 740, REQ_CAM = 741;
    private long pickMemo = 0, pickItem = 0;
    private String camPath;
    /** 열려 있는 창의 사진 줄 다시 그리기 */
    private Runnable attChanged;

    private void attMenu(long memo, long item) {
        sheetMenu("사진·영상 넣기", new String[]{"갤러리에서 고르기", "사진 찍기", "영상 찍기"}, new int[]{T1, T1, T1}, null, w -> {
            pickMemo = memo;
            pickItem = item;
            try {
                if (w == 0) {
                    Intent i;
                    if (Build.VERSION.SDK_INT >= 33) i = new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).putExtra(android.provider.MediaStore.EXTRA_PICK_IMAGES_MAX, 20);
                    else i = new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"}).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true).addCategory(Intent.CATEGORY_OPENABLE);
                    startActivityForResult(i, REQ_PICK);
                } else {
                    java.io.File f = AttProvider.cam(this, w == 2);
                    camPath = f.getPath();
                    Uri u = AttProvider.uri(f);
                    Intent i = new Intent(w == 1 ? android.provider.MediaStore.ACTION_IMAGE_CAPTURE : android.provider.MediaStore.ACTION_VIDEO_CAPTURE)
                            .putExtra(android.provider.MediaStore.EXTRA_OUTPUT, u).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    i.setClipData(ClipData.newRawUri("", u));
                    startActivityForResult(i, REQ_CAM);
                }
            } catch (Exception e) {
                Toast.makeText(this, w == 0 ? "갤러리를 열 수 없어요" : "카메라를 열 수 없어요", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void importAtts(List<Uri> l) {
        if (l.isEmpty()) return;
        long memo = pickMemo, item = pickItem;
        Toast.makeText(this, l.size() > 1 ? l.size() + "개를 넣고 있어요" : "넣고 있어요", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            int bad = 0;
            boolean big = false;
            for (Uri u : l) {
                try { Att.add(getApplicationContext(), u, memo, item); } catch (Att.TooBig e) { big = true; bad++; } catch (Exception e) { bad++; }
                runOnUiThread(() -> { if (attChanged != null) attChanged.run(); });
            }
            for (Uri u : l) if (AttProvider.AUTH.equals(u.getAuthority())) new java.io.File(new java.io.File(getCacheDir(), "cam"), u.getLastPathSegment()).delete();
            int n = bad;
            boolean b = big;
            runOnUiThread(() -> {
                if (n > 0) Toast.makeText(this, b ? "500MB가 넘는 영상은 넣을 수 없어요" : n + "개는 열 수 없어서 못 넣었어요", Toast.LENGTH_LONG).show();
                if (!isDestroyed()) refresh();
            });
        }, "att").start();
    }

    /** 사진 한 칸 */
    private View attTile(Att a, List<Att> all, int size) {
        FrameLayout f = new FrameLayout(this);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(round(BG, 12));
        iv.setClipToOutline(true);
        a.show(iv);
        f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        if (a.video()) {
            TextView t = tv("▶ " + Att.time(a.dur), 12, WHITE, 2);
            t.setBackground(round(0xB0000000, 8));
            t.setPadding(dp(7), dp(4), dp(7), dp(4));
            FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
            tl.leftMargin = tl.bottomMargin = dp(4);
            f.addView(t, tl);
        }
        f.setContentDescription(a.video() ? "영상" : "사진");
        f.setOnClickListener(v -> AttActivity.open(this, all, a));
        LinearLayout.LayoutParams l = lp(dp(size), dp(size));
        l.rightMargin = dp(8);
        f.setLayoutParams(l);
        return f;
    }

    /** 붙인 사진들 + 넣기 버튼. memo·item 중 하나에 붙어요 */
    private View attStrip(long memo, long item, java.util.function.Supplier<List<Att>> src) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        hs.addView(row);
        attChanged = () -> {
            row.removeAllViews();
            List<Att> l = src.get();
            LinearLayout add = new LinearLayout(this);
            add.setOrientation(LinearLayout.VERTICAL);
            add.setGravity(Gravity.CENTER);
            add.setBackground(round(BG, 12));
            ImageView iv = new ImageView(this);
            iv.setImageResource(R.drawable.ic_photo);
            iv.setColorFilter(SUB);
            add.addView(iv, lp(dp(24), dp(24)));
            TextView t = tv("사진·영상", 12, SUB, 2);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(6), 0, 0);
            add.addView(t);
            add.setContentDescription("사진·영상 넣기");
            add.setOnClickListener(v -> attMenu(memo, item));
            LinearLayout.LayoutParams al = lp(dp(84), dp(84));
            al.rightMargin = dp(8);
            row.addView(add, al);
            for (Att a : l) row.addView(attTile(a, l, 84));
        };
        attChanged.run();
        return hs;
    }

    private Map<Long, List<Att>> itemAtts = new java.util.HashMap<>(), memoAtts = new java.util.HashMap<>();
    private Map<Long, Integer> memoKids = new java.util.HashMap<>();

    private void loadAtts() {
        itemAtts = new java.util.HashMap<>();
        memoAtts = new java.util.HashMap<>();
        List<Att> all = Db.get(this).allAtts();
        for (Att a : all) (a.itemId > 0 ? itemAtts : memoAtts).computeIfAbsent(a.itemId > 0 ? a.itemId : a.memoId, x -> new ArrayList<>()).add(a);
        memoKids = memoAtts.isEmpty() ? new java.util.HashMap<>() : Db.get(this).itemCounts();
    }

    /** 목록 줄에 작게 보일 사진. 한 메모에서 여러 항목이 나왔으면 같은 사진이 줄마다 나오지 않게 빼요 */
    private List<Att> rowAtts(Db.Item it) {
        List<Att> l = new ArrayList<>(itemAtts.getOrDefault(it.id, new ArrayList<>()));
        if (it.memoId > 0 && memoKids.getOrDefault(it.memoId, 0) == 1) l.addAll(memoAtts.getOrDefault(it.memoId, new ArrayList<>()));
        return l;
    }

    private View attRow(List<Att> l, int max) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.BOTTOM);
        r.setPadding(0, dp(9), 0, 0);
        for (Att a : l.subList(0, Math.min(max, l.size()))) r.addView(attTile(a, l, 58));
        if (l.size() > max) r.addView(tv("+" + (l.size() - max), 14, SUB, 2));
        return r;
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK && res == RESULT_OK && data != null) {
            List<Uri> l = new ArrayList<>();
            if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++) l.add(data.getClipData().getItemAt(i).getUri());
            else if (data.getData() != null) l.add(data.getData());
            importAtts(l);
        }
        if (req == REQ_CAM && camPath != null) {
            java.io.File f = new java.io.File(camPath);
            camPath = null;
            if (res == RESULT_OK && f.length() > 0) { List<Uri> l = new ArrayList<>(); l.add(AttProvider.uri(f)); importAtts(l); }
            else f.delete();
        }
        if (req == REQ_ALARM_SOUND && res == RESULT_OK && data != null && soundPicked != null) {
            android.net.Uri u = data.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            soundPicked.accept(u);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        UiBus.listener = null;
        ui.removeCallbacks(poll);
        Sync.touch(this);
        stopPlayer();
        stopPreview();
        if (noteSave != null) noteSave.run();
        if (draftSave != null) draftSave.run();
    }

    void refresh() {
        loadAtts();
        Sync.touch(this);
        paintNav(navHome, screen != HIST);
        paintNav(navHist, screen == HIST);
        list.removeAllViews();
        more = null;
        homeRows = false;
        int top = BG, body = BG;
        if (screen != CAT && screen != HIST) {
            top = WHITE;
            if (!Db.get(this).anyOpen()) body = WHITE;
        }
        statusBg.setBackgroundColor(top);
        frame.setBackgroundColor(body);
        getWindow().setStatusBarColor(top);
        getWindow().setNavigationBarColor(body);
        MemoWidget.updateAll(this);
        if (screen == CAT && catName != null) buildCat(catName);
        else if (screen == HIST) buildHist();
        else { screen = HOME; buildHome(); }
    }

    // ---------- 정리 홈 ----------

    private TextView fixed(String t, float size, int color, int w) {
        TextView v = tv(t, size, color, w);
        v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, size * k); // 머리글은 자리가 정해져 있어 글씨 크기 설정과 상관없이
        return v;
    }

    private void put(FrameLayout f, View v, int w, int h, int left, int top) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(w, h);
        l.leftMargin = dp(left); l.topMargin = dp(top);
        f.addView(v, l);
    }

    private View headButton(int icon, String label, Runnable run) {
        View b = iconBox(icon, INK, WHITE, 48, 22, -1);
        b.setContentDescription(label);
        b.setOnClickListener(v -> run.run());
        return b;
    }

    /** 젖소 무늬 머리글. count < 0이면 큰 글씨 한 줄(title)만 */
    private void homeHeader(int count, String title, Db.Item urgent) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(WHITE);
        float r = count >= 0 ? dp(34) : 0;
        bg.setCornerRadii(new float[]{0, 0, 0, 0, r, r, r, r});
        box.setBackground(bg);

        FrameLayout f = new FrameLayout(this);
        ImageView art = new ImageView(this);
        art.setImageResource(R.drawable.art_home_top);
        FrameLayout.LayoutParams al = new FrameLayout.LayoutParams(dp(390), dp(104), Gravity.END | Gravity.TOP);
        f.addView(art, al);
        LinearLayout btns = new LinearLayout(this);
        btns.addView(headButton(R.drawable.ic_edit, "글로 적기", () -> textMemoSheet(null)));
        View gap = new View(this);
        btns.addView(gap, lp(dp(8), 1));
        btns.addView(headButton(R.drawable.ic_settings, "설정", this::openSettings));
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.TOP);
        bl.topMargin = dp(24); bl.rightMargin = dp(16);
        f.addView(btns, bl);
        put(f, fixed(new SimpleDateFormat("M월 d일 EEEE", Locale.KOREAN).format(new Date()), 15, SUB, 1), -2, -2, 22, 34);

        if (count >= 0) {
            put(f, fixed("남은 것", 28, INK, 3), -2, -2, 22, 66);
            TextView n = fixed(count + "개", count > 99 ? 48 : count > 9 ? 58 : 72, INK, 3);
            n.setLetterSpacing(-0.04f);
            put(f, n, -2, -2, 20, count > 9 ? 116 : 106);
            ImageView face = new ImageView(this);
            face.setImageResource(R.drawable.art_face);
            int size = urgent != null ? 190 : 164;
            FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(dp(size), dp(size), Gravity.END | Gravity.TOP);
            fl.topMargin = dp(urgent != null ? 82 : 62);
            fl.rightMargin = dp(urgent != null ? 14 : 20);
            f.addView(face, fl);
            box.addView(f, lp(-1, dp(urgent != null ? 214 : 226)));
        } else {
            TextView t = fixed(title, title.length() > 7 ? 32 : 44, INK, 3);
            t.setLetterSpacing(-0.03f);
            put(f, t, -2, -2, 21, title.length() > 7 ? 112 : 68);
            box.addView(f, lp(-1, dp(title.length() > 7 ? 160 : 128)));
        }

        if (urgent != null) {
            LinearLayout c = new LinearLayout(this);
            c.setGravity(Gravity.CENTER_VERTICAL);
            c.setBackground(round(INK, 16));
            c.setPadding(dp(10), dp(8), dp(14), dp(8));
            c.setMinimumHeight(dp(50));
            TextView d = fixed(dday(urgent.due), 14, INK, 3);
            d.setGravity(Gravity.CENTER);
            d.setBackground(round(PINK, 10));
            d.setPadding(dp(10), 0, dp(10), 0);
            d.setMinWidth(dp(46));
            c.addView(d, lp(-2, dp(32)));
            TextView t = tv(urgent.text, 17, WHITE, 2);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(dp(12), 0, dp(8), 0);
            c.addView(t, weight());
            c.addView(tv((String) dueLabel(urgent.due)[0], 14, 0xFFD5D6DC, 0));
            c.setOnClickListener(v -> noteScreen(urgent.id));
            LinearLayout.LayoutParams cl = lp(-1, -2);
            cl.leftMargin = dp(16); cl.rightMargin = dp(16); cl.bottomMargin = dp(14);
            box.addView(c, cl);
        }
        LinearLayout.LayoutParams l = lp(-1, -2);
        l.leftMargin = -dp(16); l.rightMargin = -dp(16); l.topMargin = -dp(20); l.bottomMargin = dp(12);
        list.addView(box, l);
    }

    private String dday(String due) {
        try {
            long d = daysFromToday(new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(due.substring(0, 10)).getTime());
            return d == 0 ? "오늘" : d > 0 ? "D-" + d : "D+" + (-d);
        } catch (Exception e) { return "기한"; }
    }

    private void buildHome() {
        List<Db.Item> open = Db.get(this).allOpen();
        sortItems(open);
        int waitingNow = waitingCount();
        boolean anyMemo = Db.get(this).anyMemo();
        if (open.isEmpty()) {
            homeHeader(-1, waitingNow > 0 ? "정리할 녹음 " + waitingNow + "개" : anyMemo ? "다 끝냈어요" : "반가워요", null);
        } else {
            homeHeader(open.size(), null, open.get(0).due != null ? open.get(0) : null);
        }

        if (Prefs.key(this).isEmpty()) list.addView(keyBanner());
        addRunningNotice();
        together.askCards(list);
        addAlarmCards();
        addAccessCards();

        if (open.isEmpty()) {
            if (waitingNow > 0) return; // 대기 카드가 이미 할 일을 알려줘요
            emptyCow(anyMemo);
            return;
        }

        // 분류 칩: 남은 게 있는 분류 먼저
        Map<String, Integer> n = new LinkedHashMap<>();
        for (String c : allCats()) n.put(c, 0);
        for (Db.Item it : open) n.put(it.category, (n.containsKey(it.category) ? n.get(it.category) : 0) + 1);
        if (homeCat != null && (!n.containsKey(homeCat) || n.get(homeCat) == 0)) homeCat = null;
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipToPadding(false);
        hs.setPadding(dp(16), 0, dp(16), 0);
        LinearLayout chips = new LinearLayout(this);
        chips.addView(catChip("전체", open.size(), 0, homeCat == null, () -> { homeCat = null; refresh(); }));
        for (int pass = 0; pass < 2; pass++)
            for (Map.Entry<String, Integer> e : n.entrySet()) {
                boolean has = e.getValue() > 0;
                if (has != (pass == 0)) continue;
                String cat = e.getKey();
                chips.addView(catChip(cat, e.getValue(), catColors(cat)[0], cat.equals(homeCat), has
                        ? () -> { homeCat = cat.equals(homeCat) ? null : cat; refresh(); }
                        : () -> go(CAT, cat)));
            }
        hs.addView(chips);
        hs.post(() -> hs.scrollTo(chipX, 0)); // 새로 그려도 보던 칩 자리 그대로
        hs.setOnScrollChangeListener((v, x, y, ox, oy) -> chipX = x);
        LinearLayout.LayoutParams hl = lp(-1, -2);
        hl.leftMargin = -dp(16); hl.rightMargin = -dp(16); hl.bottomMargin = dp(14);
        list.addView(hs, hl);

        homeRows = true;
        LinearLayout g = group();
        g.setBackground(round(WHITE, 26));
        g.setPadding(0, dp(4), 0, dp(4));
        List<Db.Item> show = new ArrayList<>();
        for (Db.Item it : open) if (homeCat == null || homeCat.equals(it.category)) show.add(it);
        list.addView(g);
        homeRows = false;
        paged(show.size(), i -> {
            if (i > 0) g.addView(divider(62));
            homeRows = true;
            g.addView(itemRow(show.get(i), catColors(show.get(i).category), false));
            homeRows = false;
        });
        if (homeCat != null) {
            String cat = homeCat;
            LinearLayout more = new LinearLayout(this);
            more.setGravity(Gravity.CENTER);
            more.setMinimumHeight(dp(48));
            more.addView(tv(cat + " 완료한 것 보기", 16, SUB, 2));
            ImageView ch = new ImageView(this);
            ch.setImageResource(R.drawable.ic_chevron);
            ch.setColorFilter(SUB);
            more.addView(ch, lp(dp(20), dp(20)));
            more.setOnClickListener(v -> go(CAT, cat));
            list.addView(more);
        }
    }

    /** 메모가 수백 개여도 멈추지 않게: 처음엔 조금만 그리고, 아래로 내리면 이어서 그려요 */
    private static final int PAGE = 40;
    private int shown = PAGE, chipX = 0;
    private Runnable more;

    private void paged(int total, IntConsumer row) {
        int first = Math.min(total, shown);
        for (int i = 0; i < first; i++) row.accept(i);
        if (first >= total) return;
        final int[] at = {first};
        more = () -> {
            int end = Math.min(total, at[0] + PAGE);
            while (at[0] < end) row.accept(at[0]++);
            shown = end;
            if (end >= total) more = null;
        };
    }

    private void loadMore() {
        if (more == null || list.getHeight() == 0) return;
        if (scroll.getScrollY() + scroll.getHeight() * 2 > list.getHeight()) { Runnable r = more; ui.post(() -> { if (more == r) r.run(); }); }
    }

    private View catChip(String name, int count, int dot, boolean on, Runnable run) {
        LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setBackground(round(on ? INK : WHITE, 22));
        c.setPadding(dp(14), 0, dp(14), 0);
        if (dot != 0) {
            View d = new View(this);
            d.setBackground(oval(count > 0 ? dot : T4));
            LinearLayout.LayoutParams dl = lp(dp(9), dp(9));
            dl.rightMargin = dp(7);
            c.addView(d, dl);
        }
        c.addView(tv(count > 0 ? name + " " + count : name, 16, on ? WHITE : count > 0 ? INK : SUB, count > 0 ? 3 : 1));
        c.setOnClickListener(v -> run.run());
        LinearLayout.LayoutParams l = lp(-2, dp(44));
        l.rightMargin = dp(6);
        c.setLayoutParams(l);
        return c;
    }

    /** 남은 게 없을 때: 다 끝냈으면 눈 감고 쉬는 젖소, 처음이면 눈 뜬 젖소 */
    private void emptyCow(boolean rest) {
        FrameLayout f = new FrameLayout(this);
        ImageView side = new ImageView(this);
        side.setImageResource(R.drawable.art_empty_side);
        side.setScaleType(ImageView.ScaleType.FIT_XY);
        f.addView(side, new FrameLayout.LayoutParams(-1, dp(240)));
        ImageView face = new ImageView(this);
        face.setImageResource(rest ? R.drawable.art_nap : R.drawable.art_face);
        f.addView(face, new FrameLayout.LayoutParams(dp(200), dp(200), Gravity.CENTER_HORIZONTAL));
        LinearLayout.LayoutParams l = lp(-1, dp(240));
        l.leftMargin = -dp(16); l.rightMargin = -dp(16);
        list.addView(f, l);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView t = tv("떠오르면 뿔 달린 버튼을 누르고\n바로 말해 보세요", 19, INK, 3);
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(dp(5), 1f);
        t.setPadding(0, 0, 0, dp(16));
        c.addView(t);
        for (String ex : new String[]{"\"다이소에서 건전지 사기\"", "\"30분 뒤에 알람 맞춰줘\""}) {
            TextView e = tv(ex, 16, INK, 0);
            e.setBackground(round(0xFFFFE3E9, 20));
            e.setPadding(dp(16), dp(11), dp(16), dp(11));
            LinearLayout.LayoutParams el = lp(-2, -2);
            el.bottomMargin = dp(8);
            c.addView(e, el);
        }
        LinearLayout.LayoutParams cl = lp(-1, -2);
        cl.topMargin = -dp(26);
        list.addView(c, cl);
    }

    private void sortItems(List<Db.Item> items) {
        Collections.sort(items, (x, y) -> {
            if (x.due != null && y.due != null && !x.due.equals(y.due)) return x.due.compareTo(y.due);
            if (x.due != null && y.due == null) return -1;
            if (x.due == null && y.due != null) return 1;
            return Long.compare(y.created, x.created);
        });
    }

    private int waitingCount() {
        int n = 0;
        for (Db.Memo m : Db.get(this).unfinished()) if ("waiting".equals(m.status) && !Classifier.isRunning(m.id)) n++;
        return n;
    }

    /** 정리 대기 카드, 이용권 상태, 무료 남은 횟수 */
    /** 말로 맞춘 알람: 예정된 것을 보여주고 지울 수 있게 */
    private boolean allAlarms = false;

    private void addAlarmCards() {
        List<Alarms.Alarm> als = Alarms.upcoming(this);
        if (als.isEmpty()) return;
        LinearLayout g = group();
        boolean onWhite = !Db.get(this).anyOpen();
        if (onWhite) g.setBackground(round(BG, 20));
        int alarmN = allAlarms || als.size() <= 4 ? als.size() : 3;
        for (int i = 0; i < alarmN; i++) {
            Alarms.Alarm a = als.get(i);
            if (i > 0) g.addView(divider(60));
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(12), dp(8), dp(12));
            row.addView(iconBox(R.drawable.ic_bell, 0xFFD99A00, 0xFFFFF6E0, 34, 18, 10));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(12), 0, 0, 0);
            col.addView(tv(Alarms.when(a.at), 16, T1, 2));
            String sub = Alarms.daysText(a.days);
            if (!a.label.isEmpty()) sub = a.label + (sub.isEmpty() ? "" : " · " + sub);
            if (sub.isEmpty()) sub = "눌러서 소리·크기·반복 정하기";
            {
                TextView lt = tv(sub, 13, T3, 0);
                lt.setPadding(0, dp(3), 0, 0);
                col.addView(lt);
            }
            row.addView(col, weight());
            View x = iconBox(R.drawable.ic_close, SUB, onWhite ? BG : WHITE, 44, 20, -1);
            x.setContentDescription("알람 지우기");
            x.setOnClickListener(v -> confirm("이 알람을 지울까요?", Alarms.when(a.at) + (a.label.isEmpty() ? "" : " · " + a.label), "지우기", () -> {
                Alarms.cancel(this, a.id);
                refresh();
            }));
            row.addView(x);
            row.setOnClickListener(v -> alarmSheet(a, false));
            g.addView(row);
        }
        if (als.size() > 4) {
            TextView am = tv(allAlarms ? "알람 접기" : "알람 " + (als.size() - 3) + "개 더 보기", 15, SUB, 2);
            am.setGravity(Gravity.CENTER);
            am.setMinimumHeight(touch(44));
            am.setOnClickListener(v -> { allAlarms = !allAlarms; refresh(); });
            g.addView(divider(0));
            g.addView(am, lp(-1, touch(44)));
        }
        if (!Alarms.canPopUp(this)) {
            g.addView(divider(0));
            LinearLayout al = new LinearLayout(this);
            al.setGravity(Gravity.CENTER_VERTICAL);
            al.setPadding(dp(16), dp(14), dp(14), dp(14));
            LinearLayout ac = new LinearLayout(this);
            ac.setOrientation(LinearLayout.VERTICAL);
            ac.addView(tv("알람 화면이 바로 뜨게 해 주세요", 16, RED, 2));
            TextView as = tv("지금은 폰을 쓰는 중에 울리면 작은 알림만 떠요", 14, SUB, 0);
            as.setPadding(0, dp(4), 0, 0);
            ac.addView(as);
            al.addView(ac, weight());
            ImageView ch = new ImageView(this);
            ch.setImageResource(R.drawable.ic_chevron);
            ch.setColorFilter(SUB);
            al.addView(ch, lp(dp(20), dp(20)));
            al.setOnClickListener(v -> popUpSheet());
            g.addView(al);
        }
        LinearLayout.LayoutParams l = lp(-1, -2);
        l.bottomMargin = dp(12);
        list.addView(g, l);
    }

    // ---------- 알람 화면 권한 ----------

    private void popUpSheet() {
        boolean overlay = android.provider.Settings.canDrawOverlays(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(tv("알람 화면 바로 띄우기", 22, T1, 3));
        TextView d = tv(overlay ? "'전체 화면 알림'을 켜면 잠금 화면에서도 큰 '알람 끄기' 버튼이 바로 떠요."
                : "폰을 쓰는 중에 알람이 울려도 큰 '알람 끄기' 버튼이 화면에 바로 떠요.\n\n1. 아래 버튼을 누르세요\n2. 목록이 나오면 '음메'를 찾아 누르세요\n3. '다른 앱 위에 표시'를 켜고 돌아오세요\n\n스위치가 흐리거나 '제한된 설정'이라고 나오면: 폰 설정 → 애플리케이션 → 음메 → 오른쪽 위 점 세 개 → '제한된 설정 허용'을 누른 뒤 다시 해주세요.", 16, T2, 0);
        d.setLineSpacing(dp(6), 1f);
        d.setPadding(0, dp(12), 0, dp(22));
        box.addView(d);
        final Dialog[] ref = new Dialog[1];
        TextView go = button("허용하러 가기", true);
        go.setOnClickListener(v -> {
            ref[0].dismiss();
            Uri me = Uri.parse("package:" + getPackageName());
            try {
                // 따로 열어야 음메를 다시 눌렀을 때 설정 화면이 아니라 음메가 보여요
                startActivity((overlay && Build.VERSION.SDK_INT >= 34
                        ? new Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, me)
                        : new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, me))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_HISTORY));
            } catch (Exception e) {
                safeStart(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me));
            }
        });
        box.addView(go, lp(-1, dp(56)));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        ref[0] = sheet(sv);
    }

    // ---------- 알람 상세 ----------

    private java.util.function.Consumer<Uri> soundPicked;
    private Runnable previewEnd;

    private void stopPreview() {
        if (previewEnd == null) return;
        Runnable r = previewEnd;
        previewEnd = null;
        ui.removeCallbacks(r);
        r.run();
    }

    private TextView pick(String s) {
        TextView t = tv(s, 15, T2, 2);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private void paintPick(TextView t, boolean on) {
        t.setBackground(round(on ? T1 : BG, 14));
        t.setTextColor(on ? WHITE : T2);
        t.setSelected(on);
    }

    /** 여러 개 중 하나 고르기 */
    private View pickRow(String[] names, int[] vals, int cur, IntConsumer on) {
        LinearLayout row = new LinearLayout(this);
        TextView[] ts = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            ts[i] = pick(names[i]);
            paintPick(ts[i], vals[i] == cur);
            ts[i].setOnClickListener(v -> {
                for (int q = 0; q < ts.length; q++) paintPick(ts[q], q == k);
                on.accept(vals[k]);
            });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, dp(48), names[i].length() > 4 ? 1.7f : 1f);
            if (i > 0) l.leftMargin = dp(6);
            row.addView(ts[i], l);
        }
        return row;
    }

    /** 알람 하나의 시각·이름·요일·소리·크기·횟수. defaults면 새 알람의 기본값을 정해요 */
    private void alarmSheet(Alarms.Alarm src, boolean defaults) {
        final Alarms.Alarm a = new Alarms.Alarm();
        a.id = src.id; a.at = src.at; a.memoId = src.memoId; a.label = src.label; a.days = src.days; a.hm = src.hm;
        Uri su = Alarms.sound(this, src);
        a.sound = su == null ? "" : su.toString();
        a.vol = Alarms.vol(this, src);
        a.vib = Alarms.vibrate(this, src) ? 1 : 0;
        a.gap = Alarms.gap(this, src);
        a.times = Alarms.times(this, src);
        final Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(a.at);
        if (a.days != 0) { cal.set(Calendar.HOUR_OF_DAY, a.hm / 60); cal.set(Calendar.MINUTE, a.hm % 60); }
        final boolean[] timeTouched = {false};

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        final Dialog[] ref = new Dialog[1];
        final EditText name = input(a.label, "예: 약 먹기");

        if (defaults) {
            box.addView(tv("기본 알람 설정", 20, T1, 3));
            TextView d = tv("따로 정하지 않은 알람은 모두 이렇게 울려요.", 14, T3, 0);
            d.setPadding(0, dp(8), 0, 0);
            box.addView(d);
        } else {
            box.addView(tv("알람", 14, T3, 2));
            LinearLayout top = new LinearLayout(this);
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView time = tv("", 34, T1, 3);
            time.setPadding(0, dp(12), dp(8), dp(12));
            top.addView(time, weight());
            TextView date = pick("");
            date.setBackground(round(BG, 14));
            date.setPadding(dp(16), 0, dp(16), 0);
            top.addView(date, lp(-2, dp(48)));
            box.addView(top);
            Runnable paint = () -> {
                time.setText(Alarms.time(cal.getTimeInMillis()));
                time.setContentDescription("시각 바꾸기, " + time.getText());
                String w = Alarms.when(cal.getTimeInMillis());
                date.setText(a.days != 0 ? Alarms.daysText(a.days) : w.substring(0, w.length() - Alarms.time(cal.getTimeInMillis()).length()).trim());
            };
            paint.run();
            time.setOnClickListener(v -> new TimePickerDialog(this, (tp, hh, mm) -> {
                cal.set(Calendar.HOUR_OF_DAY, hh);
                cal.set(Calendar.MINUTE, mm);
                cal.set(Calendar.SECOND, 0);
                cal.set(Calendar.MILLISECOND, 0);
                timeTouched[0] = true;
                if (a.days == 0) while (cal.getTimeInMillis() <= System.currentTimeMillis()) cal.add(Calendar.DATE, 1);
                paint.run();
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false).show());
            date.setOnClickListener(v -> {
                if (a.days != 0) { Toast.makeText(this, "아래에서 요일을 바꿀 수 있어요", Toast.LENGTH_SHORT).show(); return; }
                android.app.DatePickerDialog dp = new android.app.DatePickerDialog(this, (p, y, mo, da) -> {
                    cal.set(y, mo, da);
                    timeTouched[0] = true;
                    while (cal.getTimeInMillis() <= System.currentTimeMillis()) cal.add(Calendar.DATE, 1);
                    paint.run();
                }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DATE));
                dp.getDatePicker().setMinDate(System.currentTimeMillis() - 1000);
                dp.show();
            });

            box.addView(fieldLabel("알람 이름"));
            box.addView(name);

            box.addView(fieldLabel("요일 반복 (안 고르면 한 번만 울려요)"));
            LinearLayout days = new LinearLayout(this);
            for (int i = 0; i < 7; i++) {
                final int bit = 1 << i;
                TextView t = pick(String.valueOf("월화수목금토일".charAt(i)));
                paintPick(t, (a.days & bit) != 0);
                t.setOnClickListener(v -> { a.days ^= bit; timeTouched[0] = true; paintPick(t, (a.days & bit) != 0); paint.run(); });
                LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, dp(48), 1);
                if (i > 0) l.leftMargin = dp(5);
                days.addView(t, l);
            }
            box.addView(days);
        }

        // 소리
        box.addView(fieldLabel("소리"));
        LinearLayout ar = settingRow("알람 소리", Alarms.soundName(this, su));
        TextView arSub = (TextView) ((LinearLayout) ar.getChildAt(0)).getChildAt(1);
        ImageView ach = new ImageView(this);
        ach.setImageResource(R.drawable.ic_chevron);
        ach.setColorFilter(T4);
        ar.addView(ach, lp(dp(20), dp(20)));
        ar.setOnClickListener(v -> {
            stopPreview();
            soundPicked = u -> { a.sound = u == null ? "" : u.toString(); arSub.setText(Alarms.soundName(this, Alarms.sound(this, a))); };
            Intent pk = new Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER)
                    .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_ALARM)
                    .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TITLE, "알람 소리")
                    .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                    .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Alarms.sound(this, a));
            try { startActivityForResult(pk, REQ_ALARM_SOUND); }
            catch (Exception e) { Toast.makeText(this, "이 폰에서는 소리 고르기를 열 수 없어요", Toast.LENGTH_SHORT).show(); }
        });
        box.addView(ar);

        // 크기 + 들어보기
        LinearLayout vb = new LinearLayout(this);
        vb.setOrientation(LinearLayout.VERTICAL);
        vb.setBackground(round(BG, 14));
        vb.setPadding(dp(16), dp(14), dp(12), dp(8));
        LinearLayout vh = new LinearLayout(this);
        vh.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout vc = new LinearLayout(this);
        vc.setOrientation(LinearLayout.VERTICAL);
        vc.addView(tv("소리 크기", 16, T1, 1));
        int pv = AlarmPlayer.phoneVolume(this);
        TextView vs = tv(a.vol == 0 ? "폰 알람 크기 그대로 (" + pv + "%)" : a.vol + "%", 13, T3, 0);
        vs.setPadding(0, dp(5), 0, 0);
        vc.addView(vs);
        vh.addView(vc, weight());
        TextView hear = pick("들어보기");
        hear.setBackground(round(WHITE, 12));
        hear.setPadding(dp(14), 0, dp(14), 0);
        vh.addView(hear, lp(-2, dp(44)));
        vb.addView(vh);
        android.widget.SeekBar sb = new android.widget.SeekBar(this);
        sb.setMax(9);
        sb.setProgress(Math.max(0, Math.min(9, Math.round((a.vol == 0 ? pv : a.vol) / 10f) - 1)));
        sb.setContentDescription("소리 크기");
        sb.setProgressTintList(android.content.res.ColorStateList.valueOf(T1));
        sb.setThumbTintList(android.content.res.ColorStateList.valueOf(T1));
        vb.addView(sb, lp(-1, dp(48)));
        LinearLayout.LayoutParams vl = lp(-1, -2);
        vl.bottomMargin = dp(8);
        box.addView(vb, vl);
        Runnable play = () -> {
            stopPreview();
            if (AlarmService.ringing != 0) return;
            AlarmPlayer.play(this, Alarms.sound(this, a), a.vol, a.vib == 1);
            hear.setText("멈추기");
            previewEnd = () -> { previewEnd = null; if (AlarmService.ringing == 0) AlarmPlayer.stop(this); hear.setText("들어보기"); };
            ui.postDelayed(previewEnd, 6000);
        };
        hear.setOnClickListener(v -> { if (previewEnd != null) stopPreview(); else play.run(); });
        sb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar b, int p, boolean user) {
                if (!user) return;
                a.vol = (p + 1) * 10;
                vs.setText(a.vol + "%");
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar b) { }
            @Override public void onStopTrackingTouch(android.widget.SeekBar b) { play.run(); } // 손을 떼면 그 크기로 들려줘요
        });

        LinearLayout vr = settingRow("진동", "소리와 함께 진동해요");
        TextView vrSub = (TextView) ((LinearLayout) vr.getChildAt(0)).getChildAt(1);
        vrSub.setText(a.vib == 1 ? "소리와 함께 진동해요" : "소리만 나요");
        Switch vsw = new Switch(this);
        vsw.setChecked(a.vib == 1);
        vsw.setOnCheckedChangeListener((b, on) -> { a.vib = on ? 1 : 0; vrSub.setText(on ? "소리와 함께 진동해요" : "소리만 나요"); });
        vr.addView(vsw);
        box.addView(vr);

        // 몇 번, 몇 분마다
        box.addView(fieldLabel("몇 번 울릴까요?"));
        TextView hint = tv("", 13, T3, 0);
        hint.setLineSpacing(dp(3), 1f);
        hint.setPadding(dp(2), dp(10), 0, 0);
        Runnable say = () -> hint.setText(a.times == 0 ? "끌 때까지 쉬지 않고 울려요. '" + a.gap + "분 뒤에 다시'로 미룰 수 있어요."
                : a.times == 1 ? "1분 동안 한 번 울리고 멈춰요."
                : "안 끄면 1분씩, " + a.gap + "분 간격으로 " + a.times + "번 울려요.");
        box.addView(pickRow(new String[]{"끌 때까지", "1번", "2번", "3번", "5번"}, new int[]{0, 1, 2, 3, 5}, a.times, n -> { a.times = n; say.run(); }));
        box.addView(fieldLabel("다시 울리는 간격"));
        box.addView(pickRow(new String[]{"5분", "10분", "15분", "30분"}, Alarms.SNOOZE_CHOICES, a.gap, n -> { a.gap = n; say.run(); }));
        say.run();
        box.addView(hint);

        TextView save = button("저장", true);
        save.setOnClickListener(v -> {
            ref[0].dismiss();
            if (defaults) {
                Alarms.setDefaults(this, a);
                Toast.makeText(this, "기본 알람을 바꿨어요", Toast.LENGTH_SHORT).show();
                return;
            }
            // 창을 열어 둔 사이 울리고 끝났거나 지워진 알람이면 되살리지 않아요
            Alarms.Alarm cur = Alarms.find(this, a.id);
            if (cur == null && !timeTouched[0]) { Toast.makeText(this, "이미 끝난 알람이에요", Toast.LENGTH_SHORT).show(); refresh(); return; }
            long now = System.currentTimeMillis();
            a.label = name.getText().toString().trim();
            if (timeTouched[0]) {
                a.hm = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
                long at = cal.getTimeInMillis();
                a.at = a.days != 0 || at <= now ? Alarms.nextAt(a.hm, a.days, now) : at;
            } else {
                a.at = cur.at;
                a.round = cur.round;
            }
            a.edited = true;
            Alarms.update(this, a);
            Toast.makeText(this, Alarms.when(a.at) + "에 울려요", Toast.LENGTH_SHORT).show();
            refresh();
        });
        LinearLayout.LayoutParams sl = lp(-1, dp(54));
        sl.topMargin = dp(24);
        box.addView(save, sl);
        if (!defaults) {
            TextView del = tv("알람 지우기", 15, RED, 1);
            del.setGravity(Gravity.CENTER);
            del.setPadding(0, dp(18), 0, dp(4));
            del.setOnClickListener(v -> {
                ref[0].dismiss();
                confirm("이 알람을 지울까요?", Alarms.when(a.at) + (a.label.isEmpty() ? "" : " · " + a.label), "지우기", () -> { Alarms.cancel(this, a.id); refresh(); });
            });
            box.addView(del);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        ref[0] = sheet(sv);
        Window w = ref[0].getWindow();
        if (w != null) w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        ref[0].setOnDismissListener(d -> { stopPreview(); soundPicked = null; });
    }

    private void addAccessCards() {
        int waiting = waitingCount();
        if (waiting > 0) {
            LinearLayout c = new LinearLayout(this);
            c.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable g = round(WHITE, 18);
            g.setStroke(dp(2), T1);
            c.setBackground(g);
            c.setPadding(dp(16), dp(16), dp(14), dp(16));
            c.addView(iconBox(R.drawable.ic_mic, WHITE, T1, 40, 20, -1));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(12), 0, 0, 0);
            col.addView(tv("녹음 " + waiting + "개가 정리를 기다려요", 16, T1, 3));
            TextView s2 = tv("광고 1개면 하루 동안 바로바로 정리돼요", 13, T3, 0);
            s2.setPadding(0, dp(5), 0, 0);
            col.addView(s2);
            c.addView(col, weight());
            TextView go = tv("정리하기", 14, WHITE, 2);
            go.setBackground(round(T1, 14));
            go.setPadding(dp(12), dp(8), dp(12), dp(8));
            c.addView(go);
            c.setOnClickListener(v -> passSheet());
            LinearLayout.LayoutParams l = lp(-1, -2);
            l.bottomMargin = dp(12);
            list.addView(c, l);
        }
        int failed = 0;
        for (Db.Memo m : Db.get(this).unfinished()) if ("error".equals(m.status) && !Classifier.isRunning(m.id)) failed++;
        if (failed > 0) {
            LinearLayout c = new LinearLayout(this);
            c.setGravity(Gravity.CENTER_VERTICAL);
            c.setBackground(round(0xFFFFF0F1, 18));
            c.setPadding(dp(16), dp(14), dp(14), dp(14));
            c.addView(iconBox(R.drawable.ic_refresh, RED, WHITE, 36, 18, -1));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(12), 0, 0, 0);
            col.addView(tv("정리하지 못한 메모 " + failed + "개", 15, RED, 3));
            TextView s3 = tv("내용은 안전해요. 기록에서 다시 정리할 수 있어요", 13, T2, 0);
            s3.setPadding(0, dp(4), 0, 0);
            col.addView(s3);
            c.addView(col, weight());
            ImageView ch = new ImageView(this);
            ch.setImageResource(R.drawable.ic_chevron);
            ch.setColorFilter(RED);
            c.addView(ch, lp(dp(20), dp(20)));
            c.setOnClickListener(v -> go(HIST, null));
            LinearLayout.LayoutParams l = lp(-1, -2);
            l.bottomMargin = dp(12);
            list.addView(c, l);
        }
        if (Entitlement.unlimited(this) || Entitlement.subscribed(this)) return;
        String line = null;
        int color = T3;
        if (Entitlement.passActive(this)) {
            line = "이용권 사용 중 · " + new SimpleDateFormat("M월 d일 a h시", Locale.KOREAN).format(new Date(Entitlement.passUntil(this))) + "까지";
        } else if (Entitlement.freeLeft(this) > 0 && Entitlement.freeLeft(this) <= 3) {
            line = "무료 정리 " + Entitlement.freeLeft(this) + "회 남았어요 · 녹음은 언제나 무제한이에요";
            color = AMBER_T;
        }
        if (line != null) {
            TextView t = tv(line, 13, color, 1);
            t.setPadding(dp(6), 0, 0, dp(12));
            t.setOnClickListener(v -> passSheet());
            list.addView(t);
        }
    }

    // ---------- 이용권 ----------

    private void passSheet() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int waiting = waitingCount();
        box.addView(tv(waiting > 0 ? "녹음 " + waiting + "개를 정리할까요?" : "정리 이용권", 22, T1, 3));
        String sub = Entitlement.passActive(this)
                ? "지금 이용권은 " + new SimpleDateFormat("M월 d일 a h시", Locale.KOREAN).format(new Date(Entitlement.passUntil(this))) + "까지예요. 받으면 그 뒤로 이어져요."
                : Entitlement.freeLeft(this) > 0 ? "무료 정리가 " + Entitlement.freeLeft(this) + "회 남았어요." : "무료 정리 10회를 다 썼어요. 녹음은 계속 저장돼요.";
        TextView sb = tv(sub, 14, T3, 0);
        sb.setLineSpacing(dp(4), 1f);
        sb.setPadding(0, dp(8), 0, dp(16));
        box.addView(sb);
        final Dialog[] ref = new Dialog[1];
        String[] names = {"하루", "사흘", "일주일"};
        for (int i = 0; i < Entitlement.PACKS.length; i++) {
            final int pack = i;
            int need = Entitlement.PACKS[i][0], prog = Entitlement.adProgress(this, i);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(round(BG, 16));
            row.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(tv(names[i] + " 동안 정리 무제한", 16, T1, 2));
            TextView pt = tv(prog > 0 ? "광고 " + need + "개 중 " + prog + "개 봤어요" : "광고 " + need + "개 보기 (30초 안팎씩)", 13, prog > 0 ? 0xFF1B64DA : T3, prog > 0 ? 2 : 0);
            pt.setPadding(0, dp(5), 0, 0);
            col.addView(pt);
            row.addView(col, weight());
            ImageView ch = new ImageView(this);
            ch.setImageResource(R.drawable.ic_chevron);
            ch.setColorFilter(T4);
            row.addView(ch, lp(dp(20), dp(20)));
            row.setOnClickListener(v -> { ref[0].dismiss(); watchAd(pack); });
            LinearLayout.LayoutParams rl = lp(-1, -2);
            rl.bottomMargin = dp(8);
            box.addView(row, rl);
        }
        LinearLayout subBox = new LinearLayout(this);
        subBox.setOrientation(LinearLayout.VERTICAL);
        subBox.setBackground(round(T1, 16));
        subBox.setPadding(dp(16), dp(16), dp(16), dp(16));
        subBox.addView(tv("광고 없이 쓰기", 17, WHITE, 3));
        TextView pr = tv("연 12,000원 (월 1,000원꼴) · 월 1,500원", 14, 0xCCFFFFFF, 1);
        pr.setPadding(0, dp(6), 0, 0);
        subBox.addView(pr);
        subBox.setOnClickListener(v -> { ref[0].dismiss(); subscribeSheet(); });
        LinearLayout.LayoutParams sl = lp(-1, -2);
        sl.topMargin = dp(8);
        box.addView(subBox, sl);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        ref[0] = sheet(sv);
    }

    private void watchAd(int pack) {
        Toast.makeText(this, "광고를 불러오고 있어요", Toast.LENGTH_SHORT).show();
        Ads.showOne(this, (rewarded, failed) -> {
            if (isFinishing() || isDestroyed()) return;
            if (failed) { adFailSheet(pack); return; }
            if (!rewarded) {
                Toast.makeText(this, "광고를 끝까지 봐야 인정돼요", Toast.LENGTH_SHORT).show();
                refresh();
                return;
            }
            if (Entitlement.adWatched(this, pack)) {
                String[] names = {"하루", "사흘", "일주일"};
                Toast.makeText(this, names[pack] + " 이용권을 받았어요. 대기 중인 녹음을 정리할게요", Toast.LENGTH_LONG).show();
                Classifier.retryWaiting(this);
                refresh();
            } else {
                nextAdSheet(pack);
            }
        });
    }

    private void nextAdSheet(int pack) {
        int need = Entitlement.PACKS[pack][0], prog = Entitlement.adProgress(this, pack);
        confirmPlain(need + "개 중 " + prog + "개 봤어요",
                "남은 광고 " + (need - prog) + "개를 보면 이용권을 받아요. 지금 그만둬도 본 개수는 기억해 둘게요.",
                "다음 광고 보기", () -> watchAd(pack));
        refresh();
    }

    private void adFailSheet(int pack) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(tv("지금 볼 수 있는 광고가 없어요", 20, T1, 3));
        TextView b = tv("잠시 후 다시 시도해 주세요. 지금까지 본 광고 수는 그대로 남아 있고, 녹음도 안전하게 저장돼 있어요.", 15, T3, 0);
        b.setLineSpacing(dp(4), 1f);
        b.setPadding(0, dp(10), 0, dp(24));
        box.addView(b);
        final Dialog[] ref = new Dialog[1];
        LinearLayout row = new LinearLayout(this);
        TextView again = button("다시 시도", false);
        again.setOnClickListener(v -> { ref[0].dismiss(); watchAd(pack); });
        row.addView(again, new LinearLayout.LayoutParams(0, dp(54), 1));
        TextView sub = button("광고 없이 쓰기", true);
        sub.setOnClickListener(v -> { ref[0].dismiss(); subscribeSheet(); });
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(0, dp(54), 1);
        ol.leftMargin = dp(8);
        row.addView(sub, ol);
        box.addView(row);
        ref[0] = sheet(box);
    }

    private void subscribeSheet() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(tv("광고 없이 쓰기", 22, T1, 3));
        TextView b = tv("정리 무제한, 광고 없음. 녹음은 지금처럼 언제나 무료예요.", 15, T3, 0);
        b.setLineSpacing(dp(4), 1f);
        b.setPadding(0, dp(10), 0, dp(20));
        box.addView(b);
        final Dialog[] ref = new Dialog[1];
        String[][] plans = {{"연간", "12,000원 · 월 1,000원꼴"}, {"월간", "1,500원"}};
        for (int i = 0; i < plans.length; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable g = round(i == 0 ? 0xFFE8F3FF : BG, 16);
            if (i == 0) g.setStroke(dp(2), 0xFF3182F6);
            row.setBackground(g);
            row.setPadding(dp(16), dp(16), dp(16), dp(16));
            row.addView(tv(plans[i][0], 16, T1, 3), weight());
            row.addView(tv(plans[i][1], 15, T1, 2));
            row.setOnClickListener(v -> Toast.makeText(this, "결제는 정식 출시 때 열려요", Toast.LENGTH_SHORT).show());
            LinearLayout.LayoutParams rl = lp(-1, -2);
            rl.bottomMargin = dp(8);
            box.addView(row, rl);
        }
        TextView note = tv("언제든 플레이 스토어에서 해지할 수 있어요.", 13, T3, 0);
        note.setPadding(dp(2), dp(8), 0, 0);
        box.addView(note);
        ref[0] = sheet(box);
    }

    private void addRunningNotice() {
        int running = Classifier.running();
        if (running == 0) return;
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(round(WHITE, 16));
        r.setPadding(dp(16), dp(14), dp(16), dp(14));
        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        r.addView(pb, lp(dp(18), dp(18)));
        TextView t = tv(running > 1 ? "메모 " + running + "개를 정리하고 있어요" : "방금 메모를 정리하고 있어요", 15, T2, 1);
        t.setPadding(dp(12), 0, 0, 0);
        r.addView(t);
        LinearLayout.LayoutParams l = lp(-1, -2);
        l.bottomMargin = dp(12);
        list.addView(r, l);
    }

    private View keyBanner() {
        LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setBackground(round(AMBER_BG, 18));
        c.setPadding(dp(16), dp(16), dp(14), dp(16));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv("자동 정리를 켜 주세요", 16, AMBER_T, 3));
        TextView s = tv("제미나이 API 키를 넣으면 녹음이 알아서 나뉘어요.", 14, AMBER_T, 0);
        s.setPadding(0, dp(6), 0, 0);
        col.addView(s);
        c.addView(col, weight());
        ImageView ch = new ImageView(this);
        ch.setImageResource(R.drawable.ic_chevron);
        ch.setColorFilter(AMBER_T);
        c.addView(ch, lp(dp(20), dp(20)));
        c.setOnClickListener(v -> openSettings());
        LinearLayout.LayoutParams l = lp(-1, -2);
        l.bottomMargin = dp(12);
        c.setLayoutParams(l);
        return c;
    }

    private void empty(int icon, String head, String body) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(24), dp(48), dp(24), dp(24));
        if (icon == R.drawable.ic_cow) {
            ImageView cow = new ImageView(this);
            cow.setImageResource(icon);
            c.addView(cow, lp(dp(96), dp(96)));
        } else {
            c.addView(iconBox(icon, T3, WHITE, 64, 28, -1));
        }
        TextView h = tv(head, 18, T1, 3);
        h.setGravity(Gravity.CENTER);
        h.setPadding(0, dp(18), 0, dp(8));
        c.addView(h);
        TextView b = tv(body, 15, T3, 0);
        b.setGravity(Gravity.CENTER);
        b.setLineSpacing(dp(4), 1f);
        c.addView(b);
        list.addView(c);
    }

    /** 여러 카테고리가 섞인 목록 (카테고리 아이콘이 붙음) */
    private View mixedRows(List<Db.Item> items) {
        LinearLayout g = group();
        g.setPadding(0, dp(4), 0, dp(4));
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) g.addView(divider(56));
            Db.Item it = items.get(i);
            g.addView(itemRow(it, catColors(it.category), true));
        }
        return g;
    }

    private View backRow() {
        LinearLayout back = new LinearLayout(this);
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.setPadding(0, dp(2), dp(12), dp(14));
        ImageView bi = new ImageView(this);
        bi.setImageResource(R.drawable.ic_back);
        bi.setColorFilter(T2);
        back.addView(bi, lp(dp(24), dp(24)));
        back.addView(tv("정리", 16, T2, 1));
        back.setOnClickListener(v -> go(HOME, null));
        back.setLayoutParams(lp(-2, -2));
        return back;
    }

    // ---------- 바로 실행 ----------

    private static class QuickAct {
        final String label;
        final int icon;
        final Runnable run;
        QuickAct(String label, int icon, Runnable run) { this.label = label; this.icon = icon; this.run = run; }
    }

    private List<QuickAct> quickActs(Db.Item it) {
        List<QuickAct> out = new ArrayList<>();
        if (Prefs.isRole(this, it.category, "coupang")) out.add(new QuickAct("쿠팡에서 찾기", R.drawable.ic_search, () -> openCoupang(it.text)));
        if (Prefs.isRole(this, it.category, "money")) out.add(new QuickAct("송금하기", R.drawable.ic_send, () -> sendMoney(it)));
        Matcher m = PHONE.matcher(it.text);
        if (m.find()) {
            String num = m.group();
            out.add(new QuickAct("전화", R.drawable.ic_phone, () -> safeStart(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + num)))));
        }
        return out;
    }

    private void safeStart(Intent i) {
        try { startActivity(i); }
        catch (Exception e) { Toast.makeText(this, "열 수 있는 앱이 없어요", Toast.LENGTH_SHORT).show(); }
    }

    private void openCoupang(String q) {
        safeStart(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.coupang.com/np/search?q=" + Uri.encode(q))));
    }

    private void sendMoney(Db.Item it) {
        if (it.amount != null) {
            long won = Norm.won(it.amount); // 확실한 금액만 복사해요
            String digits = won > 0 ? String.valueOf(won) : "";
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            if (cm != null && !digits.isEmpty()) {
                cm.setPrimaryClip(ClipData.newPlainText("금액", digits));
                Toast.makeText(this, String.format(Locale.ROOT, "%,d원", won) + " 복사했어요", Toast.LENGTH_SHORT).show();
            }
        }
        sheetMenu("어느 앱으로 보낼까요?", new String[]{"토스", "카카오페이"}, new int[]{T1, T1}, null, w -> {
            if (w == 0) launchApp("viva.republica.toss", "supertoss://");
            else launchApp("com.kakao.talk", "kakaotalk://kakaopay/home");
        });
    }

    private void launchApp(String pkg, String deepLink) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(deepLink)));
            return;
        } catch (Exception ignored) { }
        Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
        if (li != null) safeStart(li);
        else safeStart(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg)));
    }

    // ---------- 항목 줄 ----------

    private View itemRow(Db.Item it, int[] cc, boolean detail) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(16), dp(12), dp(16), dp(12));
        r.setMinimumHeight(dp(56));

        boolean pending = !it.done && pendingId == it.id;
        FrameLayout check = new FrameLayout(this);
        if (pending) {
            GradientDrawable pg = oval(cc[1]);
            pg.setStroke(dp(2), cc[0]);
            check.setBackground(pg);
            ImageView iv = new ImageView(this);
            iv.setImageResource(R.drawable.ic_check);
            iv.setColorFilter(cc[0]);
            check.addView(iv, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
            if (pendingFresh) {
                pendingFresh = false;
                check.setScaleX(0.5f); check.setScaleY(0.5f);
                check.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start();
            }
        } else if (it.done) {
            check.setBackground(oval(cc[0]));
            ImageView iv = new ImageView(this);
            iv.setImageResource(R.drawable.ic_check);
            check.addView(iv, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        } else {
            GradientDrawable g = oval(Color.TRANSPARENT);
            g.setStroke(dp(2.5f), 0xFFA9ADB8);
            check.setBackground(g);
        }
        FrameLayout hit = new FrameLayout(this);
        hit.addView(check, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        hit.setOnClickListener(v -> onCheck(it, r, check, v));
        hit.setContentDescription(it.done ? "완료 취소" : pending ? "한 번 더 누르면 완료" : "완료");
        LinearLayout.LayoutParams hl = lp(touch(44), touch(48));
        hl.leftMargin = -dp(7);
        hl.rightMargin = dp(7);
        r.addView(hit, hl);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = tv(it.text, 18, it.done ? T4 : INK, 2);
        t.setLineSpacing(dp(3), 1f);
        t.setMaxLines(3);
        t.setEllipsize(TextUtils.TruncateAt.END);
        if (it.done) t.setPaintFlags(t.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        col.addView(t);
        if (pending) {
            TextView hint = tv("한 번 더 누르면 완료돼요", 14, cc[0], 2);
            hint.setPadding(0, dp(5), 0, 0);
            col.addView(hint);
            r.setBackground(round(cc[1], 14));
        }

        String pv = notePreview(it.note);
        if (pv != null) {
            TextView nt = tv(pv, 15, it.done ? T4 : SUB, 0);
            nt.setSingleLine(true);
            nt.setEllipsize(TextUtils.TruncateAt.END);
            nt.setPadding(0, dp(5), 0, 0);
            col.addView(nt);
        }

        String metaText = null;
        int metaColor = T3;
        boolean strong = false;
        if (it.due != null && !it.done) {
            Object[] dl = dueLabel(it.due);
            metaText = (String) dl[0];
            metaColor = (Integer) dl[1];
            strong = metaColor == RED || metaColor == ORANGE;
        }
        boolean money = !it.done && Prefs.isRole(this, it.category, "money");
        if (homeRows) metaText = it.category + (money && it.amount != null ? " · " + it.amount : "") + (metaText == null ? "" : " · " + metaText);
        if (detail) {
            Db.Memo src = Db.get(this).memo(it.memoId);
            String rec = src == null ? null : when(src.created);
            if (rec != null) metaText = metaText == null ? rec : metaText + " · " + rec;
        }
        if (it.sender != null) metaText = (metaText == null ? "" : metaText + " · ") + it.sender + "님이 보냄";
        if (metaText != null || it.eventId > 0) {
            LinearLayout mr = new LinearLayout(this);
            mr.setGravity(Gravity.CENTER_VERTICAL);
            mr.setPadding(0, dp(5), 0, 0);
            if (it.eventId > 0 && !it.done) {
                ImageView ev = new ImageView(this);
                ev.setImageResource(R.drawable.ic_event);
                ev.setColorFilter(T3);
                LinearLayout.LayoutParams el = lp(dp(13), dp(13));
                el.rightMargin = dp(4);
                mr.addView(ev, el);
            }
            if (metaText != null) {
                TextView m = tv(metaText, 14, metaColor == T3 ? SUB : metaColor, strong ? 2 : 0);
                m.setSingleLine(true);
                m.setEllipsize(TextUtils.TruncateAt.END);
                mr.addView(m);
            }
            col.addView(mr);
        }
        if (!it.done) {
            List<QuickAct> qa = quickActs(it);
            if (money) qa.removeIf(q -> "송금하기".equals(q.label)); // 오른쪽에 큰 버튼으로
            String rep = Recur.label(it.repeat);
            if (!qa.isEmpty() || rep != null) {
                LinearLayout ar = new LinearLayout(this);
                ar.setPadding(0, dp(8), 0, 0);
                if (rep != null) ar.addView(chipLabel(R.drawable.ic_repeat, rep + " 반복", false, null));
                for (QuickAct q : qa) ar.addView(chipLabel(q.icon, q.label, true, q.run));
                col.addView(ar);
            }
        }
        List<Att> pa = rowAtts(it);
        if (!pa.isEmpty()) col.addView(attRow(pa, 4));
        r.addView(col, weight());

        if (money) {
            if (!homeRows && it.amount != null) {
                TextView am = tv(it.amount, 14, SUB, 2);
                am.setPadding(0, dp(5), 0, 0);
                col.addView(am);
            }
            TextView send = tv("송금하기", 15, INK, 3);
            send.setGravity(Gravity.CENTER);
            send.setBackground(round(PINK, 14));
            send.setPadding(dp(14), 0, dp(14), 0);
            send.setOnClickListener(v -> sendMoney(it));
            LinearLayout.LayoutParams sl = lp(-2, dp(44));
            sl.leftMargin = dp(8);
            r.addView(send, sl);
        } else if (it.amount != null) {
            TextView a = tv(it.amount, 16, it.done ? T4 : T1, 3);
            a.setPadding(dp(12), 0, 0, 0);
            a.setMaxWidth(dp(130));
            a.setMaxLines(2);
            a.setEllipsize(TextUtils.TruncateAt.END);
            r.addView(a);
        }
        r.setOnClickListener(v -> noteScreen(it.id));
        r.setOnLongClickListener(v -> { itemMenu(it); return true; });
        return r;
    }

    private View chipLabel(int icon, String label, boolean action, Runnable run) {
        LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setBackground(round(action ? 0xFFE8F3FF : BG, 8));
        c.setPadding(dp(10), dp(8), dp(12), dp(8));
        int col = action ? 0xFF1B64DA : T3;
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        iv.setColorFilter(col);
        c.addView(iv, lp(dp(15), dp(15)));
        TextView t = tv(label, 14, col, 2);
        t.setPadding(dp(4), 0, 0, 0);
        c.addView(t);
        if (run != null) c.setOnClickListener(v -> run.run());
        LinearLayout.LayoutParams l = lp(-2, -2);
        l.rightMargin = dp(6);
        c.setLayoutParams(l);
        return c;
    }

    private void toggleDone(Db.Item it) {
        if (it.done) { Ops.setDone(this, it, false); refresh(); showSnack(it, false); }
        else { Ops.setDone(this, it, true); refresh(); showSnack(it, true); }
    }

    private boolean twoTap() { return getSharedPreferences("ui", MODE_PRIVATE).getBoolean("twoTap", true); }

    /** 체크 동그라미를 눌렀을 때 */
    private void onCheck(Db.Item it, View row, View check, View tapped) {
        ui.removeCallbacks(pendingClear);
        if (it.done) {
            pendingId = -1;
            Ops.setDone(this, it, false);
            refresh();
            showSnack(it, false);
            return;
        }
        if (twoTap() && pendingId != it.id) {
            pendingId = it.id;
            pendingFresh = true;
            tapped.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
            refresh();
            ui.postDelayed(pendingClear, 4000); // 4초 안에 다시 안 누르면 원래대로
            return;
        }
        pendingId = -1;
        tapped.performHapticFeedback(android.os.Build.VERSION.SDK_INT >= 30
                ? android.view.HapticFeedbackConstants.CONFIRM : android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        boolean calm = android.provider.Settings.Global.getFloat(getContentResolver(), android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        Runnable finish = () -> { Ops.setDone(this, it, true); refresh(); showSnack(it, true); };
        if (calm) { finish.run(); return; }
        check.animate().scaleX(1.25f).scaleY(1.25f).setDuration(120).withEndAction(() ->
                check.animate().scaleX(1f).scaleY(1f).setDuration(120).start()).start();
        row.animate().alpha(0f).translationX(dp(48)).setStartDelay(180).setDuration(260)
                .setInterpolator(new android.view.animation.AccelerateInterpolator()).withEndAction(finish).start();
    }

    /** 아래에 뜨는 결과 알림: 어디로 옮겨졌는지 + 되돌리기 */
    private void showSnack(Db.Item it, boolean done) {
        if (snack != null) frame.removeView(snack);
        LinearLayout s = new LinearLayout(this);
        s.setGravity(Gravity.CENTER_VERTICAL);
        s.setBackground(round(0xF0191F28, 18));
        s.setPadding(dp(16), dp(14), dp(10), dp(14));
        s.setElevation(dp(12));
        int[] cc = catColors(it.category);
        View ic = iconBox(done ? R.drawable.ic_check : R.drawable.ic_refresh, WHITE, done ? cc[0] : 0xFF4E5968, 32, 16, -1);
        s.addView(ic);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), 0, dp(8), 0);
        String name = it.text.length() > 14 ? it.text.substring(0, 14) + "…" : it.text;
        col.addView(tv(done ? "'" + name + "' 완료!" : "'" + name + "' 다시 남은 것으로", 16, WHITE, 2));
        TextView sub = tv(done ? it.category + " › 완료한 것으로 옮겼어요" : it.category + " 목록으로 돌아왔어요", 14, 0xFFB0B8C1, 0);
        sub.setPadding(0, dp(3), 0, 0);
        col.addView(sub);
        s.addView(col, weight());
        final LinearLayout self = s;
        Runnable hide = () -> {
            if (snack != self) return;
            self.animate().alpha(0f).translationY(dp(20)).setDuration(200).withEndAction(() -> { frame.removeView(self); if (snack == self) snack = null; }).start();
        };
        if (done) {
            TextView undo = tv("되돌리기", 15, 0xFF7FB6FF, 3);
            undo.setPadding(dp(10), dp(10), dp(8), dp(10));
            undo.setOnClickListener(v -> { Ops.setDone(this, it, false); refresh(); hide.run(); Toast.makeText(this, "되돌렸어요", Toast.LENGTH_SHORT).show(); });
            s.addView(undo);
            TextView see = tv("보기", 15, WHITE, 3);
            see.setPadding(dp(8), dp(10), dp(8), dp(10));
            see.setOnClickListener(v -> { hide.run(); go(CAT, it.category); });
            s.addView(see);
        }
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        l.leftMargin = dp(14); l.rightMargin = dp(14); l.bottomMargin = insetBottom + dp(88);
        frame.addView(s, l);
        snack = s;
        s.setTranslationY(dp(30)); s.setAlpha(0f);
        s.animate().translationY(0).alpha(1f).setDuration(260).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        ui.postDelayed(hide, 5000);
    }

    // ---------- 카테고리 상세 ----------

    private void buildCat(String cat) {
        int[] cc = catColors(cat);
        list.addView(backRow());

        List<Db.Item> items = Db.get(this).items(cat);
        List<Db.Item> open = new ArrayList<>(), done = new ArrayList<>();
        for (Db.Item it : items) (it.done ? done : open).add(it);
        sortItems(open);
        Collections.sort(done, (x, y) -> Long.compare(y.created, x.created));

        LinearLayout h = new LinearLayout(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(dp(6), 0, 0, dp(20));
        h.addView(iconBox(catIcon(cat), cc[0], cc[1], 44, 24, 14));
        LinearLayout hc = new LinearLayout(this);
        hc.setOrientation(LinearLayout.VERTICAL);
        hc.setPadding(dp(14), 0, 0, 0);
        hc.addView(tv(cat, 24, T1, 3));
        TextView sub = tv(open.isEmpty() ? "남은 게 없어요" : "남은 것 " + open.size() + "개", 14, T3, 1);
        sub.setPadding(0, dp(6), 0, 0);
        hc.addView(sub);
        h.addView(hc, weight());
        if (!Prefs.isRole(this, cat, "money")) {
            int placeCount = 0;
            for (Db.Place pl : Db.get(this).places()) if (cat.equals(pl.category)) placeCount++;
            View pin = chipLabel(R.drawable.ic_place, placeCount > 0 ? "장소 " + placeCount + "곳" : "근처 알림", true, () -> placesSheet(cat));
            h.addView(pin);
        }
        list.addView(h);

        if (items.isEmpty()) {
            empty(catIcon(cat), "아직 아무것도 없어요", "'" + cat + "'에 해당하는 걸 말하면\n여기로 들어와요.");
            return;
        }
        if (!open.isEmpty()) list.addView(rows(open, cc));
        if (!done.isEmpty()) {
            list.addView(section("완료 " + done.size()));
            list.addView(rows(done, cc));
        }
    }

    private View rows(List<Db.Item> items, int[] cc) {
        LinearLayout g = group();
        g.setPadding(0, dp(4), 0, dp(4));
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) g.addView(divider(56));
            g.addView(itemRow(items.get(i), cc, true));
        }
        return g;
    }

    // ---------- 녹음 기록 ----------

    private void buildHist() {
        LinearLayout th = new LinearLayout(this);
        th.setGravity(Gravity.CENTER_VERTICAL);
        th.setPadding(dp(6), dp(18), 0, dp(8));
        th.addView(tv("메모 기록", 26, T1, 3), weight());
        th.addView(writePill());
        list.addView(th);
        List<Db.Memo> memos = Db.get(this).memos();
        if (memos.isEmpty()) {
            empty(R.drawable.ic_history, "아직 메모가 없어요", "가운데 버튼을 누르고 말하거나 '글로 적기'로 써 보세요.");
            return;
        }
        Map<Long, Integer> counts = Db.get(this).itemCounts();
        final String[] curDay = {null};
        final LinearLayout[] g = {null};
        paged(memos.size(), i -> {
            Db.Memo m = memos.get(i);
            String day = dayName(m.created);
            if (!day.equals(curDay[0])) {
                curDay[0] = day;
                list.addView(section(day));
                g[0] = group();
                g[0].setPadding(0, dp(4), 0, dp(4));
                list.addView(g[0]);
            } else {
                g[0].addView(divider(66));
            }
            g[0].addView(memoRow(m, counts.getOrDefault(m.id, 0)));
        });
    }

    private View memoRow(Db.Memo m, int count) {
        boolean running = Classifier.isRunning(m.id);
        boolean error = !running && "error".equals(m.status);

        LinearLayout r = new LinearLayout(this);
        r.setPadding(dp(16), dp(14), dp(16), dp(14));

        View lead;
        if (running) {
            FrameLayout f = new FrameLayout(this);
            f.setBackground(oval(BG));
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
            f.addView(pb, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
            f.setLayoutParams(lp(dp(38), dp(38)));
            lead = f;
        } else if (error) {
            lead = iconBox(R.drawable.ic_refresh, RED, 0xFFFFF0F1, 38, 20, -1);
            lead.setOnClickListener(v -> reclassify(m));
            lead.setContentDescription("다시 정리");
        } else if (m.typed()) {
            lead = iconBox(R.drawable.ic_edit, T1, BG, 38, 17, -1);
            lead.setOnClickListener(v -> memoSheet(m));
            lead.setContentDescription("글 메모");
        } else {
            lead = iconBox(playingMemo == m.id ? R.drawable.ic_pause : R.drawable.ic_play, T1, BG, 38, 18, -1);
            lead.setOnClickListener(v -> togglePlay(m));
            lead.setContentDescription("듣기");
        }
        r.addView(lead);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), dp(1), 0, 0);
        String head;
        int headColor = T1;
        if (m.meeting() && m.title != null) head = m.title;
        else if (m.transcript != null && !m.transcript.isEmpty()) head = m.transcript.length() > 300 ? m.transcript.substring(0, 300) : m.transcript;
        else if (m.typed() && memoAtts.containsKey(m.id)) head = "사진 메모";
        else if ("done".equals(m.status) && count > 0) head = itemsSummary(Db.get(this).itemsOfMemo(m.id));
        else if ("done".equals(m.status)) { head = "정리할 내용이 없었어요"; headColor = T2; }
        else if (m.meeting() && !error && !running) { head = "회의 녹음"; headColor = T2; }
        else if (error) { head = "정리하지 못했어요"; headColor = T2; }
        else if (running) { head = "정리하고 있어요"; headColor = T2; }
        else if ("waiting".equals(m.status)) { head = "정리를 기다리는 녹음"; headColor = T2; }
        else { head = "아직 정리 전이에요"; headColor = T2; }
        TextView t = tv(head, 16, headColor, 1);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setLineSpacing(dp(4), 1f);
        col.addView(t);

        String tail;
        if (running) tail = "정리 중…";
        else if (error) tail = m.error == null ? "정리하지 못했어요" : m.error;
        else if ("nokey".equals(m.status)) tail = "API 키를 넣으면 정리돼요";
        else if ("pending".equals(m.status)) tail = "정리 대기 중";
        else if ("waiting".equals(m.status)) tail = "정리 대기 · 눌러서 정리하기";
        else tail = count > 0 ? count + "개 정리됨" : "정리할 내용 없음";
        if (m.actions != null && !error && !running) tail += " · " + m.actions.split("\n").length + "개 처리";
        TextView mt = tv((m.meeting() ? "회의 · " : "") + clock(m.created) + " · " + (m.typed() ? "글 메모" : dur(m.duration)) + " · " + tail, 13, error ? RED : T3, 0);
        mt.setPadding(0, dp(6), 0, 0);
        col.addView(mt);
        if (memoAtts.containsKey(m.id)) col.addView(attRow(memoAtts.get(m.id), 4));
        r.addView(col, weight());

        boolean waitingRow = !running && "waiting".equals(m.status);
        r.setOnClickListener(v -> { if (waitingRow) passSheet(); else memoSheet(m); });
        return r;
    }

    /** 분류 결과로 만드는 한 줄 요약: "다이소 2개 · 송금 1건" (AI 비용 없음) */
    String itemsSummary(List<Db.Item> items) {
        String money = Prefs.nameOfRole(this, "money");
        Map<String, Integer> cnt = new LinkedHashMap<>();
        for (Db.Item it : items) cnt.put(it.category, cnt.getOrDefault(it.category, 0) + 1);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : cnt.entrySet()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(e.getKey()).append(' ').append(e.getValue()).append(e.getKey().equals(money) ? "건" : "개");
        }
        if (items.size() == 1) sb.append(" · ").append(items.get(0).text);
        return sb.toString();
    }

    private void reclassify(Db.Memo m) {
        if (Prefs.key(this).isEmpty()) { openSettings(); return; }
        Classifier.enqueue(this, m.id);
    }

    /** "글로 적기" 버튼: 녹음 대신 직접 타이핑해서 메모 */
    private View writePill() {
        LinearLayout p = new LinearLayout(this);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding(dp(12), 0, dp(14), 0);
        p.setBackground(round(WHITE, 20));
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_edit);
        iv.setColorFilter(T1);
        p.addView(iv, lp(dp(16), dp(16)));
        TextView t = tv("글로 적기", 14, T1, 2);
        t.setPadding(dp(6), 0, 0, 0);
        p.addView(t);
        p.setContentDescription("글로 메모 적기");
        p.setOnClickListener(v -> textMemoSheet(null));
        LinearLayout.LayoutParams l = lp(-2, dp(36));
        l.rightMargin = dp(4);
        p.setLayoutParams(l);
        return p;
    }

    /** 직접 쓰는 메모. edit가 있으면 그 메모를 고쳐서 다시 정리해요 */
    private void textMemoSheet(Db.Memo edit) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(tv(edit == null ? "글로 메모하기" : "메모 고치기", 20, T1, 3));
        TextView sub = tv("쓰고 저장하면 말로 한 메모처럼 알아서 나눠 드려요.", 14, T3, 0);
        sub.setPadding(0, dp(6), 0, 0);
        box.addView(sub);
        // 쓰다 만 글은 창이 닫혀도 남아 있어요
        android.content.SharedPreferences dsp = getSharedPreferences("draft", MODE_PRIVATE);
        final String dk = edit == null ? "new" : "m" + edit.id, orig = edit == null || edit.transcript == null ? "" : edit.transcript;
        String kept = dsp.getString(dk, null);
        if (kept != null && !kept.equals(orig)) sub.setText("쓰다 만 글을 이어서 쓸 수 있어요.");
        EditText e = input(kept != null ? kept : orig,
                "예: 다이소에서 건전지랑 수세미 사기, 금요일까지 보고서 내기, 엄마한테 5만원 보내기");
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setTypeface(fM);
        e.setSingleLine(false);
        e.setMinLines(4);
        e.setMaxLines(10);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setLineSpacing(dp(3), 1f);
        e.setSelection(e.getText().length());
        LinearLayout.LayoutParams el = lp(-1, -2);
        el.topMargin = dp(16);
        el.bottomMargin = dp(16);
        box.addView(e, el);
        long own = edit == null ? Att.DRAFT : edit.id;
        LinearLayout.LayoutParams al = lp(-1, -2);
        al.bottomMargin = dp(16);
        box.addView(attStrip(own, 0, () -> Db.get(this).atts("memo_id", own)), al);
        final Dialog[] ref = new Dialog[1];
        TextView save = button(edit == null ? "저장하고 정리하기" : "고치고 다시 정리하기", true);
        save.setOnClickListener(v -> {
            String txt = e.getText().toString().trim();
            if (txt.isEmpty() && Db.get(this).atts("memo_id", own).isEmpty()) { Toast.makeText(this, "내용을 적거나 사진을 넣어 주세요", Toast.LENGTH_SHORT).show(); return; }
            long id;
            if (edit == null) {
                id = Db.get(this).addTextMemo(txt, System.currentTimeMillis());
                Db.get(this).adoptDraft(id);
            } else {
                id = edit.id;
                Db.get(this).setTranscript(id, txt);
            }
            draftSave = null;
            dsp.edit().remove(dk).apply();
            ref[0].dismiss();
            if (Prefs.key(this).isEmpty()) Db.get(this).setStatus(id, "nokey", null);
            else Classifier.enqueue(this, id);
            refresh();
        });
        box.addView(save, lp(-1, dp(54)));
        ref[0] = sheet(box);
        if (ref[0].getWindow() != null)
            ref[0].getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        e.requestFocus();
        writing = edit == null ? 0 : edit.id;
        Runnable keep = () -> {
            String now = e.getText().toString();
            if (now.trim().isEmpty() || now.equals(orig)) dsp.edit().remove(dk).apply(); else dsp.edit().putString(dk, now).apply();
        };
        draftSave = keep;
        Dialog me = ref[0];
        me.setOnDismissListener(x -> { if (draftSave == keep) { keep.run(); draftSave = null; } writing = -1; attChanged = null; });
    }

    /** 글 메모를 쓰는 중: 0이면 새 메모, 양수면 고치는 메모, -1이면 안 쓰는 중 */
    private long writing = -1;
    private Runnable draftSave;

    private void memoSheet(Db.Memo m) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        String head = m.meeting() ? (m.title != null ? m.title : "회의 녹음") : dayName(m.created) + " " + clock(m.created);
        box.addView(tv(head, 20, T1, 3));
        TextView d = tv(m.typed() ? "글로 쓴 메모" : (m.meeting() ? "회의 · " + dayName(m.created) + " " + clock(m.created) + " · " : "") + dur(m.duration) + " 녹음", 14, T3, 0);
        d.setPadding(0, dp(6), 0, 0);
        box.addView(d);

        if ("error".equals(m.status) && m.error != null) {
            TextView er = tv(m.error, 15, RED, 1);
            er.setLineSpacing(dp(4), 1f);
            er.setPadding(0, dp(14), 0, 0);
            box.addView(er);
        }

        if (m.summary != null) {
            TextView sm = tv(m.summary, 15, T1, 0);
            sm.setLineSpacing(dp(6), 1f);
            sm.setTextIsSelectable(true);
            sm.setPadding(dp(16), dp(14), dp(16), dp(14));
            sm.setBackground(round(0xFFE8F3FF, 16));
            LinearLayout.LayoutParams sl = lp(-1, -2);
            sl.topMargin = dp(16);
            box.addView(sm, sl);
        }

        if (m.actions != null) {
            TextView ah = tv("말로 처리한 것", 14, T3, 2);
            ah.setPadding(dp(2), dp(20), 0, dp(8));
            box.addView(ah);
            TextView at = tv(m.actions, 15, T2, 1);
            at.setLineSpacing(dp(6), 1f);
            box.addView(at);
        }

        final Dialog[] aref = new Dialog[1];
        for (Alarms.Alarm al : Alarms.upcoming(this)) {
            if (al.memoId != m.id) continue;
            LinearLayout ar = settingRow("알람 " + Alarms.when(al.at), "눌러서 소리·크기·반복 정하기");
            ImageView ch = new ImageView(this);
            ch.setImageResource(R.drawable.ic_chevron);
            ch.setColorFilter(T4);
            ar.addView(ch, lp(dp(20), dp(20)));
            ar.setOnClickListener(v -> { aref[0].dismiss(); alarmSheet(al, false); });
            ((LinearLayout.LayoutParams) ar.getLayoutParams()).topMargin = dp(12);
            box.addView(ar);
        }

        if (m.transcript != null && !m.transcript.isEmpty()) {
            if (m.meeting()) {
                TextView th = tv("전체 받아쓰기", 14, T3, 2);
                th.setPadding(dp(2), dp(20), 0, 0);
                box.addView(th);
            }
            TextView tr = tv(m.transcript, 16, T1, 0);
            tr.setLineSpacing(dp(6), 1f);
            tr.setPadding(dp(16), dp(14), dp(16), dp(14));
            tr.setBackground(round(BG, 16));
            if (m.meeting()) {
                tr.setMaxLines(8);
                tr.setEllipsize(TextUtils.TruncateAt.END);
                tr.setOnClickListener(v -> { tr.setMaxLines(Integer.MAX_VALUE); tr.setEllipsize(null); tr.setTextIsSelectable(true); });
            } else {
                tr.setTextIsSelectable(true);
            }
            LinearLayout.LayoutParams tl = lp(-1, -2);
            tl.topMargin = dp(m.meeting() ? 10 : 16);
            box.addView(tr, tl);
        }

        LinearLayout.LayoutParams pl = lp(-1, -2);
        pl.topMargin = dp(16);
        box.addView(attStrip(m.id, 0, () -> Db.get(this).atts("memo_id", m.id)), pl);

        List<Db.Item> items = Db.get(this).itemsOfMemo(m.id);
        if (!items.isEmpty()) {
            TextView s = tv(m.meeting() ? "회의에서 나온 할 일" : "정리한 것", 14, T3, 2);
            s.setPadding(dp(2), dp(20), 0, dp(4));
            box.addView(s);
            for (Db.Item it : items) {
                int[] cc = catColors(it.category);
                LinearLayout row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(9), 0, dp(9));
                row.addView(iconBox(catIcon(it.category), cc[0], cc[1], 26, 15, 8));
                TextView tt = tv(it.text, 15, it.done ? T4 : T1, 1);
                tt.setPadding(dp(10), 0, 0, 0);
                row.addView(tt, weight());
                row.addView(tv(it.category, 13, T3, 1));
                row.setOnClickListener(v -> { aref[0].dismiss(); noteScreen(it.id); });
                box.addView(row);
            }
        }

        final Dialog[] ref = new Dialog[1];
        LinearLayout btns = new LinearLayout(this);
        TextView play = button(m.typed() ? "고치기" : playingMemo == m.id ? "멈추기" : "듣기", true);
        play.setOnClickListener(v -> { ref[0].dismiss(); if (m.typed()) textMemoSheet(m); else togglePlay(m); });
        btns.addView(play, new LinearLayout.LayoutParams(0, dp(54), 1));
        TextView again = button("다시 정리", false);
        again.setOnClickListener(v -> { ref[0].dismiss(); reclassify(m); });
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(0, dp(54), 1);
        al.leftMargin = dp(8);
        btns.addView(again, al);
        LinearLayout.LayoutParams bl = lp(-1, -2);
        bl.topMargin = dp(22);
        box.addView(btns, bl);

        TextView del = tv(m.typed() ? "메모 삭제" : "녹음 삭제", 15, RED, 1);
        del.setGravity(Gravity.CENTER);
        del.setPadding(0, dp(18), 0, dp(4));
        del.setOnClickListener(v -> {
            ref[0].dismiss();
            confirm(m.typed() ? "이 메모를 지울까요?" : "이 녹음을 지울까요?", (m.typed() ? "메모" : "녹음") + "와 여기서 나온 항목, 사진, 캘린더 일정이 모두 지워져요.", "삭제", () -> {
                if (playingMemo == m.id) stopPlayer();
                Ops.deleteMemo(this, m);
                refresh();
            });
        });
        box.addView(del);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        ref[0] = aref[0] = sheet(sv);
    }

    // ---------- 항목 메뉴 ----------

    private void itemMenu(Db.Item it) {
        Db.Memo src = Db.get(this).memo(it.memoId);
        List<String> labels = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        labels.add(it.done ? "다시 남은 것으로" : "완료로 표시"); colors.add(T1);
        acts.add(() -> toggleDone(it));
        if (!it.done) for (QuickAct q : quickActs(it)) { labels.add(q.label); colors.add(T1); acts.add(q.run); }
        if (src != null && src.typed()) {
            labels.add("원래 메모 보기"); colors.add(T1);
            acts.add(() -> memoSheet(src));
        } else if (src != null) {
            labels.add(playingMemo == src.id ? "듣기 멈추기" : "원래 녹음 듣기"); colors.add(T1);
            acts.add(() -> togglePlay(src));
        }
        if (it.eventId > 0) {
            labels.add("캘린더에서 보기"); colors.add(T1);
            acts.add(() -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Cal.eventUri(it.eventId))); }
                catch (Exception e) { Toast.makeText(this, "캘린더를 열 수 없어요", Toast.LENGTH_SHORT).show(); }
            });
        } else if (it.due != null && Cal.active(this)) {
            labels.add("캘린더에 추가"); colors.add(T1);
            acts.add(() -> {
                long ev = Cal.addEvent(this, it, src == null ? System.currentTimeMillis() : src.created);
                if (ev > 0) { Db.get(this).setEventId(it.id, ev); Toast.makeText(this, "캘린더에 넣었어요", Toast.LENGTH_SHORT).show(); }
                else Toast.makeText(this, "캘린더에 넣지 못했어요", Toast.LENGTH_SHORT).show();
                refresh();
            });
        }
        labels.add("다른 곳으로 옮기기"); colors.add(T1);
        acts.add(() -> {
            List<String> cats = allCats();
            cats.remove(it.category);
            String[] arr = cats.toArray(new String[0]);
            int[] icons = new int[arr.length];
            int[] cols = new int[arr.length];
            for (int i = 0; i < arr.length; i++) { icons[i] = catIcon(arr[i]); cols[i] = catColors(arr[i])[0]; }
            sheetMenu("어디로 옮길까요?", arr, cols, icons, w -> { Db.get(this).moveItem(it.id, arr[w]); refresh(); });
        });
        if (!it.done) {
            labels.add("다른 사람에게 보내기"); colors.add(T1);
            acts.add(() -> together.sendItem(it));
        }
        labels.add("열어서 적기"); colors.add(T1);
        acts.add(() -> noteScreen(it.id));
        labels.add("삭제"); colors.add(RED);
        acts.add(() -> {
            Ops.delete(this, it);
            refresh();
        });

        int[] cols = new int[colors.size()];
        for (int i = 0; i < cols.length; i++) cols[i] = colors.get(i);
        sheetMenu(it.text, labels.toArray(new String[0]), cols, null, w -> acts.get(w).run());
    }

    // ---------- 바텀 시트 ----------

    Dialog sheet(View content) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(22), dp(12), dp(22), dp(28));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(WHITE);
        float r = dp(28);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        wrap.setBackground(bg);
        View handle = new View(this);
        handle.setBackground(round(0xFFE5E8EB, 3));
        LinearLayout.LayoutParams hl = lp(dp(36), dp(5));
        hl.gravity = Gravity.CENTER_HORIZONTAL;
        hl.bottomMargin = dp(18);
        wrap.addView(handle, hl);
        // 화면보다 길면 내용이 줄어들며 스크롤되도록 (저장 버튼이 잘리지 않게)
        wrap.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        d.setContentView(wrap);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setDimAmount(0.4f);
        }
        d.show();
        return d;
    }

    void sheetMenu(String title, String[] labels, int[] colors, int[] icons, IntConsumer onPick) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView h = tv(title, 14, T3, 2);
        h.setSingleLine(true);
        h.setEllipsize(TextUtils.TruncateAt.END);
        h.setPadding(dp(2), 0, dp(2), dp(8));
        box.addView(h);
        final Dialog[] ref = new Dialog[1];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(2), 0, dp(2), 0);
            if (icons != null) {
                int[] cc = catColors(labels[i]);
                View ib = iconBox(icons[i], cc[0], cc[1], 30, 17, 10);
                LinearLayout.LayoutParams il = lp(dp(30), dp(30));
                il.rightMargin = dp(12);
                row.addView(ib, il);
            }
            row.addView(tv(labels[i], 17, icons != null ? T1 : colors[i], 1));
            row.setOnClickListener(v -> { ref[0].dismiss(); onPick.accept(idx); });
            box.addView(row, lp(-1, dp(54)));
        }
        ScrollView sv = new ScrollView(this); // 메뉴가 길어도 아래까지 누를 수 있게
        sv.addView(box);
        ref[0] = sheet(sv);
    }

    void confirm(String title, String body, String yes, Runnable onYes) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(tv(title, 20, T1, 3));
        TextView b = tv(body, 15, T3, 0);
        b.setLineSpacing(dp(4), 1f);
        b.setPadding(0, dp(10), 0, dp(24));
        box.addView(b);
        final Dialog[] ref = new Dialog[1];
        LinearLayout row = new LinearLayout(this);
        TextView no = button("취소", false);
        no.setOnClickListener(v -> ref[0].dismiss());
        row.addView(no, new LinearLayout.LayoutParams(0, dp(54), 1));
        TextView ok = button(yes, true);
        ok.setBackground(round(RED, 16));
        ok.setOnClickListener(v -> { ref[0].dismiss(); onYes.run(); });
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(0, dp(54), 1);
        ol.leftMargin = dp(8);
        row.addView(ok, ol);
        box.addView(row);
        ref[0] = sheet(box);
    }

    TextView button(String s, boolean primary) {
        TextView t = tv(s, 16, primary ? Color.WHITE : T2, 2);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(primary ? T1 : BG, 16));
        return t;
    }

    EditText input(String value, String hint) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setHint(hint);
        e.setTextSize(fs(16));
        e.setTypeface(fM);
        e.setTextColor(T1);
        e.setHintTextColor(T4);
        e.setBackground(round(BG, 14));
        e.setPadding(dp(16), dp(14), dp(16), dp(14));
        return e;
    }

    TextView fieldLabel(String s) {
        TextView t = tv(s, 14, T3, 2);
        t.setPadding(dp(2), dp(22), 0, dp(10));
        return t;
    }

    // ---------- 항목 한 개를 메모처럼 열어 적기 ----------

    private long noteId = 0;
    /** 열었을 때의 제목 (화면이 다시 만들어져도 기억) */
    private String noteFirst;
    /** 열려 있는 메모를 지금 저장 (앱을 나가거나 닫을 때) */
    private Runnable noteSave, noteClose;
    private Dialog noteDialog;

    /** 목록에 보이는 첫 줄 */
    private static String notePreview(String note) {
        if (note == null) return null;
        for (String l : note.split("\n")) if (!l.trim().isEmpty()) return l.trim();
        return null;
    }

    private EditText noteField(String value, String hint, float sp, Typeface f) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setHint(hint);
        e.setTextSize(fs(sp));
        e.setTypeface(f);
        e.setTextColor(INK);
        e.setHintTextColor(0xFF7A808C);
        e.setBackground(null);
        e.setPadding(0, 0, 0, 0);
        e.setLineSpacing(dp(5), 1f);
        e.setGravity(Gravity.TOP | Gravity.START);
        return e;
    }

    @SuppressWarnings("deprecation")
    private void noteScreen(long id) {
        Db.Item it = Db.get(this).item(id);
        if (it == null) { refresh(); return; }
        if (noteId != 0) return; // 두 번 눌러도 하나만
        noteId = id;
        int[] cc = catColors(it.category);

        Dialog d = new Dialog(this, android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(WHITE);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(6), dp(8), dp(6));
        View back = iconBox(R.drawable.ic_back, INK, WHITE, 48, 24, -1);
        back.setContentDescription("뒤로");
        back.setOnClickListener(v -> d.dismiss());
        bar.addView(back);
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        TextView fin = tv(it.done ? "다시 남은 것으로" : "완료하기", 16, INK, 3);
        fin.setGravity(Gravity.CENTER);
        fin.setPadding(dp(18), 0, dp(18), 0);
        fin.setBackground(round(it.done ? BG : PINK, 14));
        bar.addView(fin, lp(-2, dp(44)));
        View more = iconBox(R.drawable.ic_more, INK, WHITE, 48, 24, -1);
        more.setContentDescription("더보기");
        LinearLayout.LayoutParams ml = lp(dp(48), dp(48));
        ml.leftMargin = dp(4);
        bar.addView(more, ml);
        root.addView(bar);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(12), dp(22), dp(28));

        LinearLayout tags = new LinearLayout(this);
        tags.setGravity(Gravity.CENTER_VERTICAL);
        TextView ct = tv(it.category, 14, cc[0], 2);
        ct.setBackground(round(cc[1], 10));
        ct.setPadding(dp(12), dp(8), dp(12), dp(8));
        tags.addView(ct);
        StringBuilder info = new StringBuilder();
        if (it.due != null) info.append((String) dueLabel(it.due)[0]);
        if (it.repeat != null) info.append(info.length() > 0 ? " · " : "").append(Recur.label(it.repeat)).append(" 반복");
        if (it.amount != null) info.append(info.length() > 0 ? " · " : "").append(it.amount);
        TextView inf = tv(info.toString(), 14, SUB, 1);
        inf.setSingleLine(true);
        inf.setEllipsize(TextUtils.TruncateAt.END);
        inf.setPadding(dp(10), 0, 0, 0);
        tags.addView(inf, weight());
        box.addView(tags);

        EditText title = noteField(it.text, "제목", 25, fB);
        title.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        title.setTypeface(fB);
        LinearLayout.LayoutParams tl = lp(-1, -2);
        tl.topMargin = dp(18);
        box.addView(title, tl);

        EditText body = noteField(it.note == null ? "" : it.note, "자세한 내용을 적어 보세요", 18, fR);
        body.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        body.setTypeface(fR);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, 0, 1);
        bl.topMargin = dp(16);
        body.setMinHeight(dp(200));
        box.addView(body, bl);
        LinearLayout.LayoutParams pl = lp(-1, -2);
        pl.topMargin = dp(16);
        box.addView(attStrip(0, id, () -> { Db.Item n = Db.get(this).item(id); return n == null ? new ArrayList<>() : Db.get(this).attsOf(n); }), pl);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true); // 빈 곳을 눌러도 바로 적을 수 있게
        sv.addView(box);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        Db.Memo src = Db.get(this).memo(it.memoId);
        TextView foot = tv((src == null ? "" : when(src.created) + " 메모 · ") + "적는 대로 저장돼요", 13, SUB, 0);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(dp(22), dp(10), dp(22), dp(14));
        root.addView(foot);

        final String[] saved = {it.text, it.note == null ? "" : it.note};
        if (noteFirst == null) noteFirst = it.text;
        final String first = noteFirst;
        Runnable save = () -> {
            String t = title.getText().toString().replace('\n', ' ').trim(), n = body.getText().toString();
            boolean dirty = !t.isEmpty() && !t.equals(saved[0]) || !n.equals(saved[1]);
            if (dirty) Db.get(this).ensureItem(it);
            if (!t.isEmpty() && !t.equals(saved[0])) { Db.get(this).editItem(id, t); saved[0] = t; }
            if (!n.equals(saved[1])) { Db.get(this).setNote(id, n); saved[1] = n; }
        };
        noteSave = save;
        android.text.TextWatcher w = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable s) { ui.removeCallbacks(save); ui.postDelayed(save, 500); }
        };
        title.addTextChangedListener(w);
        body.addTextChangedListener(w);

        fin.setOnClickListener(v -> {
            if (noteClose != null) noteClose.run();
            d.dismiss();
            Db.Item now = Db.get(this).item(id);
            if (now != null) toggleDone(now);
        });
        more.setOnClickListener(v -> {
            if (noteClose != null) noteClose.run();
            d.dismiss();
            Db.Item now = Db.get(this).item(id);
            if (now != null) itemMenu(now);
        });
        d.setOnDismissListener(x -> { if (noteClose != null && noteDialog == d) noteClose.run(); });
        d.setContentView(root);
        Window win = d.getWindow();
        if (win != null) {
            win.setLayout(-1, -1);
            win.setStatusBarColor(WHITE);
            win.setNavigationBarColor(WHITE);
            win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            if (Build.VERSION.SDK_INT >= 30) {
                win.setDecorFitsSystemWindows(false);
                WindowInsetsController c = win.getInsetsController();
                int f = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                if (c != null) c.setSystemBarsAppearance(f, f);
                root.setOnApplyWindowInsetsListener((v, in) -> {
                    android.graphics.Insets s = in.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout() | android.view.WindowInsets.Type.ime());
                    v.setPadding(s.left, s.top, s.right, s.bottom);
                    return in;
                });
            } else {
                win.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            }
        }
        noteClose = () -> {
            ui.removeCallbacks(save);
            save.run();
            noteSave = null;
            noteId = 0;
            noteFirst = null;
            noteClose = null;
            attChanged = null;
            Db.Item now = Db.get(this).item(id);
            if (now != null && !now.text.equals(first)) Ops.update(this, now, null, now.text); // 캘린더 일정 이름도 같이
            refresh();
        };
        noteDialog = d;
        d.show();
    }

    // ---------- 설정 ----------

    private void openSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(tv("설정", 24, T1, 3));
        final Dialog[] ref = new Dialog[1];
        Runnable closeSettings = () -> ref[0].dismiss();

        box.addView(fieldLabel("화면 크기 (글씨와 버튼이 같이 바뀌어요)"));
        box.addView(pickRow(SIZE_NAMES, new int[]{0, 1, 2}, sizeIdx(), n -> {
            if (n == sizeIdx()) return;
            getSharedPreferences("ui", MODE_PRIVATE).edit().putInt("size", n).commit();
            reopenSettings = true; // 바뀐 크기를 설정 창에서 바로 볼 수 있게
            recreate();
        }));

        box.addView(fieldLabel("제미나이 API 키"));
        EditText key = input(keyDraft != null ? keyDraft : Prefs.key(this), "AIza로 시작하는 키");
        key.addTextChangedListener(new android.text.TextWatcher() { // 저장 전에 창이 다시 열려도 넣은 키가 남게
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable s) { keyDraft = s.toString(); }
        });
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        key.setSingleLine(true);
        key.setTypeface(fM);
        box.addView(key);
        TextView link = tv("키 받으러 가기", 14, 0xFF3182F6, 2);
        link.setPadding(dp(2), dp(12), 0, 0);
        link.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/app/apikey"))));
        box.addView(link);

        box.addView(fieldLabel("함께 쓰기"));
        LinearLayout pcr = settingRow("PC에서 보기", Sync.pc(this) ? (Sync.error == null ? "켜져 있어요 · 연결 숫자 보기" : Sync.error) : "컴퓨터에서 메모를 보고 고쳐요");
        pcr.addView(iconBox(R.drawable.ic_pc, INK, WHITE, 40, 22, -1));
        pcr.setOnClickListener(v -> { closeSettings.run(); together.pc(); });
        box.addView(pcr);
        int fn = Sync.friends(this).size();
        LinearLayout ppr = settingRow("함께하는 사람", fn > 0 ? fn + "명과 연결됨" : "가까운 사람에게 할 일과 알람을 보내요");
        ppr.addView(iconBox(R.drawable.ic_person, INK, WHITE, 40, 22, -1));
        ppr.setOnClickListener(v -> { closeSettings.run(); together.people(); });
        box.addView(ppr);

        box.addView(fieldLabel("캘린더"));
        LinearLayout calRow = new LinearLayout(this);
        calRow.setGravity(Gravity.CENTER_VERTICAL);
        calRow.setBackground(round(BG, 14));
        calRow.setPadding(dp(16), dp(14), dp(12), dp(14));
        LinearLayout cc = new LinearLayout(this);
        cc.setOrientation(LinearLayout.VERTICAL);
        cc.addView(tv("기한 있는 항목을 캘린더에 추가", 16, T1, 1));
        Cal.Entry chosen = Cal.active(this) ? Cal.chosen(this) : null;
        TextView calSub = tv(chosen != null ? chosen.name + (chosen.account != null && !chosen.account.equals(chosen.name) ? " · " + chosen.account : "") : "날짜·시간을 말하면 일정으로 들어가요", 13, T3, 0);
        calSub.setPadding(0, dp(5), 0, 0);
        cc.addView(calSub);
        calRow.addView(cc, weight());
        Switch sw = new Switch(this);
        sw.setChecked(Cal.active(this));
        calRow.addView(sw);
        box.addView(calRow);
        sw.setOnCheckedChangeListener((b, on) -> {
            if (on && !Cal.hasPerm(this)) {
                ref[0].dismiss();
                requestPermissions(new String[]{Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR}, REQ_CAL);
                return;
            }
            Prefs.setCalOn(this, on);
            ref[0].dismiss();
            openSettings();
        });
        if (Cal.active(this)) {
            TextView pick = tv("넣을 캘린더 바꾸기", 14, 0xFF3182F6, 2);
            pick.setPadding(dp(2), dp(12), 0, 0);
            pick.setOnClickListener(v -> {
                List<Cal.Entry> all = Cal.calendars(this);
                if (all.isEmpty()) { Toast.makeText(this, "쓸 수 있는 캘린더가 없어요", Toast.LENGTH_SHORT).show(); return; }
                String[] names = new String[all.size()];
                int[] cols = new int[all.size()];
                for (int i = 0; i < names.length; i++) {
                    Cal.Entry e = all.get(i);
                    names[i] = e.name + (e.account != null && !e.account.equals(e.name) ? " (" + e.account + ")" : "");
                    cols[i] = T1;
                }
                ref[0].dismiss();
                sheetMenu("어느 캘린더에 넣을까요?", names, cols, null, w -> { Prefs.setCalId(this, all.get(w).id); openSettings(); });
            });
            box.addView(pick);
        }

        // 체크 방식
        box.addView(fieldLabel("완료 체크"));
        LinearLayout cr2 = settingRow("두 번 눌러서 완료", twoTap() ? "실수로 눌러도 바로 사라지지 않아요" : "한 번 누르면 바로 완료돼요");
        Switch csw = new Switch(this);
        csw.setChecked(twoTap());
        cr2.addView(csw);
        csw.setOnCheckedChangeListener((b, on) -> { getSharedPreferences("ui", MODE_PRIVATE).edit().putBoolean("twoTap", on).apply(); ref[0].dismiss(); openSettings(); });
        box.addView(cr2);

        // 말로 맞춘 알람
        box.addView(fieldLabel("알람 (\"2시간 뒤 알람 맞춰줘\"처럼 말하면 맞춰져요)"));
        int dv = Alarms.defVol(this), dt = Alarms.defTimes(this);
        LinearLayout ar = settingRow("기본 알람 설정", Alarms.soundName(this) + " · 크기 " + (dv == 0 ? "폰 그대로" : dv + "%")
                + " · " + (dt == 0 ? "끌 때까지" : dt + "번"));
        ImageView ach = new ImageView(this);
        ach.setImageResource(R.drawable.ic_chevron);
        ach.setColorFilter(T4);
        ar.addView(ach, lp(dp(20), dp(20)));
        ar.setOnClickListener(v -> { ref[0].dismiss(); alarmSheet(new Alarms.Alarm(), true); });
        box.addView(ar);
        if (!Alarms.canPopUp(this)) {
            LinearLayout pr0 = settingRow("알람 화면 바로 띄우기", "꺼져 있어요 · 눌러서 켜기");
            pr0.setOnClickListener(v -> { ref[0].dismiss(); popUpSheet(); });
            box.addView(pr0);
        }
        LinearLayout tr = settingRow("1분 뒤 시험 알람", "소리와 화면이 어떻게 나오는지 미리 들어 보세요");
        tr.setOnClickListener(v -> {
            Alarms.add(this, System.currentTimeMillis() + 60_000L, "시험 알람", 0);
            ref[0].dismiss();
            Toast.makeText(this, "1분 뒤에 울려요. 폰을 잠가 두면 알람 화면도 볼 수 있어요", Toast.LENGTH_LONG).show();
            refresh();
        });
        box.addView(tr);

        // 아침 요약
        box.addView(fieldLabel("아침 요약 알림"));
        LinearLayout br = settingRow("매일 남은 것 알려주기", Prefs.briefOn(this) ? "매일 " + hm(Prefs.briefMinutes(this)) + " · 눌러서 시간 바꾸기" : "꺼져 있어요");
        Switch bsw = new Switch(this);
        bsw.setChecked(Prefs.briefOn(this));
        br.addView(bsw);
        bsw.setOnCheckedChangeListener((b, on) -> {
            Prefs.setBrief(this, on, Prefs.briefMinutes(this));
            Brief.schedule(this);
            ref[0].dismiss();
            openSettings();
        });
        br.setOnClickListener(v -> {
            int mins = Prefs.briefMinutes(this);
            ref[0].dismiss();
            new TimePickerDialog(this, (tp, hh, mm) -> {
                Prefs.setBrief(this, true, hh * 60 + mm);
                Brief.schedule(this);
                openSettings();
            }, mins / 60, mins % 60, false).show();
        });
        box.addView(br);

        // 장소 알림
        box.addView(fieldLabel("장소 알림"));
        List<Db.Place> places = Db.get(this).places();
        LinearLayout pr = settingRow("등록한 장소 " + places.size() + "곳", places.isEmpty() ? "자주 가는 가게에서 등록해 두면 근처에서 알려줘요" : placeNames(places));
        ImageView pch = new ImageView(this);
        pch.setImageResource(R.drawable.ic_chevron);
        pch.setColorFilter(T4);
        pr.addView(pch, lp(dp(20), dp(20)));
        pr.setOnClickListener(v -> { ref[0].dismiss(); placesSheet(null); });
        box.addView(pr);

        // 바탕화면 위젯
        box.addView(fieldLabel("바탕화면 위젯"));
        Object[][] ws = {{"녹음 버튼 (1칸)", "누르면 바로 녹음해요", MemoWidget.class},
                {"남은 것 보기 (2×2칸)", "분류별 남은 개수와 말하기 버튼", ListWidget.class},
                {"말하기 막대 (4칸)", "말하기와 글로 적기를 한 줄에", BarWidget.class}};
        for (Object[] wi : ws) {
            LinearLayout wr = settingRow((String) wi[0], wi[1] + " · 눌러서 추가");
            wr.setOnClickListener(v -> {
                android.appwidget.AppWidgetManager am = getSystemService(android.appwidget.AppWidgetManager.class);
                if (am == null || !am.isRequestPinAppWidgetSupported()
                        || !am.requestPinAppWidget(new ComponentName(this, (Class<?>) wi[2]), null, null))
                    Toast.makeText(this, "바탕화면을 길게 눌러 위젯 → 음메에서 추가해 주세요", Toast.LENGTH_LONG).show();
            });
            box.addView(wr);
        }

        // 빠른 녹음
        box.addView(fieldLabel("빠른 녹음"));
        ComponentName alias = new ComponentName(this, getPackageName() + ".QuickRecord");
        boolean aliasOn = getPackageManager().getComponentEnabledSetting(alias) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        LinearLayout qr = settingRow("'바로 녹음' 아이콘 만들기", "갤럭시 측면 버튼 → '앱 열기'에서 이 아이콘을 고르면\n버튼 두 번 누르기로 바로 녹음돼요");
        Switch qsw = new Switch(this);
        qsw.setChecked(aliasOn);
        qr.addView(qsw);
        qsw.setOnCheckedChangeListener((b, on) -> getPackageManager().setComponentEnabledSetting(alias,
                on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP));
        box.addView(qr);
        TextView qh = tv("• 알림창을 내려 빠른 설정 편집(연필) → '음메 녹음' 버튼 추가\n• 앱 아이콘 길게 누르기 → 바로 녹음\n• 잠금화면에서도 빠른 설정 버튼으로 녹음돼요", 13, T3, 0);
        qh.setLineSpacing(dp(5), 1f);
        qh.setPadding(dp(4), dp(12), 0, 0);
        box.addView(qh);

        // 이용권
        box.addView(fieldLabel("정리 이용권"));
        String est = Entitlement.ownKey(this) ? "내 API 키로 정리 · 광고·횟수 제한 없음"
                : Entitlement.unlimited(this) ? "테스트 모드: 제한 없이 정리"
                : Entitlement.subscribed(this) ? "구독 중"
                : Entitlement.passActive(this) ? new SimpleDateFormat("M월 d일 a h시", Locale.KOREAN).format(new Date(Entitlement.passUntil(this))) + "까지 사용 가능"
                : "무료 정리 " + Entitlement.freeLeft(this) + "회 남음";
        LinearLayout er = settingRow("내 이용권", est + " · 눌러서 이용권 받기");
        er.setOnClickListener(v -> { ref[0].dismiss(); passSheet(); });
        box.addView(er);
        LinearLayout ur = settingRow("테스트: 제한 없이 쓰기", "출시 전 확인용이에요. 켜면 광고·횟수 제한 없이 정리돼요");
        Switch usw = new Switch(this);
        usw.setChecked(Entitlement.unlimited(this));
        ur.addView(usw);
        usw.setOnCheckedChangeListener((b, on) -> {
            Entitlement.setUnlimited(this, on);
            if (on) Classifier.retryWaiting(this);
            refresh();
        });
        LinearLayout.LayoutParams ul = lp(-1, -2);
        ul.topMargin = dp(8);
        box.addView(ur, ul);

        box.addView(fieldLabel("나눌 분류"));
        LinearLayout cr = settingRow("분류 만들기·이름 바꾸기", String.join(" · ", Prefs.cats(this)));
        ImageView cch = new ImageView(this);
        cch.setImageResource(R.drawable.ic_chevron);
        cch.setColorFilter(T4);
        cr.addView(cch, lp(dp(20), dp(20)));
        cr.setOnClickListener(v -> { ref[0].dismiss(); catsSheet(); });
        box.addView(cr);

        box.addView(fieldLabel("AI 모델 (보통은 그대로 두세요)"));
        EditText model = input(Prefs.model(this), Prefs.DEFAULT_MODEL);
        model.setSingleLine(true);
        box.addView(model);

        TextView save = button("저장", true);
        save.setOnClickListener(v -> {
            Prefs.save(this, key.getText().toString(), Prefs.catsRaw(this), model.getText().toString());
            keyDraft = null;
            if (!Prefs.key(this).isEmpty()) Classifier.enqueueAll(this, Db.get(this).unfinished());
            ref[0].dismiss();
            Toast.makeText(this, "저장했어요", Toast.LENGTH_SHORT).show();
            refresh();
        });
        LinearLayout.LayoutParams sl = lp(-1, dp(54));
        sl.topMargin = dp(28);
        box.addView(save, sl);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        ref[0] = sheet(sv);
        if (ref[0].getWindow() != null)
            ref[0].getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    // ---------- 분류 관리 ----------

    private void catsSheet() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(tv("분류 관리", 22, T1, 3));
        TextView sub = tv("눌러서 이름·설명·모양을 바꿀 수 있어요.\n설명을 적어 두면 AI가 그 기준으로 나눠요.", 14, T3, 0);
        sub.setLineSpacing(dp(3), 1f);
        sub.setPadding(0, dp(6), 0, dp(14));
        box.addView(sub);
        final Dialog[] ref = new Dialog[1];
        LinearLayout g = group();
        List<Prefs.Cat> defs = Prefs.catDefs(this);
        for (int i = 0; i < defs.size(); i++) {
            Prefs.Cat c = defs.get(i);
            if (i > 0) g.addView(divider(60));
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(12), dp(12), dp(12));
            int[] cc = Prefs.PALETTE[c.color % Prefs.PALETTE.length];
            row.addView(iconBox(iconRes(c.icon), cc[0], cc[1], 34, 19, 10));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(12), 0, 0, 0);
            col.addView(tv(c.name, 16, T1, 2));
            String h = c.hint.isEmpty() ? "설명 없음 · 이름 뜻으로 나눠요" : c.hint;
            if ("other".equals(c.role)) h += " · 항상 마지막";
            TextView ht = tv(h, 13, T3, 0);
            ht.setPadding(0, dp(3), 0, 0);
            ht.setMaxLines(1);
            ht.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(ht);
            row.addView(col, weight());
            ImageView ch = new ImageView(this);
            ch.setImageResource(R.drawable.ic_chevron);
            ch.setColorFilter(T4);
            row.addView(ch, lp(dp(20), dp(20)));
            final int idx = i;
            row.setOnClickListener(v -> { ref[0].dismiss(); catEditSheet(idx); });
            g.addView(row);
        }
        box.addView(g);
        TextView add = button("+ 새 분류 만들기", true);
        add.setOnClickListener(v -> { ref[0].dismiss(); catEditSheet(-1); });
        LinearLayout.LayoutParams al = lp(-1, dp(54));
        al.topMargin = dp(8);
        box.addView(add, al);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        ref[0] = sheet(sv);
    }

    /** idx < 0 이면 새로 만들기 */
    private void catEditSheet(int idx) {
        List<Prefs.Cat> defs = Prefs.catDefs(this);
        boolean isNew = idx < 0 || idx >= defs.size();
        int freeColor = 5;
        for (int i = Prefs.PALETTE.length - 1; i >= 0; i--) {
            boolean used = false;
            for (Prefs.Cat d : defs) if (d.color % Prefs.PALETTE.length == i) used = true;
            if (!used) freeColor = i;
        }
        Prefs.Cat cur = isNew ? new Prefs.Cat("", "label", freeColor, "", "") : defs.get(idx);
        final String[] icon = {cur.icon};
        final int[] color = {cur.color % Prefs.PALETTE.length};

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(tv(isNew ? "새 분류" : "분류 고치기", 22, T1, 3));

        box.addView(fieldLabel("이름"));
        EditText name = input(cur.name, "예: 이마트, 회사, 병원");
        name.setSingleLine(true);
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(12)});
        box.addView(name);

        box.addView(fieldLabel("여기에 넣을 것 (AI가 보는 설명)"));
        EditText hint = input(cur.hint, "예: 이마트에서 살 식재료와 생필품");
        hint.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        box.addView(hint);

        box.addView(fieldLabel("모양"));
        LinearLayout icons = new LinearLayout(this);
        LinearLayout colors = new LinearLayout(this);
        Runnable[] paint = new Runnable[1];
        paint[0] = () -> {
            icons.removeAllViews();
            colors.removeAllViews();
            int[] cc = Prefs.PALETTE[color[0]];
            for (String k : Prefs.ICONS) {
                boolean on = k.equals(icon[0]);
                View b = iconBox(iconRes(k), on ? cc[0] : T3, on ? cc[1] : BG, 42, 21, 12);
                LinearLayout.LayoutParams l = lp(dp(42), dp(42));
                l.rightMargin = dp(8);
                b.setLayoutParams(l);
                b.setOnClickListener(v -> { icon[0] = k; paint[0].run(); });
                icons.addView(b);
            }
            for (int i = 0; i < Prefs.PALETTE.length; i++) {
                final int ci = i;
                GradientDrawable dot = oval(Prefs.PALETTE[i][0]);
                if (i == color[0]) dot.setStroke(dp(3), T1);
                View d = new View(this);
                d.setBackground(dot);
                LinearLayout.LayoutParams l = lp(dp(32), dp(32));
                l.rightMargin = dp(10);
                d.setLayoutParams(l);
                d.setOnClickListener(v -> { color[0] = ci; paint[0].run(); });
                colors.addView(d);
            }
        };
        paint[0].run();
        android.widget.HorizontalScrollView hs1 = new android.widget.HorizontalScrollView(this);
        hs1.setHorizontalScrollBarEnabled(false);
        hs1.addView(icons);
        box.addView(hs1);
        android.widget.HorizontalScrollView hs2 = new android.widget.HorizontalScrollView(this);
        hs2.setHorizontalScrollBarEnabled(false);
        hs2.setPadding(0, dp(14), 0, 0);
        hs2.addView(colors);
        box.addView(hs2);

        final Dialog[] ref = new Dialog[1];
        TextView save = button("저장", true);
        save.setOnClickListener(v -> {
            String n = name.getText().toString().replace(",", " ").trim();
            if (n.isEmpty()) { Toast.makeText(this, "이름을 적어 주세요", Toast.LENGTH_SHORT).show(); return; }
            List<Prefs.Cat> all = Prefs.catDefs(this);
            for (int i = 0; i < all.size(); i++)
                if (all.get(i).name.equals(n) && i != idx) { Toast.makeText(this, "같은 이름이 이미 있어요", Toast.LENGTH_SHORT).show(); return; }
            String h = hint.getText().toString().trim();
            if (isNew) {
                all.add(all.size() - 1, new Prefs.Cat(n, icon[0], color[0], h, ""));
            } else {
                Prefs.Cat c = all.get(idx);
                String old = c.name;
                c.name = n; c.hint = h; c.icon = icon[0]; c.color = color[0];
                if (!old.equals(n)) {
                    Db.get(this).renameCategory(old, n);
                    if (screen == CAT && old.equals(catName)) catName = n;
                }
            }
            Prefs.saveCatDefs(this, all);
            ref[0].dismiss();
            Toast.makeText(this, "저장했어요", Toast.LENGTH_SHORT).show();
            refresh();
            catsSheet();
        });
        LinearLayout.LayoutParams sl = lp(-1, dp(54));
        sl.topMargin = dp(24);
        box.addView(save, sl);

        if (!isNew) {
            LinearLayout more = new LinearLayout(this);
            more.setGravity(Gravity.CENTER);
            more.setPadding(0, dp(14), 0, 0);
            boolean other = "other".equals(cur.role);
            if (idx > 0 && !other) {
                TextView up = tv("위로 올리기", 15, T2, 2);
                up.setPadding(dp(14), dp(6), dp(14), dp(6));
                up.setOnClickListener(v -> {
                    List<Prefs.Cat> all = Prefs.catDefs(this);
                    Prefs.Cat c = all.remove(idx);
                    all.add(idx - 1, c);
                    Prefs.saveCatDefs(this, all);
                    ref[0].dismiss();
                    refresh();
                    catsSheet();
                });
                more.addView(up);
            }
            if (!other) {
                TextView del = tv("분류 삭제", 15, RED, 2);
                del.setPadding(dp(14), dp(6), dp(14), dp(6));
                del.setOnClickListener(v -> {
                    ref[0].dismiss();
                    String otherName = Prefs.otherName(this);
                    int n = Db.get(this).countCategory(cur.name);
                    confirm("'" + cur.name + "' 분류를 지울까요?",
                            n > 0 ? "여기 있던 항목 " + n + "개는 '" + otherName + "'로 옮겨져요." : "비어 있는 분류예요.", "삭제", () -> {
                                List<Prefs.Cat> all = Prefs.catDefs(this);
                                Prefs.Cat c = Prefs.find(all, cur.name);
                                if (c != null) all.remove(c);
                                Prefs.saveCatDefs(this, all);
                                Db.get(this).renameCategory(cur.name, otherName);
                                if (screen == CAT && cur.name.equals(catName)) { screen = HOME; catName = null; }
                                refresh();
                                catsSheet();
                            });
                });
                more.addView(del);
            } else {
                TextView note = tv("어디에도 안 맞는 건 여기로 와요. 지울 수는 없어요.", 13, T3, 0);
                more.addView(note);
            }
            box.addView(more);
        }

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        ref[0] = sheet(sv);
        if (ref[0].getWindow() != null)
            ref[0].getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    LinearLayout settingRow(String title, String sub) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(round(BG, 14));
        row.setPadding(dp(16), dp(14), dp(12), dp(14));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv(title, 16, T1, 1));
        TextView st = tv(sub, 13, T3, 0);
        st.setLineSpacing(dp(3), 1f);
        st.setPadding(0, dp(5), 0, 0);
        col.addView(st);
        row.addView(col, weight());
        LinearLayout.LayoutParams rl = lp(-1, -2);
        rl.bottomMargin = dp(8);
        row.setLayoutParams(rl);
        return row;
    }

    static String hm(int minutes) {
        int h = minutes / 60, m = minutes % 60;
        return (h < 12 ? "오전 " : "오후 ") + (h % 12 == 0 ? 12 : h % 12) + (m == 0 ? "시" : ":" + String.format(Locale.ROOT, "%02d", m));
    }

    private static String placeNames(List<Db.Place> places) {
        StringBuilder sb = new StringBuilder();
        for (Db.Place p : places) { if (sb.length() > 0) sb.append(", "); sb.append(p.name); }
        return sb.toString();
    }

    /** 장소 목록 시트. cat이 있으면 그 카테고리만 보여주고 바로 추가할 수 있어요 */
    private void placesSheet(String cat) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(tv(cat == null ? "장소 알림" : cat + " 근처 알림", 22, T1, 3));
        TextView d = tv("등록한 곳 150m 안에 들어가면 그 목록의 남은 것을 알려줘요. 가게 안에서 '지금 위치 추가'를 누르세요.", 14, T3, 0);
        d.setLineSpacing(dp(4), 1f);
        d.setPadding(0, dp(8), 0, dp(14));
        box.addView(d);
        final Dialog[] ref = new Dialog[1];
        for (Db.Place p : Db.get(this).places()) {
            if (cat != null && !cat.equals(p.category)) continue;
            int[] cc = catColors(p.category);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(iconBox(R.drawable.ic_place, cc[0], cc[1], 30, 17, 10));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(12), 0, 0, 0);
            col.addView(tv(p.name, 16, T1, 1));
            TextView pc = tv(p.category, 13, T3, 0);
            pc.setPadding(0, dp(4), 0, 0);
            col.addView(pc);
            row.addView(col, weight());
            TextView del = tv("삭제", 14, RED, 2);
            del.setPadding(dp(12), dp(10), dp(4), dp(10));
            del.setOnClickListener(v -> {
                Places.unregister(this, p.id);
                Db.get(this).deletePlace(p.id);
                ref[0].dismiss();
                placesSheet(cat);
            });
            row.addView(del);
            box.addView(row, lp(-1, dp(60)));
        }
        if (!Places.hasBackground(this) && !Db.get(this).places().isEmpty()) {
            TextView warn = tv("위치 권한이 '항상 허용'이 아니면 앱을 닫았을 때 알림이 안 와요. 눌러서 바꾸기", 13, ORANGE, 2);
            warn.setLineSpacing(dp(3), 1f);
            warn.setPadding(0, dp(10), 0, 0);
            warn.setOnClickListener(v -> { ref[0].dismiss(); askBackground(); });
            box.addView(warn);
        }
        TextView add = button("지금 위치 추가", true);
        add.setOnClickListener(v -> {
            ref[0].dismiss();
            if (cat != null) addPlaceFlow(cat);
            else {
                List<String> cats = allCats();
                String[] arr = cats.toArray(new String[0]);
                int[] icons = new int[arr.length];
                int[] cols = new int[arr.length];
                for (int i = 0; i < arr.length; i++) { icons[i] = catIcon(arr[i]); cols[i] = catColors(arr[i])[0]; }
                sheetMenu("어떤 목록의 장소인가요?", arr, cols, icons, w -> addPlaceFlow(arr[w]));
            }
        });
        LinearLayout.LayoutParams al = lp(-1, dp(54));
        al.topMargin = dp(16);
        box.addView(add, al);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        ref[0] = sheet(sv);
    }

    private void addPlaceFlow(String cat) {
        if (!Places.hasFine(this)) {
            pendingPlaceCat = cat;
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
            return;
        }
        Toast.makeText(this, "지금 위치를 확인하고 있어요", Toast.LENGTH_SHORT).show();
        Places.current(this, loc -> {
            if (loc == null) {
                Toast.makeText(this, "위치를 찾지 못했어요. 위치(GPS)가 켜져 있는지 확인해 주세요", Toast.LENGTH_LONG).show();
                return;
            }
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.addView(tv("이 장소 이름", 20, T1, 3));
            EditText e = input(cat + " ", "예: 다이소 신림점");
            e.setSingleLine(true);
            e.setSelection(e.getText().length());
            LinearLayout.LayoutParams el = lp(-1, -2);
            el.topMargin = dp(16);
            el.bottomMargin = dp(18);
            box.addView(e, el);
            final Dialog[] ref = new Dialog[1];
            TextView save = button("저장", true);
            save.setOnClickListener(v -> {
                String name = e.getText().toString().trim();
                if (name.isEmpty()) name = cat;
                Db.get(this).addPlace(cat, name, loc.getLatitude(), loc.getLongitude());
                Places.registerAll(this);
                ref[0].dismiss();
                Toast.makeText(this, name + " 등록했어요", Toast.LENGTH_SHORT).show();
                if (!Places.hasBackground(this)) askBackground();
                else refresh();
            });
            box.addView(save, lp(-1, dp(54)));
            ref[0] = sheet(box);
            if (ref[0].getWindow() != null)
                ref[0].getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            e.requestFocus();
        });
    }

    private void askBackground() {
        if (Build.VERSION.SDK_INT < 29) return;
        confirmPlain("위치를 '항상 허용'으로 바꿔 주세요",
                "앱을 닫아 둔 상태에서도 가게 근처에서 알림을 받으려면 필요해요. 다음 화면에서 '항상 허용'을 골라 주세요.",
                "설정하기", () -> requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, REQ_BG));
    }

    private void confirmPlain(String title, String body, String yes, Runnable onYes) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(tv(title, 20, T1, 3));
        TextView b = tv(body, 15, T3, 0);
        b.setLineSpacing(dp(4), 1f);
        b.setPadding(0, dp(10), 0, dp(24));
        box.addView(b);
        final Dialog[] ref = new Dialog[1];
        LinearLayout row = new LinearLayout(this);
        TextView no = button("나중에", false);
        no.setOnClickListener(v -> ref[0].dismiss());
        row.addView(no, new LinearLayout.LayoutParams(0, dp(54), 1));
        TextView ok = button(yes, true);
        ok.setOnClickListener(v -> { ref[0].dismiss(); onYes.run(); });
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(0, dp(54), 1);
        ol.leftMargin = dp(8);
        row.addView(ok, ol);
        box.addView(row);
        ref[0] = sheet(box);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        if (req == REQ_LOC) {
            if (Places.hasFine(this) && pendingPlaceCat != null) addPlaceFlow(pendingPlaceCat);
            else if (!Places.hasFine(this)) Toast.makeText(this, "위치 권한이 있어야 장소를 등록할 수 있어요", Toast.LENGTH_LONG).show();
            pendingPlaceCat = null;
            return;
        }
        if (req == REQ_BG) {
            Places.registerAll(this);
            refresh();
            return;
        }
        if (req != REQ_CAL) return;
        if (Cal.hasPerm(this)) {
            Prefs.setCalOn(this, true);
            Cal.Entry e = Cal.chosen(this);
            if (e != null) Prefs.setCalId(this, e.id);
            Toast.makeText(this, "캘린더 연결됨", Toast.LENGTH_SHORT).show();
            Cal.fill(this, null);
        } else {
            Toast.makeText(this, "캘린더 권한이 있어야 일정을 넣을 수 있어요", Toast.LENGTH_LONG).show();
        }
        refresh();
        openSettings();
    }

    // ---------- 재생 ----------

    private void togglePlay(Db.Memo m) {
        if (playingMemo == m.id) { stopPlayer(); refresh(); return; }
        if (m.path == null) return;
        stopPlayer();
        try {
            player = new MediaPlayer();
            player.setDataSource(m.path);
            player.setOnCompletionListener(p -> { stopPlayer(); refresh(); });
            player.prepare();
            player.start();
            playingMemo = m.id;
        } catch (Exception e) {
            stopPlayer();
            Toast.makeText(this, "재생할 수 없어요", Toast.LENGTH_SHORT).show();
        }
        refresh();
    }

    private void stopPlayer() {
        if (player != null) {
            try { player.release(); } catch (Exception ignored) { }
            player = null;
        }
        playingMemo = -1;
    }
}
