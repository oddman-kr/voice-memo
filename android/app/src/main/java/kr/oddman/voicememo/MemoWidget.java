package kr.oddman.voicememo;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 1×1 위젯. 세 가지 위젯을 한꺼번에 새로 그리는 일도 여기서 해요 */
public class MemoWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) { updateAll(c); }

    private static int[] ids(Context c, AppWidgetManager m, Class<?> k) { return m.getAppWidgetIds(new ComponentName(c, k)); }

    private static PendingIntent record(Context c) {
        Intent i = new Intent(c, RecordActivity.class)
                .putExtra(RecordActivity.EXTRA_TOGGLE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, 10, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static PendingIntent open(Context c, int code, String cat, boolean write) {
        Intent i = new Intent(c, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (cat != null) i.putExtra("cat", cat);
        if (write) i.putExtra("write", true);
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    public static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        boolean r = RecordService.recording;
        int[] a = ids(c, m, MemoWidget.class);
        if (a != null && a.length > 0) {
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
            v.setImageViewResource(R.id.w_icon, r ? R.drawable.ic_stop : R.drawable.ic_mic);
            v.setTextViewText(R.id.w_label, r ? "저장" : "녹음");
            v.setOnClickPendingIntent(R.id.w_root, record(c));
            m.updateAppWidget(a, v);
        }
        a = ids(c, m, BarWidget.class);
        if (a != null && a.length > 0) {
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_bar);
            v.setTextViewText(R.id.wb_text, r ? "듣고 있어요 · 누르면 저장" : "눌러서 말하기");
            v.setImageViewResource(R.id.wb_mic, r ? R.drawable.ic_stop : R.drawable.ic_mic);
            v.setInt(R.id.wb_mic, "setBackgroundResource", r ? R.drawable.w_mic_rec : R.drawable.w_mic);
            v.setInt(R.id.wb_mic, "setColorFilter", r ? 0xFFFFFFFF : 0xFF1E1E24);
            v.setOnClickPendingIntent(R.id.wb_text, record(c));
            v.setOnClickPendingIntent(R.id.wb_mic, record(c));
            v.setOnClickPendingIntent(R.id.wb_pen, open(c, 30, null, true));
            v.setOnClickPendingIntent(R.id.wb_cow, open(c, 40, null, false));
            m.updateAppWidget(a, v);
        }
        a = ids(c, m, ListWidget.class);
        if (a != null && a.length > 0) m.updateAppWidget(a, list(c, r));
    }

    private static RemoteViews list(Context c, boolean r) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_list);
        Map<String, Integer> n = Db.get(c).openCounts();
        int total = 0;
        for (int k : n.values()) total += k;
        List<Map.Entry<String, Integer>> top = new ArrayList<>(n.entrySet());
        top.removeIf(e -> e.getValue() <= 0);
        top.sort((x, y) -> y.getValue() - x.getValue());
        v.setTextViewText(R.id.wl_total, String.valueOf(total));
        int[] row = {R.id.wl_r0, R.id.wl_r1, R.id.wl_r2}, dot = {R.id.wl_d0, R.id.wl_d1, R.id.wl_d2},
                name = {R.id.wl_n0, R.id.wl_n1, R.id.wl_n2}, cnt = {R.id.wl_c0, R.id.wl_c1, R.id.wl_c2};
        for (int i = 0; i < 3; i++) {
            if (top.isEmpty()) { v.setViewVisibility(row[i], View.GONE); continue; }
            boolean has = i < top.size();
            v.setViewVisibility(row[i], has ? View.VISIBLE : View.INVISIBLE);
            if (!has) continue;
            String cat = top.get(i).getKey();
            Prefs.Cat pc = Prefs.cat(c, cat);
            v.setInt(dot[i], "setColorFilter", pc == null ? 0xFF6B7684 : Prefs.PALETTE[Math.max(0, pc.color) % Prefs.PALETTE.length][0]);
            v.setTextViewText(name[i], cat);
            v.setTextViewText(cnt[i], String.valueOf(top.get(i).getValue()));
            v.setOnClickPendingIntent(row[i], open(c, 20 + i, cat, false));
        }
        v.setViewVisibility(R.id.wl_empty, top.isEmpty() ? View.VISIBLE : View.GONE);
        v.setImageViewResource(R.id.wl_mic, r ? R.drawable.ic_stop : R.drawable.ic_mic);
        v.setTextViewText(R.id.wl_talk_t, r ? "저장하기" : "말하기");
        v.setOnClickPendingIntent(R.id.wl_talk, record(c));
        v.setOnClickPendingIntent(R.id.wl_root, open(c, 40, null, false));
        return v;
    }
}
