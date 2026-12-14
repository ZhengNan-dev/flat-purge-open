package io.github.etaflat.purge;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;

/**
 * Eta Flat 增强 桌面入口 Activity。
 */
public class MainActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);

        Window win = getWindow();
        win.setBackgroundDrawableResource(android.R.color.white);
        try {
            win.setStatusBarColor(ColorOSStyle.BG_PRIMARY);
            if (Build.VERSION.SDK_INT >= 23) {
                win.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            }
        } catch (Throwable ignored) {}

        PurgePanelView panel = new PurgePanelView(this);
        int statusBarHeight = 0;
        try {
            int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) statusBarHeight = getResources().getDimensionPixelSize(id);
        } catch (Throwable ignored) {}
        panel.setPadding(0, statusBarHeight, 0, 0);
        setContentView(panel);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        FilePicker.handleResult(requestCode, resultCode, data);
    }
}
