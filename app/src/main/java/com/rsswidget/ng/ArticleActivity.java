package com.rsswidget.ng;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

public final class ArticleActivity extends Activity {
    static final String URL = "article_url";
    private WebView web;
    private OnBackInvokedCallback browserBack;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String raw = getIntent().getStringExtra(URL);
        String url = FeedXml.webUrl(raw == null ? "" : raw, "");
        if (url.isEmpty()) {
            finish();
            return;
        }
        Store store = new Store(this);
        if (!store.settings.getBoolean("internal", false)) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
                markRead(store, url);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "No browser is available", Toast.LENGTH_SHORT).show();
            }
            finish();
            return;
        }
        web = new WebView(this);
        SystemInsets.apply(web, false);
        if (Build.VERSION.SDK_INT >= 33) web.getSettings().setAlgorithmicDarkeningAllowed(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setBuiltInZoomControls(true);
        web.getSettings().setDisplayZoomControls(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public void doUpdateVisitedHistory(WebView view, String url, boolean reload) {
                updateBrowserBack();
            }

            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return FeedXml.webUrl(request.getUrl().toString(), "").isEmpty();
            }
        });
        setContentView(web);
        if (state == null || web.restoreState(state) == null) {
            web.loadUrl(url);
            markRead(store, url);
        }
        updateBrowserBack();
    }

    private void markRead(Store store, String url) {
        if (store.markRead(url)) FeedWidget.updateAll(this);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (web != null) web.saveState(state);
    }

    private void updateBrowserBack() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (web.canGoBack() && browserBack == null) {
            browserBack = web::goBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, browserBack);
        } else if (!web.canGoBack() && browserBack != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(browserBack);
            browserBack = null;
        }
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (Build.VERSION.SDK_INT < 33 && keyCode == KeyEvent.KEYCODE_BACK && web != null && web.canGoBack()) {
            web.goBack();
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    @Override protected void onDestroy() {
        if (Build.VERSION.SDK_INT >= 33 && browserBack != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(browserBack);
        }
        if (web != null) web.destroy();
        super.onDestroy();
    }
}



