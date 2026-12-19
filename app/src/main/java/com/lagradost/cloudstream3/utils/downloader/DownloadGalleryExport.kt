package com.lagradost.cloudstream3.utils.downloader

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer

/**
 * V89: "Save to gallery" writes a REAL video file into the gallery.
 *
 * An HLS download is not one file: it is a small text playlist next to the
 * segments it lists (and, for a stream with a separate audio track, a
 * master playlist that points at a video playlist and an audio playlist).
 * The library used to copy the playlist itself into the gallery — a 12 KB
 * text file every player shows as "0 seconds" (Raj: "when I tried to play
 * that it was showing 0 seconds and when I open the details it was
 * showing 12kb").
 *
 * This joins the listed segments into one media file again (the init
 * segment first, when the stream has one): an fMP4 stream becomes a
 * playable .mp4, an MPEG-TS stream a playable .ts. When the download has a
 * separate audio track, the two joined tracks are muxed into one .mp4 by
 * Android's MediaExtractor and MediaMuxer — the same pair the DASH
 * download already uses to build its file. A file that is not a playlist
 * (a direct or a DASH download) is copied as it is.
 */
object DownloadGalleryExport {
    private const val TAG = "GalleryExport"
    private const val WORK_DIR = "gallery_export"
    private const val BUFFER_SIZE = 1024 * 1024

    @Volatile
    private var busy = false

    /** Saves on a background thread and reports the outcome in a toast. */
    fun saveToGallery(context: Context, path: String, baseName: String) {
        if (busy) {
            toast(context, "A video is already being saved to the gallery")
            return
        }
        busy = true
        toast(context, "Saving to gallery…")
        kotlin.concurrent.thread(name = "gallery-export") {
            val message = try {
                export(context, path, baseName)
            } catch (error: Exception) {
                Log.e(TAG, "save to gallery failed", error)
                "Could not save to gallery: ${error.message ?: "unknown error"}"
            } finally {
                busy = false
            }
            toast(context, message)
        }
    }

    private fun toast(context: Context, message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun export(context: Context, path: String, baseName: String): String {
        val source = File(path)
        if (!source.isFile) throw IOException("the downloaded file is missing")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return "Saving to the gallery needs Android 10 or newer"
        }
        if (!source.name.endsWith(".m3u8", ignoreCase = true)) {
            val extension = if (source.extension.equals("ts", true)) "ts" else "mp4"
            return if (insertIntoGallery(context, source, baseName, extension)) "Saved to gallery" else "Could not save to gallery"
        }
        val (videoPlaylist, audioPlaylist) = readPlaylists(source)
        val video = mediaFiles(videoPlaylist)
        val audio = audioPlaylist?.let { mediaFiles(it) }
        if (video.segments.isEmpty()) throw IOException("the downloaded video parts are missing")
        val workDir = File(context.getExternalFilesDir(null) ?: context.filesDir, WORK_DIR)
        workDir.deleteRecursively()
        if (!workDir.mkdirs()) throw IOException("the work folder could not be created")
        try {
            // Room for two copies of the download: the joined tracks, then
            // the muxed result or the gallery copy (the joined tracks are
            // deleted as soon as they are no longer needed)
            val needed = 2L * (video.totalBytes() + (audio?.totalBytes() ?: 0L)) + 64L * 1024 * 1024
            val available = StatFs(workDir.absolutePath).availableBytes
            if (available < needed) throw IOException("not enough free space on this phone")
            val isFmp4 = video.init != null
            val joinedVideo = File(workDir, if (isFmp4) "video.mp4" else "video.ts")
            join(video, joinedVideo)
            var savedFile = joinedVideo
            var savedExtension = if (isFmp4) "mp4" else "ts"
            var message = "Saved to gallery"
            if (audio != null && audio.segments.isNotEmpty()) {
                val joinedAudio = File(workDir, if (audio.init != null) "audio.m4s" else "audio.ts")
                join(audio, joinedAudio)
                val muxed = File(workDir, "Kino.mp4")
                if (mux(joinedVideo, joinedAudio, muxed)) {
                    savedFile = muxed
                    savedExtension = "mp4"
                    joinedVideo.delete()
                } else {
                    message = "Saved to gallery without the separate audio track - the two could not be combined"
                }
                joinedAudio.delete()
            }
            return if (insertIntoGallery(context, savedFile, baseName, savedExtension)) message else "Could not save to gallery"
        } finally {
            workDir.deleteRecursively()
        }
    }

