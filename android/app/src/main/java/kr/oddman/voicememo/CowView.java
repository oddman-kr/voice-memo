package kr.oddman.voicememo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.view.View;

/** 녹음 중 고개를 끄덕이며 듣는 젖소. 말소리가 크면 살짝 커지고 더 크게 끄덕여요 */
public class CowView extends View {
    private final Drawable face;
    private final boolean calm;
    private float target, level;
    private boolean running;

    public CowView(Context c) {
        super(c);
        face = c.getDrawable(R.drawable.art_face);
        calm = Settings.Global.getFloat(c.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
    }

    public void setLevel(float v) { target = v; }

    @Override
    protected void onAttachedToWindow() { super.onAttachedToWindow(); running = true; postInvalidateOnAnimation(); }

    @Override
    protected void onDetachedFromWindow() { running = false; super.onDetachedFromWindow(); }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        float w = getWidth(), h = getHeight();
        float s = Math.min(w * 0.92f, h * 0.94f);
        s = Math.min(s, 330 * d);
        level += (target - level) * (target > level ? 0.4f : 0.1f);
        c.save();
        c.translate(w / 2f, h / 2f);
        if (!calm) {
            double t = (System.currentTimeMillis() % 1500) / 1500.0 * 2 * Math.PI;
            float a = 0.5f + level;
            c.translate(0, (float) (-Math.sin(t) * 4 * d * a));
            c.rotate((float) (Math.sin(t) * 1.8f * a));
            float k = 0.95f + 0.05f * level;
            c.scale(k, k);
        }
        int half = Math.round(s / 2f);
        face.setBounds(-half, -half, half, half);
        face.draw(c);
        c.restore();
        if (running && !calm) postInvalidateOnAnimation();
    }
}
