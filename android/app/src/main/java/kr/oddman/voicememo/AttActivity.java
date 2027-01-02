package kr.oddman.voicememo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** 사진·영상 크게 보기. 두 손가락으로 키우고, 옆으로 밀어 넘겨요 */
public class AttActivity extends Activity {
    private List<Att> all = new ArrayList<>();
    private int at = 0;
    private FrameLayout stage;
    private TextView title;
    private VideoView video;

    static void open(Context c, List<Att> l, Att a) {
        long[] ids = new long[l.size()];
        int at = 0;
        for (int i = 0; i < ids.length; i++) { ids[i] = l.get(i).id; if (l.get(i).id == a.id) at = i; }
        c.startActivity(new Intent(c, AttActivity.class).putExtra("ids", ids).putExtra("at", at));
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        long[] ids = getIntent().getLongArrayExtra("ids");
        for (long id : ids == null ? new long[0] : ids) { Att a = Db.get(this).att(id); if (a != null) all.add(a); }
        at = Math.min(b == null ? getIntent().getIntExtra("at", 0) : b.getInt("at"), Math.max(0, all.size() - 1));
        if (all.isEmpty()) { finish(); return; }
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setFitsSystemWindows(true);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));
        bar.addView(icon(R.drawable.ic_back, "닫기", this::finish));
        title = new TextView(this);
        title.setTextColor(Color.WHITE);
        title.setTextSize(15);
        title.setSingleLine(true);
        title.setGravity(Gravity.CENTER);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(icon(R.drawable.ic_share, "공유하기", this::share));
        bar.addView(icon(R.drawable.ic_trash, "지우기", this::del));
        root.addView(bar);
        stage = new FrameLayout(this);
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        show();
    }

    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); o.putInt("at", at); }

    @Override protected void onPause() { super.onPause(); if (video != null) video.pause(); }

    private View icon(int res, String label, Runnable run) {
        ImageView v = new ImageView(this);
        v.setImageResource(res);
        v.setColorFilter(Color.WHITE);
        v.setPadding(dp(12), dp(12), dp(12), dp(12));
        v.setContentDescription(label);
        v.setOnClickListener(x -> run.run());
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        return v;
    }

    private void msg(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(0xFFBBBBBB);
        t.setTextSize(16);
        t.setGravity(Gravity.CENTER);
        stage.removeAllViews();
        stage.addView(t, new FrameLayout.LayoutParams(-1, -1));
    }

    private void move(int d) {
        if (at + d < 0 || at + d >= all.size()) return;
        at += d;
        show();
    }

    private void show() {
        Att a = all.get(at);
        title.setText(all.size() > 1 ? (at + 1) + " / " + all.size() : a.name);
        if (video != null) { video.stopPlayback(); video = null; }
        msg("여는 중");
        int my = at;
        Att.IO.execute(() -> {
            File f = a.ready(this);
            Bitmap b = f == null || a.video() ? null : Att.decode(f, 2048);
            runOnUiThread(() -> {
                if (isDestroyed() || my != at || all.isEmpty()) return;
                if (f == null) { msg("파일을 불러오지 못했어요\n인터넷 연결을 확인해 주세요"); return; }
                stage.removeAllViews();
                if (a.video()) {
                    video = new VideoView(this);
                    MediaController mc = new MediaController(this);
                    if (all.size() > 1) mc.setPrevNextListeners(v -> move(1), v -> move(-1));
                    video.setMediaController(mc);
                    video.setOnErrorListener((m, w, e) -> { msg("이 폰에서 재생할 수 없는 영상이에요"); return true; });
                    video.setVideoPath(f.getPath());
                    stage.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
                    video.setOnPreparedListener(m -> { if (video != null) { video.start(); mc.setAnchorView(stage); } });
                } else if (b == null) {
                    msg("열 수 없는 사진이에요");
                } else {
                    stage.addView(new Zoom(this, b), new FrameLayout.LayoutParams(-1, -1));
                }
            });
        });
    }

    private void share() {
        Att a = all.get(at);
        File f = a.file(this);
        if (!f.exists()) return;
        Uri u = AttProvider.uri(f);
        Intent i = new Intent(Intent.ACTION_SEND).setType(a.mime).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("", u));
        startActivity(Intent.createChooser(i, null));
    }

    private void del() {
        Att a = all.get(at);
        new AlertDialog.Builder(this).setMessage((a.video() ? "이 영상" : "이 사진") + "을 메모에서 지울까요?" + (Sync.pc(this) ? "\nPC에서도 함께 지워져요." : ""))
                .setNegativeButton("취소", null)
                .setPositiveButton("지우기", (d, w) -> {
                    Db.get(this).deleteAtt(this, a);
                    Sync.touch(this);
                    all.remove(at);
                    Toast.makeText(this, "지웠어요", Toast.LENGTH_SHORT).show();
                    if (all.isEmpty()) { finish(); return; }
                    at = Math.min(at, all.size() - 1);
                    show();
                }).show();
    }

    private class Zoom extends ImageView {
        private final Matrix m = new Matrix();
        private final Bitmap b;
        private float base = 1, scale = 1;
        private final ScaleGestureDetector sd;
        private final GestureDetector gd;

        Zoom(Context c, Bitmap b) {
            super(c);
            this.b = b;
            setImageBitmap(b);
            setScaleType(ScaleType.MATRIX);
            sd = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) { zoom(d.getScaleFactor(), d.getFocusX(), d.getFocusY()); return true; }
            });
            gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent e) { return true; }
                @Override public boolean onDoubleTap(MotionEvent e) { zoom(scale > 1.2f ? 1 / scale : 2.5f, e.getX(), e.getY()); return true; }
                @Override public boolean onScroll(MotionEvent a, MotionEvent e, float x, float y) { if (scale > 1.01f) { m.postTranslate(-x, -y); fix(); } return true; }
                @Override public boolean onFling(MotionEvent a, MotionEvent e, float vx, float vy) {
                    if (scale <= 1.01f && Math.abs(vx) > Math.abs(vy) * 1.5f && Math.abs(vx) > dp(200)) move(vx < 0 ? 1 : -1);
                    return true;
                }
            });
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            base = Math.min(w / (float) b.getWidth(), h / (float) b.getHeight());
            scale = 1;
            m.setScale(base, base);
            fix();
        }

        private void zoom(float f, float x, float y) {
            float n = Math.max(1, Math.min(8, scale * f));
            m.postScale(n / scale, n / scale, x, y);
            scale = n;
            fix();
        }

        private void fix() {
            RectF r = new RectF(0, 0, b.getWidth(), b.getHeight());
            m.mapRect(r);
            float dx = r.width() <= getWidth() ? (getWidth() - r.width()) / 2 - r.left : r.left > 0 ? -r.left : r.right < getWidth() ? getWidth() - r.right : 0;
            float dy = r.height() <= getHeight() ? (getHeight() - r.height()) / 2 - r.top : r.top > 0 ? -r.top : r.bottom < getHeight() ? getHeight() - r.bottom : 0;
            m.postTranslate(dx, dy);
            setImageMatrix(m);
        }

        @Override
        @SuppressWarnings("ClickableViewAccessibility")
        public boolean onTouchEvent(MotionEvent e) { sd.onTouchEvent(e); gd.onTouchEvent(e); return true; }
    }
}
