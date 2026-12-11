package com.phlox.tvwebbrowser.data

import com.phlox.tvwebbrowser.Config
import com.phlox.tvwebbrowser.activity.main.AddressSuggestions
import com.phlox.tvwebbrowser.activity.main.HistoryNavigator
import com.phlox.tvwebbrowser.browser.VisitedHistoryLogger
import com.phlox.tvwebbrowser.model.HistoryItem
import com.phlox.tvwebbrowser.model.dao.HistoryDao

/**
 * The browsing history.
 */
class HistoryRepository(private val dao: HistoryDao) : VisitedHistoryLogger.Store, HistoryNavigator.Store,
    AddressSuggestions.Store {
    companion object {
        private const val DAY = 24 * 60 * 60 * 1000L
        /** Under the limit of the arguments of a query of old SQLite versions (999) */
        private const val MAX_QUERY_ARGS = 500
    }

    /**
     * Deletes the visits older than the [retention] (Settings, Advanced). Nothing else limits the history.
     */
    suspend fun trim(retention: Config.HistoryRetention, now: Long = System.currentTimeMillis()) {
        dao.deleteWhereTimeLessThan(now - retention.days * DAY)
    }

    suspend fun last(limit: Int): List<HistoryItem> = dao.last(limit)

    /** The latest visits of web pages (not the links opened in other apps) */
    suspend fun lastPages(limit: Int): List<HistoryItem> = dao.lastPages(limit)

    /** The web pages visited most (not the links opened in other apps) */
    suspend fun mostVisited(): List<HistoryItem> = dao.frequentlyUsedUrls()

    /** The urls of all the visits, each once (the visited links of pages) */
    suspend fun allUrls(): List<String> = dao.allUrls()

    /** Which of the [urls] were visited */
    suspend fun visitedAmong(urls: Collection<String>): Set<String> {
        val result = HashSet<String>()
        for (chunk in urls.distinct().chunked(MAX_QUERY_ARGS)) result.addAll(dao.visitedAmong(chunk))
        return result
    }

    /**
     * The whole history, the latest items first: it is searched in memory (SQLite's LIKE folds the case
     * of ASCII letters only), and [trim] keeps at most a year of it.
     */
    override suspend fun all(): List<HistoryItem> = dao.allByTime()

    override suspend fun delete(items: List<HistoryItem>) = dao.delete(*items.toTypedArray())

    override suspend fun deleteAll() = dao.deleteWhereTimeLessThan(Long.MAX_VALUE)

    override suspend fun insert(item: HistoryItem): Long = dao.insert(item)

    override suspend fun updateTitle(id: Long, title: String) = dao.updateTitle(id, title)
}
