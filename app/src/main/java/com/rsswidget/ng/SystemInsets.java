package com.rsswidget.ng;

import android.graphics.Insets;
import android.view.View;
import android.view.WindowInsets;

final class SystemInsets {
    static void apply(View root, boolean keyboard) {
        root.setOnApplyWindowInsetsListener((view, windowInsets) -> {
            int types = WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout();
            if (keyboard) types |= WindowInsets.Type.ime();
            Insets insets = windowInsets.getInsets(types);
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return WindowInsets.CONSUMED;
        });
    }
}
