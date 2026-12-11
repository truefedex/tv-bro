package com.phlox.tvwebbrowser.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReferrerTest {
    private val frame = "https://player.example/stream/s-2/142018/sub?s=bcdn&autostart=true#t=10"

    @Test
    fun anotherOriginGetsTheOriginOfThePage() {
        assertEquals("https://player.example/", Referrer.of(frame, "https://cdn.example/master.m3u8?token=x"))
    }

    @Test
    fun theSameOriginGetsTheAddressWithoutTheFragment() {
        assertEquals("https://player.example/stream/s-2/142018/sub?s=bcdn&autostart=true",
            Referrer.of(frame, "https://player.example/video.mp4"))
    }

    @Test
    fun anotherPortIsAnotherOrigin() {
        assertEquals("https://player.example:8443/", Referrer.of("https://player.example:8443/p", "https://player.example/v.mp4"))
        assertEquals("https://player.example/p", Referrer.of("https://player.example:443/p", "https://player.example/v.mp4"))
    }

    @Test
    fun anotherSchemeIsAnotherOrigin() {
        assertEquals("http://player.example/", Referrer.of("http://player.example/p", "https://player.example/v.mp4"))
    }

    @Test
    fun anHttpRequestOfAnHttpsPageGetsNone() {
        assertNull(Referrer.of(frame, "http://cdn.example/v.mp4"))
        assertNull(Referrer.of(frame, "http://player.example/v.mp4"))
    }

    @Test
    fun theUserInfoIsDropped() {
        assertEquals("https://player.example/p", Referrer.of("https://user:pass@player.example/p", "https://player.example/v"))
        assertEquals("https://player.example/", Referrer.of("https://user:pass@player.example/p", "https://cdn.example/v"))
    }

    @Test
    fun theHostIsComparedWithoutCase() {
        assertEquals("https://player.example/p", Referrer.of("https://Player.Example/p", "https://player.example/v"))
    }

    @Test
    fun hostsWithUnderscoresAreKept() {
        assertEquals("https://my_player.example/p", Referrer.of("https://my_player.example/p", "https://my_player.example/v"))
        assertEquals("https://my_player.example/", Referrer.of("https://my_player.example/p", "https://cdn_1.example/v"))
    }

    @Test
    fun aPageThatIsNoWebAddressGivesNone() {
        assertNull(Referrer.of(null, "https://cdn.example/v"))
        assertNull(Referrer.of("", "https://cdn.example/v"))
        assertNull(Referrer.of("about:blank", "https://cdn.example/v"))
        assertNull(Referrer.of("data:text/html,x", "https://cdn.example/v"))
    }

    @Test
    fun aTargetThatIsNoAddressGetsTheOrigin() {
        assertEquals("https://player.example/", Referrer.of(frame, "not an address"))
    }
}
