package app.daybook.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import app.daybook.R

/**
 * The home-screen icons Daybook can wear. Each one is an `<activity-alias>` in the manifest
 * (`app.daybook.icon.<Alias>`); switching enables the chosen alias and disables the rest.
 */
enum class AppIcon(
    val label: String,
    val alias: String,
    @DrawableRes val foreground: Int,
    val background: Color,
) {
    BELL("Bell", "Bell", R.drawable.ic_logo_bell, Color(0xFF2A1C15)),
    CHECKBOX("Checkbox", "Checkbox", R.drawable.ic_logo_checkbox, Color(0xFF2A1C15)),
    CLOCK("Watch", "Clock", R.drawable.ic_logo_clock, Color(0xFF2A1C15)),
    DIAL("Dial", "Dial", R.drawable.ic_logo_dial, Color(0xFF2A1C15)),
    JOURNAL("Journal", "Journal", R.drawable.ic_logo_journal, Color(0xFF2A1C15)),
    SUNRISE("Sunrise", "Sunrise", R.drawable.ic_logo_sunrise, Color(0xFFB85C38)),
    BOOK("New day", "Book", R.drawable.ic_logo_book, Color(0xFF25302A));

    fun component(context: Context) = ComponentName(context.packageName, "app.daybook.icon.$alias")

    companion object {
        val DEFAULT = BELL

        /** The icon currently on the home screen. */
        fun current(context: Context): AppIcon {
            val pm = context.packageManager
            return entries.firstOrNull { icon ->
                when (pm.getComponentEnabledSetting(icon.component(context))) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == DEFAULT // as set in the manifest
                    else -> false
                }
            } ?: DEFAULT
        }

        /**
         * Shows [icon] on the home screen. The new one is turned on before the old one is turned
         * off, so Daybook always has a way to be opened. The launcher takes a few seconds to catch up.
         */
        fun apply(context: Context, icon: AppIcon) {
            val pm = context.packageManager
            pm.setComponentEnabledSetting(
                icon.component(context),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            entries.filter { it != icon }.forEach {
                pm.setComponentEnabledSetting(
                    it.component(context),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
    }
}
