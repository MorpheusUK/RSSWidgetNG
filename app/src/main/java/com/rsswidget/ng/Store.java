package com.rsswidget.ng;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

final class Store {
    record Feed(String url, String title) {}
    record FeedHealth(long lastSuccess, String error) {}
    private static final String READ_POSTS = "read_posts";
    private static final int READ_HISTORY_LIMIT = 5000;
    private static final String WIDGET_FEEDS = "widget_feeds_";
    static final String FEED_HEALTH = "feed_health_";
    record Post(String title, String url, String provider, String summary, long date, String image) {
        JSONObject json() throws JSONException {
            return new JSONObject().put("title", title).put("url", url).put("provider", provider)
                    .put("summary", summary).put("date", date).put("image", image);
        }

        static Post read(JSONObject row) {
            return new Post(row.optString("title"), row.optString("url"), row.optString("provider"),
                    row.optString("summary"), row.optLong("date"), row.optString("image"));
        }
    }

    static final int MAX_FEEDS = 100;
    static final int MAX_SUMMARY = 2000;
    static final String[] FONT_NAMES = {"System sans", "Serif", "Monospace", "Condensed"};
    static final String[] FONTS = {"sans-serif", "serif", "monospace", "sans-serif-condensed"};
    static final String[] INTERVALS = {"Manual only", "Minutes", "Hours", "Days"};
    private static final long[] MINUTES = {0, 1, 60, 1440};

    final Context context;
    final SharedPreferences settings;
    final SharedPreferences refreshState;
    private final SharedPreferences cache;

    Store(Context context) {
        this.context = context;
        settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
        cache = context.getSharedPreferences("feed_cache", Context.MODE_PRIVATE);
        refreshState = context.getSharedPreferences("refresh_state", Context.MODE_PRIVATE);
        migrateRefreshState(settings, refreshState);
    }

    private static synchronized void migrateRefreshState(SharedPreferences settings, SharedPreferences refreshState) {
        if (!settings.contains("last_refresh") && !settings.contains("status")) return;
        SharedPreferences.Editor state = refreshState.edit();
        if (settings.contains("last_refresh") && !refreshState.contains("last_refresh")) {
            state.putLong("last_refresh", settings.getLong("last_refresh", 0));
        }
        if (settings.contains("status") && !refreshState.contains("status")) {
            state.putString("status", settings.getString("status", ""));
        }
        state.apply();
        settings.edit().remove("last_refresh").remove("status").apply();
    }

    String widgetTitle() {
        return settings.getString("widget_title", context.getString(R.string.app_name));
    }

