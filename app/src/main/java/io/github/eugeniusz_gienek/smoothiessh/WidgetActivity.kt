package io.github.eugeniusz_gienek.smoothiessh

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.eugeniusz_gienek.smoothiessh.ui.Behind
import io.github.eugeniusz_gienek.smoothiessh.ui.SmoothieTheme
import io.github.eugeniusz_gienek.smoothiessh.ui.WidgetPage

/** Asks what a new widget should show. The launcher opens it */
class WidgetActivity : OwnActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val widget = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // If somebody goes back, there's no widget
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
        val kind = AppWidgetManager.getInstance(this).getAppWidgetInfo(widget)?.provider?.className
        if (kind == null) {
            finish()
            return
        }
        setContent {
            SmoothieTheme {
                Behind(app) {
                    WidgetPage(app, widget, single = kind == ServerWidget::class.java.name, ::finish) {
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
                        finish()
                    }
                }
            }
        }
    }
}
