package app.penway.ink

import android.view.MotionEvent

/** True when the pointer at [index] is the S Pen tip (or an eraser end, on pens that have one). */
fun MotionEvent.isStylus(index: Int = 0): Boolean {
    val tool = getToolType(index)
    return tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER
}

/**
 * True while the S Pen side button is held. Android reports it as BUTTON_STYLUS_PRIMARY;
 * some Samsung builds have used BUTTON_SECONDARY, so accept both.
 */
fun MotionEvent.isPenButtonPressed(): Boolean =
    (buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_SECONDARY)) != 0

fun toolName(tool: Int): String = when (tool) {
    MotionEvent.TOOL_TYPE_STYLUS -> "S Pen"
    MotionEvent.TOOL_TYPE_ERASER -> "Eraser"
    MotionEvent.TOOL_TYPE_FINGER -> "Finger"
    MotionEvent.TOOL_TYPE_MOUSE -> "Mouse"
    else -> "Unknown"
}
