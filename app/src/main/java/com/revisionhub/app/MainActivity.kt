package com.revisionhub.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.util.Base64
import android.view.View
import android.view.WindowManager
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private lateinit var nativeAssetStorage: RevHubNativeAssetStorage
    private val filePickerRequest = 4102
    private val screenshotFolderRequest = 4103

    @Suppress("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) window.setDecorFitsSystemWindows(true)
        window.statusBarColor = android.graphics.Color.rgb(13, 17, 27)
        window.navigationBarColor = android.graphics.Color.rgb(13, 17, 27)

        webView = WebView(this).apply {
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        setContentView(webView)
        nativeAssetStorage = RevHubNativeAssetStorage(this)
        ScreenshotSyncScheduler.ensureScheduled(this)
        webView.addJavascriptInterface(nativeAssetStorage, "RevHubNativeStorage")
        webView.addJavascriptInterface(this, "RevHubScreenshotFolders")
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = true
            setSupportMultipleWindows(false)
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                return uri.scheme != "file" && uri.scheme != "https" && uri.scheme != "http"
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                if (url == "file:///android_asset/index.html") injectEnhancements(view)
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                val intent = fileChooserParams.createIntent()
                return try {
                    startActivityForResult(intent, filePickerRequest)
                    true
                } catch (_: Exception) {
                    this@MainActivity.filePathCallback = null
                    filePathCallback.onReceiveValue(null)
                    false
                }
            }
        }
        webView.loadUrl("file:///android_asset/index.html")
    }

    private fun injectEnhancements(view: WebView) {
        val enhancements = assets.open("enhancements.js").bufferedReader().use { it.readText() }
        val screenshotQuiz = assets.open("screenshot-quiz.js").bufferedReader().use { it.readText() }
        val studyFeedback = assets.open("study-feedback.js").bufferedReader().use { it.readText() }
        val questionEditor = assets.open("question-editor.js").bufferedReader().use { it.readText() }
        val screenLayout = assets.open("screen-layout.js").bufferedReader().use { it.readText() }
        val uiPolish = assets.open("ui-polish.js").bufferedReader().use { it.readText() }
        val settingsRecovery = assets.open("settings-recovery.js").bufferedReader().use { it.readText() }
        view.evaluateJavascript(enhancements) {
            view.evaluateJavascript(screenshotQuiz) {
                view.evaluateJavascript(studyFeedback) {
                    view.evaluateJavascript(questionEditor) {
                        view.evaluateJavascript(screenLayout) {
                            view.evaluateJavascript(uiPolish) {
                                view.evaluateJavascript(settingsRecovery, null)
                            }
                        }
                    }
                }
            }
        }
    }

    @Deprecated("Deprecated by Android, retained for WebView file chooser compatibility")
    override fun onBackPressed() {
        if (!this::webView.isInitialized) {
            super.onBackPressed()
            return
        }
        webView.evaluateJavascript("window.revHubHandleBack ? window.revHubHandleBack() : false") { result ->
            if (result != "true") finish()
        }
    }

    @Deprecated("Deprecated by Android, retained for WebView file chooser compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == screenshotFolderRequest) {
            val selected = if (resultCode == Activity.RESULT_OK) data?.data else null
            if (selected != null) {
                try {
                    val flags = data?.flags ?: 0
                    contentResolver.takePersistableUriPermission(
                        selected,
                        flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    )
                    val prefs = getSharedPreferences("revhub_screenshot_folders", Context.MODE_PRIVATE)
                    val saved = JSONArray(prefs.getString("uris", "[]") ?: "[]")
                    val values = (0 until saved.length()).mapNotNull { saved.optString(it).takeIf(String::isNotBlank) }.toMutableSet()
                    values.add(selected.toString())
                    prefs.edit().putString("uris", JSONArray(values.toList()).toString()).apply()
                    ScreenshotSyncScheduler.ensureScheduled(this)
                    notifyScreenshotFolderPicker(true, screenshotFolderName(selected))
                } catch (error: Exception) {
                    notifyScreenshotFolderPicker(false, error.message ?: "Could not retain folder access")
                }
            } else notifyScreenshotFolderPicker(false, "Folder selection cancelled")
            return
        }
        if (requestCode == filePickerRequest) {
            val result = if (resultCode == Activity.RESULT_OK) WebChromeClient.FileChooserParams.parseResult(resultCode, data) else null
            filePathCallback?.onReceiveValue(result)
            filePathCallback = null
        }
    }

    private fun screenshotFolderUris(): List<Uri> {
        val saved = JSONArray(getSharedPreferences("revhub_screenshot_folders", Context.MODE_PRIVATE).getString("uris", "[]") ?: "[]")
        return (0 until saved.length()).mapNotNull { index ->
            saved.optString(index).takeIf(String::isNotBlank)?.let { runCatching { Uri.parse(it) }.getOrNull() }
        }
    }

    private fun screenshotFolderName(treeUri: Uri): String {
        return runCatching {
            DocumentsContract.getTreeDocumentId(treeUri).substringAfter(':').trim('/')
                .substringAfterLast('/').ifBlank { "Screenshots" }
        }.getOrDefault("Screenshots")
    }

    private fun notifyScreenshotFolderPicker(success: Boolean, detail: String) {
        if (!::webView.isInitialized) return
        val script = "window.RevHubScreenshotFolders&&window.RevHubScreenshotFolders.onFolderSelected(" +
            success + "," + JSONObject.quote(detail) + ");"
        webView.post { webView.evaluateJavascript(script, null) }
    }

    @JavascriptInterface
    fun chooseScreenshotFolder() {
        runOnUiThread {
            try {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
                }
                startActivityForResult(intent, screenshotFolderRequest)
            } catch (error: Exception) {
                notifyScreenshotFolderPicker(false, error.message ?: "Could not open the Android folder picker")
            }
        }
    }

    @JavascriptInterface
    fun getScreenshotFoldersJson(): String {
        val result = JSONArray()
        screenshotFolderUris().forEach { uri ->
            result.put(JSONObject().put("uri", uri.toString()).put("name", screenshotFolderName(uri)))
        }
        return result.toString()
    }

    @JavascriptInterface
    fun removeScreenshotFolder(uriString: String): Boolean {
        val target = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        val prefs = getSharedPreferences("revhub_screenshot_folders", Context.MODE_PRIVATE)
        val remaining = screenshotFolderUris().filterNot { it == target }
        prefs.edit().putString("uris", JSONArray(remaining.map(Uri::toString)).toString()).apply()
        ScreenshotSyncScheduler.ensureScheduled(this)
        return try {
            contentResolver.releasePersistableUriPermission(
                target, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            true
        } catch (_: Exception) { true }
    }

    @JavascriptInterface
    fun setKnownScreenshotSubjectsJson(subjectsJson: String) {
        val subjects = runCatching { JSONArray(subjectsJson) }.getOrDefault(JSONArray())
        getSharedPreferences("revhub_screenshot_folders", Context.MODE_PRIVATE)
            .edit().putString("known_subjects", subjects.toString()).apply()
    }

    @JavascriptInterface
    fun getBackgroundScreenshotResultsJson(): String {
        return getSharedPreferences("revhub_screenshot_folders", Context.MODE_PRIVATE)
            .getString("background_ocr_results", "[]") ?: "[]"
    }

    @JavascriptInterface
    fun acknowledgeBackgroundScreenshotResult(uriString: String): Boolean {
        val prefs = getSharedPreferences("revhub_screenshot_folders", Context.MODE_PRIVATE)
        val current = runCatching { JSONArray(prefs.getString("background_ocr_results", "[]") ?: "[]") }.getOrDefault(JSONArray())
        val remaining = JSONArray()
        for (index in 0 until current.length()) {
            val item = current.optJSONObject(index) ?: continue
            if (item.optString("uri") != uriString) remaining.put(item)
        }
        prefs.edit().putString("background_ocr_results", remaining.toString()).apply()
        return true
    }

    @JavascriptInterface
    fun getScreenshotImagesJson(): String {
        val result = JSONArray()
        val seen = mutableSetOf<String>()
        screenshotFolderUris().forEach { treeUri ->
            val rootName = screenshotFolderName(treeUri)
            val rootId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return@forEach
            collectScreenshotImages(treeUri, rootId, "", rootName, 0, result, seen)
        }
        return result.toString()
    }

    private fun collectScreenshotImages(
        treeUri: Uri, parentDocumentId: String, relativePath: String, rootName: String, depth: Int,
        result: JSONArray, seen: MutableSet<String>
    ) {
        if (depth > 10 || result.length() >= 5000) return
        val childrenUri = runCatching {
            DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
        }.getOrNull() ?: return
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        try {
            contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                while (cursor.moveToNext() && result.length() < 5000) {
                    val documentId = cursor.getString(idColumn) ?: continue
                    val name = cursor.getString(nameColumn) ?: "Screenshot"
                    val mime = if (mimeColumn >= 0) cursor.getString(mimeColumn) ?: "" else ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        val childPath = if (relativePath.isBlank()) name else "$relativePath/$name"
                        collectScreenshotImages(treeUri, documentId, childPath, rootName, depth + 1, result, seen)
                    } else {
                        val extensionLooksLikeImage = name.substringAfterLast('.', "").lowercase() in
                            setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "bmp", "gif")
                        if (!mime.startsWith("image/") && !extensionLooksLikeImage) continue
                        val uri = runCatching { DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId) }.getOrNull() ?: continue
                        if (!seen.add(uri.toString())) continue
                        val folderName = rootName
                        val size = if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) cursor.getLong(sizeColumn) else 0L
                        result.put(JSONObject().put("uri", uri.toString()).put("name", name)
                            .put("folderName", folderName).put("rootName", rootName).put("mime", mime)
                            .put("size", size))
                    }
                }
            }
        } catch (error: Exception) {
            android.util.Log.w("RevHub", "Could not scan screenshot folder: $relativePath", error)
        }
    }

    @JavascriptInterface
    fun readScreenshotImageBase64(uriString: String): String {
        return try {
            val uri = Uri.parse(uriString)
            contentResolver.openInputStream(uri)?.use { input ->
                Base64.encodeToString(input.readBytes(), Base64.NO_WRAP)
            } ?: ""
        } catch (error: Exception) {
            android.util.Log.w("RevHub", "Could not read screenshot", error)
            ""
        }
    }

    override fun onDestroy() {
        filePathCallback?.onReceiveValue(null)
        if (::nativeAssetStorage.isInitialized) nativeAssetStorage.close()
        webView.destroy()
        super.onDestroy()
    }
}