    /**
     * The video playlist of a download and, when it has a separate audio
     * track, the audio playlist. The saved file is the master playlist in
     * that case and the video playlist itself in every other.
     */
    private fun readPlaylists(master: File): Pair<File, File?> {
        val lines = master.readLines().map(String::trim)
        val audioUri = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA:", ignoreCase = true) && it.contains("TYPE=AUDIO", ignoreCase = true) }
            ?.let { line -> Regex("URI=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1) }
        val videoUri = lines.dropWhile { !it.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true) }
            .drop(1)
            .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
        val parent = master.absoluteFile.parentFile
        val audio = audioUri?.let { uri -> File(parent, uri) }?.takeIf { it.isFile }
        val video = videoUri?.let { uri -> File(parent, uri) }?.takeIf { it.isFile } ?: master
        return video to audio
    }

    /** The files one local media playlist lists: its init segment (when it has one) and its segments. */
    private fun mediaFiles(playlist: File): PlaylistFiles {
        val lines = playlist.readLines().map(String::trim)
        val parent = playlist.absoluteFile.parentFile
        val init = lines.firstOrNull { it.startsWith("#EXT-X-MAP:", ignoreCase = true) }
            ?.let { line -> Regex("URI=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1) }
            ?.let { uri -> File(parent, uri) }
            ?.takeIf { it.isFile }
        val segments = lines.filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { uri -> File(parent, uri) }
        return PlaylistFiles(init, segments)
    }

    /** Writes the init segment and then every segment, in order, into one file. */
    private fun join(parts: PlaylistFiles, target: File) {
        target.outputStream().buffered(BUFFER_SIZE).use { output ->
            (listOfNotNull(parts.init) + parts.segments).forEach { part ->
                FileInputStream(part).use { input -> input.copyTo(output, BUFFER_SIZE) }
            }
        }
    }

    /**
     * Muxes the joined video and audio tracks into one MP4. Returns false
     * (and leaves no output behind) when the phone's media framework cannot
     * read or combine the tracks — the caller then saves the video alone.
     */
    private fun mux(videoFile: File, audioFile: File, outputFile: File): Boolean {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var startedMuxer: MediaMuxer? = null
        var started = false
        var ok = false
        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)
            val videoTrack = (0 until videoExtractor.trackCount).firstOrNull { index ->
                videoExtractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
            val audioTrack = (0 until audioExtractor.trackCount).firstOrNull { index ->
                audioExtractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
            if (videoTrack == null || audioTrack == null) throw IOException("the joined video or audio track could not be read")
            val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            startedMuxer = muxer
            val videoFormat = videoExtractor.getTrackFormat(videoTrack)
            val muxedVideoTrack = muxer.addTrack(videoFormat)
            val muxedAudioTrack = muxer.addTrack(audioExtractor.getTrackFormat(audioTrack))
            if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                muxer.setOrientationHint(videoFormat.getInteger(MediaFormat.KEY_ROTATION))
            }
            muxer.start()
            started = true
            copyTrack(videoExtractor, videoTrack, muxer, muxedVideoTrack)
            copyTrack(audioExtractor, audioTrack, muxer, muxedAudioTrack)
            muxer.stop()
            started = false
            ok = true
        } catch (error: Exception) {
            Log.e(TAG, "muxing failed: ${error.message}")
            outputFile.delete()
        } finally {
            if (started) runCatching { startedMuxer?.stop() }
            startedMuxer?.release()
            videoExtractor.release()
            audioExtractor.release()
        }
        return ok
    }

    private fun copyTrack(extractor: MediaExtractor, sourceTrack: Int, muxer: MediaMuxer, outputTrack: Int) {
        extractor.selectTrack(sourceTrack)
        val buffer = ByteBuffer.allocate(4 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        while (true) {
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            info.offset = 0
            info.size = size
            info.presentationTimeUs = extractor.sampleTime
            info.flags = extractor.sampleFlags
            muxer.writeSampleData(outputTrack, buffer, info)
            extractor.advance()
        }
        extractor.unselectTrack(sourceTrack)
    }

    /** Copies a finished media file into Movies/ through MediaStore (Android 10 or newer). */
    private fun insertIntoGallery(context: Context, source: File, baseName: String, extension: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$baseName.$extension")
            put(MediaStore.Video.Media.MIME_TYPE, if (extension == "ts") "video/mp2ts" else "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return runCatching {
            resolver.openOutputStream(uri)?.use { output -> FileInputStream(source).use { input -> input.copyTo(output) } }
                ?: throw IOException("the gallery entry could not be opened")
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }.onFailure { resolver.delete(uri, null, null) }.isSuccess
    }

    private class PlaylistFiles(val init: File?, val segments: List<File>) {
        fun totalBytes(): Long = (init?.length() ?: 0L) + segments.fold(0L) { total, file -> total + file.length() }
    }
}
