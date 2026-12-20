package app.penway.capture

import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.penway.R
import app.penway.data.PenwaySettings
import app.penway.ink.InkView
import app.penway.service.PenwayAccessibilityService
import app.penway.ui.Graphite
import app.penway.ui.PenwayTheme
import app.penway.ui.Vermilion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Screen Write: the frozen screenshot, full screen, ready to write on with the S Pen. */
class ScreenWriteActivity : ComponentActivity() {

    private lateinit var ink: InkView
    private var working = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val capture = CaptureStore.take()
        if (capture == null) {
            finish()
            return
        }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        ink = InkView(this).apply {
            setImage(capture)
            penOnly = PenwaySettings(this@ScreenWriteActivity).penOnlyInk
        }

        lifecycleScope.launch(Dispatchers.IO) { CaptureFiles.pruneCache(applicationContext) }

        setContent {
            PenwayTheme(dark = true) {
                ScreenWriteScreen(
                    ink = ink,
                    onSave = { save() },
                    onShare = { share() },
                    onCopy = { copy() },
                    onClose = { finish() },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        PenwayAccessibilityService.instance?.setEditorOpen(true)
    }

    override fun onStop() {
        PenwayAccessibilityService.instance?.setEditorOpen(false)
        super.onStop()
    }

    private fun withExport(block: suspend (Bitmap) -> Unit) {
        if (working) return
        val out = ink.export() ?: return
        working = true
        lifecycleScope.launch {
            try {
                block(out)
            } finally {
                working = false
            }
        }
    }

    private fun save() = withExport { bmp ->
        val uri = withContext(Dispatchers.IO) { CaptureFiles.saveToGallery(applicationContext, bmp) }
        if (uri == null) {
            toast("Couldn't save")
        } else {
            toast("Saved to Pictures/${CaptureFiles.ALBUM}")
            finish()
        }
    }

    private fun share() = withExport { bmp ->
        val uri = withContext(Dispatchers.IO) { CaptureFiles.writeShareable(applicationContext, bmp) }
        startActivity(CaptureFiles.shareIntent(uri))
    }

    private fun copy() = withExport { bmp ->
        val uri = withContext(Dispatchers.IO) { CaptureFiles.writeShareable(applicationContext, bmp) }
        CaptureFiles.copyToClipboard(this, uri)
        // Android 13+ shows its own "copied" confirmation.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) toast("Copied")
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}

private val Swatches = listOf(
    0xFFFF3B30.toInt(), // red
    0xFFFFD60A.toInt(), // yellow
    0xFF30D158.toInt(), // green
    0xFF0A84FF.toInt(), // blue
    0xFF15151A.toInt(), // ink
    0xFFFFFFFF.toInt(), // white
)
private val Widths = listOf(1.5f, 3f, 6f)

@Composable
private fun ScreenWriteScreen(
    ink: InkView,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onClose: () -> Unit,
) {
    var tool by remember { mutableStateOf(ink.tool) }
    var color by remember { mutableIntStateOf(ink.color) }
    var width by remember { mutableFloatStateOf(ink.widthDp) }
    var canUndo by remember { mutableStateOf(false) }
    var canRedo by remember { mutableStateOf(false) }
    var hasInk by remember { mutableStateOf(false) }
    var toolbarOnTop by remember { mutableStateOf(true) }

    DisposableEffect(ink) {
        ink.onHistoryChanged = {
            canUndo = ink.canUndo
            canRedo = ink.canRedo
            hasInk = !ink.isEmpty
        }
        onDispose { ink.onHistoryChanged = null }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { ink }, modifier = Modifier.fillMaxSize())

        Surface(
            modifier = Modifier
                .align(if (toolbarOnTop) Alignment.TopCenter else Alignment.BottomCenter)
                .padding(16.dp),
            shape = RoundedCornerShape(28.dp),
            color = Graphite.copy(alpha = 0.94f),
            shadowElevation = 10.dp,
        ) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                BarButton(R.drawable.ic_edit, "Pen", selected = tool == InkView.Tool.PEN) {
                    tool = InkView.Tool.PEN; ink.tool = tool
                }
                BarButton(R.drawable.ic_highlighter, "Highlighter", selected = tool == InkView.Tool.HIGHLIGHTER) {
                    tool = InkView.Tool.HIGHLIGHTER; ink.tool = tool
                }
                BarButton(R.drawable.ic_eraser, "Eraser", selected = tool == InkView.Tool.ERASER) {
                    tool = InkView.Tool.ERASER; ink.tool = tool
                }
                Divider()
                Swatches.forEach { c ->
                    Swatch(c, selected = c == color) {
                        color = c
                        ink.color = c
                        if (tool == InkView.Tool.ERASER) { tool = InkView.Tool.PEN; ink.tool = tool }
                    }
                }
                WidthButton(width) {
                    val next = Widths[(Widths.indexOf(width) + 1) % Widths.size]
                    width = next
                    ink.widthDp = next
                }
                Divider()
                BarButton(R.drawable.ic_undo, "Undo", enabled = canUndo) { ink.undo() }
                BarButton(R.drawable.ic_redo, "Redo", enabled = canRedo) { ink.redo() }
                BarButton(R.drawable.ic_delete, "Clear", enabled = hasInk) { ink.clearAll() }
                Divider()
                BarButton(R.drawable.ic_copy, "Copy", onClick = onCopy)
                BarButton(R.drawable.ic_share, "Share", onClick = onShare)
                BarButton(R.drawable.ic_save, "Save", selected = true, onClick = onSave)
                BarButton(R.drawable.ic_swap_vert, "Move toolbar") { toolbarOnTop = !toolbarOnTop }
                BarButton(R.drawable.ic_close, "Close", onClick = onClose)
            }
        }
    }
}

@Composable
private fun BarButton(
    icon: Int,
    description: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(if (selected) Vermilion else Color.Transparent, label = "bar-bg")
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = description,
            tint = if (enabled) Color.White else Color.White.copy(alpha = 0.3f),
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun Swatch(color: Int, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(if (selected) 26.dp else 22.dp)
                .clip(CircleShape)
                .background(Color(color))
                .border(if (selected) 2.5.dp else 1.dp, Color.White.copy(alpha = if (selected) 1f else 0.4f), CircleShape),
        )
    }
}

@Composable
private fun WidthButton(width: Float, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size((4 + width * 2.5f).dp).clip(CircleShape).background(Color.White))
    }
}

@Composable
private fun Divider() {
    Spacer(Modifier.padding(horizontal = 4.dp).width(1.dp).height(28.dp).background(Color.White.copy(alpha = 0.18f)))
}