/**
 * Stores large media in the app-private files directory when WebView IndexedDB
 * reaches its origin quota. Data survives app restarts and requires no broad
 * external-storage permission.
 */
private class RevHubNativeAssetStorage(context: Context) {
    private val assetDirectory = File(context.applicationContext.filesDir, "revhub-assets")
    private val writers = ConcurrentHashMap<String, FileOutputStream>()
    @Volatile private var lastFailure: String = ""

    private fun validId(id: String): Boolean = id.matches(Regex("[A-Za-z0-9_-]{1,100}"))
    private fun assetFile(id: String) = File(assetDirectory, "$id.bin")
    private fun partFile(id: String) = File(assetDirectory, "$id.part")
    private fun mimeFile(id: String) = File(assetDirectory, "$id.mime")

    private fun fail(error: Exception): Boolean {
        lastFailure = error.message ?: error.javaClass.simpleName
        return false
    }

    @JavascriptInterface
    fun getLastError(): String = lastFailure

    @JavascriptInterface
    fun beginWrite(id: String): Boolean {
        if (!validId(id)) return fail(IllegalArgumentException("Invalid media identifier"))
        return try {
            if (!assetDirectory.exists() && !assetDirectory.mkdirs()) {
                throw IOException("Could not create app media directory")
            }
            writers.remove(id)?.close()
            partFile(id).delete()
            writers[id] = FileOutputStream(partFile(id))
            lastFailure = ""
            true
        } catch (error: Exception) {
            fail(error)
        }
    }

