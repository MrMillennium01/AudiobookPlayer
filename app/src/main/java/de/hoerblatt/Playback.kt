package de.hoerblatt

import android.app.PendingIntent
import android.content.Intent
import android.os.*
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.*

fun Player.load(book: Book, autoplay: Boolean = false) {
    pause()
    setMediaItems(book.tracks.mapIndexed { i, t ->
        MediaItem.Builder().setMediaId("${book.id}:$i").setUri(t.uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(t.title).setArtist(book.title)
                .setAlbumTitle(book.title).build()).build()
    }, book.chapter, book.position)
    prepare()
    if (autoplay) play()
}

fun Player.jump(book: Book, delta: Long) {
    var index = currentMediaItemIndex
    var target = currentPosition + delta
    while (target < 0 && index > 0) {
        val previous = book.tracks[index - 1].length
        if (previous <= 0) break
        index--
        target += previous
    }
    while (index < book.tracks.lastIndex) {
        val length = book.tracks[index].length
        if (length <= 0 || target < length) break
        target -= length
        index++
    }
    val end = book.tracks[index].length.takeIf { it > 0 } ?: Long.MAX_VALUE
    seekTo(index, target.coerceIn(0L, end))
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class Playback : MediaSessionService(), Player.Listener {
    private lateinit var session: MediaSession
    private lateinit var player: ExoPlayer
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (player.isPlaying) save()
            handler.postDelayed(this, 5000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        Library.init(this)
        val audio = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build()
        player = ExoPlayer.Builder(this).setAudioAttributes(audio, true).setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(15000).setSeekForwardIncrementMs(15000).setWakeMode(C.WAKE_MODE_LOCAL).build()
        player.addListener(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, player).setSessionActivity(open)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo,
                    mediaItems: List<MediaItem>): com.google.common.util.concurrent.ListenableFuture<List<MediaItem>> {
                    val items = mediaItems.mapNotNull { item ->
                        val book = Library.books[item.mediaId.substringBefore(':')] ?: return@mapNotNull null
                        val index = item.mediaId.substringAfter(':').toIntOrNull() ?: return@mapNotNull null
                        val track = book.tracks.getOrNull(index) ?: return@mapNotNull null
                        item.buildUpon().setUri(track.uri).build()
                    }
                    return com.google.common.util.concurrent.Futures.immediateFuture(items)
                }
            }).build()
        handler.post(tick)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onEvents(player: Player, events: Player.Events) = save()

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (oldPosition.mediaItem?.mediaId != newPosition.mediaItem?.mediaId) {
            record(oldPosition.mediaItem, oldPosition.positionMs, 0L)
        }
    }

    private fun save() = record(player.currentMediaItem, player.currentPosition, player.duration)

    private fun record(item: MediaItem?, ms: Long, length: Long) {
        val key = item?.mediaId ?: return
        val book = Library.books[key.substringBefore(':')] ?: return
        val index = key.substringAfter(':').toIntOrNull() ?: return
        val tracks = book.tracks.toMutableList()
        if (length > 0) tracks[index] = tracks[index].copy(length = length)
        val positions = book.positions.toMutableList().apply { set(index, ms.coerceAtLeast(0)) }
        Library.store(book.copy(chapter = index, positions = positions, tracks = tracks))
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        save()
        session.release()
        player.release()
        super.onDestroy()
    }
}
