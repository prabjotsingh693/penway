package app.penway.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.penway.actions.PenAction

/** Thin typed wrapper over SharedPreferences. The accessibility service listens for changes live. */
class PenwaySettings(context: Context) {

    val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var dockEnabled: Boolean
        get() = prefs.getBoolean(K_DOCK_ENABLED, true)
        set(value) = prefs.edit { putBoolean(K_DOCK_ENABLED, value) }

    var dockOnRight: Boolean
        get() = prefs.getBoolean(K_DOCK_RIGHT, true)
        set(value) = prefs.edit { putBoolean(K_DOCK_RIGHT, value) }

    /** Vertical position of the dock, 0 = top, 1 = bottom. */
    var dockPosition: Float
        get() = prefs.getFloat(K_DOCK_POSITION, 0.35f)
        set(value) = prefs.edit { putFloat(K_DOCK_POSITION, value.coerceIn(0f, 1f)) }

    var dockLengthDp: Int
        get() = prefs.getInt(K_DOCK_LENGTH, 140)
        set(value) = prefs.edit { putInt(K_DOCK_LENGTH, value) }

    var dockOpacity: Float
        get() = prefs.getFloat(K_DOCK_OPACITY, 0.75f)
        set(value) = prefs.edit { putFloat(K_DOCK_OPACITY, value) }

    var hoverOpens: Boolean
        get() = prefs.getBoolean(K_HOVER_OPENS, true)
        set(value) = prefs.edit { putBoolean(K_HOVER_OPENS, value) }

    var hoverDelayMs: Int
        get() = prefs.getInt(K_HOVER_DELAY, 300)
        set(value) = prefs.edit { putInt(K_HOVER_DELAY, value) }

    var buttonAction: PenAction
        get() = PenAction.fromKey(prefs.getString(K_BUTTON_ACTION, null)) ?: PenAction.SCREENSHOT
        set(value) = prefs.edit { putString(K_BUTTON_ACTION, value.key) }

    var showCapturePreview: Boolean
        get() = prefs.getBoolean(K_PREVIEW, true)
        set(value) = prefs.edit { putBoolean(K_PREVIEW, value) }

    /** When on, fingers are ignored while drawing (palm rejection). */
    var penOnlyInk: Boolean
        get() = prefs.getBoolean(K_PEN_ONLY, true)
        set(value) = prefs.edit { putBoolean(K_PEN_ONLY, value) }

    companion object {
        const val FILE = "penway_settings"
        const val K_DOCK_ENABLED = "dock_enabled"
        const val K_DOCK_RIGHT = "dock_right"
        const val K_DOCK_POSITION = "dock_position"
        const val K_DOCK_LENGTH = "dock_length_dp"
        const val K_DOCK_OPACITY = "dock_opacity"
        const val K_HOVER_OPENS = "hover_opens"
        const val K_HOVER_DELAY = "hover_delay_ms"
        const val K_BUTTON_ACTION = "button_action"
        const val K_PREVIEW = "capture_preview"
        const val K_PEN_ONLY = "pen_only_ink"
    }
}
