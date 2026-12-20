package app.penway.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import app.penway.actions.PenAction
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** Full-screen window that shows the radial menu fanning out from the dock. */
class RadialMenuOverlay(
    context: Context,
    private val wm: WindowManager,
    actions: List<PenAction>,
    onRight: Boolean,
    anchorRawY: Float,
    private val onClosed: (PenAction?) -> Unit,
) {
    private val view = RadialMenuView(context, actions, onRight, anchorRawY) { picked -> dismiss(picked) }
    private val params = overlayParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
        coverSystemBars = true,
        title = "Penway menu",
    )
    private var showing = false
    private val idleTimeout = Runnable { dismiss(null) }

    fun show() {
        wm.addView(view, params)
        showing = true
        view.postDelayed(idleTimeout, 8000)
    }

    fun itemOnScreen(action: PenAction): PointF? = view.itemOnScreen(action)

    fun dismiss(picked: PenAction? = null) {
        if (!showing) return
        showing = false
        view.removeCallbacks(idleTimeout)
        runCatching { wm.removeViewImmediate(view) }
        onClosed(picked)
    }
}

@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
private class RadialMenuView(
    context: Context,
    private val actions: List<PenAction>,
    private val onRight: Boolean,
    private val anchorRawY: Float,
    private val onPick: (PenAction?) -> Unit,
) : View(context) {

    private val d = resources.displayMetrics.density
    private val itemR = 30f * d
    private val spreadDeg = 144f
    private val radius = max(150f * d, (actions.size - 1) * (2 * itemR + 10f * d) / Math.toRadians(spreadDeg.toDouble()).toFloat())

    private val centers = Array(actions.size) { PointF() }
    private var cx = 0f
    private var cy = 0f
    private var hovered = -1
    private var progress = 0f

    private val icons: List<Drawable> = actions.map { ContextCompat.getDrawable(context, it.icon)!!.mutate() }

    private val scrim = Paint().apply { color = 0x66000000 }
    private val itemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF21C1C22.toInt() }
    private val hotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF5A36.toInt() }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * d
        color = 0x40FFFFFF
    }
    private val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF21C1C22.toInt() }
    private val labelText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = 15f * d
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val labelRect = RectF()

    fun itemOnScreen(action: PenAction): PointF? {
        val i = actions.indexOf(action)
        if (i < 0 || width == 0) return null
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        return PointF(centers[i].x + loc[0], centers[i].y + loc[1])
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // With system animations turned off, show the menu fully open right away.
        if (!ValueAnimator.areAnimatorsEnabled()) {
            progress = 1f
            invalidate()
            return
        }
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 180
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutItems()
    }

    private fun layoutItems() {
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val anchorY = anchorRawY - loc[1]
        cx = if (onRight) width - 14f * d else 14f * d
        val reach = radius * sin(Math.toRadians(spreadDeg / 2.0)).toFloat() + itemR + 16f * d
        cy = if (height > 2 * reach) anchorY.coerceIn(reach, height - reach) else height / 2f
        val n = actions.size
        for (i in 0 until n) {
            val t = if (n == 1) 0.5f else i / (n - 1f)
            val deg = if (onRight) 180f + spreadDeg / 2f - spreadDeg * t else -spreadDeg / 2f + spreadDeg * t
            val rad = Math.toRadians(deg.toDouble())
            centers[i].set(cx + radius * cos(rad).toFloat(), cy + radius * sin(rad).toFloat())
        }
    }

    override fun onDraw(canvas: Canvas) {
        val p = progress
        scrim.alpha = (0x66 * p).toInt()
        canvas.drawPaint(scrim)

        val iconHalf = 12f * d
        for (i in actions.indices) {
            val x = cx + (centers[i].x - cx) * p
            val y = cy + (centers[i].y - cy) * p
            val r = itemR * (if (i == hovered) 1.14f else 1f) * (0.6f + 0.4f * p)
            canvas.drawCircle(x, y, r, if (i == hovered) hotPaint else itemPaint)
            canvas.drawCircle(x, y, r, ringPaint)
            val icon = icons[i]
            icon.setBounds((x - iconHalf).toInt(), (y - iconHalf).toInt(), (x + iconHalf).toInt(), (y + iconHalf).toInt())
            icon.setTint(0xFFFFFFFF.toInt())
            icon.alpha = (255 * p).toInt()
            icon.draw(canvas)
        }

        // Label sits inside the arc, away from the edge.
        val label = if (hovered >= 0) actions[hovered].label else "Penway"
        val lx = if (onRight) cx - radius * 0.52f else cx + radius * 0.52f
        val tw = labelText.measureText(label)
        val padH = 14f * d
        val padV = 9f * d
        labelRect.set(lx - tw / 2 - padH, cy - labelText.textSize / 2 - padV, lx + tw / 2 + padH, cy + labelText.textSize / 2 + padV)
        labelBg.alpha = (0xF2 * p).toInt()
        labelText.alpha = (255 * p).toInt()
        canvas.drawRoundRect(labelRect, labelRect.height() / 2, labelRect.height() / 2, labelBg)
        canvas.drawText(label, lx, cy - (labelText.descent() + labelText.ascent()) / 2, labelText)
    }

    private fun hitTest(x: Float, y: Float): Int {
        var best = -1
        var bestDist = itemR * 1.4f
        for (i in actions.indices) {
            val dist = hypot(x - centers[i].x, y - centers[i].y)
            if (dist < bestDist) {
                bestDist = dist
                best = i
            }
        }
        return best
    }

    private fun setHovered(i: Int) {
        if (i == hovered) return
        hovered = i
        if (i >= 0) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        invalidate()
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> setHovered(hitTest(event.x, event.y))
            MotionEvent.ACTION_HOVER_EXIT -> setHovered(-1)
        }
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> setHovered(hitTest(event.x, event.y))
            MotionEvent.ACTION_UP -> {
                val i = hitTest(event.x, event.y)
                onPick(if (i >= 0) actions[i] else null)
            }
            MotionEvent.ACTION_CANCEL -> onPick(null)
        }
        return true
    }
}
