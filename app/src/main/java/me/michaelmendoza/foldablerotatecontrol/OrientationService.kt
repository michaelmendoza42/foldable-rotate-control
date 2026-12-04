// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Michael Mendoza

package me.michaelmendoza.foldablerotatecontrol

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.database.ContentObserver
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Live state the UI can observe. */
data class ServiceState(
    val running: Boolean = false,
    val profile: DeviceProfile = DeviceProfile(foldable = true, trifold = false, hasPartial = false),
    val screen: Screen? = null,
    val foregroundPkg: String? = null,
    val resolution: Resolution? = null,
)

/**
 * Foreground service holding an invisible overlay window whose `screenOrientation`
 * overrides the foreground app's requested orientation. What it asks for depends on
 * which screen is active and, optionally, which app is in front (see [Rules.resolve]).
 */
class OrientationService : Service() {

    companion object {
        const val TAG = "FoldRotate"
        const val ACTION_TOGGLE = "me.michaelmendoza.foldablerotatecontrol.TOGGLE"
        const val ACTION_QUIT = "me.michaelmendoza.foldablerotatecontrol.QUIT"
        private const val CHANNEL_ID = "orientation"
        private const val NOTIFICATION_ID = 1

        /** Inner screens of book-style foldables are >= 600dp; cover screens are not. */
        private const val INNER_SCREEN_MIN_SW_DP = 600

        /** Wait for fold/unfold events to settle before acting, to avoid flicker. */
        private const val SETTLE_MS = 250L

        /** How often to check the foreground app, only while per-app rules exist and the screen is on. */
        private const val POLL_MS = 500L

        private val _state = MutableStateFlow(ServiceState())
        val state: StateFlow<ServiceState> = _state
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var rules: Rules
    private lateinit var tracker: ForegroundAppTracker
    private lateinit var windowContext: Context
    private lateinit var windowManager: WindowManager
    private lateinit var displayManager: DisplayManager
    private lateinit var powerManager: PowerManager
    private var overlayView: View? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var lastScreen: Screen? = null
    private var lastResolution: Resolution? = null
    private var lastPkg: String? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var profile: DeviceProfile
    /** Latest WindowManager reading: hinges crossing this screen (0 = folded). null = no reading yet. */
    private var hinges: Int? = null

    private val configCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            Log.d(TAG, "event: window-context config changed, sw=${newConfig.smallestScreenWidthDp}dp")
            scheduleEvaluate()
        }
        @Deprecated("Deprecated in Java")
        override fun onLowMemory() {}
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = scheduleEvaluate()
        override fun onDisplayRemoved(displayId: Int) = scheduleEvaluate()
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) scheduleEvaluate()
        }
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        Log.i(TAG, "settings changed: $key")
        handler.removeCallbacks(evaluateRunnable)
        evaluate() // immediate (turning off must take effect at once)
        updatePolling()
    }

    /** The phone's own auto-rotate toggle. Off = rotation locked = we step aside. */
    private val autoRotateObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            Log.i(TAG, "event: phone auto-rotate -> ${if (phoneAutoRotate()) "ON" else "LOCKED"}")
            handler.removeCallbacks(evaluateRunnable)
            evaluate() // immediate
            updatePolling()
        }
    }

    private fun phoneAutoRotate(): Boolean =
        Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Log.d(TAG, "event: ${intent.action}")
            if (intent.action == Intent.ACTION_SCREEN_ON) tracker.reset()
            updatePolling()
            if (intent.action == Intent.ACTION_SCREEN_ON) pollNow()
        }
    }

    private val evaluateRunnable = Runnable { evaluate() }
    private val pollRunnable = object : Runnable {
        override fun run() {
            pollNow()
            handler.postDelayed(this, POLL_MS)
        }
    }
    private var polling = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        rules = Rules(this)
        tracker = ForegroundAppTracker(this)
        displayManager = getSystemService(DisplayManager::class.java)
        powerManager = getSystemService(PowerManager::class.java)
        val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
        windowContext = createDisplayContext(display)
            .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        windowManager = windowContext.getSystemService(WindowManager::class.java)

        createChannel()
        startInForeground()

        profile = Device.profile(this)
        if (profile.foldable) watchFoldingFeature()
        windowContext.registerComponentCallbacks(configCallbacks)
        displayManager.registerDisplayListener(displayListener, handler)
        rules.prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION), false, autoRotateObserver,
        )
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
        Log.i(TAG, "service created (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}, ${Build.MANUFACTURER} ${Build.MODEL})")
        updatePolling()
        if (polling) tracker.poll()
        evaluate()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> {
                rules.enabled = !rules.enabled // prefsListener re-evaluates immediately
                Log.i(TAG, "user toggled feature -> ${if (rules.enabled) "ON" else "OFF"}")
            }
            ACTION_QUIT -> {
                Log.i(TAG, "user quit")
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        runCatching { windowContext.unregisterComponentCallbacks(configCallbacks) }
        displayManager.unregisterDisplayListener(displayListener)
        rules.prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        contentResolver.unregisterContentObserver(autoRotateObserver)
        runCatching { unregisterReceiver(screenReceiver) }
        removeOverlay()
        _state.value = ServiceState(running = false)
        Log.i(TAG, "service destroyed")
        super.onDestroy()
    }

    // ---- posture ------------------------------------------------------------

    /**
     * Jetpack WindowManager reports a FoldingFeature (the hinge) whenever the current screen
     * spans it: unfolded on a book-style fold, open on a flip. On the cover screen there is none.
     */
    private fun watchFoldingFeature() {
        scope.launch {
            runCatching {
                WindowInfoTracker.getOrCreate(windowContext).windowLayoutInfo(windowContext).collect { info ->
                    val folds = info.displayFeatures.filterIsInstance<FoldingFeature>()
                    if (Device.recordHinges(this@OrientationService, folds.size)) {
                        profile = Device.profile(this@OrientationService)
                        Log.i(TAG, "device profile updated: $profile")
                    }
                    if (folds.size != hinges) {
                        Log.d(TAG, "event: folding features=${folds.size} ${folds.joinToString { "${it.state} ${it.orientation}" }}")
                        hinges = folds.size
                        scheduleEvaluate()
                    }
                }
            }.onFailure { Log.w(TAG, "WindowManager folding feature unavailable; using screen width", it) }
        }
    }

    /** The single place that decides which screen is active. Swap the method here only. */
    private fun currentScreen(): Screen {
        if (!profile.foldable) return Screen.INNER
        val count = hinges
        val screen: Screen
        val how: String
        if (count != null) {
            screen = Posture.classify(count, profile.trifold)
            how = "folding features=$count trifold=${profile.trifold}"
        } else {
            // Fallback until WindowManager reports: book-style inner screens are >= 600dp.
            val b = windowManager.maximumWindowMetrics.bounds
            val swDp = (minOf(b.width(), b.height()) / windowContext.resources.displayMetrics.density).toInt()
            screen = if (swDp >= INNER_SCREEN_MIN_SW_DP) Screen.INNER else Screen.COVER
            how = "fallback sw=${swDp}dp"
        }
        if (screen != lastScreen) Log.d(TAG, "posture: $how -> $screen")
        return screen
    }

    // ---- foreground app -----------------------------------------------------

    private fun updatePolling() {
        val want = rules.enabled && rules.hasAnyAppRule() && powerManager.isInteractive && tracker.hasPermission()
        if (want == polling) return
        polling = want
        handler.removeCallbacks(pollRunnable)
        if (want) handler.post(pollRunnable)
        Log.i(TAG, "foreground-app polling ${if (want) "ON" else "OFF"}")
    }

    private fun pollNow() {
        if (tracker.poll()) evaluate()
    }

    // ---- decision -----------------------------------------------------------

    private fun scheduleEvaluate() {
        handler.removeCallbacks(evaluateRunnable)
        handler.postDelayed(evaluateRunnable, SETTLE_MS)
    }

    private fun evaluate() {
        val screen = currentScreen()
        val pkg = if (polling) tracker.current else null
        val res = rules.resolve(screen, pkg, phoneAutoRotate())
        val changed = screen != lastScreen || res != lastResolution || pkg != lastPkg
        lastScreen = screen; lastResolution = res; lastPkg = pkg
        if (changed) {
            Log.i(TAG, "decision: screen=$screen app=${pkg ?: "-"} -> ${res.mode}${if (res.fromAppRule) " (app rule)" else ""}${if (res.phoneLocked) " (phone rotation locked)" else ""}")
        }
        apply(res.mode)
        _state.value = ServiceState(running = true, profile = profile, screen = screen, foregroundPkg = pkg, resolution = res)
        if (changed) updateNotification()
    }

    // ---- overlay ------------------------------------------------------------

    private fun apply(mode: Mode) {
        val orientation = mode.screenOrientation
        if (orientation == null) { removeOverlay(); return }
        val params = overlayParams
        val view = overlayView
        if (view != null && params != null) {
            if (params.screenOrientation != orientation) {
                params.screenOrientation = orientation
                windowManager.updateViewLayout(view, params)
                Log.i(TAG, "overlay updated -> $mode")
            }
            return
        }
        addOverlay(orientation, mode)
    }

    private fun addOverlay(orientation: Int, mode: Mode) {
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "overlay permission missing; cannot add overlay")
            return
        }
        val params = WindowManager.LayoutParams(
            0, 0,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            screenOrientation = orientation
            title = "FoldableRotateControlOverlay"
        }
        val view = View(windowContext)
        try {
            windowManager.addView(view, params)
            overlayView = view
            overlayParams = params
            Log.i(TAG, "overlay added -> $mode")
        } catch (e: Exception) {
            Log.e(TAG, "failed to add overlay", e)
        }
    }

    private fun removeOverlay() {
        val view = overlayView ?: return
        try {
            windowManager.removeViewImmediate(view)
            Log.i(TAG, "overlay removed")
        } catch (e: Exception) {
            Log.e(TAG, "failed to remove overlay", e)
        }
        overlayView = null
        overlayParams = null
    }

    // ---- notification -------------------------------------------------------

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Rotation control", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun startInForeground() {
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }

    private fun appLabel(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun buildNotification(): Notification {
        val enabled = if (::rules.isInitialized) rules.enabled else true
        val toggle = PendingIntent.getService(
            this, 1, Intent(this, OrientationService::class.java).setAction(ACTION_TOGGLE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val quit = PendingIntent.getService(
            this, 2, Intent(this, OrientationService::class.java).setAction(ACTION_QUIT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            this, 3, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val res = lastResolution
        val text = when {
            !enabled -> "Off. Apps use their own orientation."
            res == null || lastScreen == null -> "Starting…"
            res.phoneLocked -> "Phone rotation is locked; the lock overrides these settings."
            res.fromAppRule && lastPkg != null -> "${profile.label(lastScreen!!)}: ${res.mode.label} (rule for ${appLabel(lastPkg!!)})"
            else -> "${profile.label(lastScreen!!)}: ${res.mode.label}"
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, if (enabled) "Turn off" else "Turn on", toggle).build())
            .addAction(Notification.Action.Builder(null, "Quit", quit).build())
            .build()
    }
}
