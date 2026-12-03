package com.runwear.app.qa

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Minimal AppWidgetHost used by the emulator QA suite to render the real
 * RunWear home-screen widget (Glance RemoteViews, produced by the app's
 * own OutfitWidgetReceiver) at exact dp footprints — the canonical
 * WidgetLayout size buckets — on a real emulator.
 *
 * Binding: the CI script first tries `cmd appwidget grantbind` for this
 * test package. If bindAppWidgetIdIfAllowed still refuses, this activity
 * falls back to the system ACTION_APPWIDGET_BIND consent flow. The
 * outcome is written into the status TextView ("WIDGET_STATUS: ..."),
 * which the test reads via UiAutomator before screenshotting.
 */
class WidgetHostActivity : Activity() {

    companion object {
        const val EXTRA_W = "qa_w"
        const val EXTRA_H = "qa_h"
        private const val HOST_ID = 9911
        private const val REQ_BIND = 4411
        private val PROVIDER = ComponentName(
            "com.runwear.wear",
            "com.runwear.app.widget.OutfitWidgetReceiver"
        )
    }

    private lateinit var host: AppWidgetHost
    private lateinit var status: TextView
    private lateinit var container: FrameLayout
    private var widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    private var wDp: Int = 180
    private var hDp: Int = 180

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        wDp = intent.getIntExtra(EXTRA_W, 180)
        hDp = intent.getIntExtra(EXTRA_H, 180)

        val root = FrameLayout(this).apply { setBackgroundColor(0xFF202020.toInt()) }
        container = FrameLayout(this)
        val containerParams = FrameLayout.LayoutParams(dp(wDp), dp(hDp)).apply {
            gravity = Gravity.CENTER
            topMargin = dp(48)
        }
        root.addView(container, containerParams)
        status = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 12f
            text = "WIDGET_STATUS: STARTING ${wDp}x$hDp"
        }
        root.addView(
            status,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
        )
        setContentView(root)

        host = AppWidgetHost(this, HOST_ID)
        host.startListening()
        widgetId = host.allocateAppWidgetId()

        val manager = AppWidgetManager.getInstance(this)
        val allowed = manager.bindAppWidgetIdIfAllowed(widgetId, PROVIDER)
        if (allowed) {
            status.text = "WIDGET_STATUS: BOUND_DIRECT ${wDp}x$hDp"
            createWidgetView()
        } else {
            status.text = "WIDGET_STATUS: BIND_CONSENT_PENDING ${wDp}x$hDp"
            val bindIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, PROVIDER)
            }
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(bindIntent, REQ_BIND)
            } catch (e: Exception) {
                status.text = "WIDGET_STATUS: BIND_FAILED ${e.javaClass.simpleName} ${wDp}x$hDp"
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_BIND) {
            if (resultCode == RESULT_OK) {
                status.text = "WIDGET_STATUS: BOUND_CONSENT ${wDp}x$hDp"
                createWidgetView()
            } else {
                status.text = "WIDGET_STATUS: BIND_DENIED result=$resultCode ${wDp}x$hDp"
            }
        }
    }

    private fun createWidgetView() {
        val manager = AppWidgetManager.getInstance(this)
        val info = manager.getAppWidgetInfo(widgetId)
        if (info == null) {
            status.text = "WIDGET_STATUS: NO_INFO ${wDp}x$hDp"
            return
        }
        // Tell the provider the exact footprint so Glance picks the same
        // size class a launcher of this size would produce.
        val options = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, wDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, wDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, hDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, hDp)
        }
        manager.updateAppWidgetOptions(widgetId, options)
        val view = host.createView(this, widgetId, info)
        container.addView(
            view,
            FrameLayout.LayoutParams(dp(wDp), dp(hDp))
        )
        status.text = "WIDGET_STATUS: RENDERED ${wDp}x$hDp"
    }

    override fun onDestroy() {
        try {
            host.stopListening()
            if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                host.deleteAppWidgetId(widgetId)
            }
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()
}
