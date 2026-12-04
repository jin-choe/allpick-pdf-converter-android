package org.allpick.pdfconverter

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SavedOutput(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val locationLabel: String
)

data class HistoryEntry(
    val modeLabel: String,
    val fileName: String,
    val detail: String,
    val uriString: String,
    val mimeType: String,
    val timestamp: Long
)

object PdfStorageHelper {

    fun queryDisplayName(context: Context, uri: Uri): String {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = c.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "document"
    }

    fun queryFileSize(context: Context, uri: Uri): Long {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0) return c.getLong(idx)
                }
            }
        } catch (_: Throwable) {
        }
        return 0L
    }

    fun timestampTag(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun savePdfFile(context: Context, tempFile: File, desiredName: String): SavedOutput {
        val safeName = if (desiredName.endsWith(".pdf", true)) desiredName else "$desiredName.pdf"
        val sizeBytes = tempFile.length()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AllpickPDF")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val inserted = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (inserted != null) {
                resolver.openOutputStream(inserted)?.use { out ->
                    FileInputStream(tempFile).use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(inserted, values, null, null)
                return SavedOutput(
                    uri = inserted,
                    displayName = safeName,
                    mimeType = "application/pdf",
                    sizeBytes = sizeBytes,
                    locationLabel = "Downloads/AllpickPDF/$safeName"
                )
            }
        }

        val outDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "AllpickPDF").apply {
            mkdirs()
        }
        val dest = File(outDir, safeName)
        FileInputStream(tempFile).use { input ->
            FileOutputStream(dest).use { out -> input.copyTo(out) }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
        return SavedOutput(
            uri = uri,
            displayName = safeName,
            mimeType = "application/pdf",
            sizeBytes = sizeBytes,
            locationLabel = "Documents/AllpickPDF/$safeName"
        )
    }

    fun saveBitmapImage(context: Context, bitmap: Bitmap, baseName: String, formatPng: Boolean): SavedOutput {
        val ext = if (formatPng) "png" else "jpg"
        val mime = if (formatPng) "image/png" else "image/jpeg"
        val safeName = "$baseName.$ext"
        val fmt = if (formatPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val quality = if (formatPng) 100 else 92

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, safeName)
                put(MediaStore.Images.Media.MIME_TYPE, mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/AllpickPDF")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val inserted = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (inserted != null) {
                var written = 0L
                resolver.openOutputStream(inserted)?.use { out ->
                    bitmap.compress(fmt, quality, out)
                    out.flush()
                }
                written = queryFileSize(context, inserted)
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(inserted, values, null, null)
                return SavedOutput(
                    uri = inserted,
                    displayName = safeName,
                    mimeType = mime,
                    sizeBytes = written,
                    locationLabel = "Pictures/AllpickPDF/$safeName"
                )
            }
        }

        val outDir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "AllpickPDF").apply {
            mkdirs()
        }
        val dest = File(outDir, safeName)
        FileOutputStream(dest).use { out -> bitmap.compress(fmt, quality, out) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
        return SavedOutput(
            uri = uri,
            displayName = safeName,
            mimeType = mime,
            sizeBytes = dest.length(),
            locationLabel = "Pictures/AllpickPDF/$safeName"
        )
    }
}

object PdfHistoryStore {
    private const val PREFS = "allpick_pdf_history"
    private const val KEY_LIST = "items_v1"
    private const val MAX_ITEMS = 8

    fun load(context: Context): List<HistoryEntry> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LIST, null)
            ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<HistoryEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    HistoryEntry(
                        modeLabel = o.optString("mode"),
                        fileName = o.optString("name"),
                        detail = o.optString("detail"),
                        uriString = o.optString("uri"),
                        mimeType = o.optString("mime", "application/pdf"),
                        timestamp = o.optLong("ts")
                    )
                )
            }
            list
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun append(context: Context, entry: HistoryEntry) {
        val current = load(context).toMutableList()
        current.add(0, entry)
        val trimmed = current.take(MAX_ITEMS)
        val arr = JSONArray()
        trimmed.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("mode", e.modeLabel)
                    put("name", e.fileName)
                    put("detail", e.detail)
                    put("uri", e.uriString)
                    put("mime", e.mimeType)
                    put("ts", e.timestamp)
                }
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LIST, arr.toString())
            .apply()
    }
}
