package app.penway.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import app.penway.ink.isPenButtonPressed
import app.penway.ink.isStylus
import kotlin.math.abs

/**
 * The thin handle on the screen edge. Its window is small, so the rest of the screen stays usable.
 *
 * - Pen hovers over it (no button) for [hoverDelayMs]  -> open the radial menu
 * - Pen side button pressed while hovering over it     -> button action
 * - Pen tap with the side button held                  -> button action
 * - Plain tap (pen or finger)                          -> open the radial menu
 * - Finger drag up/down                                -> move the dock
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class DockHandleView(context: Context) : View(context) {

    interface Listener {
        fun onOpenMenu(rawY: Float)
        fun onButton()
        fun onDrag(dy: Float)
        fun onDragEnd()
    }

    var listener: Listener? = null

    var onRight = true
        set(value) { field = value; invalidate() }
    var opacity = 0.75f
        set(value) { field = value; invalidate() }
    var hoverOpens = true
    var hoverDelayMs = 300L

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF5A36.toInt() }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0xFFFFFFFF.toInt()
    }
    private val rect = RectF()

    private var hot = 0f
    private var hotAnimator: ValueAnimator? = null

    private var hoverRawY = 0f
    private var lastButtonDown = false
    private var lastButtonFireAt = 0L

    private var downRawY = 0f
    private var lastRawY = 0f
    private var dragging = false
    private var downWithButton = false

    private val openFromHover = Runnable {
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        listener?.onOpenMenu(hoverRawY)
    }

    override fun onDraw(canvas: Canvas) {
        val w = (5f + 5f * hot) * density
        val inset = 3f * density
        val left = if (onRight) width - w - inset else inset
        rect.set(left, inset, left + w, height - inset)
        val alpha = (255 * (opacity + (1f - opacity) * hot)).toInt().coerceIn(0, 255)
        fill.alpha = alpha
        edge.alpha = (alpha * 0.35f).toInt()
        canvas.drawRoundRect(rect, w / 2f, w / 2f, fill)
        canvas.drawRoundRect(rect, w / 2f, w / 2f, edge)
    }

    private fun animateHot(target: Float) {
        hotAnimator?.cancel()
        hotAnimator = ValueAnimator.ofFloat(hot, target).apply {
            duration = 140
            interpolator = DecelerateInterpolator()
            addUpdateListener { hot = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun fireButton() {
        lastButtonFireAt = SystemClock.uptimeMillis()
        removeCallbacks(openFromHover)
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        listener?.onButton()
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (!event.isStylus()) return super.onHoverEvent(event)
        hoverRawY = event.rawY
        val button = event.isPenButtonPressed()
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER -> {
                animateHot(1f)
                // A button already held when the pen arrives does not count as a press.
                lastButtonDown = button
                removeCallbacks(openFromHover)
                if (hoverOpens && !button) postDelayed(openFromHover, hoverDelayMs)
            }
            MotionEvent.ACTION_HOVER_MOVE -> {
                if (button && !lastButtonDown) fireButton()
                lastButtonDown = button
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                removeCallbacks(openFromHover)
                animateHot(0f)
            }
        }
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS && event.isStylus() && event.isPenButtonPressed()) {
            if (!lastButtonDown) fireButton()
            lastButtonDown = true
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(openFromHover)
                downRawY = event.rawY
                lastRawY = event.rawY
                dragging = false
                downWithButton = event.isStylus() && event.isPenButtonPressed()
                animateHot(1f)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!downWithButton && !dragging && abs(event.rawY - downRawY) > touchSlop) dragging = true
                if (dragging) listener?.onDrag(event.rawY - lastRawY)
                lastRawY = event.rawY
            }
            MotionEvent.ACTION_UP -> {
                animateHot(0f)
                val buttonTap = downWithButton || (event.isStylus() && event.isPenButtonPressed())
                when {
                    dragging -> listener?.onDragEnd()
                    buttonTap -> {
                        // Skip if the hover-press of this same gesture already fired.
                        if (SystemClock.uptimeMillis() - lastButtonFireAt > 700) fireButton()
                    }
                    else -> {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        listener?.onOpenMenu(event.rawY)
                    }
                }
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> {
                animateHot(0f)
                if (dragging) listener?.onDragEnd()
                dragging = false
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(openFromHover)
        hotAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}
