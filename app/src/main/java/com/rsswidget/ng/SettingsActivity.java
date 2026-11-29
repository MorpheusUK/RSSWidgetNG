package com.rsswidget.ng;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.function.IntConsumer;

public final class SettingsActivity extends Activity {
    private static final int IMPORT = 1;
    private static final int EXPORT = 2;
    private static final ExecutorService FILE_IO = Executors.newSingleThreadExecutor();
    private Store store;
    private LinearLayout settings;
    private LinearLayout feedList;
    private Button interval;
    private int widgetId;
    private final SharedPreferences.OnSharedPreferenceChangeListener healthChanged = (preferences, key) -> {
        if (key != null && key.startsWith(Store.FEED_HEALTH)) showFeeds();
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        widgetId = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        AppWidgetManager widgets = AppWidgetManager.getInstance(this);
        int[] ids = widgets.getAppWidgetIds(new ComponentName(this, FeedWidget.class));
        if (java.util.Arrays.stream(ids).noneMatch(id -> id == widgetId)) {
            widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
        }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        SystemInsets.apply(root, true);
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(toolbar, ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_back);
        back.setContentDescription(getString(R.string.close_settings));
        android.util.TypedValue ripple = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
        back.setBackgroundResource(ripple.resourceId);
        back.setOnClickListener(view -> finish());
        toolbar.addView(back, dp(48), dp(48));
        TextView title = new TextView(this);
        title.setText(R.string.settings);
        title.setTextSize(24);
        title.setAccessibilityHeading(true);
        toolbar.addView(title);

        ScrollView scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        settings = new LinearLayout(this);
        settings.setOrientation(LinearLayout.VERTICAL);
        settings.setPadding(dp(20), dp(12), dp(20), dp(24));
        scroll.addView(settings);
        setContentView(root);

        text("Appearance and refresh settings apply to all widgets. To choose feeds for a widget, open its gear icon.", 14);

        heading("Feeds");
        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            button(settings, "Choose feeds for this widget", this::chooseWidgetFeeds);
        }
        Button importButton = button(settings, "Import OPML", () -> pickFile(IMPORT));
        importButton.setContentDescription("Import OPML and replace the feed list");
        button(settings, "Export OPML", () -> pickFile(EXPORT));
        button(settings, "Add feed", () -> editFeed(-1));
        feedList = new LinearLayout(this);
        feedList.setOrientation(LinearLayout.VERTICAL);
        settings.addView(feedList);
        showFeeds();

        heading("Appearance");
        Button widgetTitle = button(settings, getString(R.string.widget_title_value, store.widgetTitle()), null);
        widgetTitle.setOnClickListener(view -> editWidgetTitle(widgetTitle));
        choice("Summary font", "font", Store.FONT_NAMES, 0);
        numberButton("Summary size", "size", 14, 10, 32, " sp");
        choice("Post title font", "title_font", Store.FONT_NAMES, 0);
        numberButton("Post title size", "title_size", 16, 10, 36, " sp");
        opacity();
        numberButton("Summary length", "summary", 180, 0, Store.MAX_SUMMARY, " characters");
        choice("Sort posts", "sort", new String[]{"Published · newest first", "Published · oldest first", "Feed provider · A–Z"}, 0);
        choice("Open posts in", "internal", new String[]{"Default browser", "In-app browser"}, 0);

        heading("Thumbnails");
        Switch showThumbnails = toggle("Show thumbnails", "thumbnails", true, false);
        Button thumbnailPosition = choice("Thumbnail position", "thumbnail_position", new String[]{"Left", "Right", "Top"}, 1);
        thumbnailPosition.setEnabled(showThumbnails.isChecked());
        showThumbnails.setOnCheckedChangeListener((view, checked) -> {
            store.settings.edit().putBoolean("thumbnails", checked).apply();
            thumbnailPosition.setEnabled(checked);
            changed(false);
        });

        heading("Post filters");
        toggle("Hide read posts", "hide_read", false, false);
        numberButton("Maximum posts", "max_posts", 0, 0, 1000, " posts");
        numberButton("Maximum post age", "max_age_days", 0, 0, 365, " days");
        text("Use 0 for no limit. With an age limit, posts without dates are hidden.", 14);

