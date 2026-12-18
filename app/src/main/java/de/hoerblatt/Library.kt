package de.hoerblatt

import android.content.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore.Audio.Media
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import org.json.*
import java.util.UUID

data class Track(val uri: String, val name: String, val length: Long, val folder: String = "") {
    val title get() = name.substringBeforeLast('.')
}

data class Book(val title: String, val tracks: List<Track>, val id: String = UUID.randomUUID().toString(),
                val chapter: Int = 0, val positions: List<Long> = tracks.map { 0L }, val hidden: Boolean = false) {
    val position get() = positions[chapter]
    val elapsed get() = tracks.take(chapter).sumOf { it.length } + position
    val duration get() = tracks.sumOf { it.length }
    fun reset() = copy(chapter = 0, positions = tracks.map { 0L })
}

// Both the session and the UI update the library on the main thread.
object Library {
    private lateinit var prefs: SharedPreferences
    val books = mutableStateMapOf<String, Book>()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("shelf", Context.MODE_PRIVATE)
        prefs.all.forEach { (id, value) ->
            val json = JSONObject(value as String)
            val files = json.getJSONArray("files")
            val tracks = List(files.length()) {
                val f = files.getJSONObject(it)
                Track(f.getString("uri"), f.getString("name"), f.getLong("length"))
            }
            books[id] = Book(json.getString("title"), tracks, id, json.getInt("chapter"),
                tracks.indices.map { files.getJSONObject(it).getLong("position") }, json.getBoolean("hidden"))
        }
    }

    fun store(book: Book) {
        if (books[book.id] == book) return
        books[book.id] = book
        val files = JSONArray()
        book.tracks.forEachIndexed { i, t ->
            files.put(JSONObject().put("uri", t.uri).put("name", t.name).put("length", t.length)
                .put("position", book.positions[i]))
        }
        val json = JSONObject().put("files", files).put("title", book.title)
            .put("chapter", book.chapter).put("hidden", book.hidden)
        prefs.edit().putString(book.id, json.toString()).apply()
    }

    fun add(title: String, tracks: List<Track>) {
        val previous = books.values.find { it.tracks.map(Track::uri) == tracks.map(Track::uri) }
        store(previous?.copy(hidden = false, title = title, tracks = tracks) ?: Book(title, tracks))
    }
}

fun Context.scan(): List<Track> = buildList {
    val root = Media.EXTERNAL_CONTENT_URI
    val path = if (android.os.Build.VERSION.SDK_INT >= 29) Media.RELATIVE_PATH else Media.DATA
    contentResolver.query(root, arrayOf(Media._ID, Media.DISPLAY_NAME, Media.DURATION, path),
        null, null, Media.DISPLAY_NAME + " ASC")?.use { cursor ->
        while (cursor.moveToNext()) {
            val uri = ContentUris.withAppendedId(root, cursor.getLong(0))
            add(Track(uri.toString(), cursor.getString(1) ?: "Audio", cursor.getLong(2),
                cursor.getString(3).orEmpty().substringBeforeLast('/')))
        }
    }
}

fun Context.document(uri: Uri): Track {
    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Audio"
    val reader = MediaMetadataRetriever()
    val length = try {
        reader.setDataSource(this, uri)
        reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } finally { reader.release() }
    return Track(uri.toString(), name, length)
}
