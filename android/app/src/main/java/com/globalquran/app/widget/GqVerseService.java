package com.globalquran.app.widget;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.util.TypedValue;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import com.globalquran.app.R;

import java.util.ArrayList;
import java.util.List;

/** The scrolling part of the verse widget: the whole verse, line by line, and the translation under it. */
public class GqVerseService extends RemoteViewsService {
    @Override public RemoteViewsFactory onGetViewFactory(Intent intent) { return new Rows(getApplicationContext(), intent.getData()); }

    private static final class Rows implements RemoteViewsFactory {
        private final Context c;
        private final GqShared.Place place;
        private final int width;
        private final boolean large;
        private List<Bitmap> lines = new ArrayList<>();
        private String translation = "";

        /** gqw://verse/{widget}/{surah:ayah}/{translation}/{width px}/{large} */
        Rows(Context context, Uri data) {
            c = context;
            List<String> p = data.getPathSegments();
            place = GqShared.Place.parse(p.get(1), 0);
            width = Integer.parseInt(p.get(p.size() - 2));
            large = "1".equals(p.get(p.size() - 1));
        }

        @Override public void onCreate() { }

        @Override public void onDataSetChanged() {   // a background thread: it may ask the network
            GqText.Verse v = place == null ? null : GqText.verse(c, place);
            if (v == null) { lines = new ArrayList<>(); translation = ""; return; }
            float size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, large ? 25 : 21, c.getResources().getDisplayMetrics());
            lines = GqDraw.lines(c, v.arabic, width, size);
            translation = v.translation;
        }

        @Override public void onDestroy() { lines = new ArrayList<>(); }
        @Override public int getCount() { return lines.size() + (translation.isEmpty() ? 0 : 1); }

        @Override public RemoteViews getViewAt(int position) {
            List<Bitmap> now = lines;
            RemoteViews row;
            if (position < now.size()) {
                row = new RemoteViews(c.getPackageName(), R.layout.gqw_verse_line);
                row.setImageViewBitmap(R.id.gqw_line, now.get(position));
            } else {
                row = new RemoteViews(c.getPackageName(), R.layout.gqw_verse_translation);
                row.setTextViewText(R.id.gqw_translation, translation);
                row.setTextViewTextSize(R.id.gqw_translation, TypedValue.COMPLEX_UNIT_DIP, large ? 14.5f : 13f);
            }
            if (place != null) row.setOnClickFillInIntent(R.id.gqw_row, new Intent().setData(GqWidgets.openUri(place, null, false)));
            return row;
        }

        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean hasStableIds() { return false; }
    }
}
