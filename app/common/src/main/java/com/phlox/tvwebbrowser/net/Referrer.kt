package com.phlox.tvwebbrowser.net

import java.net.URL

/**
 * The Referer a browser sends for a request of a page, by the default referrer policy of browsers
 * (`strict-origin-when-cross-origin`): the address of the page for a request of its own origin, only the
 * origin (`https://host/`) for one of another origin, nothing for an http request of an https page. The app
 * keeps the address of the frame of a video and makes its own requests for it (the built-in player, other
 * player apps, downloads), so it sends what the frame would: servers of videos check it, and many give the
 * video only for the origin of their player (a full address is refused as a hotlink).
 */
object Referrer {
    /** The Referer of a request of [pageUrl] (the frame) to [targetUrl]; null: none */
    fun of(pageUrl: String?, targetUrl: String): String? {
        val page = parse(pageUrl) ?: return null
        val target = parse(targetUrl)
        if (page.protocol == "https" && target?.protocol == "http") return null
        val origin = originOf(page)
        if (target == null || origin != originOf(target)) return "$origin/"
        // the address without its user info and fragment, the path and the query as they were written
        val query = page.query?.let { "?$it" } ?: ""
        return origin + page.path.ifEmpty { "/" } + query
    }

    /** A web address (java.net.URI has no host for names with '_', which servers of videos use) */
    private fun parse(url: String?): URL? {
        if (url.isNullOrBlank()) return null
        return try {
            URL(url.trim()).takeIf { (it.protocol == "http" || it.protocol == "https") && !it.host.isNullOrEmpty() }
        } catch (e: Exception) {
            null
        }
    }

    /** `scheme://host[:port]`, without the default port of the scheme */
    private fun originOf(url: URL): String {
        val host = url.host.lowercase()
        val port = url.port.takeUnless { it == -1 || it == url.defaultPort }
        return if (port != null) "${url.protocol}://$host:$port" else "${url.protocol}://$host"
    }
}
