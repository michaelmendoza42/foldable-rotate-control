// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Michael Mendoza

package me.michaelmendoza.foldablerotatecontrol

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/**
 * Finds the foreground app from usage events (needs Usage access).
 * Cheap enough to poll about twice a second while the screen is on.
 */
class ForegroundAppTracker(private val context: Context) {
    private val usm = context.getSystemService(UsageStatsManager::class.java)
    private var lastQueryEnd = 0L
    var current: String? = null
        private set

    fun hasPermission(): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java)
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName,
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Returns true if the foreground app changed since the last call. */
    fun poll(): Boolean {
        val now = System.currentTimeMillis()
        // First call looks back further so we know the current app right away.
        val start = if (lastQueryEnd == 0L) now - 60_000 else lastQueryEnd - 1_000
        lastQueryEnd = now
        val events = usm.queryEvents(start, now) ?: return false
        val e = UsageEvents.Event()
        var latest: String? = null
        var latestTime = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED && e.timeStamp >= latestTime) {
                latest = e.packageName
                latestTime = e.timeStamp
            }
        }
        if (latest != null && latest != current) {
            current = latest
            return true
        }
        return false
    }

    fun reset() {
        lastQueryEnd = 0L
        current = null
    }
}
