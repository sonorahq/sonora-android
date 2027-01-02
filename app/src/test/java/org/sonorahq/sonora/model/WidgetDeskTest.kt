package org.sonorahq.sonora.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sonorahq.sonora.core.AwayDevice
import org.sonorahq.sonora.core.HomeFeed
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.Playback
import org.sonorahq.sonora.core.PlaybackDeviceKind
import org.sonorahq.sonora.core.Repeat
import org.sonorahq.sonora.core.Shelf
import org.sonorahq.sonora.core.ShelfLink
import org.sonorahq.sonora.core.Status
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.Tint

class WidgetDeskTest {
    private val mac = AwayDevice(7, "MacBook", PlaybackDeviceKind.COMPUTER, null, null, true, true)

    private fun desk(last: WidgetBoard = WidgetBoard()) =
        WidgetDesk(last, { address, large -> if (large) "$address-large" else address }, { "${it.cover}-big" }, { "word" })

    private fun song(id: String, provider: String = "tidal", album: String = "album-$id", playable: Boolean = true) = Track(
        provider, id, "Song $id", "", "Artist $id", emptyList(), "Album", album, "cover-$id", 200_000u, false, playable, 1u, 1u,
    )

    private fun playback(track: Track?, status: Status = Status.PLAYING, away: AwayDevice? = null) = Playback(
        track = track, origin = null, status = status, positionMs = 0u, durationMs = 200_000u, shuffle = false, repeat = Repeat.OFF,
        hasNext = true, hasPrevious = false, autoplay = true, quality = null, lossless = false, sleep = null, skipped = emptyList(), tap = 0u,
        device = null, away = away,
    )

    private fun WidgetDesk.board(now: Long = 0) = draft(now).board.also(::shown)

    private fun filled() = desk().apply {
        show("tidal")
        hear(playback(song("1")), 0.0, 0)
        played(listOf(song("1"), song("2")))
        pick(HomeFeed(listOf(Item.Track(song("3"))), false, emptyList()))
        board()
    }

    @Test
    fun theSongIsThereWithItsTile() {
        val song = filled().board().song!!
        assertEquals("Song 1", song.title)
        assertEquals("cover-1-large", song.cover)
        assertTrue(song.playing && song.next)
        assertEquals(TileName("track", "tidal", "1"), TileName.of(song.id))
    }

    @Test
    fun aLargeCoverHasTheSmallOneToFallBackOn() {
        assertEquals(listOf("cover-1-big", "cover-1"), filled().draft(0).covers["cover-1-large"])
    }

    @Test
    fun whatPlayedLastIsOneOfEachRecordAndNotThePlayingOne() {
        val desk = filled()
        desk.played(listOf(song("1"), song("2", album = "x"), song("3", album = "x"), song("4", album = "album-1"), song("5"), song("6", playable = false)))
        assertEquals(listOf("Song 2", "Song 5"), desk.board().recents.map { it.title })
    }

    @Test
    fun anotherAccountClearsAllOfThePreviousOne() {
        val desk = filled()
        assertTrue(desk.show("deezer"))
        // The core has yet to say that the old queue is gone.
        desk.hear(playback(song("1"), Status.PAUSED), 0.0, 0)
        assertEquals(WidgetBoard(account = "deezer"), desk.board())
    }

    @Test
    fun signingOutClearsEverything() {
        val desk = filled()
        desk.show(null)
        desk.hear(playback(null, Status.IDLE), 0.0, 0)
        assertEquals(WidgetBoard(), desk.board())
    }

    @Test
    fun anotherListenerOnTheSameServiceStartsAnew() {
        val desk = filled()
        assertFalse(desk.show("tidal"))
        assertTrue(desk.show("tidal", handed = true))
        assertEquals(WidgetBoard(account = "tidal"), desk.board())
    }

    @Test
    fun theLastLaunchStaysForTheSameAccountAlone() {
        val last = filled().board()
        val same = desk(last).apply { show("tidal") }.board()
        assertEquals(last.recents to last.picks, same.recents to same.picks)
        assertEquals("Song 1", same.song?.title)
        assertFalse(same.song!!.playing)
        assertEquals(WidgetBoard(account = "deezer"), desk(last).apply { show("deezer") }.board())
    }

    @Test
    fun aQueueThatIsGoneLeavesItsSongPaused() {
        val desk = filled()
        desk.hear(playback(null, Status.IDLE), 0.0, 0)
        val song = desk.board().song!!
        assertEquals("Song 1", song.title)
        assertFalse(song.playing || song.next)
    }

