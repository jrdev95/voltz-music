package player.features

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class NavigatorTest {
    @Test
    fun eachTabComesBackWhereItWas() {
        val navigator = Navigator(Tab.HOME)
        navigator.openTab(Tab.DEVICE)
        navigator.open(Screen.AlbumDetail(7))
        navigator.openTab(Tab.SEARCH)
        assertEquals(Screen.Search, navigator.current)
        navigator.openTab(Tab.DEVICE)
        assertEquals(Screen.AlbumDetail(7), navigator.current)
        navigator.openTab(Tab.DEVICE)
        assertEquals(Screen.Library, navigator.current)
    }

    @Test
    fun backLeavesTheScreenThenTheTabThenTheApp() {
        val navigator = Navigator(Tab.HOME)
        navigator.openTab(Tab.RADIO)
        navigator.open(Screen.Settings)
        navigator.back()
        assertEquals(Screen.SpotifyRadio, navigator.current)
        navigator.back()
        assertEquals(Screen.SpotifyHome, navigator.current)
        assertFalse(navigator.handlesBack)
    }

    @Test
    fun albumFromThePlayerOpensInTheDeviceTab() {
        val navigator = Navigator(Tab.HOME)
        navigator.open(Screen.NowPlaying)
        navigator.section = PlayerSection.QUEUE
        navigator.leavePlayerTo(Screen.AlbumDetail(3))
        assertEquals(Tab.DEVICE, navigator.tab)
        assertEquals(Screen.AlbumDetail(3), navigator.current)
        navigator.openTab(Tab.HOME)
        assertEquals(Screen.SpotifyHome, navigator.current)
    }

    @Test
    fun playerKeepsTheScreenBehindIt() {
        val navigator = Navigator(Tab.HOME)
        navigator.open(Screen.Settings)
        assertFalse(navigator.playerOpen)
        navigator.open(Screen.NowPlaying)
        navigator.section = PlayerSection.LYRICS
        assertEquals(Screen.Settings, navigator.base)
        assertEquals(2, navigator.baseDepth)
        navigator.back()
        assertEquals(PlayerSection.PLAYER, navigator.section)
        assertEquals(Screen.NowPlaying, navigator.current)
        navigator.back()
        assertFalse(navigator.playerOpen)
        assertEquals(Screen.Settings, navigator.current)
    }

    @Test
    fun screensSurviveBeingSaved() {
        for (screen in listOf(Screen.FolderDetail("1a2b/Music/A: B"), Screen.Search, Screen.ArtistDetail("x"))) assertEquals(screen, decode(encode(screen)))
    }
}
