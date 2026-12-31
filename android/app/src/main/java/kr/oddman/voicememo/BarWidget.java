package kr.oddman.voicememo;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;

/** 4×1 위젯: 말하기 + 글로 적기 */
public class BarWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) { MemoWidget.updateAll(c); }
}