    @JavascriptInterface
    fun appendWriteChunk(id: String, encodedChunk: String): Boolean {
        if (!validId(id)) return fail(IllegalArgumentException("Invalid media identifier"))
        return try {
            val output = writers[id] ?: throw IOException("Media write session is not open")
            val bytes = Base64.decode(encodedChunk, Base64.DEFAULT)
            synchronized(output) { output.write(bytes) }
            true
        } catch (error: Exception) {
            fail(error)
        }
    }

    @JavascriptInterface
    fun finishWrite(id: String, mimeType: String): Boolean {
        if (!validId(id)) return fail(IllegalArgumentException("Invalid media identifier"))
        return try {
            val output = writers.remove(id) ?: throw IOException("Media write session is not open")
            output.flush()
            output.fd.sync()
            output.close()
            val temporary = partFile(id)
            val destination = assetFile(id)
            if (destination.exists() && !destination.delete()) {
                throw IOException("Could not replace the previous media file")
            }
            if (!temporary.renameTo(destination)) {
                temporary.copyTo(destination, overwrite = true)
                temporary.delete()
            }
            mimeFile(id).writeText(mimeType.take(160).ifBlank { "application/octet-stream" })
            lastFailure = ""
            true
        } catch (error: Exception) {
            writers.remove(id)?.let { try { it.close() } catch (_: Exception) {} }
            fail(error)
        }
    }