        heading("Refresh");
        interval = button(settings, "", this::selectInterval);
        updateIntervalLabel();
        text("Android schedules automatic refresh in the background. Minute intervals start at 15.", 14);
        toggle("Refresh only on Wi-Fi", "wifi", false, true);
        toggle("Allow refresh while roaming", "roaming", false, true);

        toggle(getString(R.string.diagnostic_log), Diagnostics.ENABLED, false, false);

        TextView version = text(getString(R.string.version_footer, BuildConfig.VERSION_NAME), 14);
        version.setPadding(0, dp(24), 0, dp(4));
        TextView website = text(getString(R.string.website_footer), 14);
        website.setText(getText(R.string.website_footer));
        website.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        text(getString(R.string.copyright_footer), 14);
    }

    @Override protected void onStart() {
        super.onStart();
        store.refreshState.registerOnSharedPreferenceChangeListener(healthChanged);
        showFeeds();
    }

    @Override protected void onStop() {
        store.refreshState.unregisterOnSharedPreferenceChangeListener(healthChanged);
        super.onStop();
    }

    private void chooseWidgetFeeds() {
        List<Store.Feed> feeds = store.feedsForExport();
        if (feeds.isEmpty()) {
            toast("Add feeds first");
            return;
        }
        Set<String> selected = store.selectedFeeds(widgetId);
        String[] labels = new String[feeds.size()];
        boolean[] checked = new boolean[feeds.size()];
        for (int i = 0; i < feeds.size(); i++) {
            Store.Feed feed = feeds.get(i);
            labels[i] = feed.title();
            checked[i] = selected == null || selected.contains(feed.url());
        }
        new AlertDialog.Builder(this).setTitle("Feeds for this widget")
                .setMultiChoiceItems(labels, checked, (dialog, index, enabled) -> checked[index] = enabled)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Use all feeds", (dialog, which) -> {
                    store.selectFeeds(widgetId, null);
                    changed(false);
                })
                .setPositiveButton("Save selection", (dialog, which) -> {
                    Set<String> urls = new HashSet<>();
                    for (int i = 0; i < feeds.size(); i++) {
                        if (checked[i]) urls.add(feeds.get(i).url());
                    }
                    store.selectFeeds(widgetId, urls);
                    changed(false);
                }).show();
    }

    private void editWidgetTitle(Button control) {
        EditText input = input(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, store.widgetTitle());
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        input.setHint(R.string.app_name);
        input.selectAll();
        new AlertDialog.Builder(this).setTitle(R.string.widget_title_label).setView(field(input))
                .setNegativeButton("Cancel", null).setPositiveButton("Save", (dialog, which) -> {
                    String title = input.getText().toString().strip();
                    if (title.isEmpty()) store.settings.edit().remove("widget_title").apply();
                    else store.settings.edit().putString("widget_title", title).apply();
                    control.setText(getString(R.string.widget_title_value, store.widgetTitle()));
                    changed(false);
                }).show();
    }

    private void showFeeds() {
        feedList.removeAllViews();
        List<Store.Feed> feeds = store.feeds();
        if (feeds.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No feeds added");
            feedList.addView(empty);
        }
        for (int i = 0; i < feeds.size(); i++) {
            int index = i;
            Store.Feed feed = feeds.get(i);
            String label = feed.title().isBlank() ? feed.url() : feed.title() + "\n" + feed.url();
            Store.FeedHealth health = store.feedHealth(feed);
            String lastSuccess = "Never refreshed successfully";
            if (health.lastSuccess() > 0) {
                Date date = new Date(health.lastSuccess());
                lastSuccess = "Last successful refresh · " + DateFormat.getDateFormat(this).format(date)
                        + " " + DateFormat.getTimeFormat(this).format(date);
            }
            label += "\n" + lastSuccess;
            if (!health.error().isEmpty()) label += "\n" + health.error();
            Button edit = button(feedList, label, () -> editFeed(index));
            edit.setAllCaps(false);
        }
    }

    private void editFeed(int index) {
        List<Store.Feed> feeds = store.feeds();
        if (index < 0 && feeds.size() >= Store.MAX_FEEDS) {
            toast("You can add up to 100 feeds");
            return;
        }
        Store.Feed original = index < 0 ? new Store.Feed("", "") : feeds.get(index);
        EditText input = input(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, original.url());
        input.setHint("https://example.com/feed.xml");
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(index < 0 ? "Add feed" : "Edit feed URL")
                .setView(field(input)).setNegativeButton("Cancel", null).setPositiveButton("Save", null);
        if (index >= 0) {
            builder.setNeutralButton("Remove", (dialog, which) -> {
                feeds.remove(index);
                saveFeeds(feeds);
            });
        }
        AlertDialog dialog = builder.create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String url = FeedXml.webUrl(input.getText().toString(), "");
            if (url.isEmpty()) {
                input.setError("Enter a valid HTTP or HTTPS feed URL");
                return;
            }
            for (int i = 0; i < feeds.size(); i++) {
                if (i != index && feeds.get(i).url().equals(url)) {
                    input.setError("This feed is already in the list");
                    return;
                }
            }
            Store.Feed feed = new Store.Feed(url, url.equals(original.url()) ? original.title() : "");
            if (index < 0) feeds.add(feed);
            else {
                feeds.set(index, feed);
                if (!url.equals(original.url())) store.replaceSelectedFeed(original.url(), url);
            }
            saveFeeds(feeds);
            dialog.dismiss();
        });
    }

    private void saveFeeds(List<Store.Feed> feeds) {
        List<String> previous = new java.util.ArrayList<>();
        for (Store.Feed feed : store.feeds()) previous.add(feed.url());
        boolean added = feeds.stream().anyMatch(feed -> !previous.contains(feed.url()));
        store.saveFeeds(feeds);
        store.prunePosts();
        store.refreshState.edit().remove("status").apply();
        showFeeds();
        changed(true);
        if (added && store.intervalMinutes() > 0 && RefreshWorker.hasWidget(this)) {
            RefreshWorker.manual(this, true);
        }
    }

    private void pickFile(int action) {
        Intent intent = new Intent(action == IMPORT ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(action == IMPORT ? "*/*" : "text/x-opml");
        if (action == EXPORT) intent.putExtra(Intent.EXTRA_TITLE, "rss-feeds.opml");
        startActivityForResult(intent, action);
    }

    @Override protected void onActivityResult(int action, int result, Intent data) {
        super.onActivityResult(action, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (action == IMPORT) {
            FILE_IO.execute(() -> {
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    List<Store.Feed> imported = FeedXml.importOpml(new ByteArrayInputStream(RefreshWorker.readLimited(input)));
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        new AlertDialog.Builder(this).setTitle("Replace feed list?")
                                .setMessage("Import " + imported.size() + " feeds from this OPML file.")
                                .setNegativeButton("Cancel", null).setPositiveButton("Replace", (dialog, which) -> {
                                    saveFeeds(imported);
                                    toast("Imported " + imported.size() + " feeds");
                                }).show();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> toast("Could not import OPML. Check the file format and feed URLs."));
                }
            });
        } else if (action == EXPORT) {
            FILE_IO.execute(() -> {
                List<Store.Feed> feeds = store.feedsForExport();
                try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
                    if (output == null) throw new IllegalStateException("Could not open output");
                    FeedXml.exportOpml(output, feeds);
                } catch (Exception e) {
                    runOnUiThread(() -> toast("Could not export OPML"));
                    return;
                }
                runOnUiThread(() -> toast("Exported " + feeds.size() + " feeds"));
            });
        }
    }

    private void selectInterval() {
        new AlertDialog.Builder(this).setTitle("Automatic refresh")
                .setItems(Store.INTERVALS, (dialog, unit) -> {
                    if (unit == 0) setInterval(0, 1);
                    else {
                        int min = unit == 1 ? 15 : 1;
                        int max = switch (unit) { case 1 -> 1440; case 2 -> 168; default -> 365; };
                        int current = store.settings.getInt("unit", 2) == unit
                                ? store.settings.getInt("interval", min) : min;
                        numberDialog(Store.INTERVALS[unit], current, min, max, value -> setInterval(unit, value));
                    }
                }).show();
    }

    private void setInterval(int unit, int intervalValue) {
        store.settings.edit().putInt("unit", unit).putInt("interval", intervalValue).apply();
        updateIntervalLabel();
        changed(true);
    }

    private void updateIntervalLabel() {
        int unit = store.settings.getInt("unit", 2);
        int value = store.settings.getInt("interval", 1);
        String[] units = {"", "minute", "hour", "day"};
        interval.setText(unit == 0 ? "Automatic refresh · Manual only"
                : "Automatic refresh · Every " + value + " " + units[unit] + (value == 1 ? "" : "s"));
    }

    private void opacity() {
        int saved = store.settings.getInt("opacity", 90);
        TextView label = text("Background opacity · " + saved + "%", 16);
        SeekBar slider = new SeekBar(this);
        slider.setContentDescription("Background opacity");
        slider.setMax(100);
        slider.setProgress(saved);
        settings.addView(slider);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean dragging;

            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                label.setText("Background opacity · " + value + "%");
                if (fromUser) {
                    store.settings.edit().putInt("opacity", value).apply();
                    if (!dragging) changed(false);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                changed(false);
            }
        });
    }

    private Switch toggle(String label, String key, boolean defaultValue, boolean reschedule) {
        Switch control = new Switch(this);
        control.setText(label);
        control.setMinHeight(dp(48));
        control.setChecked(store.settings.getBoolean(key, defaultValue));
        control.setOnCheckedChangeListener((view, checked) -> {
            if (Diagnostics.ENABLED.equals(key)) Diagnostics.setEnabled(store, checked);
            else store.settings.edit().putBoolean(key, checked).apply();
            changed(reschedule);
        });
        settings.addView(control);
        return control;
    }

    private Button choice(String label, String key, String[] values, int fallback) {
        boolean browser = key.equals("internal");
        int selected = browser ? (store.settings.getBoolean(key, false) ? 1 : 0)
                : store.settings.getInt(key, fallback);
        Button control = button(settings, label + " · " + values[selected], null);
        control.setOnClickListener(view -> new AlertDialog.Builder(this).setTitle(label)
                .setItems(values, (dialog, index) -> {
                    if (browser) store.settings.edit().putBoolean(key, index == 1).apply();
                    else store.settings.edit().putInt(key, index).apply();
                    control.setText(label + " · " + values[index]);
                    changed(false);
                }).show());
        return control;
    }

    private void numberButton(String label, String key, int fallback, int min, int max, String suffix) {
        Button control = button(settings, label + " · " + store.settings.getInt(key, fallback) + suffix, null);
        control.setOnClickListener(view -> numberDialog(label, store.settings.getInt(key, fallback), min, max, value -> {
            store.settings.edit().putInt(key, value).apply();
            control.setText(label + " · " + value + suffix);
            changed(false);
        }));
    }

    private void numberDialog(String title, int current, int min, int max, IntConsumer save) {
        EditText input = input(InputType.TYPE_CLASS_NUMBER, Integer.toString(current));
        input.selectAll();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title).setMessage("Enter " + min + "–" + max)
                .setView(field(input)).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int value;
            try {
                value = Integer.parseInt(input.getText().toString());
            } catch (NumberFormatException e) {
                value = -1;
            }
            if (value < min || value > max) {
                input.setError("Enter a number from " + min + " to " + max);
                return;
            }
            save.accept(value);
            dialog.dismiss();
        });
    }

    private EditText input(int type, String initial) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(type);
        input.setText(initial);
        return input;
    }

    private LinearLayout field(EditText input) {
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(24), dp(4), dp(24), 0);
        box.addView(input, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        return box;
    }

    private TextView text(String label, int size) {
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextSize(size);
        settings.addView(text);
        return text;
    }

    private void heading(String label) {
        TextView heading = text(label, 20);
        heading.setPadding(0, dp(18), 0, dp(4));
        heading.setAccessibilityHeading(true);
    }

    private Button button(LinearLayout parent, String label, Runnable click) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        parent.addView(button, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (click != null) button.setOnClickListener(view -> click.run());
        return button;
    }

    private void changed(boolean reschedule) {
        FeedWidget.updateAll(this);
        if (reschedule) RefreshWorker.schedule(this);
    }

    private void toast(String message) {
        if (!isDestroyed()) Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private int dp(int size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }
}

