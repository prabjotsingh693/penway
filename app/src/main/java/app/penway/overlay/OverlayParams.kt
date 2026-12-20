package app.penway.overlay

import android.graphics.PixelFormat
import android.graphics.Rect
import android.util.DisplayMetrics
import android.view.WindowManager

/** Layout params for a window drawn by the accessibility service on top of every app. */
fun overlayParams(width: Int, height: Int, coverSystemBars: Boolean, title: String): WindowManager.LayoutParams =
    WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        if (coverSystemBars) setFitInsetsTypes(0)
        this.title = title
    }

/** Full screen size, including system bars. */
fun screenBounds(wm: WindowManager, fallback: DisplayMetrics): Rect =
    try {
        wm.currentWindowMetrics.bounds
    } catch (e: Exception) {
        Rect(0, 0, fallback.widthPixels, fallback.heightPixels)
    }
