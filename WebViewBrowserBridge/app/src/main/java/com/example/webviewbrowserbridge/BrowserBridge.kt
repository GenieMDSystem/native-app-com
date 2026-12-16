package com.example.webviewbrowserbridge

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.webkit.JavascriptInterface
import android.widget.Toast
import org.json.JSONObject
import java.io.File

// Callback types from JavaScript -> native. Must match RMX/PTX bridge-action.constant.ts.
// type 1 WAITING_ROOM: { type: 1, data: { url, success, openInBrowser } }
//   or stacked in-app doc: { url, success, title, openInApp: true }
// type 2 SCHEDULE / CLOSE: { type: 2, data: { success: true } } or { close: true }
// type 3 OPEN_SCHEDULE_LINK: { type: 3, data: { url, success, openInBrowser } }
// type 4 OPEN_NATIVE_IMAGE_PICKER: { type: 4, data: { accept, source, multiple } }
//   Native answers with window.onNativeImagePicked(json).
// type 5 OPEN_NATIVE_VIDEO_PICKER: { type: 5, data: { accept: 'video/*', source, multiple } }
//   Native answers with window.onNativeVideoPicked(json).
// type 6 OPEN_NATIVE_FILE_PICKER: { type: 6, data: { accept: '*/*', source: 'files', multiple } }
//   Native answers with window.onNativeFilePicked(json).
// type 7 OPEN_EXTERNAL_LINK: { type: 7, data: { url, success, openInBrowser, target } }
//   url may be http(s) (browser/WebView) or tel:/mailto:/sms: (system dialer/mail/sms).
// type 8 GET_NATIVE_LOCATION: { type: 8, data: { enableHighAccuracy, timeout } }
//   Native answers with window.onNativeLocation(json).
// type 9 OPEN_NATIVE_PDF: { type: 9, data: { fileName, contentType, pdfBase64, title } }
//   Decodes base64 to a cache file and shows it in the stacked in-app viewer (RMX CAS e-MC / receipt).
enum class BridgeAction(val type: Int) {
    WAITING_ROOM(1),
    SCHEDULE(2),
    OPEN_SCHEDULE_LINK(3),
    OPEN_NATIVE_IMAGE_PICKER(4),
    OPEN_NATIVE_VIDEO_PICKER(5),
    OPEN_NATIVE_FILE_PICKER(6),
    OPEN_EXTERNAL_LINK(7),
    GET_NATIVE_LOCATION(8),
    OPEN_NATIVE_PDF(9);

    companion object {
        fun from(type: Int): BridgeAction? = entries.find { it.type == type }
    }
}

data class UrlBridgeData(
    val url: String,
    val success: Boolean,
    val openInBrowser: Boolean,
    val target: String = "_blank",
    /** Stacked native doc viewer (teleconsult e-MC / memo / …). Takes priority over openInBrowser. */
    val openInApp: Boolean = false,
    /** Toolbar title when [openInApp] is true (e.g. "e-MC"). */
    val title: String = "",
)

data class ScheduleBridgeData(
    val success: Boolean,
    val close: Boolean
) {
    /** Close WebView and return to home when either flag is true. */
    val shouldCloseWebView: Boolean get() = success || close
}

data class NativeLocationRequest(
    val enableHighAccuracy: Boolean,
    val timeoutMs: Long,
)

interface BridgeCallbackHost {
    fun loadUrlInWebView(url: String)
    fun finishWithResult()
    /** Push a stacked in-app WebView with a titled header (back + share file). */
    fun openStackedInApp(url: String, title: String)
    fun openNativeImagePicker(multiple: Boolean)
    fun openNativeVideoPicker()
    fun openNativeFilePicker()
    fun getNativeLocation(enableHighAccuracy: Boolean, timeoutMs: Long)
}

/**
 * JavaScript bridge exposed as [INTERFACE_NAME] ("NativeApp").
 *
 *   NativeApp.callback(JSON.stringify({ type, data }))
 */
