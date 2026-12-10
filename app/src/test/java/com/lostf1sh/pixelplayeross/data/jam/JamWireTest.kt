package com.lostf1sh.pixelplayeross.data.jam

import com.lostf1sh.pixelplayeross.data.remote.RemoteTrack
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JamWireTest {

    private fun linear(size: Int, current: Int) = JamWire.window(
        current,
        prev = { i -> (i - 1).takeIf { it >= 0 } },
        next = { i -> (i + 1).takeIf { it < size } }
    )

    @Test
    fun `window holds 20 before and 200 after, by absolute place`() {
        val w = linear(size = 500, current = 30)
        assertEquals(30, w.index)
        assertEquals(10, w.offset)
        assertEquals(221, w.places.size)
        assertEquals(10, w.places.first())
        assertEquals(230, w.places.last())
        assertEquals(30, w.placeAt(30))
        assertEquals(31, w.placeAt(31))
        assertNull(w.placeAt(9))
        assertNull(w.placeAt(231))
    }

    @Test
    fun `window at the start and the end of a short queue`() {
        val first = linear(size = 5, current = 0)
        assertEquals(0, first.offset)
        assertEquals(0, first.index)
        assertEquals(listOf(0, 1, 2, 3, 4), first.places)
        val last = linear(size = 5, current = 4)
        assertEquals(0, last.offset)
        assertEquals(4, last.index)
        assertEquals(listOf(0, 1, 2, 3, 4), last.places)
    }

    @Test
    fun `window follows the play order, not the list`() {
        // Played as 3, 0, 4, 1, 2.
        val order = listOf(3, 0, 4, 1, 2)
        val w = JamWire.window(
            current = 4,
            prev = { i -> order.indexOf(i).let { if (it > 0) order[it - 1] else null } },
            next = { i -> order.indexOf(i).let { if (it < order.size - 1) order[it + 1] else null } }
        )
        assertEquals(2, w.index)
        assertEquals(0, w.offset)
        assertEquals(order, w.places)
        // A guest's "at" 3 is the fourth song played: list index 1.
        assertEquals(1, w.placeAt(3))
    }

    @Test
    fun `bucket lets n through per period`() {
        var now = 0L
        val bucket = JamBucket(4, 1_000) { now }
        repeat(4) { assertTrue(bucket.take()) }
        assertFalse(bucket.take())
        now = 999
        assertFalse(bucket.take())
        now = 1_000
        assertTrue(bucket.take())
    }

    @Test
    fun `a line over 64 KB is dropped whole and the next one comes through`() {
        val splitter = JamLineSplitter(max = 16)
        fun feed(text: String): List<String> = (text.toByteArray().map { it.toInt() and 0xff } + '\n'.code).mapNotNull(splitter::push)
        assertEquals(listOf("{\"t\":\"ping\"}"), feed("{\"t\":\"ping\"}"))
        assertEquals(emptyList<String>(), feed("{\"t\":\"jam_search\",\"q\":\"xxxxxxxxxxxxxxxx\"}"))
        assertEquals(1, splitter.dropped)
        assertEquals(listOf("{\"t\":\"bye\"}"), feed("{\"t\":\"bye\"}"))
        assertEquals(emptyList<String>(), feed("   "))
    }

    @Test
    fun `a line of exactly the limit is kept`() {
        val splitter = JamLineSplitter(max = 4)
        val got = "abcd\n".map { splitter.push(it.code) }.last()
        assertEquals("abcd", got)
    }

    @Test
    fun `hello texts are cut and cleaned`() {
        val hello = JamWire.parseHello(
            JSONObject().put("t", "jam_hello").put("v", 1).put("who", "S\u0000am".padEnd(80, 'x')).put("name", "Sam's Pixel")
                .put("app", "spotcopy-android").put("invite", "tok")
        )
        assertEquals(1, hello.version)
        assertEquals(JamWire.MAX_WHO, hello.who.length)
        assertTrue(hello.who.startsWith("Sam"))
        assertEquals("tok", hello.invite)
        assertEquals("Guest", JamWire.parseHello(JSONObject().put("v", 1)).who)
        assertEquals(-1, JamWire.parseHello(JSONObject()).version)
    }

    @Test
    fun `queue items carry by only for guests`() {
        val a = RemoteTrack("1", "Artist/Album/01 A.flac", "A", "Artist", "Album", 1000)
        val b = RemoteTrack("2", "", "B", "Artist", "Album", 2000)
        val q = JamWire.queue(3, 21, 1, 40, listOf(a to null, b to JamBy("g3", "Sam")))
        val items = q.getJSONArray("items")
        assertFalse(items.getJSONObject(0).has("by"))
        assertEquals("g3", items.getJSONObject(1).getJSONObject("by").getString("gid"))
        assertEquals("Sam", items.getJSONObject(1).getJSONObject("by").getString("who"))
        assertEquals(21, q.getInt("index"))
        assertEquals(1, q.getInt("offset"))
        assertEquals("Artist/Album/01 A.flac", items.getJSONObject(0).getString("p"))
    }

    @Test
    fun `results are capped`() {
        val songs = List(80) { RemoteTrack("$it", "", "S$it", "A", "B", 0) }
        val albums = List(30) { JamAlbum("$it", "Al$it", "A") }
        val artists = List(30) { "Ar$it" }
        val r = JamWire.results(7, songs, albums, artists)
        assertEquals(7, r.getInt("req"))
        assertEquals(50, r.getJSONArray("songs").length())
        assertEquals(20, r.getJSONArray("albums").length())
        assertEquals(20, r.getJSONArray("artists").length())
        assertFalse(JamWire.results(8, songs).has("albums"))
    }

    @Test
    fun `by survives the queue item's extras`() {
        val by = JamBy("g12", "Sam Tab")
        assertEquals(by, JamBy.decode(by.encode()))
        assertNull(JamBy.decode(null))
        assertNull(JamBy.decode("nogid"))
    }

    @Test
    fun `welcome and state have the agreed fields`() {
        val w = JamWire.welcome("abc12345", "Mark", "g3", false)
        assertEquals("jam_welcome", w.getString("t"))
        assertEquals(1, w.getInt("v"))
        assertEquals("g3", w.getString("you"))
        val s = JamWire.state(4, true, 1234, null, true, listOf(JamPerson("h", "Mark", "Mark's Pixel", "pixelplayer")))
        assertEquals("h", s.getJSONArray("people").getJSONObject(0).getString("gid"))
        assertEquals("Mark's Pixel", s.getJSONArray("people").getJSONObject(0).getString("name"))
        assertFalse(s.has("song"))
    }

    @Test
    fun `jam titles`() {
        assertEquals("Mark's Jam", JamWire.jamTitle("Mark"))
        assertEquals("James' Jam", JamWire.jamTitle("James"))
    }
}
