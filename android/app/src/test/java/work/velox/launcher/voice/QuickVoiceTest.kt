package work.velox.launcher.voice

import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.trip.Journal
import work.velox.launcher.sync.SavedPlace
import work.velox.launcher.sync.Sample
import work.velox.launcher.voice.QuickVoice.Music
import work.velox.launcher.voice.QuickVoice.Navigate
import work.velox.launcher.voice.QuickVoice.Service as PlayerApp

class QuickVoiceTest {
    @Test fun homeMustBeUniqueInThePersonalJournalAndCoordinatesUseAscii() {
        val home = SavedPlace("a", " Home ", Sample(0.000035, 67.1, 1))
        val second = SavedPlace("b", "home", Sample(24.5, 67.1, 2))
        assertNull(homeDestination(null))
        assertNull(homeDestination(Journal.guest()))
        assertNull(homeDestination(Journal(places = listOf(home, second))))
        assertEquals("0.000035,67.100000", homeDestination(Journal(places = listOf(home))))
    }

    @Test fun exactServiceAndTitleSurvivePoliteSpeechAndPunctuation() {
        assertEquals(Music(PlayerApp.YouTube, "Don't Stop Me Now"), quickVoice("Play music Don't Stop Me Now on YouTube."))
        assertEquals(Music(PlayerApp.YouTubeMusic, "دل دل پاکستان"), quickVoice("please play دل دل پاکستان on You Tube Music"))
        assertEquals(Music(PlayerApp.Spotify, "Earth, Wind & Fire"), quickVoice("Play  the song Earth, Wind & Fire on SPOTIFY please"))
        assertEquals(Music(PlayerApp.Spotify, "Not Like Us"), quickVoice("play Not Like Us on Spotify"))
        assertEquals(Music(PlayerApp.Spotify, "AC/DC"), quickVoice("play AC/DC using Spotify"))
        assertEquals(Music(PlayerApp.YouTube, "Song 2"), quickVoice("play “Song 2” on youtube"))
    }

    @Test fun someMusicNeedsAnActualTitleBeforeTheService() {
        assertEquals(Music(PlayerApp.Spotify, "jazz"), quickVoice("play some music jazz on spotify"))
        assertEquals(Music(PlayerApp.YouTube, "Blue River"), quickVoice("play me some music Blue River on you tube"))
        assertEquals(Music(PlayerApp.YouTubeMusic, "Some Nights"), quickVoice("play Some Nights on youtube music"))
        assertNull(quickVoice("play some music on Spotify"))
        assertNull(quickVoice("play me some music on YouTube"))
    }

    @Test fun oneTitleCuePreservesSongAndTrackNames() {
        assertEquals(Music(PlayerApp.Spotify, "Song 2"), quickVoice("play Song 2 on Spotify"))
        assertEquals(Music(PlayerApp.YouTube, "Track X"), quickVoice("play Track X on YouTube"))
        assertEquals(Music(PlayerApp.Spotify, "Music Box"), quickVoice("play the song Music Box on Spotify"))
        assertEquals(Music(PlayerApp.Spotify, "Music Box"), quickVoice("play track called Music Box on Spotify"))
        assertEquals(Music(PlayerApp.YouTube, "Blue River"), quickVoice("play music Blue River on YouTube"))
        assertNull(quickVoice("play track called on Spotify"))
        assertNull(quickVoice("play some music named on YouTube"))
    }

    @Test fun destinationsPreserveLocalNamesAndHomeNeedsExplicitResolution() {
        for (home in listOf("navigate home", "take me home", "open map and set navigation to home",
            "open Google Maps and navigate to my home", "Please drive me home.")) {
            assertEquals(Navigate(null), quickVoice(home))
        }
        assertEquals(Navigate("F-8/4, Islamabad"), quickVoice("open maps and set navigation to F-8/4, Islamabad"))
        assertEquals(Navigate("مینار پاکستان"), quickVoice("Navigate to مینار پاکستان"))
        assertEquals(Navigate("Home Depot"), quickVoice("directions to Home Depot"))
        assertEquals(Navigate("5th & Main"), quickVoice("open Google Maps to 5th & Main"))
    }

    @Test fun unsupportedAmbiguousAndCompoundSpeechProducesNothing() {
        for (text in listOf("", "open maps", "play", "play music", "play on Spotify", "play music on Spotify",
            "play song on YouTube", "play Mist on Video", "don't play X on spotify", "play X on YouTube or Spotify",
            "play X on Spotify and Y on YouTube", "play X and navigate home on Spotify", "ask openai play X on Spotify",
            "navigate to", "open maps and set navigation to", "navigate to home or work",
            "navigate to home and work", "navigate to Home, call Joe", "navigate to Home/office",
            "navigate to 1000,2000", "navigate to home then call Joe", "navigate to North\nStreet",
            "navigate to https://example.org", "navigate to Home&mode=w", "play a\u202Eb on spotify",
            "navigate to " + "x".repeat(161), "take me home and play music")) {
            assertNull(text, quickVoice(text))
        }
    }
}