class BrowserBridge(
    private val context: Context,
    private val host: BridgeCallbackHost
) {

    companion object {
        const val INTERFACE_NAME = "NativeApp"
        private const val TAG = "WebViewBridge"
        private const val DEFAULT_LOCATION_TIMEOUT_MS = 30_000L
        /** Type 9 carries a whole PDF; never log it (size + patient data). */
        private const val MAX_LOG_CHARS = 300
        private const val MAX_PDF_BYTES = 25 * 1024 * 1024
        private const val CAS_DOC_PREFIX = "cas-"
        private const val CAS_DOC_MAX_AGE_MS = 60 * 60 * 1000L
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun callback(json: String) {
        Log.d(TAG, "Native callback received: ${json.take(MAX_LOG_CHARS)}${if (json.length > MAX_LOG_CHARS) "… (${json.length} chars)" else ""}")
        try {
            val root = JSONObject(json)
            val type = root.getInt("type")
            val data = root.optJSONObject("data")
            val action = BridgeAction.from(type)

            if (action == null) {
                Log.d(TAG, "Error: unknown callback type=$type")
                toast("Unknown bridge action: $type")
                return
            }
            if (data == null) {
                Log.d(TAG, "Error: missing data object for type=$type")
                toast("Invalid bridge payload")
                return
            }

            when (action) {
                BridgeAction.WAITING_ROOM -> handleUrlAction(action, parseUrlData(data), closeAfterBrowser = true)
                BridgeAction.SCHEDULE -> handleSchedule(parseScheduleData(data))
                BridgeAction.OPEN_SCHEDULE_LINK -> handleUrlAction(action, parseUrlData(data), closeAfterBrowser = true)
                BridgeAction.OPEN_NATIVE_IMAGE_PICKER -> {
                    val multiple = data.optBoolean("multiple", false)
                    Log.d(
                        TAG,
                        "OPEN_NATIVE_IMAGE_PICKER accept=${data.optString("accept")} source=${data.optString("source")} multiple=$multiple"
                    )
                    mainHandler.post { host.openNativeImagePicker(multiple) }
                }
                BridgeAction.OPEN_NATIVE_VIDEO_PICKER -> {
                    Log.d(
                        TAG,
                        "OPEN_NATIVE_VIDEO_PICKER accept=${data.optString("accept")} source=${data.optString("source")}"
                    )
                    mainHandler.post { host.openNativeVideoPicker() }
                }
                BridgeAction.OPEN_NATIVE_FILE_PICKER -> {
                    Log.d(
                        TAG,
                        "OPEN_NATIVE_FILE_PICKER accept=${data.optString("accept")} source=${data.optString("source")}"
                    )
                    mainHandler.post { host.openNativeFilePicker() }
                }
                BridgeAction.OPEN_EXTERNAL_LINK -> handleUrlAction(
                    action,
                    parseUrlData(data),
                    closeAfterBrowser = false
                )
                BridgeAction.GET_NATIVE_LOCATION -> {
                    val request = parseLocationRequest(data)
                    Log.d(
                        TAG,
                        "GET_NATIVE_LOCATION enableHighAccuracy=${request.enableHighAccuracy} timeout=${request.timeoutMs}"
                    )
                    mainHandler.post {
                        host.getNativeLocation(request.enableHighAccuracy, request.timeoutMs)
                    }
                }
                BridgeAction.OPEN_NATIVE_PDF -> handleNativePdf(data)
            }
        } catch (e: Exception) {
            Log.d(TAG, "Error: invalid callback JSON: $json", e)
            toast("Invalid callback JSON")
        }
    }

    private fun handleUrlAction(
        action: BridgeAction,
        payload: UrlBridgeData?,
        closeAfterBrowser: Boolean
    ) {
        if (payload == null) {
            Log.d(TAG, "Error: invalid url payload for $action")
            toast("Invalid ${action.name.lowercase()} payload")
            return
        }

        logReceivedUrl(action, payload)

        if (!payload.success) {
            toast("${actionLabel(action)} failed")
            return
        }

        // tel:/mailto:/sms: must open the system app — never load in the WebView.
        if (isAppSchemeUrl(payload.url)) {
            mainHandler.post { openAppScheme(payload.url) }
            return
        }

        if (!isValidHttpUrl(payload.url)) {
            Log.d(TAG, "Error: rejected invalid URL: ${payload.url}")
            toast("Invalid URL")
            return
        }

        mainHandler.post {
            when {
                payload.openInApp -> {
                    // Stacked in-app doc viewer — keep the current WebView open underneath.
                    Log.d(TAG, "$action openInApp title=${payload.title}")
                    host.openStackedInApp(payload.url, payload.title)
                }
                payload.openInBrowser || payload.target != "_self" -> {
                    openInBrowser(payload.url)
                    if (closeAfterBrowser) {
                        Log.d(TAG, "$action opened browser — navigating back to main screen")
                        host.finishWithResult()
                    }
                }
                else -> host.loadUrlInWebView(payload.url)
            }
        }
    }

    /**
     * Type 9: base64 PDF -> cache file -> stacked in-app viewer (same one type 1 + openInApp uses).
     * The viewer renders `file:` PDFs from `cacheDir/docs` and shares the local file.
     */
    private fun handleNativePdf(data: JSONObject) {
        val base64 = data.optString("pdfBase64", "")
        val contentType = data.optString("contentType", "application/pdf")
        val title = data.optString("title", "").trim()
        val fileName = data.optString("fileName", "document.pdf")
        Log.d(TAG, "OPEN_NATIVE_PDF fileName=$fileName contentType=$contentType title=$title base64Chars=${base64.length}")

        if (base64.isBlank() || !contentType.contains("pdf", ignoreCase = true)) {
            Log.d(TAG, "Error: OPEN_NATIVE_PDF missing pdfBase64 or not a PDF")
            toast("Invalid document")
            return
        }

        Thread {
            try {
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                if (bytes.isEmpty() || bytes.size > MAX_PDF_BYTES || !looksLikePdf(bytes)) {
                    throw IllegalArgumentException("Not a valid PDF (${bytes.size} bytes)")
                }
                val docsDir = File(context.cacheDir, "docs").apply { mkdirs() }
                pruneOldCasDocs(docsDir)
                val safeName = fileName
                    .substringBeforeLast('.')
                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                    .ifBlank { "document" }
                    .take(40)
                val file = File(docsDir, "$CAS_DOC_PREFIX${System.currentTimeMillis()}-$safeName.pdf")
                file.writeBytes(bytes)
                mainHandler.post { host.openStackedInApp(Uri.fromFile(file).toString(), title) }
            } catch (e: Exception) {
                Log.d(TAG, "Error: OPEN_NATIVE_PDF failed", e)
                toast("Unable to open document")
            }
        }.start()
    }

    private fun looksLikePdf(bytes: ByteArray): Boolean =
        bytes.size > 4 &&
            bytes[0] == '%'.code.toByte() &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'D'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()

    /** Keep the cache small. Skips recent files so an open viewer / share still works. */
    private fun pruneOldCasDocs(docsDir: File) {
        val cutoff = System.currentTimeMillis() - CAS_DOC_MAX_AGE_MS
        docsDir.listFiles { f -> f.name.startsWith(CAS_DOC_PREFIX) && f.lastModified() < cutoff }
            ?.forEach { it.delete() }
    }

    private fun handleSchedule(payload: ScheduleBridgeData?) {
        if (payload == null) {
            Log.d(TAG, "Error: invalid schedule payload")
            return
        }

        Log.d(
            TAG,
            "SCHEDULE success=${payload.success} close=${payload.close} shouldClose=${payload.shouldCloseWebView}"
        )

        mainHandler.post {
            if (payload.shouldCloseWebView) {
                host.finishWithResult()
            }
        }
    }

    private fun logReceivedUrl(action: BridgeAction, payload: UrlBridgeData) {
        val label = when (action) {
            BridgeAction.WAITING_ROOM -> "WAITING_ROOM callback (type 1)"
            BridgeAction.OPEN_SCHEDULE_LINK -> "SCHEDULE_LINK callback (type 3)"
            BridgeAction.OPEN_EXTERNAL_LINK -> "OPEN_EXTERNAL_LINK callback (type 7)"
            else -> "${action.name} callback"
        }
        Log.i(TAG, "========== $label ==========")
        Log.i(TAG, "url=${payload.url}")
        Log.i(
            TAG,
            "success=${payload.success} openInBrowser=${payload.openInBrowser} openInApp=${payload.openInApp} title=${payload.title} target=${payload.target}"
        )
        Log.i(TAG, "==========================================")
    }

    private fun parseUrlData(data: JSONObject): UrlBridgeData {
        val target = data.optString("target", "_blank").ifBlank { "_blank" }
        val openInApp = parseBridgeBool(data, "openInApp")
        val openInBrowser = when {
            openInApp -> false
            data.has("openInBrowser") -> parseBridgeBool(data, "openInBrowser")
            else -> target != "_self"
        }
        return UrlBridgeData(
            url = data.optString("url", ""),
            success = parseBridgeBool(data, "success"),
            openInBrowser = openInBrowser,
            target = target,
            openInApp = openInApp,
            title = data.optString("title", "").trim(),
        )
    }

    private fun parseScheduleData(data: JSONObject): ScheduleBridgeData {
        return ScheduleBridgeData(
            success = data.optBoolean("success", false),
            close = data.optBoolean("close", false)
        )
    }

    private fun parseLocationRequest(data: JSONObject): NativeLocationRequest {
        val timeout = data.optLong("timeout", DEFAULT_LOCATION_TIMEOUT_MS)
        return NativeLocationRequest(
            enableHighAccuracy = data.optBoolean("enableHighAccuracy", false),
            timeoutMs = if (timeout > 0) timeout else DEFAULT_LOCATION_TIMEOUT_MS,
        )
    }

    private fun openInBrowser(url: String) {
        Log.d(TAG, "Browser launch requested: $url")
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Log.d(TAG, "Browser launch success: $url")
        } catch (e: ActivityNotFoundException) {
            Log.d(TAG, "Error: no browser available for URL: $url", e)
            toast("No browser available")
        } catch (e: Exception) {
            Log.d(TAG, "Error: failed to launch browser for URL: $url", e)
            toast("Failed to open browser")
        }
    }

    /** Opens dialer / mail / sms for non-http schemes from type 7 (e.g. Call 911 → tel:911). */
    private fun openAppScheme(url: String) {
        Log.d(TAG, "App-scheme launch requested: $url")
        try {
            val uri = Uri.parse(url)
            val intent = when (uri.scheme?.lowercase()) {
                "tel" -> Intent(Intent.ACTION_DIAL, uri)
                else -> Intent(Intent.ACTION_VIEW, uri)
            }.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Log.d(TAG, "App-scheme launch success: $url")
        } catch (e: ActivityNotFoundException) {
            Log.d(TAG, "Error: no app available for URL: $url", e)
            toast("Unable to open link")
        } catch (e: Exception) {
            Log.d(TAG, "Error: failed to open app scheme URL: $url", e)
            toast("Unable to open link")
        }
    }

    private fun isAppSchemeUrl(url: String): Boolean {
        if (url.isBlank()) return false
        return try {
            when (Uri.parse(url).scheme?.lowercase()) {
                "tel", "mailto", "sms" -> true
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun parseBridgeBool(data: JSONObject, key: String): Boolean {
        if (!data.has(key) || data.isNull(key)) return false
        return when (val value = data.opt(key)) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> value.equals("true", ignoreCase = true) || value == "1"
            else -> false
        }
    }

    private fun isValidHttpUrl(url: String): Boolean {
        if (url.isBlank()) return false
        return try {
            val uri = Uri.parse(url)
            val scheme = uri.scheme?.lowercase()
            (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    private fun actionLabel(action: BridgeAction): String = when (action) {
        BridgeAction.WAITING_ROOM -> "Waiting room"
        BridgeAction.SCHEDULE -> "Schedule"
        BridgeAction.OPEN_SCHEDULE_LINK -> "Schedule link"
        BridgeAction.OPEN_NATIVE_IMAGE_PICKER -> "Photo library"
        BridgeAction.OPEN_NATIVE_VIDEO_PICKER -> "Video picker"
        BridgeAction.OPEN_NATIVE_FILE_PICKER -> "File picker"
        BridgeAction.OPEN_EXTERNAL_LINK -> "Open link"
        BridgeAction.GET_NATIVE_LOCATION -> "Location"
        BridgeAction.OPEN_NATIVE_PDF -> "Document"
    }

    private fun toast(message: String) {
        mainHandler.post {
            Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }
}
