package app.penway

import android.app.Activity
import android.app.UiAutomation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import app.penway.actions.PenAction
import app.penway.capture.ScreenWriteActivity
import app.penway.data.PenwaySettings
import app.penway.ink.InkView
import app.penway.service.PenwayAccessibilityService
import app.penway.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/**
 * End-to-end checks on a real Android system (emulator in CI).
 * Drives Penway with injected S Pen events: hover, side button, pressure, and finger vs pen.
 * Screenshots of each step are copied to /data/local/tmp/e2e for CI to collect.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class PenwayE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val density get() = context.resources.displayMetrics.density
    private lateinit var ua: UiAutomation
    private var screenW = 0
    private var screenH = 0

    @Before
    fun setUp() {
        ua = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        shell("settings put secure enabled_accessibility_services $SERVICE")
        shell("settings put secure accessibility_enabled 1")
        // Pre-accept Android's one-time "Viewing full screen" tip so it can't steal focus from Screen Write.
        shell("settings put secure immersive_mode_confirmations confirmed")
        waitFor("the accessibility service to connect", 20_000) { PenwayAccessibilityService.instance != null }
        PenwaySettings(context).prefs.edit().clear().commit()
        waitFor("the dock to show", 5_000) { onMain { service().isDockShowing } }
        onMain { service().dismissMenu(); service().dismissPreview() }
        goHome()
        val shot = requireNotNull(ua.takeScreenshot()) { "UiAutomation could not take a screenshot" }
        screenW = shot.width
        screenH = shot.height
        shot.recycle()
    }

    @After
    fun tearDown() {
        onMain { PenwayAccessibilityService.instance?.run { dismissMenu(); dismissPreview() } }
        (resumed() as? ScreenWriteActivity)?.let { a -> onMain { a.finish() } }
        PenwaySettings(context).prefs.edit().clear().commit()
    }

    // ------------------------------------------------------------------ tests

    @Test
    fun t1_mainScreenOpens() {
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitFor("MainActivity", 10_000) { resumed() is MainActivity }
        SystemClock.sleep(3000)
        snap("01_main_screen")
        goHome()
        snap("02_home_with_dock")
    }

    @Test
    fun t2_hoverOnDockOpensMenu_tapOutsideCloses() {
        val dock = dockCenter()
        hover(dock.x, dock.y, holdMs = 800)
        waitFor("the radial menu to open from pen hover", 3_000) { onMain { service().isMenuShowing } }
        snap("03_radial_menu")
        hoverExit(dock.x, dock.y)
        tap(screenW * 0.1f, screenH * 0.9f)
        waitFor("the menu to close on an outside tap", 3_000) { onMain { !service().isMenuShowing } }
    }

    @Test
    fun t3_menuScreenshotSavesAndShowsPreview() {
        val before = penwayImageCount()
        val dock = dockCenter()
        hover(dock.x, dock.y, holdMs = 800)
        waitFor("the radial menu", 3_000) { onMain { service().isMenuShowing } }
        val item = requireNotNull(onMain { service().menuItemOnScreen(PenAction.SCREENSHOT) }) { "no Screenshot item" }
        hoverExit(dock.x, dock.y)
        tap(item.x, item.y)
        waitFor("a screenshot in Pictures/Penway", 8_000) { penwayImageCount() > before }
        waitFor("the capture preview", 3_000) { onMain { service().isPreviewShowing } }
        snap("04_capture_preview")
    }

    @Test
    fun t4_sideButtonOnDockTakesScreenshot() {
        val dock = dockCenter()

        // Hover over the dock, then press the side button while hovering.
        var before = penwayImageCount()
        val t = SystemClock.uptimeMillis()
        inject(event(MotionEvent.ACTION_HOVER_ENTER, dock.x, dock.y, t, pressure = 0f))
        SystemClock.sleep(60)
        inject(event(MotionEvent.ACTION_HOVER_MOVE, dock.x, dock.y + 2f, t, pressure = 0f, button = true))
        waitFor("a screenshot from side button + hover", 8_000) { penwayImageCount() > before }
        assertFalse("the menu must not open on a button press", onMain { service().isMenuShowing })
        hoverExit(dock.x, dock.y)
        onMain { service().dismissPreview() }
        SystemClock.sleep(1500)

        // Tap the dock with the side button held.
        before = penwayImageCount()
        tap(dock.x, dock.y, button = true)
        waitFor("a screenshot from side button + tap", 8_000) { penwayImageCount() > before }
    }

    @Test
    fun t5_screenWrite_drawPenOnly_eraseWithButton_undo_save() {
        onMain { service().perform(PenAction.SCREEN_WRITE) }
        waitFor("Screen Write to open", 10_000) { resumed() is ScreenWriteActivity }
        SystemClock.sleep(800)
        val activity = resumed()!!
        val ink = requireNotNull(onMain { findInk(activity.window.decorView) }) { "InkView not found" }

        stroke(screenW * 0.2f, screenH * 0.45f, screenW * 0.6f, screenH * 0.45f)
        waitFor("the first pen stroke", 2_000) { onMain { ink.strokeCount } == 1 }

        stroke(screenW * 0.2f, screenH * 0.62f, screenW * 0.6f, screenH * 0.66f, finger = true)
        SystemClock.sleep(300)
        assertEquals("finger strokes are ignored with pen-only drawing", 1, onMain { ink.strokeCount })

        stroke(screenW * 0.25f, screenH * 0.56f, screenW * 0.7f, screenH * 0.52f)
        waitFor("the second pen stroke", 2_000) { onMain { ink.strokeCount } == 2 }
        snap("05_screen_write")

        // Side button held = eraser. Cross the first stroke only.
        stroke(screenW * 0.4f, screenH * 0.40f, screenW * 0.4f, screenH * 0.48f, button = true)
        waitFor("the side button to erase a stroke", 2_000) { onMain { ink.strokeCount } == 1 }

        onMain { ink.undo() }
        assertEquals("undo brings the erased stroke back", 2, onMain { ink.strokeCount })
        snap("06_after_undo")

        val before = penwayImageCount()
        clickByDescription("Save")
        waitFor("the annotated image in Pictures/Penway", 8_000) { penwayImageCount() > before }
        waitFor("Screen Write to close after saving", 5_000) { resumed() !is ScreenWriteActivity }
    }

    @Test
    fun t6_quickSettingsPathTakesScreenshot() {
        val before = penwayImageCount()
        onMain { service().runFromQuickSettings(PenAction.SCREENSHOT) }
        waitFor("a screenshot from the Quick Settings path", 8_000) { penwayImageCount() > before }
    }

    @Test
    fun t7_settingsApplyLive_leftDock_toggle() {
        val settings = PenwaySettings(context)
        settings.dockOnRight = false
        SystemClock.sleep(500)
        val dock = dockCenter()
        hover(dock.x, dock.y, holdMs = 800)
        waitFor("the menu from the left-side dock", 3_000) { onMain { service().isMenuShowing } }
        snap("07_left_dock_menu")
        hoverExit(dock.x, dock.y)
        tap(screenW * 0.9f, screenH * 0.9f)
        waitFor("the menu to close", 3_000) { onMain { !service().isMenuShowing } }

        settings.dockEnabled = false
        waitFor("the dock to hide", 3_000) { onMain { !service().isDockShowing } }
        settings.dockEnabled = true
        waitFor("the dock to come back", 3_000) { onMain { service().isDockShowing } }
    }

    @Test
    fun t8_backActionFromMenu() {
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitFor("MainActivity", 10_000) { resumed() is MainActivity }
        SystemClock.sleep(800)
        val dock = dockCenter()
        hover(dock.x, dock.y, holdMs = 800)
        waitFor("the radial menu", 3_000) { onMain { service().isMenuShowing } }
        val back = requireNotNull(onMain { service().menuItemOnScreen(PenAction.BACK) })
        hoverExit(dock.x, dock.y)
        tap(back.x, back.y)
        waitFor("Back to leave MainActivity", 5_000) { resumed() !is MainActivity }
    }

    // ------------------------------------------------------------------ helpers

    private fun service(): PenwayAccessibilityService =
        requireNotNull(PenwayAccessibilityService.instance) { "accessibility service not running" }

    private fun dockCenter(): PointF {
        val s = PenwaySettings(context)
        val length = s.dockLengthDp * density
        val y = (screenH - length) * s.dockPosition + length / 2f
        val x = if (s.dockOnRight) screenW - 10f * density else 10f * density
        return PointF(x, y)
    }

    private fun event(
        action: Int,
        x: Float,
        y: Float,
        downTime: Long,
        pressure: Float = 0.6f,
        button: Boolean = false,
        finger: Boolean = false,
    ): MotionEvent {
        val props = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = if (finger) MotionEvent.TOOL_TYPE_FINGER else MotionEvent.TOOL_TYPE_STYLUS
        }
        val coords = MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            this.pressure = pressure
            size = 0.05f
        }
        val source = if (finger) {
            InputDevice.SOURCE_TOUCHSCREEN
        } else {
            InputDevice.SOURCE_STYLUS or InputDevice.SOURCE_TOUCHSCREEN
        }
        val buttons = if (button) MotionEvent.BUTTON_STYLUS_PRIMARY else 0
        return MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, 1, arrayOf(props), arrayOf(coords),
            0, buttons, 1f, 1f, 0, 0, source, 0,
        )
    }

    private fun inject(e: MotionEvent) {
        val ok = ua.injectInputEvent(e, true)
        e.recycle()
        if (!ok) fail("input injection failed")
    }

    private fun hover(x: Float, y: Float, holdMs: Long) {
        val t = SystemClock.uptimeMillis()
        inject(event(MotionEvent.ACTION_HOVER_ENTER, x, y, t, pressure = 0f))
        val end = t + holdMs
        var dy = 0f
        while (SystemClock.uptimeMillis() < end) {
            SystemClock.sleep(50)
            dy = if (dy == 0f) 1f else 0f
            inject(event(MotionEvent.ACTION_HOVER_MOVE, x, y + dy, t, pressure = 0f))
        }
    }

    private fun hoverExit(x: Float, y: Float) {
        inject(event(MotionEvent.ACTION_HOVER_EXIT, x, y, SystemClock.uptimeMillis(), pressure = 0f))
    }

    private fun tap(x: Float, y: Float, button: Boolean = false, finger: Boolean = false) {
        val t = SystemClock.uptimeMillis()
        inject(event(MotionEvent.ACTION_DOWN, x, y, t, button = button, finger = finger))
        SystemClock.sleep(60)
        inject(event(MotionEvent.ACTION_UP, x, y, t, button = button, finger = finger))
    }

    private fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, button: Boolean = false, finger: Boolean = false) {
        val t = SystemClock.uptimeMillis()
        val steps = 24
        inject(event(MotionEvent.ACTION_DOWN, x0, y0, t, pressure = 0.3f, button = button, finger = finger))
        for (i in 1..steps) {
            val f = i / steps.toFloat()
            val p = 0.3f + 0.6f * f
            SystemClock.sleep(8)
            inject(event(MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * f, y0 + (y1 - y0) * f, t, pressure = p, button = button, finger = finger))
        }
        inject(event(MotionEvent.ACTION_UP, x1, y1, t, pressure = 0.5f, button = button, finger = finger))
        SystemClock.sleep(100)
    }

    private fun clickByDescription(desc: String) {
        waitFor("the '$desc' button", 5_000) {
            val root = ua.rootInActiveWindow ?: return@waitFor false
            // A system tip ("Viewing full screen … Got it") may hold focus; dismiss it first.
            findNode(root) { it.text?.toString() == "Got it" }?.let {
                it.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                return@waitFor false
            }
            // Compose nodes don't answer text searches, so walk the tree.
            var node = findNode(root) { it.contentDescription?.toString() == desc || it.text?.toString() == desc }
            while (node != null && !node.isClickable) node = node.parent
            node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }

    private fun findNode(node: AccessibilityNodeInfo, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (match(node)) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findNode(child, match)?.let { return it }
        }
        return null
    }

    private fun penwayImageCount(): Int {
        val uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.Images.Media._ID),
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?",
            arrayOf("Pictures/Penway%"),
            null,
        )?.use { return it.count }
        return 0
    }

    private fun findInk(v: View): InkView? = when (v) {
        is InkView -> v
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { findInk(v.getChildAt(it)) }
        else -> null
    }

    private fun resumed(): Activity? = onMain {
        ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull()
    }

    private fun goHome() {
        shell("input keyevent KEYCODE_HOME")
        SystemClock.sleep(1200)
    }

    private fun snap(name: String) {
        // Let pending frames reach the screen first.
        instrumentation.waitForIdleSync()
        SystemClock.sleep(700)
        val bmp = ua.takeScreenshot() ?: return
        val dir = File(context.getExternalFilesDir(null), "e2e").apply { mkdirs() }
        val file = File(dir, "$name.jpg")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        bmp.recycle()
        shell("mkdir -p /data/local/tmp/e2e")
        shell("cp ${file.absolutePath} /data/local/tmp/e2e/")
    }

    private fun shell(cmd: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ua.executeShellCommand(cmd)).bufferedReader().use { it.readText() }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun waitFor(what: String, timeoutMs: Long = 3_000, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (runCatching(condition).getOrDefault(false)) return
            SystemClock.sleep(100)
        }
        runCatching { snap("FAIL_" + what.replace(Regex("[^A-Za-z0-9]+"), "_")) }
        fail("Timed out waiting for $what")
    }

    companion object {
        private const val SERVICE = "app.penway/app.penway.service.PenwayAccessibilityService"
    }
}
