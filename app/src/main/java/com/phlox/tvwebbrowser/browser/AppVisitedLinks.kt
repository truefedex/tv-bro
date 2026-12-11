package com.phlox.tvwebbrowser.browser

import android.util.Log
import com.phlox.tvwebbrowser.data.HistoryRepository
import com.phlox.tvwebbrowser.webengine.EngineVisitedLinks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The visited links of pages ([EngineVisitedLinks]) from the history of the profile shown ([history] is taken
 * each time: the profile and, in tests, the database change). [scope] runs on the main thread.
 */
class AppVisitedLinks(
    private val scope: CoroutineScope,
    private val history: () -> HistoryRepository,
    private val incognito: () -> Boolean
) : EngineVisitedLinks {
    companion object {
        private const val TAG = "AppVisitedLinks"
    }

    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()

    override fun all(onResult: (List<String>) -> Unit) {
        if (incognito()) {
            onResult(emptyList())
            return
        }
        val history = history()
        scope.launch {
            val urls = try {
                history.allUrls()
            } catch (e: Exception) {
                Log.e(TAG, "all: ", e)
                emptyList()
            }
            onResult(urls)
        }
    }

    override fun visited(urls: List<String>, onResult: (Set<String>) -> Unit) {
        if (incognito() || urls.isEmpty()) {
            onResult(emptySet())
            return
        }
        val history = history()
        scope.launch {
            val found = try {
                history.visitedAmong(urls)
            } catch (e: Exception) {
                Log.e(TAG, "visited: ", e)
                emptySet()
            }
            onResult(found)
        }
    }

    override fun addListener(listener: (String) -> Unit) {
        listeners.add(listener)
    }

    override fun removeListener(listener: (String) -> Unit) {
        listeners.remove(listener)
    }

    /** A link of a page was opened in another app (and saved in the history): pages show it as visited */
    fun onOpenedInApp(url: String) {
        for (listener in listeners) listener(url)
    }
}
