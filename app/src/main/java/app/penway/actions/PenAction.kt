package app.penway.actions

import androidx.annotation.DrawableRes
import app.penway.R

/** Everything the pen can trigger from the dock, the radial menu, the side button or a tile. */
enum class PenAction(val key: String, val label: String, @DrawableRes val icon: Int) {
    SCREENSHOT("screenshot", "Screenshot", R.drawable.ic_screenshot),
    SCREEN_WRITE("screen_write", "Screen Write", R.drawable.ic_edit),
    BACK("back", "Back", R.drawable.ic_back),
    HOME("home", "Home", R.drawable.ic_home),
    RECENTS("recents", "Recent apps", R.drawable.ic_recents),
    SPLIT_SCREEN("split_screen", "Split screen", R.drawable.ic_split),
    NOTIFICATIONS("notifications", "Notifications", R.drawable.ic_notifications),
    LOCK_SCREEN("lock_screen", "Lock screen", R.drawable.ic_lock),
    MENU("menu", "Open menu", R.drawable.ic_apps),
    SETTINGS("settings", "Penway", R.drawable.ic_tune);

    companion object {
        fun fromKey(key: String?): PenAction? = entries.firstOrNull { it.key == key }

        /** Items in the radial menu, top to bottom. */
        val radialMenu = listOf(
            SCREENSHOT,
            SCREEN_WRITE,
            BACK,
            HOME,
            RECENTS,
            SPLIT_SCREEN,
            NOTIFICATIONS,
            SETTINGS,
        )

        /** Choices for "pen button + tap on the dock". */
        val buttonChoices = listOf(SCREENSHOT, SCREEN_WRITE, MENU, BACK)
    }
}