    @Test
    fun theSongOfAnotherDeviceNamesItAndLeavesWithTheSonoraAccount() {
        val desk = filled()
        assertFalse(desk.partFromDevices())
        desk.hear(playback(song("9", provider = "spotify"), away = mac), 0.0, 0)
        assertEquals("MacBook", desk.board().song?.device)
        assertTrue(desk.partFromDevices())
        desk.hear(playback(null, Status.IDLE), 0.0, 0)
        assertNull(desk.board().song)
    }

    @Test
    fun aSongOnAnotherDeviceStopsPlayingWhenNobodyTellsOfTheNext() {
        val desk = filled()
        desk.hear(playback(song("9"), away = mac), 50.0, 1_000)
        assertEquals(151_000L, desk.board(1_000).song?.ends)
        assertTrue(desk.board(151_000).song!!.playing)
        assertFalse(desk.board(151_000 + WIDGET_GRACE).song!!.playing)
    }

    @Test
    fun theClockAloneIsNoNews() {
        val desk = filled()
        assertFalse(desk.hear(playback(song("1")), 30.0, 30_000))
        desk.hear(playback(song("9"), away = mac), 0.0, 0)
        assertFalse(desk.hear(playback(song("9"), away = mac), 30.5, 30_000))
        assertTrue(desk.hear(playback(song("9"), away = mac), 90.0, 31_000))
    }

    @Test
    fun allPicksAreThereUpToTheMostAListIsWorth() {
        val desk = filled()
        fun pick(count: Int) = desk.pick(HomeFeed((1..count).map { Item.Track(song("$it")) }, false, emptyList()))
        pick(20)
        assertEquals((1..20).map { "Song $it" }, desk.board().picks.map { it.title })
        pick(90)
        assertEquals(24, desk.board().picks.size)
    }

    @Test
    fun aSongChangeLeavesThePicksAsTheyAre() {
        val desk = filled()
        val before = desk.board()
        desk.hear(playback(song("7")), 0.0, 0)
        val after = desk.board()
        assertEquals(before.only(WidgetPart.Picks), after.only(WidgetPart.Picks))
        assertFalse(before.only(WidgetPart.Playing) == after.only(WidgetPart.Playing))
    }

    @Test
    fun eachPartNamesItsOwnCovers() {
        val desk = filled().apply { hear(playback(song("9")), 0.0, 0) }
        assertEquals(listOf("cover-9-large", "cover-1", "cover-2"), desk.board().covers(WidgetPart.Playing).toList())
        assertEquals(setOf("cover-3"), desk.board().covers(WidgetPart.Picks))
        desk.show("deezer")
        for (part in WidgetPart.entries) assertEquals(emptySet<String>(), desk.board().covers(part) - "cover-9-large")
    }

    @Test
    fun aShelfStandsInForMissingPicksButNotWhatWasPlayed() {
        val desk = filled()
        val four = (1..4).map { Item.Track(song("$it")) }
        val played = Shelf("played", four, ShelfLink.Recents)
        desk.pick(HomeFeed(emptyList(), picking = true, listOf(played)))
        assertEquals(listOf("Song 3"), desk.board().picks.map { it.title })
        desk.pick(HomeFeed(emptyList(), false, listOf(played, Shelf("few", four.take(2), null), Shelf("mix", four.reversed(), null))))
        assertEquals(listOf("Song 4", "Song 3", "Song 2", "Song 1"), desk.board().picks.map { it.title })
    }

    @Test
    fun aBoardIsReadBackAsItWasWritten() {
        val board = filled().board().let { it.copy(song = it.song?.copy(tint = Tint(12.5f, 0.4f), device = "Küche", ends = 5)) }
        assertEquals(board, WidgetBoard.of(board.bytes()))
        assertEquals(WidgetBoard(), WidgetBoard.of(WidgetBoard().bytes()))
        assertEquals(WidgetBoard(), WidgetBoard.of(byteArrayOf(1, 2, 3)))
        assertEquals(WidgetBoard(), WidgetBoard.of(board.bytes().copyOf(40)))
    }

    @Test
    fun aTileNameIsReadBackAndNothingElseIs() {
        for (name in listOf(TileName("track", "subsonic-2", "a/b:c\u001Fd"), TileName("station", "tidal", "x"))) assertEquals(name, TileName.of(name.text))
        for (text in listOf("", "track", "track\u001Ftidal\u001F", "genre\u001Ftidal\u001F1")) assertNull(TileName.of(text))
        assertNull(TileName.of(song("1", playable = false)))
        assertNull(TileName("track", "tidal", "1").origin("x"))
        assertEquals("x", TileName("album", "tidal", "1").origin("x")?.name)
    }
}
