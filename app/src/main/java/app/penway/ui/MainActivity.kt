package app.penway.ui

import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.penway.BuildConfig
import app.penway.R
import app.penway.actions.PenAction
import app.penway.data.PenwaySettings
import app.penway.service.PenwayAccessibilityService
import app.penway.service.tiles.DockTile
import app.penway.service.tiles.ScreenWriteTile
import app.penway.service.tiles.ScreenshotTile
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    /** Bumped on every resume so setup checks re-run after returning from system settings. */
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PenwayTheme {
                HomeScreen(resumeTick.intValue)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }
}

// ---------------------------------------------------------------- system checks

private fun isServiceEnabled(context: Context): Boolean {
    val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        ?: return false
    val me = ComponentName(context, PenwayAccessibilityService::class.java)
    return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
}

private fun isIgnoringBattery(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

private fun Context.launch(intent: Intent, fallback: Intent? = null) {
    try {
        startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        if (fallback != null) runCatching { startActivity(fallback) }
    } catch (e: SecurityException) {
        if (fallback != null) runCatching { startActivity(fallback) }
    }
}

private fun openAppInfo(context: Context) = context.launch(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)),
)

private fun openAccessibility(context: Context) {
    val component = ComponentName(context, PenwayAccessibilityService::class.java).flattenToString()
    context.launch(
        Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").putExtra(Intent.EXTRA_COMPONENT_NAME, component),
        fallback = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
    )
}

private fun askBatteryExemption(context: Context) = context.launch(
    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName)),
    fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
)

private fun addTile(context: Context, cls: Class<*>, label: String, icon: Int) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, "Edit your Quick Settings panel and drag in \"$label\"", Toast.LENGTH_LONG).show()
        return
    }
    val sbm = context.getSystemService(StatusBarManager::class.java)
    sbm.requestAddTileService(
        ComponentName(context, cls),
        label,
        Icon.createWithResource(context, icon),
        context.mainExecutor,
    ) { }
}

// ---------------------------------------------------------------- screens

@Composable
private fun HomeScreen(tick: Int) {
    val context = LocalContext.current
    val settings = remember { PenwaySettings(context) }
    val serviceOn = remember(tick) { isServiceEnabled(context) }
    val batteryOk = remember(tick) { isIgnoringBattery(context) }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item { Header(serviceOn) }
                item { SetupCard(serviceOn, batteryOk) }
                item { TryCard(serviceOn) }
                item { DockCard(settings) }
                item { CaptureCard(settings) }
                item { PenTestCard() }
                item { Footer() }
            }
        }
    }
}

@Composable
private fun Header(serviceOn: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Vermilion),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_edit), null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.size(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Penway", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black)
                Text(
                    "Air Command for your Tab S9 FE+ pen",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StatusPill(serviceOn)
        }
    }
}

@Composable
private fun StatusPill(on: Boolean) {
    val bg = if (on) Color(0xFF30D158) else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        if (on) "Running" else "Off",
        color = fg,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.clip(CircleShape).background(bg).padding(horizontal = 14.dp, vertical = 6.dp),
    )
}

@Composable
private fun SectionCard(title: String, subtitle: String? = null, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}

