package com.phlox.tvwebbrowser.browser

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context

/**
 * How many background tabs keep their pages loaded. Every page an engine keeps costs memory (a GeckoView session,
 * a WebView), and TVs with 1 GB lose other apps or the browser itself to it; the pages of the other tabs are
 * dropped and restored when they are shown again ([BrowserController.unloadIdleTabs]).
 */
object BackgroundTabs {
    private const val GIB = 1024L * 1024 * 1024

    fun limitOf(context: Context): Int {
        val activityManager = context.getSystemService(ActivityManager::class.java) ?: return limitOf(false, 0)
        val memory = ActivityManager.MemoryInfo().also { activityManager.getMemoryInfo(it) }
        return limitOf(activityManager.isLowRamDevice, memory.totalMem)
    }

    /** [totalMemory]: the memory the kernel has, a little less than the RAM of the device (0 when unknown) */
    fun limitOf(lowRamDevice: Boolean, totalMemory: Long): Int = when {
        lowRamDevice || totalMemory < 3 * GIB / 2 -> 1
        totalMemory < 5 * GIB / 2 -> 2
        else -> 4
    }

    /**
     * The system is short of memory (while the app runs) or the app is in the background, where it is killed
     * first: all background tabs drop their pages. Not when the window is only hidden (Home), where the limit
     * holds: they would all load again when the user comes back.
     */
    @Suppress("DEPRECATION") //the running levels are no longer sent from Android 14, still are before it
    fun unloadAllAt(level: Int): Boolean =
        level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
}
