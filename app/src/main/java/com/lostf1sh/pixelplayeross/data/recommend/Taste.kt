package com.lostf1sh.pixelplayeross.data.recommend

import com.lostf1sh.pixelplayeross.data.model.Song
import kotlin.math.max

/**
 * Mod: PixelPlayer's songs as [Recommend] sees them, so song radio, the Daily Mix and every other list follow the same
 * rules as SpotCopy and PixelPlayer for Mac (Mark, 2026-12-02). Plain Kotlin, tested on the computer.
 *
 * A song is by its album's artist (for a compilation: the song's own artist) and carries every genre tag of its album.
 * The same recording on the phone and on the server counts once, with the plays and the like of both.
 */
object Taste {
    /** Album artists that say nothing about who plays: compilations. */
    private val NOT_AN_ARTIST = setOf(
        "various artists", "various", "va", "v.a.", "verschillende artiesten", "unknown", "unknown artist", "<unknown>",
    )

    /** Who a song is by for the lists: its album's artist, or for a compilation the song's own (first) artist. */
    fun artistOf(song: Song): String {
        val albumArtist = song.albumArtist?.trim().orEmpty()
        if (albumArtist.isNotEmpty() && albumArtist.lowercase() !in NOT_AN_ARTIST) return albumArtist
        return song.primaryArtist.name.trim().ifEmpty { song.artist.trim() }
    }

    /** One recording, on the phone or on the server. */
    private fun recording(song: Song) = Recommend.norm(artistOf(song)) + "\u0000" + song.title.lowercase().trim()

    /**
     * The library for the rules. [songs] are the songs a list may take, each recording once; [copies] every song with
     * its copies (the plays and likes of a server copy count for the phone's), [plays] per song id, [liked] song ids,
     * [playlists] song ids per playlist (the mixes left out), [similar] the server's alike artists per artist.
     */
    fun library(
        songs: List<Song>,
        plays: Map<String, Int> = emptyMap(),
        liked: Set<String> = emptySet(),
        playlists: List<List<String>> = emptyList(),
        similar: Map<String, List<String>> = emptyMap(),
        copies: List<Song> = songs,
    ): Recommend.Library {
        val playsOf = HashMap<String, Int>()
        val likedOf = HashSet<String>()
        val keyOf = HashMap<String, String>()
        val songOf = HashMap<String, String>()
        songs.forEach { songOf.putIfAbsent(recording(it), it.id) }
        for (s in (copies + songs).distinctBy { it.id }) {
            val r = recording(s)
            playsOf[r] = (playsOf[r] ?: 0) + (plays[s.id] ?: 0)
            if (s.id in liked || s.isFavorite) likedOf += r
            songOf[r]?.let { keyOf[s.id] = it }
        }
        // Genres are an album's: every song of it carries all of its tags. Per artist, so an album of many artists (or
        // all songs without an album) doesn't give each of them every genre.
        val albumTags = songs.groupBy { it.albumId to Recommend.norm(artistOf(it)) }
            .mapValues { (_, list) -> list.flatMap { Recommend.tags(it.genre.orEmpty()) }.toSet() }
        val rules = songs.map { s ->
            val r = recording(s)
            Recommend.Song(
                key = s.id, artist = artistOf(s), album = s.albumId.toString(),
                genres = albumTags[s.albumId to Recommend.norm(artistOf(s))].orEmpty(),
                year = s.year.takeIf { it in 1000..2999 }, plays = playsOf[r] ?: 0, liked = r in likedOf,
            )
        }
        val lists = playlists.map { list -> list.mapNotNull { keyOf[it] } }.filter { it.size > 1 }
        return Recommend.Library(rules, lists, similar)
    }

    /** The artists you play most first (then the ones you like most, then the ones with the most songs). */
    fun artistsByPlays(lib: Recommend.Library): List<String> =
        lib.byArtist.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, List<Recommend.Song>>> { e -> e.value.sumOf { it.plays } }
                    .thenByDescending { e -> e.value.count { it.liked } }
                    .thenByDescending { it.value.size }
                    .thenBy { it.key }
            )
            .map { lib.name(it.key) }

    /** A Daily Mix with fewer songs than this is not worth it: the old mix of the whole library is made instead. */
    const val LEAST_MIX = 15

    /**
     * Today's Daily Mix: 50 songs of the first group of alike artists (the artist you play most leading), new each day,
     * as SpotCopy's Daily Mix 1. Null when there is no group or too few songs in it.
     */
    fun dailyMix(lib: Recommend.Library, epochDay: Long, size: Int = 50): List<String>? {
        val group = Recommend.groups(lib, artistsByPlays(lib), count = 4).firstOrNull { it.size >= 2 } ?: return null
        return Recommend.mix(lib, group, size, seed = epochDay * 31 + 1).takeIf { it.size >= LEAST_MIX }
    }

    /**
     * Song radio: [seed] first, then only artists alike its artist, spread; the same list each time for the same song.
     * [songs] are the ones [lib] was made of: the seed's copy among them leads (the phone's file for a server song).
     */
    fun radio(lib: Recommend.Library, songs: List<Song>, seed: Song, size: Int = 50): List<Song> {
        val lead = songs.firstOrNull { it.id == seed.id } ?: songs.firstOrNull { recording(it) == recording(seed) }
        val keys = Recommend.radio(lib, artistOf(seed), lead?.id, size, seed = "songradio:${seed.id}".hashCode().toLong())
        val byId = songs.associateBy { it.id }
        val radio = keys.mapNotNull(byId::get)
        return if (lead == null) listOf(seed) + radio.take(size - 1) else radio
    }

    /**
     * A list the app made, as every list should be: at most [size] songs in the order given, no artist more than a
     * quarter of them (at least three), spread so the same artist never comes within three songs and the same album
     * not within five.
     */
    fun fair(songs: List<Song>, size: Int = songs.size): List<Song> {
        fun capped(cap: Int): List<Song> {
            val per = HashMap<String, Int>()
            val kept = ArrayList<Song>()
            for (s in songs) {
                if (kept.size >= size) break
                val a = Recommend.norm(artistOf(s))
                val n = per[a] ?: 0
                if (n >= cap) continue
                per[a] = n + 1
                kept += s
            }
            return kept
        }
        // A quarter of the list as it comes out: when songs drop out, the quarter gets smaller too.
        var cap = max(3, (size * 0.25).toInt())
        var kept = capped(cap)
        repeat(8) {
            val quarter = max(3, (kept.size * 0.25).toInt())
            if (quarter >= cap) return spread(kept)
            cap = quarter
            kept = capped(cap)
        }
        return spread(kept)
    }

    /** [Recommend.spread] for PixelPlayer's songs. */
    fun spread(songs: List<Song>): List<Song> {
        val rules = songs.mapIndexed { i, s -> Recommend.Song(i.toString(), artistOf(s), s.albumId.toString()) }
        return Recommend.spread(rules).map { songs[it.key.toInt()] }
    }

    /** [Recommend.keepApart] for the player's shuffle: [before] is the song that plays, in front of [songs]. */
    fun keepApart(songs: List<Song>, before: List<Song> = emptyList()): List<Song> =
        Recommend.keepApart(songs, ::artistOf, { it.albumId.toString() }, before = before)
}
