package com.freedomfighter.readersvideoeditor

import com.freedomfighter.readersvideoeditor.net.RemoteSkips
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteSkipsTest {
    @Test fun onlyAFourCharacterPrefixIsSent() {
        // sha256("dQw4w9WgXcQ") starts with 5f6b (checked with sha256sum)
        assertEquals("5f6b", RemoteSkips.prefix("dQw4w9WgXcQ"))
        val url = RemoteSkips.url("dQw4w9WgXcQ")
        assertTrue(url, url.startsWith("https://sponsor.ajay.app/api/skipSegments/" + RemoteSkips.prefix("dQw4w9WgXcQ") + "?categories="))
        assertTrue(url, !url.contains("dQw4w9WgXcQ"))
        assertTrue(url, url.endsWith("%5B%22sponsor%22%2C%22selfpromo%22%2C%22interaction%22%5D"))
    }

    /** The desktop's `test_answer_for_this_video_only`, same answer, same result. */
    @Test fun theRightVideoAndOnlySkipsAreKept() {
        val body = """[
          {"videoID":"other000000","segments":[{"category":"sponsor","actionType":"skip","segment":[1,20]}]},
          {"videoID":"dQw4w9WgXcQ","segments":[
             {"category":"selfpromo","actionType":"skip","segment":[300.5,320]},
             {"category":"sponsor","actionType":"skip","segment":[60,95.25]},
             {"category":"sponsor","actionType":"mute","segment":[10,20]},
             {"category":"poi_highlight","actionType":"poi","segment":[5,5]},
             {"category":"interaction","actionType":"skip","segment":[400,400.1]},
             {"category":"sponsor","actionType":"skip","segment":"broken"}]}]"""
        assertEquals(listOf(RemoteSkips.Segment("sponsor", 60.0, 95.25), RemoteSkips.Segment("selfpromo", 300.5, 320.0)),
            RemoteSkips.parse(body, "dQw4w9WgXcQ"))
        assertEquals(emptyList<RemoteSkips.Segment>(), RemoteSkips.parse(body, "missing"))
    }

    @Test fun addressInStripsTrailingPunctuation() {
        assertEquals(
            "https://youtu.be/dQw4w9WgXcQ",
            com.freedomfighter.readersvideoeditor.net.Fetcher.addressIn("Regarde ça (https://youtu.be/dQw4w9WgXcQ)."),
        )
        assertEquals(
            "https://x.com/i/status/123",
            com.freedomfighter.readersvideoeditor.net.Fetcher.addressIn("Voir https://x.com/i/status/123!"),
        )
    }
}
