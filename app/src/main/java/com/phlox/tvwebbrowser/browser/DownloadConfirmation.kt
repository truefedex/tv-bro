package com.phlox.tvwebbrowser.browser

import com.phlox.tvwebbrowser.model.Download
import com.phlox.tvwebbrowser.webengine.DownloadRequest

/**
 * Whether a download waits for the user to confirm it (issue #126), and what the question tells: no views.
 * A page can start a download by itself or on an accidental click, and the engines do not tell which, so
 * every download a page starts is asked about while the setting is on; one the user chose (Download of a
 * link, of a video) starts at once.
 */
object DownloadConfirmation {
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    /** @param ask the setting ([com.phlox.tvwebbrowser.Config.askBeforeDownload]) */
    fun isNeeded(request: DownloadRequest, ask: Boolean): Boolean = ask && !request.chosenByUser

    /** An app the user may install: the question warns about it */
    fun isApp(download: Download): Boolean =
        download.mimeType.equals(APK_MIME_TYPE, ignoreCase = true) ||
            download.filename.substringAfterLast('.', "").lowercase() in setOf("apk", "apks", "xapk")

    /** The site the file comes from: the host of its address, else of the page (blob: and data: urls) */
    fun siteOf(request: DownloadRequest): String? =
        hostOf(request.url.removePrefix("blob:")) ?: hostOf(request.referer)

    private fun hostOf(url: String): String? =
        runCatching { java.net.URI(url).host }.getOrNull()?.takeIf { it.isNotEmpty() }?.removePrefix("www.")
}
