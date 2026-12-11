package com.phlox.tvwebbrowser.browser

import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.webengine.DownloadRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DownloadConfirmationTest {
    private fun request(url: String, referer: String = "", fileName: String? = null, mimeType: String? = null) =
        DownloadRequest(url = url, referer = referer, userAgent = null, fileName = fileName, mimeType = mimeType)

    @Test
    fun aDownloadOfThePageIsAskedAboutWhileTheSettingIsOn() {
        val request = request("https://site.com/a.zip")
        assertTrue(DownloadConfirmation.isNeeded(request, ask = true))
        assertFalse(DownloadConfirmation.isNeeded(request, ask = false))
    }

    @Test
    fun theSettingIsOnByDefault() {
        assertTrue(AppContext.provideConfig().askBeforeDownload)
    }

    @Test
    fun aLinkTheUserChoseToDownloadIsNotAskedAbout() {
        val request = DownloadRequest.forLink("https://site.com/a.zip", "https://site.com/", null, null)
        assertTrue(request.chosenByUser)
        assertFalse(DownloadConfirmation.isNeeded(request, ask = true))
    }

    @Test
    fun appsAreToldByTheTypeOrTheExtension() {
        assertTrue(DownloadConfirmation.isApp(request("https://site.com/get?id=1",
            mimeType = "application/vnd.android.package-archive").toDownload()))
        assertTrue(DownloadConfirmation.isApp(request("https://site.com/x", fileName = "game.XAPK").toDownload()))
        assertFalse(DownloadConfirmation.isApp(request("https://site.com/x", fileName = "film.mp4").toDownload()))
    }

    @Test
    fun theSiteIsTheHostOfTheFileElseOfThePage() {
        assertEquals("files.site.com", DownloadConfirmation.siteOf(request("https://files.site.com/a.zip")))
        assertEquals("site.com", DownloadConfirmation.siteOf(request("https://www.site.com/a.zip")))
        assertEquals("site.com", DownloadConfirmation.siteOf(request("blob:https://site.com/0d5c6c4e-7c1a")))
        assertEquals("page.com", DownloadConfirmation.siteOf(request("data:text/plain,hi", referer = "https://page.com/x")))
        assertNull(DownloadConfirmation.siteOf(request("data:text/plain,hi")))
    }
}
