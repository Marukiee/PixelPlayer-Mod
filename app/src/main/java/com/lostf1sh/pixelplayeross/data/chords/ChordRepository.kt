package com.lostf1sh.pixelplayeross.data.chords

import android.content.Context
import android.net.Uri
import com.lostf1sh.pixelplayeross.data.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Mod: chords with the lyrics. On or off (remembered), the chords library (a folder of ChordPro files, the app's own or
 * one picked by the user, such as a Syncthing folder shared with other devices), and per song the capo and transposition.
 * The same files and rules as the companion music app, so chords added in one show up in the other.
 */
@Singleton
class ChordRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences("chords", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _on = MutableStateFlow(prefs.getBoolean(KEY_ON, false))
    val on: StateFlow<Boolean> = _on.asStateFlow()

    private val _allGreen = MutableStateFlow(prefs.getBoolean(KEY_ALL_GREEN, false))
    /** Every chord green; off (the default) the chords have the words' colour and the line playing now has them green. */
    val allGreen: StateFlow<Boolean> = _allGreen.asStateFlow()

    private val _simplify = MutableStateFlow(prefs.getBoolean(KEY_SIMPLIFY, false))
    /** Every chord made simple, as Ultimate Guitar's Simplify; remembered on this phone, the files stay as they are. */
    val simplify: StateFlow<Boolean> = _simplify.asStateFlow()

    fun setSimplify(value: Boolean) {
        _simplify.value = value
        prefs.edit().putBoolean(KEY_SIMPLIFY, value).apply()
        _settings.update { it + 1 }
    }

    private val _entries = MutableStateFlow<List<ChordEntry>>(emptyList())
    /** The sheets in the chords folder, read in the background. */
    val entries: StateFlow<List<ChordEntry>> = _entries.asStateFlow()

    private val _plays = MutableStateFlow<Map<String, PlayStates.State>>(emptyMap())
    private val _sharedPlays = MutableStateFlow<Map<String, PlayStates.State>>(emptyMap())
    /** Bumped whenever a capo, transposition or picked shape changes, so what shows them reads them again. */
    private val _settings = MutableStateFlow(0)
    val settings: StateFlow<Int> = _settings.asStateFlow()

    /** The way of playing each chord picked last, as its shape ("x32010"). */
    private val variants = HashMap<String, String>()
    private val found = HashMap<String, ChordEntry?>()
    private var foundIn: List<ChordEntry>? = null
    private var cache = HashMap<String, Pair<Long, ChordEntry?>>()

    init {
        ChordFolder.init(context)
        prefs.getString(KEY_PLAY, null)?.takeIf { it.isNotEmpty() }?.let { _plays.value = PlayStates.decode(it) }
        runCatching {
            val o = JSONObject(prefs.getString(KEY_SHAPES, null) ?: "{}")
            o.keys().forEach { variants[it] = o.getString(it) }
        }
        reload()
    }

    fun setOn(value: Boolean) {
        _on.value = value
        prefs.edit().putBoolean(KEY_ON, value).apply()
    }

    fun setAllGreen(value: Boolean) {
        _allGreen.value = value
        prefs.edit().putBoolean(KEY_ALL_GREEN, value).apply()
    }

    /**
     * Reads the folder again, so files that came from another device show up. Only new and changed files are read;
     * Syncthing's conflict copies and names starting with a dot are left out.
     */
    fun reload() {
        val known = cache
        scope.launch {
            val (read, kept) = withContext(Dispatchers.IO) {
                val kept = HashMap<String, Pair<Long, ChordEntry?>>()
                val files = ChordFolder.files(context).filter { f ->
                    f.name.substringAfterLast('.', "").lowercase() in ChordMatch.extensions &&
                        !f.name.startsWith(".") && !f.name.contains(".sync-conflict-")
                }
                for (f in files) {
                    val before = known[f.ref]
                    kept[f.ref] = if (before != null && before.first == f.changed && f.changed != 0L) before
                    else f.changed to ChordFolder.read(context, f.ref)
                        ?.let { ChordEntry(f.name, f.ref, ChordPro.parse(it), ChordMatch.isAuto(it)) }
                        ?.takeIf { !it.sheet.isEmpty }
                }
                kept.values.mapNotNull { it.second }.sortedBy { it.name } to kept
            }
            cache = kept
            found.clear()
            _entries.value = read
            _sharedPlays.value = withContext(Dispatchers.IO) { ChordFolder.readPlays(context) }
            writePlays()
            _settings.update { it + 1 }
        }
    }

    private val _folderLabel = MutableStateFlow(ChordFolder.label())
    /** "In the app" for the app's own folder, else the picked folder's name. */
    val folderLabel: StateFlow<String> = _folderLabel.asStateFlow()

    /** Uses a picked folder from now on, or the app's own with null, and reads it. */
    fun chooseFolder(uri: Uri?) {
        ChordFolder.choose(context, uri)
        _folderLabel.value = ChordFolder.label()
        cache = HashMap()
        reload()
    }

    /** Tells the user something short (a change on another device kept, chords restored). */
    private val _messages = kotlinx.coroutines.flow.MutableSharedFlow<Message>(extraBufferCapacity = 4)
    val messages: kotlinx.coroutines.flow.SharedFlow<Message> = _messages

    enum class Message { CHANGED_ELSEWHERE, RESTORED }

    /** The file's text when the editor opened, to notice a change from another device before saving over it. */
    private var openedText: String? = null

    /** The text to start the editor with: the song's chords as ChordPro, or nothing for a song without them. */
    fun editText(song: Song): String {
        val entry = entry(song)
        openedText = null
        entry?.ref?.let { ref -> scope.launch { openedText = withContext(Dispatchers.IO) { ChordFolder.read(context, ref) } } }
        return entry?.sheet?.let(ChordPro::format) ?: ""
    }

    /**
     * Saves pasted or edited chords for a song, over its earlier file if it had one; what was there is kept as a version.
     * When the file changed on another device since the editor opened, that text is kept as a version too and a short
     * message says so.
     */
    fun save(song: Song, sheet: ChordSheet) {
        val earlier = entry(song)?.ref
        val opened = openedText
        openedText = null
        scope.launch {
            val changed = withContext(Dispatchers.IO) {
                val onDisk = earlier?.let { ChordFolder.read(context, it) }
                ChordFolder.write(
                    context, earlier, ChordMatch.fileName(song.title, song.artist),
                    ChordPro.format(ChordMatch.forSong(sheet, key(song)))
                )
                onDisk != null && opened != null && onDisk != opened
            }
            if (changed) _messages.tryEmit(Message.CHANGED_ELSEWHERE)
            reload()
        }
    }

    fun remove(song: Song) {
        val ref = entry(song)?.ref ?: return
        scope.launch {
            withContext(Dispatchers.IO) { ChordFolder.delete(context, ref) }
            reload()
        }
    }

    /**
     * The name of a song's versions folder: its own file's name; for a song whose file is gone, the name it gets when
     * saved, or else the versions folder whose newest version is this song's.
     */
    private fun stem(song: Song): String? {
        entry(song)?.let { return ChordVersions.stem(it.name) }
        val usual = ChordVersions.stem(ChordMatch.fileName(song.title, song.artist))
        if (ChordFolder.versions(context, usual).isNotEmpty()) return usual
        return ChordFolder.versionStems(context).firstOrNull { stem ->
            val newest = ChordFolder.versions(context, stem).firstOrNull()
                ?.let { ChordFolder.read(context, it.ref) }?.let(ChordPro::parse)
            newest != null && ChordMatch.rank(newest.title.orEmpty(), newest.artist.orEmpty(), key(song)) != null
        }
    }

    /** The song's old versions, newest first. Reads the folder, so call it off the main thread. */
    fun versions(song: Song): List<ChordFolder.Item> = stem(song)?.let { ChordFolder.versions(context, it) }.orEmpty()

    fun read(ref: String): String? = ChordFolder.read(context, ref)

    /** Puts an old version back; what is there now becomes a version first. */
    fun restore(song: Song, version: ChordFolder.Item) {
        val ref = entry(song)?.ref
        scope.launch {
            withContext(Dispatchers.IO) {
                // A removed file comes back under the name it had (its versions folder's name).
                val name = entry(song)?.name
                    ?: ((stem(song) ?: ChordVersions.stem(ChordMatch.fileName(song.title, song.artist))) + ".cho")
                ChordFolder.read(context, version.ref)?.let { ChordFolder.write(context, ref, name, it) }
            }
            reload()
            _messages.tryEmit(Message.RESTORED)
        }
    }

    /** The phone's name and its own id (made once, then kept), for its speelstand file. */
    private val device: Pair<String, String> by lazy {
        val name = runCatching {
            android.provider.Settings.Global.getString(context.contentResolver, "device_name")
        }.getOrNull() ?: android.os.Build.MODEL ?: "Phone"
        var id = prefs.getString(KEY_DEVICE, null).orEmpty()
        if (id.isEmpty()) {
            id = java.util.UUID.randomUUID().toString().replace("-", "").take(6)
            prefs.edit().putString(KEY_DEVICE, id).apply()
        }
        name to id
    }

    /** Keeps this phone's capo and transposition: in its settings, and in its own file in a picked chords folder. */
    private fun writePlays() {
        val states = _plays.value
        prefs.edit().putString(KEY_PLAY, PlayStates.encode(states, device.first)).apply()
        if (!ChordFolder.shared) return
        val (name, id) = device
        scope.launch(Dispatchers.IO) { ChordFolder.writePlays(context, states, name, id) }
    }

    fun key(song: Song) = SongKey(song.title, song.artist, song.album, song.duration)

    /** The library's sheet for a song, found by its title and artist. */
    fun entry(song: Song): ChordEntry? {
        val list = _entries.value
        // What was found belongs to one reading of the folder: a newer one (or the first) can find more.
        if (list !== foundIn) { found.clear(); foundIn = list }
        if (!found.containsKey(song.id)) found[song.id] = ChordMatch.sheet(key(song), list)
        return found[song.id]
    }

    fun sheet(song: Song): ChordSheet? = entry(song)?.sheet

    private fun songKey(song: Song) = PlayStates.key(song.artist, song.title)

    /** The newest capo and transposition for a song, of this phone and the other devices. */
    private fun play(song: Song): PlayStates.State? {
        val key = songKey(song)
        return PlayStates.merge(
            listOfNotNull(
                _plays.value[key]?.let { mapOf(key to it) },
                _sharedPlays.value[key]?.let { mapOf(key to it) },
            )
        )[key]
    }

    private fun setPlay(song: Song, capo: Int?, transpose: Int) {
        val changed = maxOf(System.currentTimeMillis(), (play(song)?.changed ?: 0) + 1)
        _plays.update { it + (songKey(song) to PlayStates.State(capo, transpose, changed)) }
        writePlays()
        _settings.update { it + 1 }
    }

    fun capo(song: Song, sheet: ChordSheet) = play(song)?.capo ?: sheet.capo
    fun shift(song: Song) = play(song)?.transpose ?: 0
    fun setCapo(song: Song, value: Int) = setPlay(song, value.coerceIn(0, 11), shift(song))
    fun setShift(song: Song, value: Int) = setPlay(song, play(song)?.capo, value.coerceIn(-11, 11))

    /** The chords to play for a song, with its capo and transposition. */
    fun shapes(song: Song): ChordSheet? = sheet(song)?.let { sheet ->
        sheet.shapes(capo(song, sheet), shift(song)).let { if (_simplify.value) it.simplified() else it }
    }

    /** Which way of playing a chord was picked last (its place in ChordShapes.voicings), remembered on this phone. */
    fun variant(chord: String): Int {
        val shape = variants[chord] ?: return 0
        return ChordShapes.voicings(chord).indexOfFirst { it.text == shape }.coerceAtLeast(0)
    }

    fun setVariant(chord: String, index: Int) {
        val shapes = ChordShapes.voicings(chord)
        if (index !in shapes.indices) return
        variants[chord] = shapes[index].text
        prefs.edit().putString(KEY_SHAPES, JSONObject(variants.toMap()).toString()).apply()
        _settings.update { it + 1 }
    }

    private companion object {
        const val KEY_ON = "chords_on"
        const val KEY_ALL_GREEN = "chords_all_green"
        const val KEY_SIMPLIFY = "chords_simplify"
        const val KEY_PLAY = "chord_play"
        const val KEY_SHAPES = "chord_shapes"
        const val KEY_DEVICE = "chord_device"
    }
}
