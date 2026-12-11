package com.phlox.tvwebbrowser.webengine.webview

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.annotation.MainThread
import com.phlox.tvwebbrowser.webengine.EngineVisitedLinks
import com.phlox.tvwebbrowser.webengine.WebEngineFactory

/**
 * Gives WebView the visited links of [WebEngineFactory.visitedLinks] (WebView keeps only the pages it loaded in
 * this process). WebView asks `WebChromeClient.getVisitedHistory` of a view only once, at its first `loadUrl`
 * (Chromium's `AwContents.requestVisitedHistoryFromClient`; not for a view restored from its state), and adds what
 * the callback gets to the visited links of the profile of the view, which all the views of the profile share and
 * which the pages shown take at once. So the links go through a view of their own, made for them and destroyed
 * after: the history once per profile in the process, when its first tab view is made, and a link opened in
 * another app when it is.
 */
@MainThread
object WebViewVisitedLinks {
    private const val TAG = "WebViewVisitedLinks"
    /** A view that is never asked (another WebView) is destroyed after it */
    private const val ASK_TIMEOUT_MS = 10_000L

    /** The profiles of WebView given the history in this process (null for the default one) */
    private val fed = HashSet<String?>()
    private var listening = false
    private val handler = Handler(Looper.getMainLooper())

    /** A tab view of the [profile] is made */
    fun onViewCreated(context: Context, profile: String?) {
        val links = WebEngineFactory.visitedLinks ?: return
        listen(context.applicationContext, links)
        if (!fed.add(profile)) return
        val appContext = context.applicationContext
        links.all { urls -> give(appContext, profile, urls) }
    }

    private fun listen(appContext: Context, links: EngineVisitedLinks) {
        if (listening) return
        listening = true
        //a link opened in an app belongs to the profile shown
        links.addListener { url -> handler.post { give(appContext, WebViewProfiles.ofShown(), listOf(url)) } }
    }

    /** Adds the [urls] to the visited links of the [profile] */
    private fun give(context: Context, profile: String?, urls: List<String>) {
        if (urls.isEmpty()) return
        val view = try {
            WebViewProfiles.bareView(context, profile)
        } catch (e: Exception) {
            Log.e(TAG, "give: ", e)
            return
        }
        var destroyed = false
        val destroy = Runnable {
            if (!destroyed) {
                destroyed = true
                view.destroy()
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun getVisitedHistory(callback: ValueCallback<Array<String>>?) {
                callback?.onReceiveValue(urls.toTypedArray())
                //WebView adds them on the main thread, at once or posted: the view goes after that
                handler.post(destroy)
            }
        }
        view.loadUrl("about:blank")
        handler.postDelayed(destroy, ASK_TIMEOUT_MS)
    }
}
