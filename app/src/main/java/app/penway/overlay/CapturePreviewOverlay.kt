package app.penway.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import app.penway.R

/** Small floating thumbnail after a screenshot: tap to edit, or share. Fades away on its own. */
class CapturePreviewOverlay(
    context: Context,
    private val wm: WindowManager,
    bitmap: Bitmap,
    dockOnRight: Boolean,
    private val onEdit: () -> Unit,
    private val onShare: () -> Unit,
    private val onClosed: () -> Unit,
) {
    private val d = context.resources.displayMetrics.density
    private val root: LinearLayout
    private val params: WindowManager.LayoutParams
    private var showing = false
    private val autoHide = Runnable { dismiss() }

    init {
        val thumbW = (150 * d).toInt()
        val thumbH = (thumbW * bitmap.height / bitmap.width.toFloat()).toInt().coerceAtMost((220 * d).toInt())
        val thumb = Bitmap.createScaledBitmap(bitmap, thumbW, (thumbW * bitmap.height / bitmap.width.toFloat()).toInt(), true)

        val image = ImageView(context).apply {
            setImageBitmap(thumb)
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(thumbW, thumbH)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, 12 * d)
                }
            }
            clipToOutline = true
            contentDescription = "Edit screenshot"
            setOnClickListener { dismiss(); onEdit() }
        }

        fun actionButton(icon: Int, desc: String, onClick: () -> Unit) = ImageButton(context).apply {
            setImageResource(icon)
            setColorFilter(0xFFFFFFFF.toInt())
            background = null
            contentDescription = desc
            layoutParams = LinearLayout.LayoutParams((44 * d).toInt(), (44 * d).toInt())
            setOnClickListener { dismiss(); onClick() }
        }

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(actionButton(R.drawable.ic_edit, "Edit", onEdit))
            addView(actionButton(R.drawable.ic_share, "Share", onShare))
            addView(actionButton(R.drawable.ic_close, "Close") {})
        }

        root = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val pad = (6 * d).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                cornerRadius = 18 * d
                setColor(0xF21C1C22.toInt())
            }
            elevation = 12 * d
            addView(image)
            addView(buttons)
            alpha = 0f
        }

        params = overlayParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            coverSystemBars = false,
            title = "Penway preview",
        ).apply {
            // Opposite corner from the dock so it never sits under the pen.
            gravity = Gravity.BOTTOM or (if (dockOnRight) Gravity.START else Gravity.END)
            x = (20 * d).toInt()
            y = (28 * d).toInt()
        }
    }

    fun show() {
        wm.addView(root, params)
        showing = true
        if (ValueAnimator.areAnimatorsEnabled()) {
            root.animate().alpha(1f).setDuration(150).start()
        } else {
            root.alpha = 1f
        }
        root.postDelayed(autoHide, 5000)
    }

    fun dismiss() {
        if (!showing) return
        showing = false
        root.removeCallbacks(autoHide)
        runCatching { wm.removeViewImmediate(root) }
        onClosed()
    }
}
