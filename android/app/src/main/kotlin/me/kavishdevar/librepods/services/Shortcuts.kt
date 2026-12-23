package me.kavishdevar.librepods.services

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.drawable.IconCompat
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.LibrePodsIntents
import me.kavishdevar.librepods.presentation.activities.MainActivity

private const val ACTION_SOUND = "app.budbridge.action.TOGGLE_SOUND"

/** What a long press on the app's icon offers: the listening [modes] and the last background sound. */
fun Context.publishShortcuts(modes: List<Int>) {
    val shortcuts = modes.filter { it != 1 }.map { mode ->
        shortcut("mode_$mode", listeningModeLabel(mode), listeningModeIcon(mode)) {
            action = LibrePodsIntents.ACTION_SET_ANC_MODE
            putExtra(LibrePodsIntents.Extras.ANC_MODE, mode)
        }
    } + shortcut("sound", R.string.background_sounds, R.drawable.ic_sound) { action = ACTION_SOUND }
    ShortcutManagerCompat.setDynamicShortcuts(this, shortcuts)
}

private fun Context.shortcut(id: String, @StringRes label: Int, @DrawableRes icon: Int, intent: Intent.() -> Unit) =
    ShortcutInfoCompat.Builder(this, id)
        .setShortLabel(getString(label))
        .setIcon(shortcutIcon(icon))
        .setIntent(Intent(this, ShortcutActivity::class.java).apply(intent))
        .build()

/** Our icons are white or black outlines, invisible on some launchers without a background. */
private fun Context.shortcutIcon(@DrawableRes icon: Int): IconCompat {
    val size = (108 * resources.displayMetrics.density).toInt()
    val drawable = getDrawable(icon)!!.mutate()
    return IconCompat.createWithAdaptiveBitmap(createBitmap(size, size).applyCanvas {
        drawColor(getColor(R.color.shortcut_background))
        drawable.setTint(Color.WHITE)
        drawable.setBounds(size / 3, size / 3, size * 2 / 3, size * 2 / 3)
        drawable.draw(this)
    })
}

/** Does what a shortcut says and is gone before it is ever drawn. */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!run()) startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    /** False when there are no AirPods to do it with. */
    private fun run(): Boolean {
        val service = LibrePodsService.instance.value ?: return false
        return when (intent.action) {
            LibrePodsIntents.ACTION_SET_ANC_MODE -> {
                if (service.deviceForWidget(-1) == null) return false
                val mode = intent.getIntExtra(LibrePodsIntents.Extras.ANC_MODE, -1)
                startForegroundService(Intent(intent).setClass(this, LibrePodsService::class.java))
                Toast.makeText(this, listeningModeLabel(mode), Toast.LENGTH_SHORT).show()
                true
            }
            ACTION_SOUND -> service.toggleSound(this)
            else -> false
        }
    }
}
