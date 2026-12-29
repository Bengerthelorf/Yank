package homes.snaix.app.yank.ui.theme

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.util.TypedValue
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import homes.snaix.app.yank.R

internal enum class ThemeMode(val title: Int, val nightMode: Int) {
    System(R.string.lang_system, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
    Light(R.string.mode_light, AppCompatDelegate.MODE_NIGHT_NO),
    Dark(R.string.mode_dark, AppCompatDelegate.MODE_NIGHT_YES)
}

private val Context.appearance get() = getSharedPreferences("appearance", Context.MODE_PRIVATE)
internal var Context.themeMode: ThemeMode
    get() = ThemeMode.entries.firstOrNull { it.name == appearance.getString("theme", null) } ?: ThemeMode.System
    set(mode) { appearance.edit { putString("theme", mode.name) } }
internal var Context.useSystemColors: Boolean
    get() = appearance.getBoolean("system_colors", true)
    set(value) { appearance.edit { putBoolean("system_colors", value) } }

// The Samsung overlay replaces the SESL switch selector. Do not show a local override
// when Samsung already manages the palette for this package.
@SuppressLint("PrivateResource")
internal fun Context.hasOneUiPalette(): Boolean {
    if (Build.VERSION.SDK_INT < 31 || !Build.MANUFACTURER.equals("samsung", ignoreCase = true)) return false
    val track = TypedValue()
    resources.getValue(androidx.appcompat.R.color.sesl_switch_track_on_color_light, track, true)
    return track.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT ||
        getColor(androidx.appcompat.R.color.sesl_primary_dark_color_light) !=
            getColor(androidx.appcompat.R.color.sesl_blue_dark_color_light)
}

internal fun AppCompatActivity.applyAppearance() {
    val blue = Build.VERSION.SDK_INT >= 31 && !useSystemColors && !hasOneUiPalette()
    setTheme(if (blue) R.style.Theme_Yank_Blue else R.style.Theme_Yank)
    delegate.localNightMode = themeMode.nightMode
}
