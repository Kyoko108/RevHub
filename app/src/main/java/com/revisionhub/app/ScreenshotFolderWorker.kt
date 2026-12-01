package com.revisionhub.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.android.gms.tasks.Tasks
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object ScreenshotSyncScheduler {
    private const val UNIQUE_WORK = "revhub-screenshot-folder-sync"

    fun ensureScheduled(context: Context) {
        val prefs = context.getSharedPreferences("revhub_screenshot_folders", Context.MODE_PRIVATE)
        val folders = runCatching { JSONArray(prefs.getString("uris", "[]") ?: "[]") }.getOrDefault(JSONArray())
        if (folders.length() == 0) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<ScreenshotFolderWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_REQUIRED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WORK, ExistingPeriodicWorkPolicy.UPDATE, request
        )
    }
}

class ScreenshotFolderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    private val prefs = applicationContext.getSharedPreferences("revhub_screenshot_folders", Context.MODE_PRIVATE)
    private val resolver = applicationContext.contentResolver
    private val recognizerDelegate = lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val recognizer by recognizerDelegate

    override fun doWork(): Result {
        val folders = runCatching { JSONArray(prefs.getString("uris", "[]") ?: "[]") }.getOrDefault(JSONArray())
        if (folders.length() == 0) return Result.success()
        val results = runCatching { JSONArray(prefs.getString("background_ocr_results", "[]") ?: "[]") }.getOrDefault(JSONArray())
        val knownSubjects = runCatching { JSONArray(prefs.getString("known_subjects", "[]") ?: "[]") }.getOrDefault(JSONArray())
        val knownFolderKeys = (0 until knownSubjects.length()).map { normalizeFolderKey(knownSubjects.optString(it)) }.filter(String::isNotBlank).toSet()
        if (knownFolderKeys.isEmpty()) return Result.success()
        val processed = runCatching { JSONArray(prefs.getString("background_ocr_done", "[]") ?: "[]") }.getOrDefault(JSONArray())
        val done = (0 until processed.length()).mapNotNull { processed.optString(it).takeIf(String::isNotBlank) }.toMutableSet()
        val pending = (0 until results.length()).mapNotNull { results.optJSONObject(it) }.associateBy { it.optString("uri") }.toMutableMap()
        try {
            for (index in 0 until folders.length()) {
                val treeUri = runCatching { Uri.parse(folders.optString(index)) }.getOrNull() ?: continue
                val rootName = runCatching {
                    DocumentsContract.getTreeDocumentId(treeUri).substringAfter(':').trim('/').substringAfterLast('/').ifBlank { "Screenshots" }
                }.getOrDefault("Screenshots")
                val rootId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: continue
                if (normalizeFolderKey(rootName) !in knownFolderKeys) continue
                scanTree(treeUri, rootId, rootName, 0, done, pending)
            }
            prefs.edit()
                .putString("background_ocr_results", JSONArray(pending.values.toList()).toString())
                .putString("background_ocr_done", JSONArray(done.toList().takeLast(10000)).toString())
                .apply()
            return Result.success()
        } catch (error: ModelUnavailableException) {
            // Keep the screenshot unprocessed so WorkManager can retry after the model installs.
            Log.i("RevHubScreenshotWorker", "OCR model is not available yet; the scan will retry", error)
            return Result.retry()
        } catch (error: Exception) {
            Log.e("RevHubScreenshotWorker", "Background screenshot scan failed", error)
            return Result.retry()
        } finally {
            if (recognizerDelegate.isInitialized()) {
                runCatching { recognizer.close() }
            }
        }
    }

    private class ModelUnavailableException(cause: Throwable) : Exception("Google Play services OCR model is not ready", cause)

    private fun isModelUnavailable(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            if (current is MlKitException && current.errorCode == MlKitException.UNAVAILABLE) return true
            current = current.cause
        }
        return false
    }

    private fun normalizeFolderKey(value: String): String = value.lowercase().filter { it.isLetterOrDigit() }

    private fun scanTree(
        treeUri: Uri, parentId: String, rootName: String, depth: Int,
        done: MutableSet<String>, pending: MutableMap<String, JSONObject>
    ) {
        if (depth > 10 || done.size >= 10000) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        resolver.query(children, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val documentId = cursor.getString(idCol) ?: continue
                val name = cursor.getString(nameCol) ?: "Screenshot"
                val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    scanTree(treeUri, documentId, rootName, depth + 1, done, pending)
                    continue
                }
                val imageName = name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "bmp", "gif")
                if (!mime.startsWith("image/") && !imageName) continue
                val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                val key = uri.toString()
                if (key in done || key in pending) continue
                try {
                    val image = InputImage.fromFilePath(applicationContext, uri)
                    val text = Tasks.await(recognizer.process(image)).text
                    pending[key] = JSONObject()
                        .put("uri", key).put("rootName", rootName).put("folderName", rootName)
                        .put("name", name).put("mime", mime).put("text", text)
                    done.add(key)
                } catch (error: Exception) {
                    if (isModelUnavailable(error)) throw ModelUnavailableException(error)
                    Log.w("RevHubScreenshotWorker", "Could not OCR $name; it will be retried on a later scan", error)
                }
            }
        }
    }
}
