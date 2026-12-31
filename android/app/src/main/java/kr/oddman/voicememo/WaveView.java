package kr.oddman.voicememo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** 말한 만큼 왼쪽부터 쌓이는 파형. 가득 차면 옆으로 흘러가요 */
public class WaveView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] v = new float[400];
    private int n = 0;

    public WaveView(Context c) { super(c); }

    public void push(float level) {
        if (n == v.length) { System.arraycopy(v, 1, v, 0, n - 1); n--; }
        v[n++] = level;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        float bw = 5 * d, step = 9 * d, h = getHeight(), cy = h / 2f;
        int cols = Math.max(1, (int) ((getWidth() + 4 * d) / step));
        float x0 = (getWidth() - (cols * step - 4 * d)) / 2f;
        int from = Math.max(0, n - cols);
        for (int i = 0; i < cols; i++) {
            int k = from + i;
            boolean has = k < n;
            float bh = has ? Math.max(bw, v[k] * v[k] * h) : bw;
            p.setColor(!has ? 0xFFC9CCD3 : k >= n - 3 ? 0xFFE8476A : 0xFF1E1E24);
            float x = x0 + i * step;
            c.drawRoundRect(x, cy - bh / 2, x + bw, cy + bh / 2, bw / 2, bw / 2, p);
        }
    }
}