    @JavascriptInterface
    fun abortWrite(id: String) {
        if (!validId(id)) return
        writers.remove(id)?.let { try { it.close() } catch (_: Exception) {} }
        partFile(id).delete()
    }

    @JavascriptInterface
    fun hasAsset(id: String): Boolean = validId(id) && assetFile(id).isFile

    @JavascriptInterface
    fun getAssetInventoryJson(): String {
        return try {
            val result = JSONArray()
            if (assetDirectory.exists()) {
                assetDirectory.listFiles()?.filter { it.isFile && it.name.endsWith(".bin") }?.forEach { file ->
                    val id = file.name.removeSuffix(".bin")
                    if (validId(id)) {
                        result.put(JSONObject().put("id", id).put("size", file.length()))
                    }
                }
            }
            result.toString()
        } catch (error: Exception) {
            fail(error)
            "[]"
        }
    }

    @JavascriptInterface
    fun getAssetSize(id: String): Double =
        if (validId(id)) assetFile(id).takeIf { it.isFile }?.length()?.toDouble() ?: 0.0 else 0.0

    @JavascriptInterface
    fun getAssetMime(id: String): String =
        if (validId(id)) mimeFile(id).takeIf { it.isFile }?.readText()?.take(160) ?: "application/octet-stream"
        else "application/octet-stream"

    @JavascriptInterface
    fun readAssetChunk(id: String, offset: Double, maxBytes: Int): String {
        if (!validId(id) || offset < 0) return ""
        return try {
            val file = assetFile(id)
            if (!file.isFile || offset >= file.length()) return ""
            val count = minOf(maxBytes.coerceIn(1, 192 * 1024), (file.length() - offset.toLong()).toInt())
            val bytes = ByteArray(count)
            RandomAccessFile(file, "r").use { input ->
                input.seek(offset.toLong())
                val read = input.read(bytes)
                if (read <= 0) "" else Base64.encodeToString(bytes, 0, read, Base64.NO_WRAP)
            }
        } catch (error: Exception) {
            fail(error)
            ""
        }
    }

    @JavascriptInterface
    fun deleteAsset(id: String): Boolean {
        if (!validId(id)) return false
        abortWrite(id)
        mimeFile(id).delete()
        val file = assetFile(id)
        return !file.exists() || file.delete()
    }

    @JavascriptInterface
    fun clearAssets(): Boolean {
        close()
        return try {
            if (!assetDirectory.exists()) true
            else assetDirectory.listFiles()?.all { it.deleteRecursively() } ?: false
        } catch (error: Exception) {
            fail(error)
        }
    }

    fun close() {
        writers.entries.toList().forEach { (id, output) ->
            writers.remove(id)
            try { output.close() } catch (_: Exception) {}
            partFile(id).delete()
        }
    }
}