@Composable
private fun Step(number: Int, title: String, body: String, done: Boolean?, action: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.Top) {
        val bg = when (done) {
            true -> Color(0xFF30D158)
            else -> MaterialTheme.colorScheme.surfaceVariant
        }
        Box(Modifier.size(30.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
            if (done == true) {
                Icon(painterResource(R.drawable.ic_check), null, tint = Color.White, modifier = Modifier.size(18.dp))
            } else {
                Text("$number", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (done != true && action != null) action()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetupCard(serviceOn: Boolean, batteryOk: Boolean) {
    val context = LocalContext.current
    SectionCard("Set up", "Four steps, once.") {
        Step(
            1,
            "Allow restricted settings",
            "Android blocks Accessibility for apps installed from an APK. In App info, tap ⋮ (top-right) → Allow restricted settings.",
            done = if (serviceOn) true else null,
        ) { OutlinedButton(onClick = { openAppInfo(context) }) { Text("Open App info") } }
        Step(
            2,
            "Turn on Penway in Accessibility",
            "Settings → Accessibility → Installed apps → Penway → On. This powers the dock, silent screenshots and Back/Home actions.",
            done = serviceOn,
        ) { Button(onClick = { openAccessibility(context) }) { Text("Open Accessibility") } }
        Step(
            3,
            "Keep Penway alive",
            "Samsung closes background apps aggressively. Let Penway ignore battery optimization so the dock doesn't vanish.",
            done = batteryOk,
        ) { OutlinedButton(onClick = { askBatteryExemption(context) }) { Text("Allow") } }
        Step(
            4,
            "Add Quick Settings tiles",
            "One tap from the notification shade, even when the dock is hidden.",
            done = null,
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { addTile(context, ScreenshotTile::class.java, "Pen screenshot", R.drawable.ic_screenshot) }) {
                    Text("Screenshot")
                }
                OutlinedButton(onClick = { addTile(context, ScreenWriteTile::class.java, "Screen Write", R.drawable.ic_edit) }) {
                    Text("Screen Write")
                }
                OutlinedButton(onClick = { addTile(context, DockTile::class.java, "Pen Dock", R.drawable.ic_dock) }) {
                    Text("Dock on/off")
                }
            }
        }
        Text(
            "Tip: if pressing the pen button near the screen opens Samsung's own menu, turn off Air command in Settings → Advanced features → S Pen.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TryCard(serviceOn: Boolean) {
    SectionCard("Try it", if (serviceOn) "Hover the pen over the orange handle on the screen edge." else "Finish step 2 first.") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = serviceOn, onClick = { PenwayAccessibilityService.instance?.perform(PenAction.MENU) }) {
                Text("Open the menu")
            }
            OutlinedButton(enabled = serviceOn, onClick = { PenwayAccessibilityService.instance?.perform(PenAction.SCREEN_WRITE) }) {
                Text("Screen Write this screen")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun DockCard(settings: PenwaySettings) {
    var enabled by remember { mutableStateOf(settings.dockEnabled) }
    var onRight by remember { mutableStateOf(settings.dockOnRight) }
    var position by remember { mutableFloatStateOf(settings.dockPosition) }
    var length by remember { mutableFloatStateOf(settings.dockLengthDp.toFloat()) }
    var opacity by remember { mutableFloatStateOf(settings.dockOpacity) }
    var hoverOpens by remember { mutableStateOf(settings.hoverOpens) }
    var hoverDelay by remember { mutableFloatStateOf(settings.hoverDelayMs.toFloat()) }
    var buttonAction by remember { mutableStateOf(settings.buttonAction) }

    SectionCard("Pen Dock", "The handle on the screen edge. Drag it with a finger to move it.") {
        ToggleRow("Show the dock", enabled) { enabled = it; settings.dockEnabled = it }
        LabeledRow("Side") {
            FilterChip(selected = !onRight, onClick = { onRight = false; settings.dockOnRight = false }, label = { Text("Left") })
            Spacer(Modifier.size(8.dp))
            FilterChip(selected = onRight, onClick = { onRight = true; settings.dockOnRight = true }, label = { Text("Right") })
        }
        SliderRow("Position", position, 0f..1f, "${(position * 100).roundToInt()}%") {
            position = it; settings.dockPosition = it
        }
        SliderRow("Length", length, 80f..280f, "${length.roundToInt()} dp") {
            length = it; settings.dockLengthDp = it.roundToInt()
        }
        SliderRow("Visibility", opacity, 0.15f..1f, "${(opacity * 100).roundToInt()}%") {
            opacity = it; settings.dockOpacity = it
        }
        ToggleRow("Open the menu when the pen hovers", hoverOpens) { hoverOpens = it; settings.hoverOpens = it }
        if (hoverOpens) {
            SliderRow("Hover delay", hoverDelay, 120f..900f, "${hoverDelay.roundToInt()} ms") {
                hoverDelay = it; settings.hoverDelayMs = it.roundToInt()
            }
        }
        Text("Pen button + tap on the dock", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PenAction.buttonChoices.forEach { a ->
                FilterChip(
                    selected = buttonAction == a,
                    onClick = { buttonAction = a; settings.buttonAction = a },
                    label = { Text(a.label) },
                    leadingIcon = { Icon(painterResource(a.icon), null, modifier = Modifier.size(18.dp)) },
                )
            }
        }
    }
}

@Composable
private fun CaptureCard(settings: PenwaySettings) {
    var preview by remember { mutableStateOf(settings.showCapturePreview) }
    var penOnly by remember { mutableStateOf(settings.penOnlyInk) }
    SectionCard("Capture & ink", "Screenshots save to Pictures/Penway.") {
        ToggleRow("Show a preview after a screenshot", preview) { preview = it; settings.showCapturePreview = it }
        ToggleRow("Pen-only drawing (ignore fingers and palm)", penOnly) { penOnly = it; settings.penOnlyInk = it }
    }
}

@Composable
private fun PenTestCard() {
    val text = MaterialTheme.colorScheme.onSurface.toArgb()
    SectionCard("Pen test", "Check pressure, tilt and the side button. Blue dots = button held.") {
        AndroidView(
            factory = { PenTestView(it) },
            update = { it.textColor = text },
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
    }
}

@Composable
private fun Footer() {
    Text(
        "Penway ${BuildConfig.VERSION_NAME} · Smart Select and Quick Note arrive in v0.2",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

// ---------------------------------------------------------------- small controls

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun LabeledRow(label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        content()
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}
