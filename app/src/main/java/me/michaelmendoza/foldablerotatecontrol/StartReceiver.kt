// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Michael Mendoza

package me.michaelmendoza.foldablerotatecontrol

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log

/**
 * Restarts the service after a reboot or an app update, so rotation control
 * doesn't silently stop until the user opens the app again.
 * Only starts when the user has it enabled and the overlay permission is granted.
 */
class StartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val enabled = Rules(context).enabled
        val overlay = Settings.canDrawOverlays(context)
        Log.i(OrientationService.TAG, "event: $action, enabled=$enabled overlayPermission=$overlay")
        if (!enabled || !overlay) return
        runCatching {
            context.startForegroundService(Intent(context, OrientationService::class.java))
        }.onFailure { Log.e(OrientationService.TAG, "could not start service on $action", it) }
    }
}
