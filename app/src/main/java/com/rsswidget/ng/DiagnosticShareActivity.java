package com.rsswidget.ng;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;
import java.io.IOException;

public final class DiagnosticShareActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Store store = new Store(this);
        if (state == null && store.settings.getBoolean(Diagnostics.ENABLED, false)) {
            String title = getString(R.string.share_diagnostics);
            String report = "RSS Widget NG " + BuildConfig.VERSION_NAME + " · Android " + Build.VERSION.RELEASE
                    + " (API " + Build.VERSION.SDK_INT + ")\n"
                    + RefreshWorker.schedulerSnapshot(this) + "\n\n" + Diagnostics.snapshot(store);
            try {
                Uri attachment = DiagnosticFileProvider.createReport(this, report);
                Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_STREAM, attachment)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                share.setClipData(ClipData.newRawUri(title, attachment));
                startActivity(Intent.createChooser(share, title));
            } catch (IOException e) {
                Toast.makeText(this, R.string.diagnostic_file_error, Toast.LENGTH_LONG).show();
            }
        }
        finish();
    }
}

