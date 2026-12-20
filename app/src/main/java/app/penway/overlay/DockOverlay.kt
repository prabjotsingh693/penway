package app.penway.overlay

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import app.penway.data.PenwaySettings

/** Owns the dock window: adds it, positions it on the chosen edge, and persists drags. */
class DockOverlay(
    private val context: Context,
    private val wm: WindowManager,
    private val settings: PenwaySettings,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onOpenMenu(rawY: Float)
        fun onButtonAction()
    }

    private val density = context.resources.displayMetrics.density
    private val view = DockHandleView(context)
    private val params = overlayParams(
        width = (26 * density).toInt(),
        height = (140 * density).toInt(),
        coverSystemBars = true,
        title = "Penway dock",
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private var attached = false
    private var hidden = false

    init {
        view.listener = object : DockHandleView.Listener {
            override fun onOpenMenu(rawY: Float) = callbacks.onOpenMenu(rawY)
            override fun onButton() = callbacks.onButtonAction()
            override fun onDrag(dy: Float) {
                params.y = clampY(params.y + dy.toInt())
                update()
            }
            override fun onDragEnd() {
                val range = (screenHeight() - params.height).coerceAtLeast(1)
                settings.dockPosition = params.y.toFloat() / range
            }
        }
    }

    fun show() {
        if (attached) return
        applySettings()
        wm.addView(view, params)
        attached = true
    }

    fun remove() {
        if (!attached) return
        runCatching { wm.removeViewImmediate(view) }
        attached = false
    }

    /** Hidden while a capture is taken or the editor is open. Also stops touches on the handle. */
    fun setHidden(value: Boolean) {
        if (hidden == value) return
        hidden = value
        view.visibility = if (value) View.INVISIBLE else View.VISIBLE
        params.flags = if (value) {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        update()
    }

    fun centerY(): Float = params.y + params.height / 2f

    fun applySettings() {
        view.onRight = settings.dockOnRight
        view.opacity = settings.dockOpacity
        view.hoverOpens = settings.hoverOpens
        view.hoverDelayMs = settings.hoverDelayMs.toLong()
        params.height = (settings.dockLengthDp * density).toInt()
        val bounds = screenBounds(wm, context.resources.displayMetrics)
        params.x = if (settings.dockOnRight) bounds.width() - params.width else 0
        params.y = clampY(((bounds.height() - params.height) * settings.dockPosition).toInt())
        update()
    }

    private fun screenHeight(): Int = screenBounds(wm, context.resources.displayMetrics).height()

    private fun clampY(y: Int): Int = y.coerceIn(0, (screenHeight() - params.height).coerceAtLeast(0))

    private fun update() {
        if (attached) runCatching { wm.updateViewLayout(view, params) }
    }
}
