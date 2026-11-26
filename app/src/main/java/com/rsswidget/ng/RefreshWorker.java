package com.rsswidget.ng;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Html;
import android.util.AtomicFile;
import android.util.Log;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Objects;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public final class RefreshWorker extends JobService {
    private static volatile boolean refreshing;

    static boolean isRefreshing() {
        return refreshing;
    }

    private static final int AUTO = 1;
    private static final int MANUAL = 2;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final int LIMIT = 3 * 1024 * 1024;
    private static final int THUMBNAIL_SIZE = 80;
    private record Run(JobParameters job, FutureTask<Void> task) {}
    private final Map<Integer, Run> running = new HashMap<>();
    private final Handler main = new Handler(Looper.getMainLooper());

    static void schedule(Context context) {
        Store store = new Store(context);
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        long minutes = store.intervalMinutes();
        if (minutes == 0 || store.feeds().isEmpty() || !hasWidget(context)) {
            scheduler.cancel(AUTO);
        } else {
            enqueue(context, store, scheduler, AUTO, TimeUnit.MINUTES.toMillis(minutes));
        }
        if (scheduler.getPendingJob(MANUAL) != null) {
            if (store.feeds().isEmpty() || !hasWidget(context)) scheduler.cancel(MANUAL);
            else enqueue(context, store, scheduler, MANUAL, 0);
        }
    }

    static boolean hasWidget(Context context) {
        return AppWidgetManager.getInstance(context)
                .getAppWidgetIds(new ComponentName(context, FeedWidget.class)).length != 0;
    }

    static void manual(Context context) {
        manual(context, false);
    }

    static void manual(Context context, boolean feedsChanged) {
        Store store = new Store(context);
        if (store.feeds().isEmpty()) return;
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (feedsChanged) scheduler.cancel(MANUAL);
        enqueue(context, store, scheduler, MANUAL, 0);
    }

    static String schedulerSnapshot(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        Store store = new Store(context);
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        NetworkCapabilities caps = connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
        String network = caps == null ? "none" : "internet=" + caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                + ", Wi-Fi=" + caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                + ", VPN=" + caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                + ", non-roaming=" + caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING);
        return "Active network: " + network
                + "\nWi-Fi only=" + store.settings.getBoolean("wifi", false)
                + ", roaming allowed=" + store.settings.getBoolean("roaming", false)
                + "\nManual job: " + describeJob(scheduler, MANUAL)
                + "\nAutomatic job: " + describeJob(scheduler, AUTO);
    }

    private static String describeJob(JobScheduler scheduler, int id) {
        JobInfo job = scheduler.getPendingJob(id);
        if (job == null) return "not scheduled";
        String details = "scheduled, expedited=" + job.isExpedited();
        if (Build.VERSION.SDK_INT >= 36) {
            return details + ", Android reason codes=" + Arrays.toString(scheduler.getPendingJobReasons(id));
        }
        if (Build.VERSION.SDK_INT >= 34) {
            return details + ", Android reason code=" + scheduler.getPendingJobReason(id);
        }
        return details;
    }

    private static void enqueue(Context context, Store store, JobScheduler scheduler, int id, long interval) {
        boolean wifi = store.settings.getBoolean("wifi", false);
        boolean roaming = store.settings.getBoolean("roaming", false);
        NetworkRequest requiredNetwork = null;
        if (id == AUTO) {
            NetworkRequest.Builder network = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN);
            if (wifi) network.addTransportType(NetworkCapabilities.TRANSPORT_WIFI);
            if (!roaming) network.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING);
            requiredNetwork = network.build();
        }

        JobInfo current = scheduler.getPendingJob(id);
        if (current != null && current.getIntervalMillis() == interval
                && Objects.equals(current.getRequiredNetwork(), requiredNetwork)) {
            Diagnostics.record(store, "Job " + id + " already scheduled");
            return;
        }
        Diagnostics.record(store, "Scheduling job " + id + ", intervalMs=" + interval
                + ", Wi-Fi only=" + wifi + ", roaming allowed=" + roaming);
        JobInfo.Builder job = new JobInfo.Builder(id, new ComponentName(context, RefreshWorker.class));
        if (requiredNetwork != null) job.setRequiredNetwork(requiredNetwork);
        int result;
        if (id == AUTO) {
            result = scheduler.schedule(job.setPeriodic(interval).setPersisted(true).build());
        } else {
            result = scheduler.schedule(job.setExpedited(true).build());
            Diagnostics.record(store, "Expedited schedule result=" + result);
            if (result != JobScheduler.RESULT_SUCCESS) {
                result = scheduler.schedule(job.setExpedited(false).build());
            }
            if (result == JobScheduler.RESULT_SUCCESS) publish(store, "Refresh queued…");
        }
        Diagnostics.record(store, "Job " + id + " schedule result=" + result);
        if (result != JobScheduler.RESULT_SUCCESS) {
            publish(store, "Android could not schedule a refresh");
        }
    }

    @Override public boolean onStartJob(JobParameters job) {
        Store store = new Store(getApplicationContext());
        Diagnostics.record(store, "Android started job " + job.getJobId() + ", network assigned=" + (job.getNetwork() != null));
        FutureTask<Void> task = new FutureTask<>(() -> {
            boolean retry = false;
            try {
                if (job.getJobId() == MANUAL) {
                    refreshManually(store);
                } else if (job.getNetwork() == null) {
                    publish(store, "Refresh waiting for a connection");
                    retry = true;
                } else {
                    refresh(store, job.getNetwork());
                }
            } catch (RuntimeException e) {
                Diagnostics.record(store, "Refresh failed: " + e.getClass().getSimpleName());
                Log.w("RSS Widget", "Refresh failed", e);
                publish(new Store(getApplicationContext()), "Could not complete refresh");
                retry = true;
            } finally {
                boolean wasRefreshing = refreshing;
                refreshing = false;
                if (!Thread.currentThread().isInterrupted()) {
                    boolean reschedule = retry;
                    main.post(() -> {
                        Run run = running.get(job.getJobId());
                        if (run != null && run.job() == job) {
                            running.remove(job.getJobId());
                            Diagnostics.record(store, "Finished job " + job.getJobId() + ", retry=" + reschedule);
                            jobFinished(job, reschedule);
                        }
                    });
                }
                if (wasRefreshing) FeedWidget.updateAll(store.context);
            }
            return null;
        });
        running.put(job.getJobId(), new Run(job, task));
        EXECUTOR.execute(task);
        return true;
    }

    @Override public boolean onStopJob(JobParameters job) {
        Diagnostics.record(new Store(this), "Android stopped job " + job.getJobId() + ", reason=" + job.getStopReason());
        Run run = running.remove(job.getJobId());
        if (run != null) run.task().cancel(true);
        return true;
    }

    private void refreshManually(Store store) {
        ConnectivityManager connectivity = store.context.getSystemService(ConnectivityManager.class);
        Network network = connectivity.getActiveNetwork();
        NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            publish(store, "No internet connection available");
        } else if (store.settings.getBoolean("wifi", false) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            publish(store, "Refresh requires Wi-Fi");
        } else if (!store.settings.getBoolean("roaming", false)
                && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)) {
            publish(store, "Refresh requires a non-roaming connection");
        } else {
            refresh(store, network);
        }
    }

    private void refresh(Store store, Network network) {
        List<Store.Feed> feeds = store.feeds();
        if (feeds.isEmpty()) return;
        refreshing = true;
        publish(store, store.context.getString(R.string.refresh_in_progress));
        Map<Store.Feed, FeedXml.ParsedFeed> refreshed = new HashMap<>();
        int feedNumber = 0;
        for (Store.Feed feed : feeds) {
            feedNumber++;
            if (Thread.currentThread().isInterrupted()) return;
            try {
                Response response = download(network, feed.url());
                FeedXml.ParsedFeed parsed = FeedXml.parse(new ByteArrayInputStream(response.bytes()), feed,
                        response.url(), RefreshWorker::plain);
                refreshed.put(feed, parsed);
                Diagnostics.record(store, "Feed " + feedNumber + " of " + feeds.size() + ": " + parsed.posts().size() + " posts");
            } catch (Exception e) {
                Diagnostics.record(store, "Feed " + feedNumber + " of " + feeds.size() + " failed: " + e.getClass().getSimpleName());
                if (!Thread.currentThread().isInterrupted()) store.recordFeedHealth(feed, feedError(e));
                Log.w("RSS Widget", "A feed could not be refreshed", e);
            }
        }
        if (Thread.currentThread().isInterrupted()) return;
        int succeeded = refreshed.size();
        if (succeeded > 0) {
            store.savePosts(refreshed);
            for (Store.Feed feed : refreshed.keySet()) store.recordFeedHealth(feed, "");
            store.refreshState.edit().putLong("last_refresh", System.currentTimeMillis()).apply();
        }
        store.prunePosts();
        String status = succeeded == feeds.size() ? "" : succeeded == 0
                ? "Could not refresh feeds" : "Refreshed " + succeeded + " of " + feeds.size() + " feeds";
        publish(store, status);
        if (store.settings.getBoolean("thumbnails", true)) {
            cacheThumbnails(store, network);
        }

    }

    private static String feedError(Exception error) {
        if (error instanceof java.net.SocketTimeoutException) return "Connection timed out";
        if (error instanceof java.net.UnknownHostException) return "Feed server could not be found";
        if (error instanceof javax.net.ssl.SSLException) return "Secure connection failed";
        if (error instanceof org.xmlpull.v1.XmlPullParserException) return "Invalid RSS or Atom XML";
        String message = error.getMessage();
        if (error instanceof IOException) {
            if (message != null && message.matches("HTTP [0-9]{3}")) return "Server returned " + message;
            if ("Too many redirects".equals(message) || "File exceeds 3 MB".equals(message)) return message;
            return "Could not download the feed";
        }
        return "Unsupported or invalid feed";
    }

    private static void publish(Store store, String status) {
        Diagnostics.record(store, status.isEmpty() ? "Refresh succeeded" : status);
        store.refreshState.edit().putString("status", status).apply();
        FeedWidget.updateAll(store.context);
    }

    private void cacheThumbnails(Store store, Network network) {
        Set<File> keep = new HashSet<>();
        for (Store.Post post : store.posts()) {
            if (Thread.currentThread().isInterrupted()) return;
            if (post.image().isEmpty()) continue;
            File file = store.thumbnail(post.image());
            if (!keep.add(file)) continue;
            if (!file.exists()) {
                try {
                    saveThumbnail(file, download(network, post.image()).bytes());
                } catch (IOException | IllegalArgumentException e) {
                    Log.d("RSS Widget", "Thumbnail unavailable", e);
                }
            }
        }
        File[] files = new File(store.context.getCacheDir(), "thumbnails").listFiles();
        if (files != null) {
            for (File file : files) {
                if (!keep.contains(file)) file.delete();
            }
        }
    }

    private static void saveThumbnail(File file, byte[] bytes) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return;
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        int dimension = Math.max(options.outWidth, options.outHeight);
        while (dimension / options.inSampleSize > THUMBNAIL_SIZE * 2) options.inSampleSize *= 2;
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (bitmap == null) return;
        float scale = Math.min(1f, (float) THUMBNAIL_SIZE / Math.max(bitmap.getWidth(), bitmap.getHeight()));
        Bitmap small = Bitmap.createScaledBitmap(bitmap, Math.max(1, Math.round(bitmap.getWidth() * scale)),
                Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
        AtomicFile target = new AtomicFile(file);
        FileOutputStream stream = target.startWrite();
        try {
            if (!small.compress(Bitmap.CompressFormat.JPEG, 85, stream)) throw new IOException("Image encoding failed");
            target.finishWrite(stream);
        } catch (IOException | RuntimeException e) {
            target.failWrite(stream);
            throw e;
        } finally {
            if (small != bitmap) small.recycle();
            bitmap.recycle();
        }
    }

    private record Response(byte[] bytes, String url) {}

    private Response download(Network network, String address) throws IOException {
        for (int redirects = 0; redirects <= 5; redirects++) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("Refresh stopped");
            HttpURLConnection connection = (HttpURLConnection) network.openConnection(new URL(address));
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(6000);
                connection.setReadTimeout(6000);
                connection.setRequestProperty("User-Agent", "RSS Widget NG/1.0");
                int code = connection.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String location = connection.getHeaderField("Location");
                    address = FeedXml.webUrl(location == null ? "" : location, address);
                    if (address.isEmpty()) throw new IOException("Invalid redirect");
                    continue;
                }
                if (code != 200) throw new IOException("HTTP " + code);
                try (InputStream input = connection.getInputStream()) {
                    return new Response(readLimited(input), address);
                }
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }

    static byte[] readLimited(InputStream input) throws IOException {
        if (input == null) throw new IOException("Could not open stream");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int read; (read = input.read(buffer)) != -1; ) {
            if (output.size() + read > LIMIT) throw new IOException("File exceeds 3 MB");
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static String plain(String html) {
        return Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT).toString().replace("\uFFFC", "");
    }
}



