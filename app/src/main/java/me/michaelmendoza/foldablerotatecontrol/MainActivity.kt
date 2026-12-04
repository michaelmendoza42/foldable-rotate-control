// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Michael Mendoza

package me.michaelmendoza.foldablerotatecontrol

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppEntry(val pkg: String, val label: String, val icon: ImageBitmap)

class MainActivity : ComponentActivity() {

    private lateinit var rules: Rules
    /** Bumped on resume and on settings changes, so the UI re-reads state. */
    private val tick = mutableIntStateOf(0)
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> tick.intValue++ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        rules = Rules(this)
        rules.prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        setContent {
            val ctx = LocalContext.current
            val dark = isSystemInDarkTheme()
            MaterialTheme(colorScheme = if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)) {
                SettingsScreen(rules, tick, ::startService)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        tick.intValue++
        if (Settings.canDrawOverlays(this) && !OrientationService.state.value.running) startService()
    }

    override fun onDestroy() {
        rules.prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        super.onDestroy()
    }

    private fun startService() {
        if (Settings.canDrawOverlays(this)) {
            startForegroundService(Intent(this, OrientationService::class.java))
        }
    }
}

/** Index of the sticky search header in the list (after the settings header). */
private const val SEARCH_INDEX = 1

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun SettingsScreen(rules: Rules, tick: State<Int>, startService: () -> Unit) {
    val ctx = LocalContext.current
    val state by OrientationService.state.collectAsState()
    var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<AppEntry?>(null) }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Keep the search box at the top while typing, so results stay visible above the keyboard.
    LaunchedEffect(query) { if (query.isNotEmpty()) listState.scrollToItem(SEARCH_INDEX) }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { loadApps(ctx) }
        listState.scrollToItem(0) // the list can jump when hundreds of rows replace the loading row
    }

    // Settings live in SharedPreferences, which Compose can't observe. `tick` is bumped on every settings
    // change and on resume. Each scope that reads settings reads `tick.value` first, so it is subscribed and
    // redraws even when Compose would otherwise skip it (its captured values look unchanged).
    tick.value
    val overlayOk = Settings.canDrawOverlays(ctx)
    val notifOk = Build.VERSION.SDK_INT < 33 ||
        ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val usageOk = ForegroundAppTracker(ctx).hasPermission()
    val ruled = rules.appsWithRules()
    val profile = Device.profile(ctx)

    Scaffold(topBar = { TopAppBar(title = { Text(ctx.getString(R.string.app_name)) }) }) { pad ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                tick.value
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Master switch
                    Card {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Rotation control", style = MaterialTheme.typography.titleMedium)
                                    Text(statusLine(rules, state, ctx), style = MaterialTheme.typography.bodyMedium, minLines = 2, // fixed height: no layout shift when the message length changes
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(checked = rules.enabled, onCheckedChange = {
                                    rules.enabled = it
                                    if (it) startService()
                                })
                            }
                            // Notifications are optional (they only show the on/off control), so no red card.
                            // Opens the app's notification settings, which works even after the user declined.
                            if (!notifOk) {
                                TextButton(onClick = {
                                    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                                }, contentPadding = PaddingValues(0.dp)) { Text("Show on/off control in notifications") }
                            }
                        }
                    }

                    // Required permissions, only when something is missing
                    if (!overlayOk || (ruled.isNotEmpty() && !usageOk)) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Needs permission", style = MaterialTheme.typography.titleMedium)
                                if (!overlayOk) PermissionRow("Display over other apps", "Required. This is how rotation is controlled.") {
                                    ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                                }
                                if (ruled.isNotEmpty() && !usageOk) PermissionRow("Usage access", "Needed for per-app rules, to know which app is in front.") {
                                    ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                                }
                            }
                        }
                    }

                    // Per-screen defaults
                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (profile.foldable) "Each position" else "Rotation", style = MaterialTheme.typography.titleMedium)
                            Text("What every app does, unless it has its own rule below.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            for (screen in profile.screens) {
                                ModeRow(profile.label(screen), rules.screenDefault(screen).label, Mode.entries.map { it.label to it }) {
                                    rules.setScreenDefault(screen, it!!)
                                }
                            }
                        }
                    }

                    // Phone rotation lock precedence
                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("When phone rotation is locked", style = MaterialTheme.typography.titleMedium)
                            Text("Apps can change this for themselves below.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            ChoiceList(
                                options = listOf(
                                    LOCK_OVERRIDES_SETTINGS to true,
                                    SETTINGS_OVERRIDE_LOCK to false,
                                ),
                                selected = rules.lockWins,
                            ) { rules.lockWins = it }
                        }
                    }

                    Text("Apps", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                }
            }

            // Search sticks to the top while scrolling, so results appear right under it, above the keyboard.
            stickyHeader(key = "search") {
                Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(horizontal = 16.dp, vertical = 4.dp)) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        label = { Text("Search apps") },
                        modifier = Modifier.fillMaxWidth().onFocusChanged { f ->
                            if (f.isFocused) scope.launch { listState.animateScrollToItem(SEARCH_INDEX) }
                        },
                    )
                }
            }

            val list = apps
            if (list == null) {
                item(key = "loading") { Text("Loading apps…", Modifier.padding(16.dp)) }
            } else {
                val filtered = list
                    .filter { query.isBlank() || it.label.contains(query, ignoreCase = true) }
                    .sortedWith(compareBy<AppEntry> { it.pkg !in ruled }.thenBy { it.label.lowercase() })
                items(filtered, key = { it.pkg }) { app ->
                    tick.value
                    AppRow(app, appSummary(rules, app.pkg, profile)) { editing = app }
                    HorizontalDivider(Modifier.padding(start = 72.dp))
                }
            }
        }
    }

    editing?.let { app -> AppRuleDialog(rules, app, tick, profile) { editing = null } }
}

