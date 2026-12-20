package app.penway.service.tiles

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.penway.actions.PenAction
import app.penway.data.PenwaySettings
import app.penway.service.PenwayAccessibilityService
import app.penway.ui.MainActivity

/** Opens Penway's setup screen from a tile (used when the accessibility service is off). */
@SuppressLint("StartActivityAndCollapseDeprecated")
private fun TileService.openPenway() {
    val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val pending = PendingIntent.getActivity(
            this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        startActivityAndCollapse(pending)
    } else {
        @Suppress("DEPRECATION")
        startActivityAndCollapse(intent)
    }
}

abstract class ActionTile : TileService() {
    abstract val action: PenAction

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            subtitle = if (PenwayAccessibilityService.instance == null) "Set up Penway" else null
            updateTile()
        }
    }

    override fun onClick() {
        val service = PenwayAccessibilityService.instance
        if (service == null) openPenway() else service.runFromQuickSettings(action)
    }
}

class ScreenshotTile : ActionTile() {
    override val action = PenAction.SCREENSHOT
}

class ScreenWriteTile : ActionTile() {
    override val action = PenAction.SCREEN_WRITE
}

/** Shows or hides the Pen Dock. */
class DockTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        val settings = PenwaySettings(this)
        settings.dockEnabled = !settings.dockEnabled
        refresh()
        if (PenwayAccessibilityService.instance == null) openPenway()
    }

    private fun refresh() {
        val on = PenwaySettings(this).dockEnabled
        qsTile?.apply {
            state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            subtitle = if (on) "On" else "Off"
            updateTile()
        }
    }
}
