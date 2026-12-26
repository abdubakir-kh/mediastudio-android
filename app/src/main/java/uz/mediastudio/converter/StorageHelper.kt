package uz.mediastudio.converter

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

object StorageHelper {

    private const val PREFS_NAME = "mediastudio_prefs"
    private const val KEY_HISTORY = "history_items"
    private const val APP_FOLDER = "MediaStudio"

    fun queryDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "media_file"
    }

    fun copyUriToCache(context: Context, uri: Uri, prefix: String): File {
        val displayName = queryDisplayName(context, uri)
        val ext = displayName.substringAfterLast('.', "").lowercase()
        val safeSuffix = if (ext.matches(Regex("^[a-z0-9]{1,6}$"))) ".$ext" else ".bin"
        val workDir = File(context.cacheDir, "work").apply { mkdirs() }
        val target = File(workDir, "${prefix}_${System.currentTimeMillis()}$safeSuffix")

        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        } ?: throw IllegalStateException("Tanlangan faylni ochib bo‘lmadi")

        return target
    }

    fun createTempOutputFile(context: Context, baseName: String, ext: String): File {
        val workDir = File(context.cacheDir, "output").apply { mkdirs() }
        val cleanBase = baseName
            .substringBeforeLast('.')
            .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .trim()
            .ifBlank { "mediastudio" }
        return File(workDir, "${cleanBase}_${System.currentTimeMillis()}.$ext")
    }

    fun saveToPublicStorage(
        context: Context,
        sourceFile: File,
        desiredBaseName: String,
        ext: String,
        mimeType: String,
    ): Pair<Uri, String> {
        val cleanBase = desiredBaseName
            .substringBeforeLast('.')
            .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .trim()
            .ifBlank { "mediastudio" }
        val fileName = "${cleanBase}_${System.currentTimeMillis() % 100000}.$ext"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val (collection, relativePath) = when {
                mimeType.startsWith("video/") -> {
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                        "${Environment.DIRECTORY_MOVIES}/$APP_FOLDER"
                }

                mimeType.startsWith("audio/") -> {
                    MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                        "${Environment.DIRECTORY_MUSIC}/$APP_FOLDER"
                }

                else -> {
                    MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                        "${Environment.DIRECTORY_DOWNLOADS}/$APP_FOLDER"
                }
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val insertedUri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Faylni saqlash uchun joy yaratib bo‘lmadi")

            try {
                resolver.openOutputStream(insertedUri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: throw IllegalStateException("Saqlash oqimi ochilmadi")

                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(insertedUri, values, null, null)
                return Pair(insertedUri, fileName)
            } catch (e: Exception) {
                resolver.delete(insertedUri, null, null)
                throw e
            }
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), APP_FOLDER)
            dir.mkdirs()
            val outFile = File(dir, fileName)
            sourceFile.copyTo(outFile, overwrite = true)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile,
            )
            return Pair(uri, fileName)
        }
    }

    fun cleanupFile(file: File?) {
        if (file != null && file.exists()) {
            try {
                file.delete()
            } catch (_: Exception) {
            }
        }
    }

    fun shareItem(context: Context, uriString: String, mimeType: String, title: String) {
        val uri = Uri.parse(uriString)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    fun openItem(context: Context, uriString: String, mimeType: String) {
        val uri = Uri.parse(uriString)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Faylni ochish"))
    }

    fun loadHistory(context: Context): MutableList<HistoryItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_HISTORY, null) ?: return mutableListOf()
        val list = mutableListOf<HistoryItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    HistoryItem(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        displayName = obj.getString("displayName"),
                        uriString = obj.getString("uriString"),
                        mimeType = obj.getString("mimeType"),
                        toolTitle = obj.getString("toolTitle"),
                        sizeBytes = obj.optLong("sizeBytes", 0L),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun saveHistory(context: Context, items: List<HistoryItem>) {
        val arr = JSONArray()
        items.take(30).forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("displayName", item.displayName)
                    put("uriString", item.uriString)
                    put("mimeType", item.mimeType)
                    put("toolTitle", item.toolTitle)
                    put("sizeBytes", item.sizeBytes)
                    put("createdAt", item.createdAt)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HISTORY, arr.toString())
            .apply()
    }
}
