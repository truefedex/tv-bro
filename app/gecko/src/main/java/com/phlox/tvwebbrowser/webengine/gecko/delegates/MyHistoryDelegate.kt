package com.phlox.tvwebbrowser.webengine.gecko.delegates

import android.util.Log
import com.phlox.tvwebbrowser.webengine.WebEngineFactory
import com.phlox.tvwebbrowser.webengine.gecko.GeckoWebEngine
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession

class MyHistoryDelegate(private val webEngine: GeckoWebEngine) : GeckoSession.HistoryDelegate {
    companion object {
        val TAG: String = MyHistoryDelegate::class.java.simpleName
    }

    private val visitedURLs = HashSet<String>()

    override fun onVisited( session: GeckoSession, url: String, lastVisitedURL: String?, flags: Int): GeckoResult<Boolean> {
        Log.i(TAG,"Visited URL: $url")
        visitedURLs.add(url)
        if (flags and GeckoSession.HistoryDelegate.VISIT_TOP_LEVEL != 0) {
            webEngine.callback?.onVisited(GeckoWebEngine.toAppUrl(url))
        }
        return GeckoResult.fromValue(true)
    }

    /**
     * The links of the page Gecko asks about: those of the history of the profile shown (and the links opened in
     * other apps, [WebEngineFactory.visitedLinks]) and those this tab visited (a visit is saved a few seconds after it).
     * Gecko asks about a link once while the process lives (also on a reload), and learns of visits only from
     * [onVisited]: a link opened in an app shows as visited after the app starts again.
     */
    override fun getVisited(session: GeckoSession, urls: Array<out String>): GeckoResult<BooleanArray> {
        val links = WebEngineFactory.visitedLinks
            ?: return GeckoResult.fromValue(BooleanArray(urls.size) { visitedURLs.contains(urls[it]) })
        val result = GeckoResult<BooleanArray>()
        links.visited(urls.toList()) { found ->
            result.complete(BooleanArray(urls.size) { visitedURLs.contains(urls[it]) || found.contains(urls[it]) })
        }
        return result
    }

    override fun onHistoryStateChange(session: GeckoSession, historyList: GeckoSession.HistoryDelegate.HistoryList) {
        Log.i(TAG, "History state updated")
    }
}