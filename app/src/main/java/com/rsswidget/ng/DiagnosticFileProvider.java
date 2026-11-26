package com.rsswidget.ng;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

public final class DiagnosticFileProvider extends ContentProvider {
    private static final String MIME_TYPE = "text/plain";
    private static final String DISPLAY_NAME = "rss-widget-ng-diagnostic.txt";

    static Uri createReport(Context context, String report) throws IOException {
        File directory = reportDirectory(context);
        Files.createDirectories(directory.toPath());
        long cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1);
        File[] expired = directory.listFiles(file -> file.isFile() && file.lastModified() < cutoff);
        if (expired != null) {
            for (File file : expired) file.delete();
        }

        File file = File.createTempFile("report-", ".txt", directory);
        try {
            Files.write(file.toPath(), report.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            file.delete();
            throw e;
        }
        return new Uri.Builder().scheme("content").authority(context.getPackageName() + ".diagnostics")
                .appendPath(file.getName()).build();
    }

    private static File reportDirectory(Context context) {
        return new File(context.getCacheDir(), "shared-diagnostics");
    }

    private File reportFile(Uri uri) {
        String name = uri.getLastPathSegment();
        if (uri.getPathSegments().size() != 1 || name == null || !name.matches("report-[0-9]+\\.txt")) {
            throw new IllegalArgumentException("Invalid diagnostic report URI");
        }
        return new File(reportDirectory(getContext()), name);
    }

    @Override public boolean onCreate() {
        return true;
    }

    @Override public String getType(Uri uri) {
        reportFile(uri);
        return MIME_TYPE;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) {
        File file = reportFile(uri);
        String[] columns = projection == null
                ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        if (file.isFile()) {
            Object[] values = new Object[columns.length];
            for (int i = 0; i < columns.length; i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) values[i] = DISPLAY_NAME;
                if (OpenableColumns.SIZE.equals(columns[i])) values[i] = file.length();
            }
            cursor.addRow(values);
        }
        return cursor;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Diagnostic reports are read-only");
        return ParcelFileDescriptor.open(reportFile(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
