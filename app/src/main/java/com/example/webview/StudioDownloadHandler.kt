package com.example.webview

import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.webkit.WebView
import androidx.core.app.NotificationCompat
import com.example.R
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Handles HTTPS, `blob:`, and `data:` downloads from AI Studio into the public Android Downloads
 * folder (visible in the system Downloads app) plus a safe clipboard copy fallback.
 */
class StudioDownloadHandler(
    private val appContext: Context,
    private val currentUrlProvider: () -> String?,
    private val onDownloadSuccess: (fileName: String) -> Unit,
    private val onDownloadFailure: () -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()

    fun handleWebViewDownload(
        webView: WebView,
        url: String?,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
    ) {
        val candidate = url?.trim().orEmpty()
        if (candidate.isEmpty()) {
            notifyFailure()
            return
        }

        val guessedName = sanitizeFileName(
            rawName = URLUtil.guessFileName(candidate, contentDisposition, mimeType),
            mimeType = mimeType,
        )

        when {
            candidate.startsWith("blob:", ignoreCase = true) -> {
                val escapedUrl = escapeJsString(candidate)
                val escapedName = escapeJsString(guessedName)
                val escapedMime = escapeJsString(mimeType.orEmpty())
                webView.evaluateJavascript(
                    """
                    (function() {
                      fetch("$escapedUrl")
                        .then(function(res) { return res.blob(); })
                        .then(function(blob) {
                          var reader = new FileReader();
                          reader.onloadend = function() {
                            if (window.$BRIDGE_NAME && typeof reader.result === 'string') {
                              window.$BRIDGE_NAME.saveBase64File(reader.result, "$escapedName", blob.type || "$escapedMime");
                            }
                          };
                          reader.readAsDataURL(blob);
                        })
                        .catch(function() {
                          if (window.$BRIDGE_NAME) {
                            window.$BRIDGE_NAME.notifyDownloadFailed();
                          }
                        });
                    })();
                    """.trimIndent(),
                    null,
                )
            }

            candidate.startsWith("data:", ignoreCase = true) -> {
                saveDataUrlAsync(candidate, guessedName, mimeType)
            }

            candidate.startsWith("https://", ignoreCase = true) -> {
                enqueueHttpsDownload(candidate, userAgent, guessedName, mimeType)
            }

            else -> notifyFailure()
        }
    }

    private fun enqueueHttpsDownload(
        url: String,
        userAgent: String?,
        fileName: String,
        mimeType: String?,
    ) {
        try {
            val downloadManager = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
            if (downloadManager == null) {
                notifyFailure()
                return
            }

            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(fileName)
                setDescription(appContext.getString(R.string.app_name))
                if (!mimeType.isNullOrBlank()) {
                    setMimeType(mimeType)
                }
                val cookies = CookieManager.getInstance().getCookie(url)
                if (!cookies.isNullOrBlank()) {
                    addRequestHeader("Cookie", cookies)
                }
                if (!userAgent.isNullOrBlank()) {
                    addRequestHeader("User-Agent", userAgent)
                }
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }

            downloadManager.enqueue(request)
            notifySuccess(fileName)
        } catch (_: Exception) {
            notifyFailure()
        }
    }

    @JavascriptInterface
    fun saveBase64File(dataUrl: String?, suggestedName: String?, mimeType: String?) {
        mainHandler.post {
            val currentUrl = currentUrlProvider()
            if (StudioWebConfig.evaluateNavigation(currentUrl) != DomainDecision.Allowed) {
                return@post
            }
            if (dataUrl.isNullOrBlank()) {
                notifyFailure()
                return@post
            }
            saveDataUrlAsync(dataUrl, suggestedName, mimeType)
        }
    }

    @JavascriptInterface
    fun notifyDownloadFailed() {
        notifyFailure()
    }

    @JavascriptInterface
    fun copyToClipboard(text: String?) {
        if (text == null) return
        mainHandler.post {
            val currentUrl = currentUrlProvider()
            if (!StudioWebConfig.isAiStudioUrl(currentUrl)) return@post
            val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("AI Studio", text))
        }
    }

    private fun saveDataUrlAsync(dataUrl: String, suggestedName: String?, rawMimeType: String?) {
        ioExecutor.execute {
            try {
                val commaIndex = dataUrl.indexOf(',')
                if (commaIndex <= 0) {
                    notifyFailure()
                    return@execute
                }
                val header = dataUrl.substring(0, commaIndex)
                val payload = dataUrl.substring(commaIndex + 1)

                // Guard against excessive memory allocation from huge base64 strings (~25 MB max).
                if (payload.length > MAX_BASE64_LENGTH) {
                    notifyFailure()
                    return@execute
                }

                val parsedMime = extractMimeFromDataHeader(header) ?: rawMimeType ?: "application/octet-stream"
                val bytes = if (header.contains(";base64", ignoreCase = true)) {
                    Base64.decode(payload, Base64.DEFAULT)
                } else {
                    Uri.decode(payload).toByteArray(Charsets.UTF_8)
                }

                val safeFileName = sanitizeFileName(suggestedName, parsedMime)
                val savedUri = writeBytesToDownloads(bytes, safeFileName, parsedMime)
                if (savedUri != null) {
                    postDownloadCompleteNotification(safeFileName, parsedMime, savedUri)
                    notifySuccess(safeFileName)
                } else {
                    notifyFailure()
                }
            } catch (_: Exception) {
                notifyFailure()
            }
        }
    }

    private fun writeBytesToDownloads(bytes: ByteArray, fileName: String, mimeType: String): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            try {
                resolver.openOutputStream(uri)?.use { stream ->
                    stream.write(bytes)
                    stream.flush()
                } ?: return null
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } catch (_: Exception) {
                resolver.delete(uri, null, null)
                null
            }
        } else {
            val dir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, fileName)
            FileOutputStream(outFile).use { stream ->
                stream.write(bytes)
                stream.flush()
            }
            Uri.fromFile(outFile)
        }
    }

    private fun postDownloadCompleteNotification(fileName: String, mimeType: String, fileUri: Uri) {
        try {
            val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                manager.getNotificationChannel(DOWNLOAD_CHANNEL_ID) == null
            ) {
                val channel = NotificationChannel(
                    DOWNLOAD_CHANNEL_ID,
                    "Downloads",
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
                manager.createNotificationChannel(channel)
            }

            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(fileUri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val pendingIntent = PendingIntent.getActivity(
                appContext,
                fileName.hashCode(),
                viewIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val notification = NotificationCompat.Builder(appContext, DOWNLOAD_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_ai_studio)
                .setContentTitle(fileName)
                .setContentText(appContext.getString(R.string.download_started_message, fileName))
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            manager.notify(DOWNLOAD_NOTIFICATION_BASE_ID + (fileName.hashCode() and 0x0FFF), notification)
        } catch (_: Exception) {
            // Notification permission may be denied; file is already saved to Downloads.
        }
    }

    private fun notifySuccess(fileName: String) {
        mainHandler.post { onDownloadSuccess(fileName) }
    }

    private fun notifyFailure() {
        mainHandler.post { onDownloadFailure() }
    }

    companion object {
        const val BRIDGE_NAME = "AndroidStudioBridge"
        private const val DOWNLOAD_CHANNEL_ID = "studio_downloads_channel"
        private const val DOWNLOAD_NOTIFICATION_BASE_ID = 2000
        private const val MAX_BASE64_LENGTH = 35_000_000

        fun extractMimeFromDataHeader(header: String): String? {
            val withoutPrefix = header.removePrefix("data:").removePrefix("DATA:")
            val mime = withoutPrefix.substringBefore(';').trim().lowercase(Locale.US)
            return if (mime.contains('/')) mime else null
        }

        fun sanitizeFileName(rawName: String?, mimeType: String?): String {
            val baseCandidate = rawName
                ?.substringAfterLast('/')
                ?.substringAfterLast('\\')
                ?.replace("..", "_")
                ?.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                ?.trim('_', '.', ' ')
                .orEmpty()

            val nonEmpty = if (baseCandidate.isEmpty() || baseCandidate.equals("downloadfile.bin", ignoreCase = true)) {
                "aistudio_export_${System.currentTimeMillis()}"
            } else {
                baseCandidate.take(100)
            }

            if (nonEmpty.contains('.')) return nonEmpty

            val extension = mimeType
                ?.substringBefore(';')
                ?.trim()
                ?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
                ?: "bin"

            return "$nonEmpty.$extension"
        }

        private fun escapeJsString(input: String): String {
            return input
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "")
        }
    }
}
