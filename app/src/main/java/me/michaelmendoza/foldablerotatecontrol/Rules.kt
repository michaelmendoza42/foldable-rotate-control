package me.michaelmendoza.foldablerotatecontrol

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ActivityInfo

enum class Screen(val label: String) { INNER("Inner screen"), COVER("Cover screen") }

/** What the overlay asks for. [APP_DEFAULT] means no overlay: the app decides. */
enum class Mode(val label: String, val screenOrientation: Int?) {
    APP_DEFAULT("App default", null),
    AUTO("Auto-rotate", ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR),
    LANDSCAPE("Landscape", ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE),
    PORTRAIT("Portrait", ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT),
}

/** Why a mode was chosen, for logs and the notification. */
data class Resolution(val mode: Mode, val fromAppRule: Boolean, val phoneLocked: Boolean = false)

/**
 * All user settings, in one SharedPreferences file.
 *
 * - Per-screen default: `screen.INNER` / `screen.COVER` -> Mode name.
 * - Per-app override: `app.<package>.INNER` / `.COVER` -> Mode name. Absent = follow the screen default.
 * - Phone rotation lock: `lockWins` (global, default true); per app `app.<package>.lock` -> "true"/"false".
 *   Absent = follow the global setting.
 */
class Rules(context: Context) {
    val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("rules", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", true)
        set(v) = prefs.edit().putBoolean("enabled", v).apply()

    /** Global: when the phone's rotation lock is on, does it beat our rules? */
    var lockWins: Boolean
        get() = prefs.getBoolean("lockWins", true)
        set(v) = prefs.edit().putBoolean("lockWins", v).apply()

    /** Per app: null = follow [lockWins]. */
    fun appLockWins(pkg: String): Boolean? =
        prefs.getString("app.$pkg.lock", null)?.toBooleanStrictOrNull()

    fun setAppLockWins(pkg: String, value: Boolean?) {
        val key = "app.$pkg.lock"
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value.toString()) }.apply()
    }

    fun clearApp(pkg: String) {
        prefs.edit().apply {
            Screen.entries.forEach { remove("app.$pkg.${it.name}") }
            remove("app.$pkg.lock")
        }.apply()
    }

    fun screenDefault(screen: Screen): Mode =
        prefs.getString("screen.${screen.name}", null)?.let(::modeOrNull)
            ?: if (screen == Screen.INNER) Mode.AUTO else Mode.APP_DEFAULT

    fun setScreenDefault(screen: Screen, mode: Mode) =
        prefs.edit().putString("screen.${screen.name}", mode.name).apply()

    /** null = no override; the app follows the screen default. */
    fun appRule(pkg: String, screen: Screen): Mode? =
        prefs.getString("app.$pkg.${screen.name}", null)?.let(::modeOrNull)

    fun setAppRule(pkg: String, screen: Screen, mode: Mode?) {
        val key = "app.$pkg.${screen.name}"
        prefs.edit().apply { if (mode == null) remove(key) else putString(key, mode.name) }.apply()
    }

    /** Packages that have at least one override. */
    fun appsWithRules(): Set<String> =
        prefs.all.keys.filter { it.startsWith("app.") }
            .map { it.removePrefix("app.").substringBeforeLast('.') }
            .toSet()

    fun hasAnyAppRule(): Boolean = prefs.all.keys.any { it.startsWith("app.") }

    /**
     * The single place that decides the mode. Service and UI both call this.
     *
     * Precedence when the phone's rotation lock is on: the app's own lock choice, else the
     * global [lockWins]. If the lock wins we override nothing (e.g. a vertical video uploaded
     * sideways stays put). If our rule wins, it applies as if auto-rotate were on.
     */
    fun resolve(screen: Screen, foregroundPkg: String?, phoneAutoRotate: Boolean): Resolution {
        if (!enabled) return Resolution(Mode.APP_DEFAULT, false)
        if (!phoneAutoRotate) {
            val wins = foregroundPkg?.let { appLockWins(it) } ?: lockWins
            if (wins) return Resolution(Mode.APP_DEFAULT, false, phoneLocked = true)
        }
        val override = foregroundPkg?.let { appRule(it, screen) }
        return if (override != null) Resolution(override, true)
        else Resolution(screenDefault(screen), false)
    }

    private fun modeOrNull(name: String): Mode? = Mode.entries.firstOrNull { it.name == name }
}