    List<Feed> feeds() {
        List<Feed> result = new ArrayList<>();
        JSONArray rows = array(settings.getString("feeds", "[]"));
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null) result.add(new Feed(row.optString("url"), row.optString("title")));
        }
        return result;
    }

    void saveFeeds(List<Feed> feeds) {
        JSONArray rows = new JSONArray();
        try {
            for (Feed feed : feeds) {
                rows.put(new JSONObject().put("url", feed.url()).put("title", feed.title()));
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        settings.edit().putString("feeds", rows.toString()).apply();
    }

    Set<String> selectedFeeds(int widgetId) {
        return settings.getStringSet(WIDGET_FEEDS + widgetId, null);
    }

    List<Feed> widgetFeeds(int widgetId) {
        Set<String> selected = selectedFeeds(widgetId);
        List<Feed> feeds = feeds();
        if (selected != null) feeds.removeIf(feed -> !selected.contains(feed.url()));
        return feeds;
    }

    void selectFeeds(int widgetId, Set<String> urls) {
        SharedPreferences.Editor edit = settings.edit();
        if (urls == null) edit.remove(WIDGET_FEEDS + widgetId);
        else edit.putStringSet(WIDGET_FEEDS + widgetId, urls);
        edit.apply();
    }

    void restoreWidgets(int[] oldIds, int[] newIds) {
        List<Set<String>> selections = new ArrayList<>();
        SharedPreferences.Editor edit = settings.edit();
        for (int id : oldIds) {
            selections.add(selectedFeeds(id));
            edit.remove(WIDGET_FEEDS + id);
        }
        for (int i = 0; i < newIds.length; i++) {
            Set<String> urls = selections.get(i);
            if (urls == null) edit.remove(WIDGET_FEEDS + newIds[i]);
            else edit.putStringSet(WIDGET_FEEDS + newIds[i], urls);
        }
        edit.apply();
    }

    void replaceSelectedFeed(String oldUrl, String newUrl) {
        SharedPreferences.Editor edit = settings.edit();
        for (String key : settings.getAll().keySet()) {
            if (!key.startsWith(WIDGET_FEEDS)) continue;
            Set<String> urls = new HashSet<>(settings.getStringSet(key, Set.of()));
            if (urls.remove(oldUrl)) {
                urls.add(newUrl);
                edit.putStringSet(key, urls);
            }
        }
        edit.apply();
    }

    Set<String> readPosts() {
        Set<String> result = new LinkedHashSet<>();
        JSONArray history = array(refreshState.getString(READ_POSTS, "[]"));
        for (int i = 0; i < history.length(); i++) result.add(history.optString(i));
        return result;
    }

    boolean markRead(String url) {
        synchronized (Store.class) {
            Set<String> history = readPosts();
            if (!history.add(url)) return false;
            if (history.size() > READ_HISTORY_LIMIT) {
                var oldest = history.iterator();
                oldest.next();
                oldest.remove();
            }
            refreshState.edit().putString(READ_POSTS, new JSONArray(history).toString()).apply();
            return true;
        }
    }

    List<Post> widgetPosts(int widgetId) {
        return filterPosts(loadPosts(widgetFeeds(widgetId)), settings.getBoolean("hide_read", false) ? readPosts() : Set.of(),
                settings.getInt("max_posts", 0), settings.getInt("max_age_days", 0),
                settings.getInt("sort", 0), System.currentTimeMillis());
    }

    static List<Post> filterPosts(List<Post> posts, Set<String> hidden, int limit, int ageDays, int order, long now) {
        long cutoff = now - TimeUnit.DAYS.toMillis(ageDays);
        posts.removeIf(post -> hidden.contains(post.url())
                || (ageDays > 0 && (post.date() == 0 || post.date() < cutoff)));
        if (limit > 0 && posts.size() > limit) {
            sort(posts, 0);
            posts.subList(limit, posts.size()).clear();
        }
        sort(posts, order);
        return posts;
    }

    List<Post> posts() {
        List<Post> posts = loadPosts(feeds());
        sort(posts, settings.getInt("sort", 0));
        return posts;
    }

    private List<Post> loadPosts(List<Feed> feeds) {
        List<Post> result = new ArrayList<>();
        for (Feed feed : feeds) {
            JSONArray rows = cachedPosts(feed);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row != null) result.add(Post.read(row));
            }
        }
        return result;
    }

    static void sort(List<Post> posts, int sortOrder) {
        Comparator<Post> datedFirst = Comparator.comparing(post -> post.date() == 0);
        Comparator<Post> published = Comparator.comparingLong(Post::date);
        Comparator<Post> recent = datedFirst.thenComparing(published.reversed());
        Comparator<Post> order = switch (sortOrder) {
            case 1 -> datedFirst.thenComparing(published);
            case 2 -> Comparator.comparing(Post::provider, String.CASE_INSENSITIVE_ORDER).thenComparing(recent);
            default -> recent;
        };
        posts.sort(order);
    }

    List<Feed> feedsForExport() {
        List<Feed> result = new ArrayList<>();
        for (Feed feed : feeds()) {
            JSONObject stored = cachedFeed(feed);
            String publisherTitle = stored == null ? "" : stored.optString("title");
            if (stored == null) {
                JSONObject first = cachedPosts(feed).optJSONObject(0);
                if (first != null) publisherTitle = first.optString("provider");
            }
            result.add(new Feed(feed.url(), FeedXml.exportTitle(feed, publisherTitle)));
        }
        return result;
    }

    private JSONObject cachedFeed(Feed feed) {
        try {
            return new JSONObject(cache.getString(feed.url(), "{}"));
        } catch (JSONException e) {
            return null;
        }
    }

    private JSONArray cachedPosts(Feed feed) {
        JSONObject stored = cachedFeed(feed);
        JSONArray posts = stored == null ? null : stored.optJSONArray("posts");
        return posts != null ? posts : array(cache.getString(feed.url(), "[]"));
    }

    void savePosts(Map<Feed, FeedXml.ParsedFeed> refreshed) {
        SharedPreferences.Editor edit = cache.edit();
        List<Feed> active = feeds();
        try {
            for (var entry : refreshed.entrySet()) {
                Feed feed = entry.getKey();
                if (!active.contains(feed)) continue;
                JSONArray rows = new JSONArray();
                FeedXml.ParsedFeed parsed = entry.getValue();
                for (Post post : parsed.posts()) rows.put(post.json());
                edit.putString(feed.url(), new JSONObject().put("title", parsed.title()).put("posts", rows).toString());
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        edit.apply();
    }

    FeedHealth feedHealth(Feed feed) {
        String key = FEED_HEALTH + feed.url();
        return new FeedHealth(refreshState.getLong(key + "_success", 0),
                refreshState.getString(key + "_error", ""));
    }

    void recordFeedHealth(Feed feed, String error) {
        if (!feeds().contains(feed)) return;
        String key = FEED_HEALTH + feed.url();
        SharedPreferences.Editor edit = refreshState.edit();
        if (error.isEmpty()) edit.putLong(key + "_success", System.currentTimeMillis()).remove(key + "_error");
        else edit.putString(key + "_error", error);
        edit.apply();
    }

    void prunePosts() {
        SharedPreferences.Editor edit = cache.edit();
        List<String> active = new ArrayList<>();
        for (Feed feed : feeds()) active.add(feed.url());
        for (String key : cache.getAll().keySet()) {
            if (!active.contains(key)) edit.remove(key);
        }
        edit.apply();
        Set<String> healthKeys = new HashSet<>();
        for (String url : active) {
            healthKeys.add(FEED_HEALTH + url + "_success");
            healthKeys.add(FEED_HEALTH + url + "_error");
        }
        SharedPreferences.Editor health = refreshState.edit();
        for (String key : refreshState.getAll().keySet()) {
            if (key.startsWith(FEED_HEALTH) && !healthKeys.contains(key)) health.remove(key);
        }
        health.apply();
    }

    File thumbnail(String url) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
            StringBuilder key = new StringBuilder();
            for (byte part : digest) key.append(String.format(Locale.ROOT, "%02x", part & 255));
            return new File(new File(context.getCacheDir(), "thumbnails"), key + ".jpg");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    long intervalMinutes() {
        int unit = settings.getInt("unit", 2);
        return intervalMinutes(unit, settings.getInt("interval", 1));
    }

    static long intervalMinutes(int unit, int value) {
        return value * MINUTES[unit];
    }

    private static JSONArray array(String json) {
        try {
            return new JSONArray(json);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }
}


