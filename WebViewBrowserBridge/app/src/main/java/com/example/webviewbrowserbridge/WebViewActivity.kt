package com.example.webviewbrowserbridge

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Full-screen WebView with [BrowserBridge] injected as NativeApp.
 * When launched with [EXTRA_OPEN_IN_APP], shows a titled stacked header (back + share).
 */
class WebViewActivity : AppCompatActivity(), BridgeCallbackHost {

    companion object {
        private const val TAG = "WebViewBridge"
        private const val EXTRA_URL = "extra_url"
        private const val EXTRA_SHRINK_VIEWPORT = "extra_shrink_viewport"
        private const val EXTRA_SHOW_CLOSE = "extra_show_close"
        private const val EXTRA_OPEN_IN_APP = "extra_open_in_app"
        private const val EXTRA_TITLE = "extra_title"
        private const val MAX_PASS_THROUGH_BYTES = 1_500_000
        private const val MAX_BRIDGE_FILE_BYTES = 20_000_000
        private val PASS_THROUGH_MIMES = setOf(
            "image/jpeg",
            "image/png",
            "image/webp",
            "image/gif",
        )

        fun createIntent(
            context: Context,
            url: String,
            showCloseButton: Boolean = false,
            shrinkViewport: Boolean = false,
            openInApp: Boolean = false,
            title: String = "",
        ): Intent {
            return Intent(context, WebViewActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_SHOW_CLOSE, showCloseButton)
                putExtra(EXTRA_SHRINK_VIEWPORT, shrinkViewport)
                putExtra(EXTRA_OPEN_IN_APP, openInApp)
                putExtra(EXTRA_TITLE, title)
            }
        }
    }

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnCloseWebView: ImageButton
    private lateinit var stackedOverlay: View
    private lateinit var stackedWebView: WebView
    private lateinit var stackedPdfScroll: ScrollView
    private lateinit var stackedPdfPages: LinearLayout
    private lateinit var stackedProgressBar: ProgressBar
    private lateinit var stackedLoading: View
    private lateinit var docHeader: LinearLayout
    private lateinit var txtDocTitle: TextView
    private lateinit var btnDocBack: ImageButton
    private lateinit var btnDocShare: ImageButton
    private lateinit var permissionHelper: WebViewPermissionHelper
    private lateinit var fileChooserHelper: WebViewFileChooserHelper
    private lateinit var locationHelper: NativeLocationHelper
    private var cameraPhotoUri: Uri? = null
    private var cameraVideoUri: Uri? = null
    private var pickerCancelledDelivered = false
    private var pendingPickerCallback = NativePickerCallback.IMAGE
    private var openInAppMode = false
    private var documentTitle = ""

    private var pickerAllowsMultiple = false
    private var shrinkViewportOnKeyboard = false
    private val stackedDocs = ArrayDeque<Pair<String, String>>()
    /** Local file for the top stacked document (PDF/download) used by share. */
    private var currentShareFile: File? = null
    private val pdfExecutor = Executors.newSingleThreadExecutor()
    private var pdfGeneration = 0

    /** Same callback iOS should use: window.onNativeImagePicked(jsonString). */
    private val nativeImagePickerSingle = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) {
            deliverNativePickerResult(cancelled = true, files = emptyList())
            return@registerForActivityResult
        }
        encodeUrisOnBackground(listOf(uri))
    }

    private val nativeImagePicker = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNullOrEmpty()) {
            deliverNativePickerResult(cancelled = true, files = emptyList())
            return@registerForActivityResult
        }
        encodeUrisOnBackground(uris)
    }

    private val takePicture = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = cameraPhotoUri
        cameraPhotoUri = null
        if (!success || uri == null) {
            deliverNativePickerResult(cancelled = true, files = emptyList())
            return@registerForActivityResult
        }
        encodeUrisOnBackground(listOf(uri))
    }

    private val cameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            Toast.makeText(this, R.string.picker_camera_unavailable, Toast.LENGTH_SHORT).show()
            deliverNativePickerResult(cancelled = true, files = emptyList())
        }
    }

    private val videoCapturePermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val cameraGranted = ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (cameraGranted) {
            launchVideoCapture()
        } else {
            Toast.makeText(this, R.string.picker_camera_unavailable, Toast.LENGTH_SHORT).show()
            deliverNativePickerResult(cancelled = true, files = emptyList())
        }
    }

    private val captureVideo = registerForActivityResult(
        ActivityResultContracts.CaptureVideo()
    ) { success ->
        val uri = cameraVideoUri
        cameraVideoUri = null
        if (!success || uri == null) {
            deliverNativePickerResult(cancelled = true, files = emptyList())
            return@registerForActivityResult
        }
        encodeUrisOnBackground(listOf(uri), NativePickerCallback.VIDEO)
    }

    private val nativeVideoPicker = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) {
            deliverNativePickerResult(cancelled = true, files = emptyList())
            return@registerForActivityResult
        }
        encodeUrisOnBackground(listOf(uri), NativePickerCallback.VIDEO)
    }

    private val nativeFilePicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) {
            deliverNativePickerResult(cancelled = true, files = emptyList())
            return@registerForActivityResult
        }
        encodeUrisOnBackground(listOf(uri), pendingPickerCallback)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        permissionHelper = WebViewPermissionHelper(this)
        fileChooserHelper = WebViewFileChooserHelper(this)
        locationHelper = NativeLocationHelper(this) { payload ->
            deliverJsCallback("onNativeLocation", payload)
        }

        shrinkViewportOnKeyboard = intent.getBooleanExtra(EXTRA_SHRINK_VIEWPORT, false)
        applySoftInputMode()
        setContentView(R.layout.activity_webview)

        val startUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        val showClose = intent.getBooleanExtra(EXTRA_SHOW_CLOSE, false)
        openInAppMode = intent.getBooleanExtra(EXTRA_OPEN_IN_APP, false)
        documentTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()

        webView = findViewById(R.id.webView)
        progressBar = findViewById(R.id.progressBar)
        btnCloseWebView = findViewById(R.id.btnCloseWebView)
        stackedOverlay = findViewById(R.id.stackedOverlay)
        stackedWebView = findViewById(R.id.stackedWebView)
        stackedPdfScroll = findViewById(R.id.stackedPdfScroll)
        stackedPdfPages = findViewById(R.id.stackedPdfPages)
        stackedProgressBar = findViewById(R.id.stackedProgressBar)
        stackedLoading = findViewById(R.id.stackedLoading)
        docHeader = findViewById(R.id.docHeader)
        txtDocTitle = findViewById(R.id.txtDocTitle)
        btnDocBack = findViewById(R.id.btnDocBack)
        btnDocShare = findViewById(R.id.btnDocShare)

        stackedOverlay.visibility = View.GONE
        btnDocBack.setOnClickListener { popStackedDoc() }
        btnDocShare.setOnClickListener { shareCurrentDocument() }

        if (showClose) {
            btnCloseWebView.visibility = View.VISIBLE
            btnCloseWebView.setOnClickListener {
                Log.d(TAG, "Close button tapped — returning home")
                finish()
            }
        } else {
            btnCloseWebView.visibility = View.GONE
        }

        applySystemBarInsets()
        configureWebView()
        configureStackedWebView()
        attachClients()
        attachStackedClients()
        injectJavaScriptBridge()
        stackedWebView.addJavascriptInterface(BrowserBridge(this, this), BrowserBridge.INTERFACE_NAME)
        setupBackNavigation()

        // Ask once when WebView opens so camera/mic/location work without extra taps
        permissionHelper.requestCommonPermissionsIfNeeded()

        Log.d(
            TAG,
            "WebViewActivity loading: $startUrl showClose=$showClose openInApp=$openInAppMode title=$documentTitle"
        )
        webView.loadUrl(startUrl)
    }

    override fun loadUrlInWebView(url: String) {
        Log.d(TAG, "Bridge requested WebView navigation: $url")
        activeBridgeWebView().loadUrl(url)
    }

    override fun finishWithResult() {
        Log.d(TAG, "Bridge closed WebView — returning to main screen")
        finish()
    }

    override fun openStackedInApp(url: String, title: String) {
        Log.d(TAG, "Opening stacked in-app WebView title=$title url=$url")
        stackedDocs.addLast(url to title)
        showStackedTop()
    }

    private fun showStackedTop() {
        val top = stackedDocs.lastOrNull() ?: return
        documentTitle = top.second
        txtDocTitle.text = documentTitle.ifBlank { getString(R.string.app_name) }
        currentShareFile = null
        stackedOverlay.visibility = View.VISIBLE
        showStackedLoading(true)
        if (isPdfUrl(top.first)) {
            stackedWebView.stopLoading()
            stackedWebView.loadUrl("about:blank")
            stackedWebView.visibility = View.GONE
            stackedPdfScroll.visibility = View.VISIBLE
            loadStackedPdf(top.first)
        } else {
            stackedPdfScroll.visibility = View.GONE
            stackedPdfPages.removeAllViews()
            stackedProgressBar.isIndeterminate = false
            stackedWebView.visibility = View.VISIBLE
            prepareShareFile(top.first)
            stackedWebView.loadUrl(top.first)
        }
    }

    private fun popStackedDoc() {
        if (stackedDocs.isEmpty()) return
        stackedDocs.removeLast()
        if (stackedDocs.isEmpty()) {
            Log.d(TAG, "Stacked doc dismissed — parent WebView still open")
            pdfGeneration += 1
            currentShareFile = null
            stackedOverlay.visibility = View.GONE
            stackedWebView.loadUrl("about:blank")
            stackedPdfPages.removeAllViews()
            stackedPdfScroll.visibility = View.GONE
            showStackedLoading(false)
            documentTitle = ""
        } else {
            showStackedTop()
        }
    }

    private fun isPdfUrl(url: String): Boolean {
        val path = Uri.parse(url).path?.lowercase().orEmpty()
        return path.endsWith(".pdf")
    }

    private fun showStackedLoading(show: Boolean) {
        if (!::stackedLoading.isInitialized) return
        stackedLoading.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            stackedProgressBar.isIndeterminate = true
            stackedProgressBar.visibility = View.VISIBLE
        } else {
            stackedProgressBar.isIndeterminate = false
            stackedProgressBar.visibility = View.GONE
        }
    }

    private fun loadStackedPdf(url: String) {
        val generation = ++pdfGeneration
        stackedPdfPages.removeAllViews()
        showStackedLoading(true)
        val local = localDocsFile(url)
        Log.d(TAG, if (local != null) "Opening local stacked PDF: ${local.name}" else "Downloading stacked PDF: $url")
        pdfExecutor.execute {
            try {
                val dest = local
                    ?: File(File(cacheDir, "docs").apply { mkdirs() }, "stacked-$generation.pdf")
                        .also { downloadToFile(url, it) }
                if (dest.length() == 0L) {
                    throw IllegalStateException("Empty PDF")
                }
                runOnUiThread {
                    if (generation != pdfGeneration) return@runOnUiThread
                    currentShareFile = dest
                    renderPdfFile(dest)
                    showStackedLoading(false)
                }
            } catch (e: Exception) {
                Log.d(TAG, "Stacked PDF failed: $url", e)
                runOnUiThread {
                    if (generation != pdfGeneration) return@runOnUiThread
                    showStackedLoading(false)
                    Toast.makeText(this, R.string.webview_pdf_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /**
     * `file:` URLs from bridge type 9 (base64 PDF already written by [BrowserBridge]).
     * Only files inside `cacheDir/docs` are accepted — never an arbitrary path.
     */
    private fun localDocsFile(url: String): File? {
        if (!url.startsWith("file:", ignoreCase = true)) return null
        val path = Uri.parse(url).path ?: return null
        val file = File(path)
        val docsDir = File(cacheDir, "docs")
        return try {
            file.takeIf { it.isFile && it.canonicalPath.startsWith(docsDir.canonicalPath + File.separator) }
        } catch (_: Exception) {
            null
        }
    }

    private fun downloadToFile(url: String, dest: File) {
        var current = url
        var redirects = 0
        while (redirects < 5) {
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("Accept", "application/pdf,*/*")
            }
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    val next = connection.getHeaderField("Location") ?: break
                    current = URL(URL(current), next).toString()
                    redirects += 1
                    continue
                }
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code")
                }
                connection.inputStream.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                return
            } finally {
                connection.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun renderPdfFile(file: File) {
        stackedPdfPages.removeAllViews()
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(pfd)
        try {
            val targetWidth = stackedPdfScroll.width.takeIf { it > 0 }
                ?: resources.displayMetrics.widthPixels
            for (index in 0 until renderer.pageCount) {
                renderer.openPage(index).use { page ->
                    val scale = targetWidth.toFloat() / page.width.toFloat()
                    val width = (page.width * scale).toInt().coerceAtLeast(1)
                    val height = (page.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val image = ImageView(this).apply {
                        adjustViewBounds = true
                        setImageBitmap(bitmap)
                        setPadding(0, 8, 0, 8)
                    }
                    stackedPdfPages.addView(
                        image,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )
                    )
                }
            }
            Log.d(TAG, "Rendered stacked PDF pages=${renderer.pageCount}")
        } finally {
            renderer.close()
            pfd.close()
        }
    }

    private fun shareCurrentDocument() {
        val cached = currentShareFile
        if (cached != null && cached.exists() && cached.length() > 0L) {
            shareLocalFile(cached)
            return
        }

        val url = stackedDocs.lastOrNull()?.first.orEmpty()
        if (url.isBlank()) {
            Toast.makeText(this, R.string.webview_share_failed, Toast.LENGTH_SHORT).show()
            return
        }

        Toast.makeText(this, R.string.webview_share_preparing, Toast.LENGTH_SHORT).show()
        btnDocShare.isEnabled = false
        pdfExecutor.execute {
            try {
                val file = downloadShareFile(url)
                runOnUiThread {
                    btnDocShare.isEnabled = true
                    currentShareFile = file
                    shareLocalFile(file)
                }
            } catch (e: Exception) {
                Log.d(TAG, "Share download failed for $url", e)
                runOnUiThread {
                    btnDocShare.isEnabled = true
                    Toast.makeText(this, R.string.webview_share_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun prepareShareFile(url: String) {
        pdfExecutor.execute {
            try {
                val file = downloadShareFile(url)
                runOnUiThread {
                    if (stackedDocs.lastOrNull()?.first == url) {
                        currentShareFile = file
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Background share prepare failed for $url", e)
            }
        }
    }

    private fun downloadShareFile(url: String): File {
        val docsDir = File(cacheDir, "docs").apply { mkdirs() }
        val extension = guessFileExtension(url)
        val safeName = documentTitle
            .ifBlank { "document" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(40)
        val dest = File(docsDir, "share-${System.currentTimeMillis()}-$safeName$extension")
        downloadToFile(url, dest)
        if (dest.length() == 0L) {
            throw IllegalStateException("Empty download")
        }
        return dest
    }

    private fun guessFileExtension(url: String): String {
        val path = Uri.parse(url).path?.lowercase().orEmpty()
        return when {
            path.endsWith(".pdf") -> ".pdf"
            path.endsWith(".png") -> ".png"
            path.endsWith(".jpg") || path.endsWith(".jpeg") -> ".jpg"
            path.endsWith(".doc") -> ".doc"
            path.endsWith(".docx") -> ".docx"
            else -> if (isPdfUrl(url)) ".pdf" else ".bin"
        }
    }

    private fun mimeForFile(file: File): String {
        return when (file.extension.lowercase()) {
            "pdf" -> "application/pdf"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            else -> "application/octet-stream"
        }
    }

    private fun shareLocalFile(file: File) {
        try {
            val uri = FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file
            )
            val share = Intent(Intent.ACTION_SEND).apply {
                type = mimeForFile(file)
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(
                    Intent.EXTRA_SUBJECT,
                    documentTitle.ifBlank { getString(R.string.app_name) }
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newUri(contentResolver, file.name, uri)
            }
            startActivity(Intent.createChooser(share, getString(R.string.webview_share)))
            Log.d(TAG, "Sharing local file: ${file.absolutePath}")
        } catch (e: Exception) {
            Log.d(TAG, "Share file failed: ${file.absolutePath}", e)
            Toast.makeText(this, R.string.webview_share_failed, Toast.LENGTH_SHORT).show()
        }
    }

    override fun openNativeImagePicker(multiple: Boolean) {
        Log.d(TAG, "Opening native photo picker chooser multiple=$multiple")
        beginPicker(NativePickerCallback.IMAGE)
        pickerAllowsMultiple = multiple
        val options = buildList {
            if (packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
                add(getString(R.string.picker_take_photo))
            }
            add(getString(R.string.picker_photo_library))
        }.toTypedArray()

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.picker_title)
            .setItems(options) { _, which ->
                when (options[which]) {
                    getString(R.string.picker_take_photo) -> requestCameraThenCapture()
                    else -> launchPhotoLibrary()
                }
            }
            .setNegativeButton(R.string.picker_cancel) { _, _ ->
                deliverNativePickerResult(cancelled = true, files = emptyList())
            }
            .setOnCancelListener {
                deliverNativePickerResult(cancelled = true, files = emptyList())
            }
            .show()
    }

    override fun openNativeVideoPicker() {
        Log.d(TAG, "Opening native video picker chooser")
        beginPicker(NativePickerCallback.VIDEO)
        val options = buildList {
            if (packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
                add(getString(R.string.picker_record_video))
            }
            add(getString(R.string.picker_video_library))
            add(getString(R.string.picker_choose_file))
        }.toTypedArray()

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.picker_video_title)
            .setItems(options) { _, which ->
                when (options[which]) {
                    getString(R.string.picker_record_video) -> requestCameraThenRecord()
                    getString(R.string.picker_choose_file) -> nativeFilePicker.launch("video/*")
                    else -> launchVideoLibrary()
                }
            }
            .setNegativeButton(R.string.picker_cancel) { _, _ ->
                deliverNativePickerResult(cancelled = true, files = emptyList())
            }
            .setOnCancelListener {
                deliverNativePickerResult(cancelled = true, files = emptyList())
            }
            .show()
    }

    override fun openNativeFilePicker() {
        Log.d(TAG, "Opening native document picker")
        beginPicker(NativePickerCallback.FILE)
        nativeFilePicker.launch("*/*")
    }

    override fun getNativeLocation(enableHighAccuracy: Boolean, timeoutMs: Long) {
        Log.d(TAG, "Requesting native location highAccuracy=$enableHighAccuracy timeout=$timeoutMs")
        locationHelper.request(enableHighAccuracy, timeoutMs)
    }

    private fun beginPicker(callback: NativePickerCallback) {
        pendingPickerCallback = callback
        pickerCancelledDelivered = false
    }

    private fun launchPhotoLibrary() {
        val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        if (pickerAllowsMultiple) {
            nativeImagePicker.launch(request)
        } else {
            nativeImagePickerSingle.launch(request)
        }
    }

    private fun launchVideoLibrary() {
        nativeVideoPicker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
        )
    }

    private fun requestCameraThenCapture() {
        val granted = ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchCameraCapture()
        } else {
            cameraPermission.launch(android.Manifest.permission.CAMERA)
        }
    }

    private fun launchCameraCapture() {
        try {
            val photoFile = File(
                File(cacheDir, "images").apply { mkdirs() },
                "CAMERA_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.jpg"
            )
            val outputUri = FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                photoFile
            )
            cameraPhotoUri = outputUri
            takePicture.launch(outputUri)
        } catch (e: Exception) {
            Log.d(TAG, "Error launching camera", e)
            Toast.makeText(this, R.string.picker_camera_unavailable, Toast.LENGTH_SHORT).show()
            deliverNativePickerResult(cancelled = true, files = emptyList())
        }
    }

    private fun requestCameraThenRecord() {
        val cameraGranted = ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        val micGranted = ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (cameraGranted && micGranted) {
            launchVideoCapture()
            return
        }
        val needed = buildList {
            if (!cameraGranted) add(android.Manifest.permission.CAMERA)
            if (!micGranted) add(android.Manifest.permission.RECORD_AUDIO)
        }.toTypedArray()
        videoCapturePermissions.launch(needed)
    }

    private fun launchVideoCapture() {
        try {
            val videoFile = File(
                File(cacheDir, "videos").apply { mkdirs() },
                "CAMERA_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.mp4"
            )
            val outputUri = FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                videoFile
            )
            cameraVideoUri = outputUri
            captureVideo.launch(outputUri)
        } catch (e: Exception) {
            Log.d(TAG, "Error launching video camera", e)
            Toast.makeText(this, R.string.picker_camera_unavailable, Toast.LENGTH_SHORT).show()
            deliverNativePickerResult(cancelled = true, files = emptyList())
        }
    }

    private fun encodeUrisOnBackground(
        uris: List<Uri>,
        callback: NativePickerCallback = pendingPickerCallback,
    ) {
        Thread {
            val files = uris.mapNotNull { encodeUriForWeb(it, callback) }
            runOnUiThread {
                if (files.isEmpty()) {
                    deliverNativePickerResult(cancelled = true, files = emptyList(), callback = callback)
                } else {
                    deliverNativePickerResult(cancelled = false, files = files, callback = callback)
                }
            }
        }.start()
    }

    /**
     * Generic return for iOS and Android.
     * Success: { cancelled: false, success: true, files: [{ mimeType, fileName, dataUrl }] }
     * Cancel:  { cancelled: true, success: false, files: [] }
     */
    private fun deliverNativePickerResult(
        cancelled: Boolean,
        files: List<NativePickedFile>,
        callback: NativePickerCallback = pendingPickerCallback,
    ) {
        if (!::webView.isInitialized) {
            return
        }
        val fileArray = JSONArray()
        files.forEach { file ->
            fileArray.put(JSONObject().apply {
                put("mimeType", file.mimeType)
                put("fileName", file.fileName)
                put("dataUrl", file.dataUrl)
            })
        }
        val payload = JSONObject().apply {
            put("cancelled", cancelled)
            put("success", !cancelled && fileArray.length() > 0)
            put("files", fileArray)
        }
        if (cancelled && pickerCancelledDelivered) {
            return
        }
        if (cancelled) {
            pickerCancelledDelivered = true
        }
        Log.d(TAG, "${callback.jsName} cancelled=$cancelled count=${fileArray.length()}")
        deliverJsCallback(callback.jsName, payload)
    }

    private fun deliverJsCallback(functionName: String, payload: JSONObject) {
        if (!::webView.isInitialized) {
            return
        }
        val script = "window.$functionName && window.$functionName(${JSONObject.quote(payload.toString())})"
        activeBridgeWebView().evaluateJavascript(script, null)
    }

    /**
     * Sends the original file bytes. Decoding the picker stream with
     * BitmapFactory.decodeStream and recompressing produced a smeared JPEG
     * that the upload API rejects. A normal file of the same picture succeeds.
     */
    private fun encodeUriForWeb(uri: Uri, callback: NativePickerCallback): NativePickedFile? {
        return when (callback) {
            NativePickerCallback.IMAGE -> encodeImageForWeb(uri)
            NativePickerCallback.VIDEO -> encodeBytesForWeb(uri, "native-video", "video/mp4")
            NativePickerCallback.FILE -> encodeBytesForWeb(uri, "native-file", "application/octet-stream")
        }
    }

    private fun encodeBytesForWeb(
        uri: Uri,
        fallbackName: String,
        defaultMime: String,
    ): NativePickedFile? {
        return try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            if (bytes.isEmpty() || bytes.size > MAX_BRIDGE_FILE_BYTES) {
                Log.d(TAG, "Skipped native file emptyOrTooLarge size=${bytes.size}")
                return null
            }
            val mimeType = reportedMime(contentResolver.getType(uri), defaultMime)
            val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            NativePickedFile(
                mimeType = mimeType,
                dataUrl = "data:$mimeType;base64,$base64",
                fileName = displayName(uri) ?: "$fallbackName.${extensionFor(mimeType)}",
            )
        } catch (e: Exception) {
            Log.d(TAG, "Error encoding picked file", e)
            null
        }
    }

    private fun reportedMime(reported: String?, fallback: String): String {
        val normalized = reported?.substringBefore(';')?.lowercase()?.takeIf { it.isNotBlank() }
        return when {
            normalized == null -> fallback
            normalized == "image/jpg" -> "image/jpeg"
            else -> normalized
        }
    }

    private fun encodeImageForWeb(uri: Uri): NativePickedFile? {
        return try {
            val original = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            if (original.isEmpty()) {
                return null
            }
            val sourceMime = imageMime(contentResolver.getType(uri), original)
            val passThrough = sourceMime in PASS_THROUGH_MIMES && original.size <= MAX_PASS_THROUGH_BYTES
            val bytes = if (passThrough) original else recompressImage(original)
            val mimeType = if (bytes === original) sourceMime else "image/jpeg"
            val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            NativePickedFile(
                mimeType = mimeType,
                dataUrl = "data:$mimeType;base64,$base64",
                fileName = displayName(uri) ?: "native-photo.${extensionFor(mimeType)}",
            )
        } catch (e: Exception) {
            Log.d(TAG, "Error encoding picked image", e)
            null
        }
    }

    private fun recompressImage(bytes: ByteArray): ByteArray {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
        val scaled = scaleDown(bitmap, 1600)
        return try {
            val output = ByteArrayOutputStream()
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, 90, output)) {
                bytes
            } else {
                output.toByteArray()
            }
        } finally {
            if (scaled !== bitmap) {
                scaled.recycle()
            }
            bitmap.recycle()
        }
    }

    private fun displayName(uri: Uri): String? {
        return contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    null
                } else {
                    cursor.getString(0)?.takeIf { it.isNotBlank() }
                }
            }
    }

    private fun imageMime(reported: String?, bytes: ByteArray): String {
        val normalized = reported?.substringBefore(';')?.lowercase()
        if (normalized != null && normalized.startsWith("image/") && normalized != "image/jpg") {
            return normalized
        }
        if (normalized == "image/jpg") {
            return "image/jpeg"
        }
        return when {
            bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
            bytes.size >= 8 && bytes.copyOfRange(0, 8).contentEquals(
                byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            ) -> "image/png"
            bytes.size >= 12 &&
                bytes.copyOfRange(0, 4).contentEquals("RIFF".toByteArray()) &&
                bytes.copyOfRange(8, 12).contentEquals("WEBP".toByteArray()) -> "image/webp"
            bytes.size >= 6 && (
                bytes.copyOfRange(0, 6).contentEquals("GIF87a".toByteArray()) ||
                    bytes.copyOfRange(0, 6).contentEquals("GIF89a".toByteArray())
                ) -> "image/gif"
            else -> "image/jpeg"
        }
    }

    private fun extensionFor(mimeType: String): String {
        return when (mimeType) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "video/mp4" -> "mp4"
            "application/pdf" -> "pdf"
            "application/octet-stream" -> "bin"
            else -> mimeType.substringAfter('/', "bin").substringBefore('+').ifBlank { "bin" }
        }
    }

    private fun scaleDown(source: Bitmap, maxEdge: Int): Bitmap {
        val largest = maxOf(source.width, source.height)
        if (largest <= maxEdge) {
            return source
        }
        val ratio = maxEdge.toFloat() / largest
        return Bitmap.createScaledBitmap(
            source,
            (source.width * ratio).toInt().coerceAtLeast(1),
            (source.height * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    @Suppress("DEPRECATION")
    private fun applySoftInputMode() {
        val mode = if (shrinkViewportOnKeyboard) {
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        } else {
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }
        window.setSoftInputMode(mode or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        Log.d(TAG, "Keyboard viewport shrink=$shrinkViewportOnKeyboard")
    }

    private fun applySystemBarInsets() {
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            // Viewport shrink on keyboard (opt-in): reserve IME height at the bottom.
            val ime = if (shrinkViewportOnKeyboard) {
                insets.getInsets(WindowInsetsCompat.Type.ime())
            } else {
                androidx.core.graphics.Insets.NONE
            }
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            // Keep the close button clear of the status bar (non–openInApp mode).
            val params = btnCloseWebView.layoutParams as? android.widget.FrameLayout.LayoutParams
            if (params != null && !openInAppMode) {
                params.topMargin = (12 * resources.displayMetrics.density).toInt()
                btnCloseWebView.layoutParams = params
            }
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun configureWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            // Required for navigator.geolocation in WebView
            setGeolocationEnabled(true)
            // Allow audio/video playback without a user tap (optional; many telehealth flows need this)
            mediaPlaybackRequiresUserGesture = false
        }
        // Android WebView adds X-Requested-With: <package> on every request, including
        // Angular uploads. The desktop browser does not, and the AWS load balancer
        // in front of the API returns 403 for that header. An empty allow-list
        // stops the header from being sent.
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(webView.settings, emptySet())
                Log.d(TAG, "X-Requested-With header disabled")
            } else {
                Log.d(TAG, "X-Requested-With allow-list is not supported by this WebView")
            }
        } catch (e: Exception) {
            Log.d(TAG, "Unable to disable X-Requested-With", e)
        }
        if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        Log.d(TAG, "WebView configured")
    }

    private fun configureStackedWebView() {
        stackedWebView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setGeolocationEnabled(true)
            mediaPlaybackRequiresUserGesture = false
        }
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(
                    stackedWebView.settings,
                    emptySet()
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun injectJavaScriptBridge() {
        webView.addJavascriptInterface(BrowserBridge(this, this), BrowserBridge.INTERFACE_NAME)
        Log.d(TAG, "JS interface injected: ${BrowserBridge.INTERFACE_NAME}")
    }

    /** PTX prefers window.callNative(type, data) and falls back to NativeApp.callback. */
    private fun injectCallNative(target: WebView = activeBridgeWebView()) {
        val script = """
            (function() {
              if (window.callNative) { return; }
              window.callNative = function(type, data) {
                if (window.NativeApp && window.NativeApp.callback) {
                  window.NativeApp.callback(JSON.stringify({ type: type, data: data }));
                  return true;
                }
                return false;
              };
            })();
        """.trimIndent()
        target.evaluateJavascript(script, null)
    }

    /** Intercept tel:/mailto:/sms: so the WebView never tries to load them as pages. */
    private fun handleAppSchemeUri(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "tel" && scheme != "mailto" && scheme != "sms") {
            return false
        }
        return try {
            val intent = when (scheme) {
                "tel" -> Intent(Intent.ACTION_DIAL, uri)
                else -> Intent(Intent.ACTION_VIEW, uri)
            }
            startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Log.d(TAG, "No app for scheme URL: $uri", e)
            Toast.makeText(this, "Unable to open link", Toast.LENGTH_SHORT).show()
            true
        } catch (e: Exception) {
            Log.d(TAG, "Failed to open scheme URL: $uri", e)
            true
        }
    }

    private fun attachClients() {
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url
                Log.d(TAG, "shouldOverrideUrlLoading: $uri")
                return uri != null && handleAppSchemeUri(uri)
            }

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                Log.d(TAG, "shouldOverrideUrlLoading (legacy): $url")
                if (url.isNullOrBlank()) return false
                return handleAppSchemeUri(Uri.parse(url))
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                Log.d(TAG, "onPageStarted: $url")
                progressBar.visibility = View.VISIBLE
                progressBar.progress = 0
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                Log.d(TAG, "onPageFinished / Page loaded: $url")
                progressBar.visibility = View.GONE
                injectCallNative(view ?: webView)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                val description = error?.description?.toString().orEmpty()
                Log.d(TAG, "onReceivedError: $description url=${request?.url}")
                if (request?.isForMainFrame == true) {
                    Toast.makeText(
                        this@WebViewActivity,
                        getString(R.string.page_load_error, description.ifBlank { "Unknown" }),
                        Toast.LENGTH_LONG
                    ).show()
                    progressBar.visibility = View.GONE
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }

            /**
             * Grants camera / microphone when the page calls navigator.mediaDevices.getUserMedia().
             */
            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                permissionHelper.onWebPermissionRequest(request)
            }

            /**
             * Grants location when the page calls navigator.geolocation.
             */
            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                if (callback == null) return
                permissionHelper.onGeolocationRequest(origin, callback)
            }

            /**
             * Required for &lt;input type="file"&gt; — opens gallery / file manager / camera.
             */
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                if (webView == null || filePathCallback == null || fileChooserParams == null) {
                    return false
                }
                return fileChooserHelper.onShowFileChooser(
                    webView,
                    filePathCallback,
                    fileChooserParams
                )
            }

            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                Log.d(
                    TAG,
                    "JS console [${consoleMessage?.messageLevel()}] " +
                        "${consoleMessage?.sourceId()}:${consoleMessage?.lineNumber()} — " +
                        consoleMessage?.message()
                )
                return true
            }
        }
    }

    private fun attachStackedClients() {
        stackedWebView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                return request?.url?.let { handleAppSchemeUri(it) } == true
            }

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                if (url.isNullOrBlank()) return false
                return handleAppSchemeUri(Uri.parse(url))
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                stackedProgressBar.visibility = View.VISIBLE
                stackedProgressBar.progress = 0
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (stackedPdfScroll.visibility != View.VISIBLE) {
                    showStackedLoading(false)
                }
                injectCallNative(view ?: stackedWebView)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true && stackedPdfScroll.visibility != View.VISIBLE) {
                    showStackedLoading(false)
                }
            }
        }
        stackedWebView.setDownloadListener { url, _, _, mimeType, _ ->
            if (mimeType?.contains("pdf", ignoreCase = true) == true || isPdfUrl(url.orEmpty())) {
                Log.d(TAG, "Stacked WebView download intercepted as PDF: $url")
                stackedWebView.visibility = View.GONE
                stackedPdfScroll.visibility = View.VISIBLE
                loadStackedPdf(url)
            }
        }
        stackedWebView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (stackedPdfScroll.visibility == View.VISIBLE) return
                if (newProgress >= 100) {
                    showStackedLoading(false)
                }
            }

            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                Log.d(
                    TAG,
                    "Stacked JS console — ${consoleMessage?.message()}"
                )
                return true
            }
        }
    }

    private fun isStackedVisible(): Boolean {
        return ::stackedOverlay.isInitialized && stackedOverlay.visibility == View.VISIBLE
    }

    private fun activeBridgeWebView(): WebView {
        return if (isStackedVisible()) stackedWebView else webView
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (isStackedVisible()) {
                        if (stackedWebView.visibility == View.VISIBLE && stackedWebView.canGoBack()) {
                            stackedWebView.goBack()
                        } else {
                            popStackedDoc()
                        }
                        return
                    }
                    if (webView.canGoBack()) {
                        webView.goBack()
                    } else {
                        finish()
                    }
                }
            }
        )
    }

    override fun onDestroy() {
        locationHelper.cancel()
        fileChooserHelper.cancel()
        pdfExecutor.shutdownNow()
        if (::stackedWebView.isInitialized) {
            stackedWebView.apply {
                loadUrl("about:blank")
                stopLoading()
                removeAllViews()
                destroy()
            }
        }
        webView.apply {
            loadUrl("about:blank")
            stopLoading()
            clearHistory()
            removeAllViews()
            destroy()
        }
        super.onDestroy()
    }
}

private data class NativePickedFile(
    val mimeType: String,
    val dataUrl: String,
    val fileName: String,
)

private enum class NativePickerCallback(val jsName: String) {
    IMAGE("onNativeImagePicked"),
    VIDEO("onNativeVideoPicked"),
    FILE("onNativeFilePicked"),
}
