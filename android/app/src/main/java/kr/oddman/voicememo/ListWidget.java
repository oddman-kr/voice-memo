package kr.oddman.voicememo;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;

/** 2×2 위젯: 분류별 남은 개수 + 말하기 */
public class ListWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) { MemoWidget.updateAll(c); }
}
