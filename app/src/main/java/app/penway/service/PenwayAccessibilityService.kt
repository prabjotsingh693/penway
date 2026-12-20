package app.penway.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import app.penway.actions.PenAction
import app.penway.capture.CaptureFiles
import app.penway.capture.CaptureStore
import app.penway.capture.ScreenWriteActivity
import app.penway.data.PenwaySettings
import app.penway.overlay.CapturePreviewOverlay
import app.penway.overlay.DockOverlay
import app.penway.overlay.RadialMenuOverlay
import app.penway.overlay.screenBounds
import app.penway.ui.MainActivity
import java.util.concurrent.Executors

/**
 * The heart of Penway. Owns every overlay window, takes screenshots silently,
 * and runs system actions (Back, Home, split screen…) picked with the pen.
 */
class PenwayAccessibilityService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {

    companion object {
        @Volatile
        var instance: PenwayAccessibilityService? = null
            private set

        /** AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW (API 34). */
        private const val ERROR_SECURE_WINDOW = 6
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var wm: WindowManager
    private lateinit var settings: PenwaySettings

    private var dock: DockOverlay? = null
    private var menu: RadialMenuOverlay? = null
    private var preview: CapturePreviewOverlay? = null
    private var capturing = false
    private var editorOpen = false

    private val dockCallbacks = object : DockOverlay.Callbacks {
        override fun onOpenMenu(rawY: Float) = showMenu(rawY)
        override fun onButtonAction() = perform(settings.buttonAction)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        settings = PenwaySettings(this)
        settings.prefs.registerOnSharedPreferenceChangeListener(this)
        syncDock()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        tearDown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        tearDown()
        io.shutdown()
        super.onDestroy()
    }

    private fun tearDown() {
        if (instance === this) instance = null
        if (::settings.isInitialized) settings.prefs.unregisterOnSharedPreferenceChangeListener(this)
        menu?.dismiss()
        preview?.dismiss()
        dock?.remove()
        dock = null
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        menu?.dismiss()
        dock?.applySettings()
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        syncDock()
    }

    // ---------------------------------------------------------------- state (read by the UI and the device tests)

    val isDockShowing: Boolean get() = dock != null
    val isMenuShowing: Boolean get() = menu != null
    val isPreviewShowing: Boolean get() = preview != null

    /** Screen position of a radial-menu item while the menu is open. */
    fun menuItemOnScreen(action: PenAction): PointF? = menu?.itemOnScreen(action)

    fun dismissMenu() {
        menu?.dismiss()
    }

    fun dismissPreview() {
        preview?.dismiss()
    }

    // ---------------------------------------------------------------- dock & menu

    private fun syncDock() {
        if (!::wm.isInitialized) return
        if (settings.dockEnabled) {
            val d = dock ?: DockOverlay(this, wm, settings, dockCallbacks).also {
                dock = it
                it.show()
            }
            d.applySettings()
            d.setHidden(capturing || editorOpen)
        } else {
            dock?.remove()
            dock = null
        }
    }

    fun showMenu(anchorRawY: Float) {
        if (menu != null || capturing) return
        preview?.dismiss()
        val overlay = RadialMenuOverlay(this, wm, PenAction.radialMenu, settings.dockOnRight, anchorRawY) { picked ->
            menu = null
            // Let the menu window disappear before acting (matters for screenshots).
            if (picked != null) main.postDelayed({ perform(picked) }, 60)
        }
        menu = overlay
        overlay.show()
    }

    fun setEditorOpen(open: Boolean) {
        editorOpen = open
        dock?.setHidden(capturing || editorOpen)
    }

    // ---------------------------------------------------------------- actions

    fun perform(action: PenAction) {
        when (action) {
            PenAction.SCREENSHOT -> capture { onScreenshot(it) }
            PenAction.SCREEN_WRITE -> capture { openScreenWrite(it) }
            PenAction.MENU -> showMenu(dock?.centerY() ?: (screenBounds(wm, resources.displayMetrics).height() / 2f))
            PenAction.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            PenAction.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            PenAction.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            PenAction.SPLIT_SCREEN -> performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            PenAction.NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            PenAction.LOCK_SCREEN -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            PenAction.SETTINGS -> startActivity(
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /** Quick Settings tiles call this: close the shade first so it isn't in the capture. */
    fun runFromQuickSettings(action: PenAction) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        }
        main.postDelayed({ perform(action) }, 650)
    }

    // ---------------------------------------------------------------- capture

    private fun capture(onResult: (Bitmap) -> Unit) {
        if (capturing) return
        capturing = true
        menu?.dismiss()
        preview?.dismiss()
        dock?.setHidden(true)
        // Give the compositor a frame or two to drop our windows.
        main.postDelayed({
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val buffer = screenshot.hardwareBuffer
                    val bitmap = try {
                        Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                            ?.copy(Bitmap.Config.ARGB_8888, true)
                    } finally {
                        buffer.close()
                    }
                    endCapture()
                    if (bitmap != null) onResult(bitmap) else toast("Screenshot failed")
                }

                override fun onFailure(errorCode: Int) {
                    endCapture()
                    toast(
                        when (errorCode) {
                            AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT ->
                                "Too fast. Try again in a second"
                            ERROR_SECURE_WINDOW -> "This app blocks screenshots"
                            else -> "Screenshot failed (code $errorCode)"
                        },
                    )
                }
            })
        }, 150)
    }

    private fun endCapture() {
        capturing = false
        dock?.setHidden(editorOpen)
    }

    private fun onScreenshot(bitmap: Bitmap) {
        io.execute {
            val uri = CaptureFiles.saveToGallery(this, bitmap)
            main.post {
                when {
                    uri == null -> toast("Couldn't save the screenshot")
                    settings.showCapturePreview -> showPreview(bitmap, uri)
                    else -> toast("Saved to Pictures/${CaptureFiles.ALBUM}")
                }
            }
        }
    }

    private fun showPreview(bitmap: Bitmap, uri: Uri) {
        preview?.dismiss()
        val overlay = CapturePreviewOverlay(
            context = this,
            wm = wm,
            bitmap = bitmap,
            dockOnRight = settings.dockOnRight,
            onEdit = { openScreenWrite(bitmap) },
            onShare = { startActivity(CaptureFiles.shareIntent(uri)) },
            onClosed = { preview = null },
        )
        preview = overlay
        overlay.show()
    }

    private fun openScreenWrite(bitmap: Bitmap) {
        CaptureStore.put(bitmap)
        startActivity(
            Intent(this, ScreenWriteActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
