package com.rsswidget.ng;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.format.DateFormat;
import android.text.style.TypefaceSpan;
import android.util.TypedValue;
import android.widget.RemoteViews;
import java.util.Date;
import java.util.List;

public final class FeedWidget extends AppWidgetProvider {
    private static final String REFRESH = "com.rsswidget.ng.REFRESH";

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        updateAll(context);
        RefreshWorker.schedule(context);
        Store store = new Store(context);
        if (store.intervalMinutes() > 0 && store.refreshState.getLong("last_refresh", 0) == 0) {
            RefreshWorker.manual(context);
        }
    }

    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        updateAll(context);
    }

    @Override public void onDeleted(Context context, int[] ids) {
        Store store = new Store(context);
        for (int id : ids) store.selectFeeds(id, null);
    }

    @Override public void onRestored(Context context, int[] oldIds, int[] newIds) {
        new Store(context).restoreWidgets(oldIds, newIds);
    }

    @Override public void onDisabled(Context context) {
        RefreshWorker.schedule(context);
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (REFRESH.equals(intent.getAction())) {
            RefreshWorker.manual(context);
        } else {
            super.onReceive(context, intent);
        }
    }

    static synchronized void updateAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        ComponentName component = new ComponentName(context, FeedWidget.class);
        int[] ids = manager.getAppWidgetIds(component);
        for (int id : ids) update(context, manager, id);
    }

    private static void update(Context context, AppWidgetManager manager, int id) {
        Store store = new Store(context);
        String status = store.refreshState.getString("status", "");
        boolean refreshing = RefreshWorker.isRefreshing();
        if (!refreshing && status.equals(context.getString(R.string.refresh_in_progress))) status = "";
        long last = store.refreshState.getLong("last_refresh", 0);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget);
        views.setInt(R.id.widget_background, "setImageAlpha", Math.round(store.settings.getInt("opacity", 90) * 2.55f));

        String font = Store.FONTS[0];
        int size = 16;
        String refreshed = context.getString(R.string.never_refreshed);
        if (last > 0) {
            Date date = new Date(last);
            refreshed = DateFormat.getDateFormat(context).format(date) + " " + DateFormat.getTimeFormat(context).format(date);
        }
        setText(views, R.id.widget_title, store.widgetTitle(), font, size);
        List<Store.Post> posts = store.widgetPosts(id);
        setText(views, R.id.last_refresh, refreshed + (status.isEmpty() || posts.isEmpty() ? "" : "\n" + status),
                font, Math.max(10, size - 4));
        views.setViewVisibility(R.id.refresh, refreshing ? android.view.View.INVISIBLE : android.view.View.VISIBLE);
        views.setViewVisibility(R.id.refresh_progress, refreshing ? android.view.View.VISIBLE : android.view.View.GONE);
        views.setOnClickPendingIntent(R.id.refresh, PendingIntent.getBroadcast(context, 0,
                new Intent(context, FeedWidget.class).setAction(REFRESH), PendingIntent.FLAG_IMMUTABLE));
        views.setOnClickPendingIntent(R.id.settings, PendingIntent.getActivity(context, id,
                new Intent(context, SettingsActivity.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        views.setViewVisibility(R.id.share_diagnostics, store.settings.getBoolean(Diagnostics.ENABLED, false)
                ? android.view.View.VISIBLE : android.view.View.GONE);
        views.setOnClickPendingIntent(R.id.share_diagnostics, PendingIntent.getActivity(context, 0,
                new Intent(context, DiagnosticShareActivity.class), PendingIntent.FLAG_IMMUTABLE));
        views.setPendingIntentTemplate(R.id.posts, PendingIntent.getActivity(context, 0,
                new Intent(context, ArticleActivity.class).setAction(Intent.ACTION_VIEW), PendingIntent.FLAG_MUTABLE));

        RemoteViews.RemoteCollectionItems items = PostRows.collection(context, posts);
        if (items != null) views.setRemoteAdapter(R.id.posts, items);
        else views.setRemoteAdapter(R.id.posts, new Intent(context, PostRows.class)
                .setData(Uri.fromParts("rsswidget", Integer.toString(id), null))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id));
        views.setEmptyView(R.id.posts, R.id.empty);
        if (store.widgetFeeds(id).isEmpty() && !store.feeds().isEmpty()) {
            views.setTextViewText(R.id.empty, "Choose feeds for this widget in Settings.");
        } else if (!store.feeds().isEmpty()) {
            views.setTextViewText(R.id.empty, status.isEmpty() ? "No posts to display." : status);
        }
        manager.updateAppWidget(id, views);
        if (items == null) manager.notifyAppWidgetViewDataChanged(id, R.id.posts);
    }

    static void setText(RemoteViews views, int id, String value, String font, int size) {
        SpannableString text = new SpannableString(value);
        if (!value.isEmpty()) text.setSpan(new TypefaceSpan(font), 0, value.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        views.setTextViewText(id, text);
        views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, size);
    }
}




