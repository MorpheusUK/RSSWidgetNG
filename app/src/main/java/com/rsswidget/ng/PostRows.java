package com.rsswidget.ng;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Parcel;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;

public final class PostRows extends RemoteViewsService {
    @Override public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new Rows(getApplicationContext(), intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0));
    }

    // Leave room for the widget header and other transactions sharing Binder's buffer.
    private static final int COLLECTION_BUDGET = 384 * 1024;

    static RemoteViews.RemoteCollectionItems collection(Context context, List<Store.Post> posts) {
        Rows rows = new Rows(context, AppWidgetManager.INVALID_APPWIDGET_ID);
        rows.load(posts);
        RemoteViews.RemoteCollectionItems.Builder items = new RemoteViews.RemoteCollectionItems.Builder();
        int bytes = 0;
        Parcel parcel = Parcel.obtain();
        try {
            for (int i = 0; i < posts.size(); i++) {
                RemoteViews row = rows.getViewAt(i);
                row.writeToParcel(parcel, 0);
                bytes += parcel.dataSize() + Long.BYTES;
                if (bytes > COLLECTION_BUDGET) return null;
                parcel.setDataSize(0);
                parcel.setDataPosition(0);
                items.addItem(i, row);
            }
            return items.build();
        } finally {
            parcel.recycle();
        }
    }

    private static final class Rows implements RemoteViewsFactory {
        private final Context context;
        private final Store store;
        private final int widgetId;
        private Set<String> readPosts = Set.of();
        private List<Store.Post> posts = List.of();
        private String titleFont;
        private String summaryFont;
        private int titleSize;
        private int summarySize;
        private DateTimeFormatter publicationTime;
        private int summaryLength;
        private boolean thumbnails;
        private int thumbnailView;

        Rows(Context context, int widgetId) {
            this.context = context;
            this.widgetId = widgetId;
            store = new Store(context);
        }

        @Override public void onCreate() { onDataSetChanged(); }

        @Override public synchronized void onDataSetChanged() {
            load(store.widgetPosts(widgetId));
        }

        private void load(List<Store.Post> posts) {
            this.posts = posts;
            readPosts = store.readPosts();
            publicationTime = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm").withZone(ZoneId.systemDefault());
            titleFont = Store.FONTS[store.settings.getInt("title_font", 0)];
            summaryFont = Store.FONTS[store.settings.getInt("font", 0)];
            titleSize = store.settings.getInt("title_size", 16);
            summarySize = store.settings.getInt("size", 14);
            summaryLength = store.settings.getInt("summary", 180);
            thumbnails = store.settings.getBoolean("thumbnails", true);
            thumbnailView = switch (store.settings.getInt("thumbnail_position", 1)) {
                case 0 -> R.id.thumbnail_left;
                case 2 -> R.id.thumbnail_top;
                default -> R.id.thumbnail_right;
            };
        }

        @Override public synchronized void onDestroy() { posts = List.of(); }
        @Override public synchronized int getCount() { return posts.size(); }
        @Override public int getViewTypeCount() { return 1; }
        @Override public boolean hasStableIds() { return false; }
        @Override public long getItemId(int position) { return position; }
        @Override public RemoteViews getLoadingView() { return null; }

        @Override public synchronized RemoteViews getViewAt(int position) {
            if (position < 0 || position >= posts.size()) return null;
            Store.Post post = posts.get(position);
            RemoteViews row = new RemoteViews(context.getPackageName(), R.layout.post);
            FeedWidget.setText(row, R.id.post_title, post.title(), titleFont, titleSize);
            boolean read = readPosts.contains(post.url());
            row.setViewVisibility(R.id.read_indicator, read ? View.VISIBLE : View.GONE);
            String provider = post.provider() + (read ? " · Read" : "");
            FeedWidget.setText(row, R.id.provider, provider, summaryFont, Math.max(10, summarySize - 2));
            row.setViewVisibility(R.id.post_date, post.date() == 0 ? View.GONE : View.VISIBLE);
            if (post.date() != 0) {
                String published = publicationTime.format(Instant.ofEpochMilli(post.date()));
                FeedWidget.setText(row, R.id.post_date, published, summaryFont, 12);
            }
            String summary = FeedXml.limit(post.summary(), summaryLength);
            if (summaryLength > 0 && summary.length() < post.summary().length()) {
                summary = FeedXml.limit(summary, summaryLength - 1) + "…";
            }
            FeedWidget.setText(row, R.id.summary, summary, summaryFont, summarySize);
            row.setViewVisibility(R.id.summary, summary.isEmpty() ? View.GONE : View.VISIBLE);

            Icon thumbnail = thumbnails && !post.image().isEmpty() ? thumbnail(post.image()) : null;
            row.setViewVisibility(R.id.thumbnail_left, thumbnail != null && thumbnailView == R.id.thumbnail_left ? View.VISIBLE : View.GONE);
            row.setViewVisibility(R.id.thumbnail_right, thumbnail != null && thumbnailView == R.id.thumbnail_right ? View.VISIBLE : View.GONE);
            row.setViewVisibility(R.id.thumbnail_top, thumbnail != null && thumbnailView == R.id.thumbnail_top ? View.VISIBLE : View.GONE);
            if (thumbnail != null) row.setImageViewIcon(thumbnailView, thumbnail);
            row.setOnClickFillInIntent(R.id.post, new Intent().putExtra(ArticleActivity.URL, post.url()));
            return row;
        }

        private Icon thumbnail(String url) {
            File image = store.thumbnail(url);
            if (!image.isFile()) return null;
            try {
                byte[] jpeg = Files.readAllBytes(image.toPath());
                return jpeg.length == 0 ? null : Icon.createWithData(jpeg, 0, jpeg.length);
            } catch (IOException e) {
                return null;
            }
        }
    }
}