private fun statusLine(rules: Rules, state: ServiceState, ctx: android.content.Context): String {
    if (!rules.enabled) return "Off. Apps use their own orientation."
    if (!state.running) return "Not running."
    val screen = state.screen ?: return "Starting…"
    val res = state.resolution ?: return "Starting…"
    if (res.phoneLocked) return "Phone rotation is locked, and the phone's lock overrides these settings."
    val rule = if (res.fromAppRule && state.foregroundPkg != null) " (app rule)" else ""
    return "Now: ${state.profile.label(screen)}, ${res.mode.label}$rule"
}

private fun appSummary(rules: Rules, pkg: String, profile: DeviceProfile): String? {
    val parts = profile.screens.mapNotNull { s -> rules.appRule(pkg, s)?.let { "${profile.label(s)}: ${it.label}" } } +
        listOfNotNull(rules.appLockWins(pkg)?.let { if (it) "Phone lock overrides" else "Overrides phone lock" })
    return if (parts.isEmpty()) null else parts.joinToString(" · ")
}

private const val LOCK_OVERRIDES_SETTINGS = "Phone's lock overrides these settings"
private const val SETTINGS_OVERRIDE_LOCK = "These settings override the phone's lock"

/** A short list of radio choices; the whole row is tappable. */
@Composable
private fun <T> ChoiceList(options: List<Pair<String, T>>, selected: T, onPick: (T) -> Unit) {
    Column {
        options.forEach { (label, value) ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(value) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = value == selected, onClick = { onPick(value) })
                Spacer(Modifier.width(8.dp))
                Text(label, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun PermissionRow(title: String, why: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(why, style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = onClick) { Text("Grant") }
    }
}

@Composable
private fun <T> ModeRow(label: String, current: String, options: List<Pair<String, T>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.widthIn(min = 160.dp)) { Text(current) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (text, value) ->
                    DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onPick(value) })
                }
            }
        }
    }
}

@Composable
private fun AppRow(app: AppEntry, summary: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(app.icon, contentDescription = null, modifier = Modifier.size(40.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(summary ?: "Follows screen settings", style = MaterialTheme.typography.bodySmall,
                color = if (summary != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AppRuleDialog(rules: Rules, app: AppEntry, tick: State<Int>, profile: DeviceProfile, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Image(app.icon, contentDescription = null, modifier = Modifier.size(40.dp)) },
        title = { Text(app.label) },
        text = {
            tick.value
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (screen in profile.screens) {
                    val def = rules.screenDefault(screen)
                    val options: List<Pair<String, Mode?>> =
                        listOf<Pair<String, Mode?>>("Screen default (${def.label})" to null) + Mode.entries.map { it.label to it }
                    val current = rules.appRule(app.pkg, screen)?.label ?: "Screen default (${def.label})"
                    ModeRow(profile.label(screen), current, options) { rules.setAppRule(app.pkg, screen, it) }
                }
                HorizontalDivider()
                Text("When phone rotation is locked", style = MaterialTheme.typography.labelLarge)
                val global = if (rules.lockWins) "phone's lock overrides" else "settings override the lock"
                ChoiceList(
                    options = listOf<Pair<String, Boolean?>>(
                        "Same as global ($global)" to null,
                        "Phone's lock overrides this app's rule" to true,
                        "This app's rule overrides the phone's lock" to false,
                    ),
                    selected = rules.appLockWins(app.pkg),
                ) { rules.setAppLockWins(app.pkg, it) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = {
            TextButton(onClick = { rules.clearApp(app.pkg) }) { Text("Reset") }
        },
    )
}

private fun loadApps(ctx: android.content.Context): List<AppEntry> {
    val pm = ctx.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val px = (40 * ctx.resources.displayMetrics.density).toInt()
    return pm.queryIntentActivities(intent, 0)
        .map { it.activityInfo.applicationInfo }
        .distinctBy { it.packageName }
        .filter { it.packageName != ctx.packageName }
        .map { ai -> AppEntry(ai.packageName, pm.getApplicationLabel(ai).toString(), pm.getApplicationIcon(ai).toImageBitmap(px)) }
        .sortedBy { it.label.lowercase() }
}

private fun Drawable.toImageBitmap(px: Int): ImageBitmap {
    val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    setBounds(0, 0, px, px)
    draw(Canvas(bmp))
    return bmp.asImageBitmap()
}
