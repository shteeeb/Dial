package com.music.bitchord.download

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import com.music.bitchord.data.DebugLog as Log
import com.music.bitchord.data.lyrics.LyricFiles
import java.io.File

/**
 * The lyric file a download leaves beside its song (issue 237): see [LyricFiles].
 *
 * In shared storage from Android 10 it goes in through the media store, which
 * takes a `.lrc` as a subtitle and so allows it in Music with no extra
 * permission. Nothing here throws: a song saved without its lyric file is
 * still saved.
 */
internal object LyricSidecar {

    private const val TAG = "BitChord"
    private const val MIME_TYPE = "application/lrc"

    /** Writes [text] beside the song saved at [audio]. */
    fun write(context: Context, audio: Uri, text: String) {
        runCatching {
            if (audio.scheme == "file") {
                val song = File(audio.path ?: return)
                val file = File(song.parentFile ?: return, LyricFiles.nameFor(song.name))
                file.writeText(text)
                MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val place = placeOf(context, audio) ?: return
                writeThroughStore(context, place, text)
            }
        }.onFailure { Log.w(TAG, "could not write the lyric file for $audio: ${it.message}") }
    }

    /**
     * Runs [delete], which removes the song at [audio], and takes its lyric file
     * with it unless another song of the same name is there to use it.
     */
    fun deletingWith(context: Context, audio: Uri, delete: () -> Boolean): Boolean {
        // Asked first: afterwards nothing says where the song was.
        val place = if (audio.scheme != "file" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { placeOf(context, audio) }.getOrNull()
        } else {
            null
        }
        val deleted = delete()
        if (deleted && place != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                if (!anotherSong(context, place)) {
                    rowOf(context, place)?.let { context.contentResolver.delete(it, null, null) }
                }
            }.onFailure { Log.w(TAG, "could not remove the lyric file of $audio: ${it.message}") }
        }
        return deleted
    }

    /** As [deletingWith] for a plain file, after the song [song] is gone. */
    fun removeBeside(song: File) {
        val folder = song.parentFile ?: return
        val stem = LyricFiles.stemOf(song.name)
        val another = folder.listFiles().orEmpty().any {
            it.isFile && LyricFiles.stemOf(it.name) == stem && !it.name.endsWith(".lrc", ignoreCase = true)
        }
        if (!another) File(folder, LyricFiles.nameFor(song.name)).delete()
    }

    /** Where a song of the media store is: its volume, folder and file name. */
    private class Place(val volume: String, val folder: String, val song: String)

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun placeOf(context: Context, audio: Uri): Place? = context.contentResolver.query(
        audio,
        arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME),
        null,
        null,
        null,
    )?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val folder = cursor.getString(0) ?: return@use null
        val name = cursor.getString(1) ?: return@use null
        Place(MediaStore.getVolumeName(audio), folder, name)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun rowOf(context: Context, place: Place): Uri? {
        val files = MediaStore.Files.getContentUri(place.volume)
        return context.contentResolver.query(
            files,
            arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
            arrayOf(place.folder, LyricFiles.nameFor(place.song)),
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(files, cursor.getLong(0)) else null
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun anotherSong(context: Context, place: Place): Boolean {
        val stem = LyricFiles.stemOf(place.song)
        return context.contentResolver.query(
            MediaStore.Audio.Media.getContentUri(place.volume),
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
            arrayOf(place.folder),
            null,
        )?.use { cursor ->
            generateSequence { if (cursor.moveToNext()) cursor.getString(0).orEmpty() else null }
                .any { LyricFiles.stemOf(it) == stem }
        } == true
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun writeThroughStore(context: Context, place: Place, text: String) {
        val resolver = context.contentResolver
        val name = LyricFiles.nameFor(place.song)
        fun fill(row: Uri) {
            val sink = resolver.openOutputStream(row, "wt") ?: error("Could not open $name for writing")
            sink.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        }
        rowOf(context, place)?.let { return fill(it) }
        val row = resolver.insert(
            MediaStore.Files.getContentUri(place.volume),
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, MIME_TYPE)
                put(MediaStore.MediaColumns.RELATIVE_PATH, place.folder)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        ) ?: error("The media store made no file for $name")
        runCatching {
            fill(row)
            resolver.update(row, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            // A file this app cannot see may have had the name already; the store
            // then renames ours, which would pair with no song. Theirs stays.
            val given = resolver.query(row, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
            if (given != name) {
                Log.w(TAG, "a file called $name is there already; stored as $given, so removed")
                resolver.delete(row, null, null)
            }
        }.onFailure {
            resolver.delete(row, null, null)
            throw it
        }
    }
}
