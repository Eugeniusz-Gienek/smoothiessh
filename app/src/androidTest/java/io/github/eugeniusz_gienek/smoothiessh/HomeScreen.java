package io.github.eugeniusz_gienek.smoothiessh;

import android.app.Activity;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;

/** A home screen that shows nothing but SmoothieSSH's widgets */
public final class HomeScreen extends Activity {
    private static final String APP = "io.github.eugeniusz_gienek.smoothiessh";
    private AppWidgetHost host;
    private LinearLayout page;
    private int added;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(40, 200, 40, 40);
        page.setBackgroundColor(0xff607d8b);
        setContentView(page);
        host = new AppWidgetHost(this, 7);
        host.deleteHost();
        host = new AppWidgetHost(this, 7);
        add(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        add(intent);
    }

    /** The name of the widget comes from the test */
    private void add(Intent intent) {
        if (intent.getBooleanExtra("end", false)) {
            host.deleteHost();
            finishAndRemoveTask();
            return;
        }
        String name = intent.getStringExtra("widget");
        if (name == null) return;
        AppWidgetManager manager = AppWidgetManager.getInstance(this);
        added = host.allocateAppWidgetId();
        if (!manager.bindAppWidgetIdIfAllowed(added, new ComponentName(APP, APP + "." + name))) throw new IllegalStateException("Not allowed");
        host.startAppWidgetConfigureActivityForResult(this, added, 0, 5, null);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK) return;
        AppWidgetProviderInfo info = AppWidgetManager.getInstance(this).getAppWidgetInfo(added);
        AppWidgetHostView view = host.createView(getApplicationContext(), added, info);
        boolean list = info.provider.getClassName().endsWith("ServersWidget");
        float density = getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams((int) ((list ? 300 : 96) * density), (int) ((list ? 300 : 96) * density));
        size.bottomMargin = 40;
        page.addView(view, size);
    }

    @Override
    protected void onStart() {
        super.onStart();
        host.startListening();
    }

    @Override
    protected void onStop() {
        super.onStop();
        host.stopListening();
    }
}
