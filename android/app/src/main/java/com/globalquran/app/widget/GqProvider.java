package com.globalquran.app.widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;

/** The system asks for a drawing when a widget is added, resized, after a restart, and every half hour; the app and the player ask on each change. */
public abstract class GqProvider extends AppWidgetProvider {
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) { GqWidgets.update(context); }
    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) { GqWidgets.update(context); }
}
