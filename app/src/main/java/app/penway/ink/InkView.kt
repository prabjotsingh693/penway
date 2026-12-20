package app.penway.ink

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.pow

/**
 * Pressure-sensitive ink on top of a background image (the frozen screenshot).
 *
 * - Strokes are stored in image coordinates, so the export is pixel-exact.
 * - Finished strokes are baked into a cache bitmap; only the live stroke redraws each frame.
 * - Holding the S Pen side button while writing erases (stroke eraser).
 * - With [penOnly] on, fingers and palms are ignored.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class InkView(context: Context) : View(context) {

    enum class Tool { PEN, HIGHLIGHTER, ERASER }

    class Stroke(val tool: Tool, val color: Int, val width: Float) {
        private var data = FloatArray(96)
        private var size = 0
        val count get() = size / 3
        fun x(i: Int) = data[i * 3]
        fun y(i: Int) = data[i * 3 + 1]
        fun p(i: Int) = data[i * 3 + 2]
        fun add(x: Float, y: Float, p: Float) {
            if (size + 3 > data.size) data = data.copyOf(data.size * 2)
            data[size] = x
            data[size + 1] = y
            data[size + 2] = p
            size += 3
        }
    }

    private sealed class Op {
        class Add(val stroke: Stroke) : Op()
        class Erase(val removed: List<Pair<Int, Stroke>>) : Op()
        class Clear(val all: List<Stroke>) : Op()
    }

    var tool = Tool.PEN
        set(value) { field = value; eraserCursor = null; invalidate() }
    var color: Int = 0xFFFF3B30.toInt()
    /** Base pen width in dp; highlighter is wider. */
    var widthDp = 3f
    var penOnly = true
    var onHistoryChanged: (() -> Unit)? = null

    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()
    val isEmpty get() = strokes.isEmpty()
    val strokeCount get() = strokes.size

    private val density = resources.displayMetrics.density
    private var image: Bitmap? = null
    private var ink: Bitmap? = null
    private var inkCanvas: Canvas? = null

    private val strokes = ArrayList<Stroke>()
    private val undoStack = ArrayList<Op>()
    private val redoStack = ArrayList<Op>()
    private var current: Stroke? = null
    private var erasing = false
    private var eraseLog: MutableList<Pair<Int, Stroke>>? = null
    private var activePointer = -1
    private var eraserCursor: PointF? = null

    private val toView = Matrix()
    private val toImage = Matrix()
    private val mapped = FloatArray(2)

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val penPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlighterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * resources.displayMetrics.density
        color = Color.WHITE
        setShadowLayer(3f, 0f, 0f, Color.BLACK)
    }
    private val path = Path()

    fun setImage(bitmap: Bitmap) {
        image = bitmap
        ink = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        inkCanvas = Canvas(ink!!)
        computeMatrix()
        invalidate()
    }

    /** Screenshot with the ink flattened onto it. */
    fun export(): Bitmap? {
        val img = image ?: return null
        val out = img.copy(Bitmap.Config.ARGB_8888, true)
        ink?.let { Canvas(out).drawBitmap(it, 0f, 0f, null) }
        return out
    }

    fun undo() {
        val op = undoStack.removeLastOrNull() ?: return
        when (op) {
            is Op.Add -> strokes.remove(op.stroke)
            is Op.Erase -> op.removed.asReversed().forEach { (i, s) -> strokes.add(i.coerceAtMost(strokes.size), s) }
            is Op.Clear -> strokes.addAll(op.all)
        }
        redoStack.add(op)
        rebuildInk()
    }

    fun redo() {
        val op = redoStack.removeLastOrNull() ?: return
        when (op) {
            is Op.Add -> strokes.add(op.stroke)
            is Op.Erase -> op.removed.forEach { (_, s) -> strokes.remove(s) }
            is Op.Clear -> strokes.clear()
        }
        undoStack.add(op)
        rebuildInk()
    }

    fun clearAll() {
        if (strokes.isEmpty()) return
        undoStack.add(Op.Clear(ArrayList(strokes)))
        redoStack.clear()
        strokes.clear()
        rebuildInk()
    }

    // ------------------------------------------------------------------ layout & drawing

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeMatrix()
    }

    private fun computeMatrix() {
        val img = image ?: return
        if (width == 0 || height == 0) return
        toView.setRectToRect(
            RectF(0f, 0f, img.width.toFloat(), img.height.toFloat()),
            RectF(0f, 0f, width.toFloat(), height.toFloat()),
            Matrix.ScaleToFit.CENTER,
        )
        toView.invert(toImage)
    }

    /** View pixels per image pixel. */
    private fun scale(): Float {
        val v = FloatArray(9)
        toView.getValues(v)
        return v[Matrix.MSCALE_X].takeIf { it > 0f } ?: 1f
    }

    override fun onDraw(canvas: Canvas) {
        val img = image ?: return
        canvas.save()
        canvas.concat(toView)
        canvas.drawBitmap(img, 0f, 0f, bitmapPaint)
        ink?.let { canvas.drawBitmap(it, 0f, 0f, bitmapPaint) }
        current?.let { drawStroke(canvas, it) }
        canvas.restore()
        eraserCursor?.let { canvas.drawCircle(it.x, it.y, eraserRadiusView(), cursorPaint) }
    }

    private fun pressureWidth(base: Float, p: Float): Float =
        base * (0.3f + 0.7f * p.coerceIn(0f, 1f).pow(0.75f))

    private fun drawStroke(canvas: Canvas, s: Stroke) {
        val n = s.count
        if (n == 0) return
        when (s.tool) {
            Tool.PEN, Tool.ERASER -> {
                if (n == 1) {
                    dotPaint.color = s.color
                    canvas.drawCircle(s.x(0), s.y(0), pressureWidth(s.width, s.p(0)) / 2f, dotPaint)
                    return
                }
                penPaint.color = s.color
                for (i in 1 until n) {
                    penPaint.strokeWidth = pressureWidth(s.width, (s.p(i - 1) + s.p(i)) / 2f)
                    canvas.drawLine(s.x(i - 1), s.y(i - 1), s.x(i), s.y(i), penPaint)
                }
            }
            Tool.HIGHLIGHTER -> {
                path.reset()
                path.moveTo(s.x(0), s.y(0))
                if (n == 1) path.lineTo(s.x(0) + 0.1f, s.y(0))
                for (i in 1 until n) {
                    val mx = (s.x(i - 1) + s.x(i)) / 2f
                    val my = (s.y(i - 1) + s.y(i)) / 2f
                    path.quadTo(s.x(i - 1), s.y(i - 1), mx, my)
                }
                path.lineTo(s.x(n - 1), s.y(n - 1))
                highlighterPaint.color = s.color
                highlighterPaint.alpha = 0x70
                highlighterPaint.strokeWidth = s.width
                canvas.drawPath(path, highlighterPaint)
            }
        }
    }

    private fun rebuildInk() {
        ink?.eraseColor(Color.TRANSPARENT)
        inkCanvas?.let { c -> strokes.forEach { drawStroke(c, it) } }
        invalidate()
        onHistoryChanged?.invoke()
    }

    // ------------------------------------------------------------------ input

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (!event.isStylus()) return super.onHoverEvent(event)
        val eraserMode = tool == Tool.ERASER || event.isPenButtonPressed() ||
            event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER
        eraserCursor = when {
            event.actionMasked == MotionEvent.ACTION_HOVER_EXIT -> null
            eraserMode -> PointF(event.x, event.y)
            else -> null
        }
        invalidate()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> start(event, 0)
            MotionEvent.ACTION_POINTER_DOWN -> if (activePointer == -1) start(event, event.actionIndex)
            MotionEvent.ACTION_MOVE -> move(event)
            MotionEvent.ACTION_POINTER_UP ->
                if (event.getPointerId(event.actionIndex) == activePointer) finish()
            MotionEvent.ACTION_UP -> finish()
            MotionEvent.ACTION_CANCEL -> {
                current = null
                finish()
            }
        }
        return true
    }

    private fun start(e: MotionEvent, index: Int) {
        if (image == null) return
        if (penOnly && !e.isStylus(index)) return
        activePointer = e.getPointerId(index)
        parent?.requestDisallowInterceptTouchEvent(true)
        erasing = tool == Tool.ERASER || e.getToolType(index) == MotionEvent.TOOL_TYPE_ERASER ||
            (e.isStylus(index) && e.isPenButtonPressed())
        if (erasing) {
            eraseLog = mutableListOf()
            eraseAt(e.getX(index), e.getY(index))
        } else {
            current = Stroke(tool, color, strokeWidthFor(tool))
            addPoint(e.getX(index), e.getY(index), pressureOf(e, index, e.getPressure(index)))
        }
        invalidate()
    }

    private fun move(e: MotionEvent) {
        val index = e.findPointerIndex(activePointer)
        if (index < 0) return
        // Side button pressed mid-stroke: keep what was drawn, switch to erasing.
        if (!erasing && e.isStylus(index) && e.isPenButtonPressed()) {
            commitCurrent()
            erasing = true
            eraseLog = mutableListOf()
        }
        for (h in 0 until e.historySize) {
            handlePoint(e.getHistoricalX(index, h), e.getHistoricalY(index, h), pressureOf(e, index, e.getHistoricalPressure(index, h)))
        }
        handlePoint(e.getX(index), e.getY(index), pressureOf(e, index, e.getPressure(index)))
        invalidate()
    }

    private fun handlePoint(x: Float, y: Float, p: Float) {
        if (erasing) eraseAt(x, y) else addPoint(x, y, p)
    }

    private fun finish() {
        if (erasing) {
            val log = eraseLog
            if (!log.isNullOrEmpty()) {
                undoStack.add(Op.Erase(log))
                redoStack.clear()
                onHistoryChanged?.invoke()
            }
            eraseLog = null
            erasing = false
            eraserCursor = null
        } else {
            commitCurrent()
        }
        activePointer = -1
        invalidate()
    }

    private fun commitCurrent() {
        val s = current ?: return
        current = null
        if (s.count == 0) return
        strokes.add(s)
        inkCanvas?.let { drawStroke(it, s) }
        undoStack.add(Op.Add(s))
        redoStack.clear()
        onHistoryChanged?.invoke()
    }

    private fun pressureOf(e: MotionEvent, index: Int, raw: Float): Float =
        if (e.isStylus(index)) raw.coerceIn(0f, 1f) else 0.55f

    private fun strokeWidthFor(t: Tool): Float {
        val viewPx = widthDp * density
        val imagePx = viewPx / scale()
        return if (t == Tool.HIGHLIGHTER) imagePx * 4.5f else imagePx
    }

    private fun toImageCoords(x: Float, y: Float): FloatArray {
        mapped[0] = x
        mapped[1] = y
        toImage.mapPoints(mapped)
        return mapped
    }

    private fun addPoint(vx: Float, vy: Float, p: Float) {
        val s = current ?: return
        val pt = toImageCoords(vx, vy)
        if (s.count > 0 && hypot(pt[0] - s.x(s.count - 1), pt[1] - s.y(s.count - 1)) < 0.6f) return
        s.add(pt[0], pt[1], p)
    }

    private fun eraserRadiusView() = 14f * density

    private fun eraseAt(vx: Float, vy: Float) {
        eraserCursor = PointF(vx, vy)
        val pt = toImageCoords(vx, vy)
        val ex = pt[0]
        val ey = pt[1]
        val r = eraserRadiusView() / scale()
        var removed = false
        for (i in strokes.indices.reversed()) {
            val s = strokes[i]
            if (hits(s, ex, ey, r + s.width / 2f)) {
                strokes.removeAt(i)
                eraseLog?.add(i to s)
                removed = true
            }
        }
        if (removed) rebuildInk()
    }

    private fun hits(s: Stroke, x: Float, y: Float, r: Float): Boolean {
        val n = s.count
        if (n == 1) return hypot(s.x(0) - x, s.y(0) - y) <= r
        for (i in 1 until n) {
            if (distToSegment(x, y, s.x(i - 1), s.y(i - 1), s.x(i), s.y(i)) <= r) return true
        }
        return false
    }

    private fun distToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        if (len2 == 0f) return hypot(px - ax, py - ay)
        val t = (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }
}
