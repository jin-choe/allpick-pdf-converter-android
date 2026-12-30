package org.allpick.pdfconverter

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ConverterMode {
    IMAGE_TO_PDF,
    PDF_TO_IMAGE,
    MERGE_PDF,
    SPLIT_PDF,
    OPTIMIZE_PDF
}

data class SelectedFileItem(
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val pageCount: Int? = null
)

class MainActivity : AppCompatActivity() {

    private lateinit var btnLanguage: TextView
    private lateinit var btnRemoveAds: TextView

    private lateinit var btnModeImgToPdf: MaterialButton
    private lateinit var btnModePdfToImg: MaterialButton
    private lateinit var btnModeMerge: MaterialButton
    private lateinit var btnModeSplit: MaterialButton
    private lateinit var btnModeOptimize: MaterialButton

    private lateinit var tvModeTitle: TextView
    private lateinit var tvModeDesc: TextView
    private lateinit var btnPickFiles: MaterialButton
    private lateinit var btnClearFiles: MaterialButton
    private lateinit var tvSelectedSummary: TextView
    private lateinit var selectedFilesContainer: LinearLayout

    private lateinit var panelImgToPdfOptions: LinearLayout
    private lateinit var panelPdfToImgOptions: LinearLayout
    private lateinit var panelSplitOptions: LinearLayout
    private lateinit var panelOptimizeOptions: LinearLayout

    private lateinit var rbPageA4: RadioButton
    private lateinit var rbFormatPng: RadioButton
    private lateinit var etPdfToImgRange: EditText
    private lateinit var etSplitRange: EditText
    private lateinit var rbCompressStrong: RadioButton
    private lateinit var rbCompressNone: RadioButton
    private lateinit var rbRot90: RadioButton
    private lateinit var rbRot180: RadioButton
    private lateinit var rbRot270: RadioButton

    private lateinit var btnConvert: MaterialButton
    private lateinit var progressContainer: LinearLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var tvProgressStatus: TextView

    private lateinit var resultContainer: LinearLayout
    private lateinit var tvResultTitle: TextView
    private lateinit var tvResultMeta: TextView
    private lateinit var btnOpenResult: MaterialButton
    private lateinit var btnShareResult: MaterialButton

    private lateinit var tvEmptyHistory: TextView
    private lateinit var historyContainer: LinearLayout
    private lateinit var crossPromoContainer: LinearLayout
    private lateinit var adBannerContainer: FrameLayout

    private var activeMode: ConverterMode = ConverterMode.IMAGE_TO_PDF
    private val selectedFiles = mutableListOf<SelectedFileItem>()
    private var lastOutputs: List<SavedOutput> = emptyList()
    private var isWorking = false

    private var bannerAdView: AdView? = null

    private val billingListener: (Boolean) -> Unit = { isAdFree ->
        if (!isFinishing && !isDestroyed) {
            applyAdFreeUi(isAdFree)
        }
    }

    private val pickImagesLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(40)
    ) { uris ->
        if (uris.isNotEmpty()) addSelectedUris(uris, isPdf = false)
    }

    private val pickSinglePdfLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedFiles.clear()
            addSelectedUris(listOf(uri), isPdf = true)
        }
    }

    private val pickMultiplePdfsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) addSelectedUris(uris, isPdf = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        applySystemBarInsets()
        updateLanguageButton()
        wireActions()
        switchMode(ConverterMode.IMAGE_TO_PDF, clearList = false)
        renderHistory()
        AdFreeBillingManager.initialize(this)
        AdFreeBillingManager.addListener(billingListener)
        applyAdFreeUi(AdFreeBillingManager.isAdFree(this))
        handleIncomingShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShare(intent)
    }

    override fun onResume() {
        super.onResume()
        updateLanguageButton()
        AdFreeBillingManager.refreshPurchases(this)
        applyAdFreeUi(AdFreeBillingManager.isAdFree(this))
        bannerAdView?.resume()
    }

    override fun onPause() {
        bannerAdView?.pause()
        super.onPause()
    }

    override fun onDestroy() {
        AdFreeBillingManager.removeListener(billingListener)
        bannerAdView?.destroy()
        bannerAdView = null
        super.onDestroy()
    }

    private fun bindViews() {
        btnLanguage = findViewById(R.id.btnLanguage)
        btnRemoveAds = findViewById(R.id.btnRemoveAds)

        btnModeImgToPdf = findViewById(R.id.btnModeImgToPdf)
        btnModePdfToImg = findViewById(R.id.btnModePdfToImg)
        btnModeMerge = findViewById(R.id.btnModeMerge)
        btnModeSplit = findViewById(R.id.btnModeSplit)
        btnModeOptimize = findViewById(R.id.btnModeOptimize)

        tvModeTitle = findViewById(R.id.tvModeTitle)
        tvModeDesc = findViewById(R.id.tvModeDesc)
        btnPickFiles = findViewById(R.id.btnPickFiles)
        btnClearFiles = findViewById(R.id.btnClearFiles)
        tvSelectedSummary = findViewById(R.id.tvSelectedSummary)
        selectedFilesContainer = findViewById(R.id.selectedFilesContainer)

        panelImgToPdfOptions = findViewById(R.id.panelImgToPdfOptions)
        panelPdfToImgOptions = findViewById(R.id.panelPdfToImgOptions)
        panelSplitOptions = findViewById(R.id.panelSplitOptions)
        panelOptimizeOptions = findViewById(R.id.panelOptimizeOptions)

        rbPageA4 = findViewById(R.id.rbPageA4)
        rbFormatPng = findViewById(R.id.rbFormatPng)
        etPdfToImgRange = findViewById(R.id.etPdfToImgRange)
        etSplitRange = findViewById(R.id.etSplitRange)
        rbCompressStrong = findViewById(R.id.rbCompressStrong)
        rbCompressNone = findViewById(R.id.rbCompressNone)
        rbRot90 = findViewById(R.id.rbRot90)
        rbRot180 = findViewById(R.id.rbRot180)
        rbRot270 = findViewById(R.id.rbRot270)

        btnConvert = findViewById(R.id.btnConvert)
        progressContainer = findViewById(R.id.progressContainer)
        progressBar = findViewById(R.id.progressBar)
        tvProgressStatus = findViewById(R.id.tvProgressStatus)

        resultContainer = findViewById(R.id.resultContainer)
        tvResultTitle = findViewById(R.id.tvResultTitle)
        tvResultMeta = findViewById(R.id.tvResultMeta)
        btnOpenResult = findViewById(R.id.btnOpenResult)
        btnShareResult = findViewById(R.id.btnShareResult)

        tvEmptyHistory = findViewById(R.id.tvEmptyHistory)
        historyContainer = findViewById(R.id.historyContainer)
        crossPromoContainer = findViewById(R.id.crossPromoContainer)
        adBannerContainer = findViewById(R.id.adBannerContainer)
    }

    private fun applySystemBarInsets() {
        SystemBarsHelper.applyToActivity(
            activity = this,
            rootView = findViewById(R.id.rootContainer),
            topView = findViewById(R.id.headerContainer),
            bottomView = adBannerContainer,
            horizontalViews = listOf(findViewById(R.id.modeTabsScroll)),
            scrollView = findViewById(R.id.mainScrollView),
            lightStatusBars = false,
            lightNavigationBars = true
        )
    }

    private fun updateLanguageButton() {
        btnLanguage.text = LocaleHelper.formatButtonLabel(this)
    }

    private fun wireActions() {
        btnLanguage.setOnClickListener { LocaleHelper.showLanguagePicker(this) }
        btnRemoveAds.setOnClickListener { AdFreeDialog.show(this) }

        btnModeImgToPdf.setOnClickListener { switchMode(ConverterMode.IMAGE_TO_PDF, clearList = true) }
        btnModePdfToImg.setOnClickListener { switchMode(ConverterMode.PDF_TO_IMAGE, clearList = true) }
        btnModeMerge.setOnClickListener { switchMode(ConverterMode.MERGE_PDF, clearList = true) }
        btnModeSplit.setOnClickListener { switchMode(ConverterMode.SPLIT_PDF, clearList = true) }
        btnModeOptimize.setOnClickListener { switchMode(ConverterMode.OPTIMIZE_PDF, clearList = true) }

        btnPickFiles.setOnClickListener {
            if (isWorking) return@setOnClickListener
            when (activeMode) {
                ConverterMode.IMAGE_TO_PDF -> pickImagesLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
                ConverterMode.MERGE_PDF -> pickMultiplePdfsLauncher.launch(arrayOf("application/pdf"))
                ConverterMode.PDF_TO_IMAGE,
                ConverterMode.SPLIT_PDF,
                ConverterMode.OPTIMIZE_PDF -> pickSinglePdfLauncher.launch(arrayOf("application/pdf"))
            }
        }

        btnClearFiles.setOnClickListener {
            if (isWorking) return@setOnClickListener
            selectedFiles.clear()
            resultContainer.visibility = View.GONE
            renderSelectedFiles()
        }

        btnConvert.setOnClickListener { startConversion() }

        btnOpenResult.setOnClickListener {
            val first = lastOutputs.firstOrNull() ?: return@setOnClickListener
            openOutputUri(first.uri, first.mimeType)
        }

        btnShareResult.setOnClickListener {
            if (lastOutputs.isEmpty()) return@setOnClickListener
            shareOutputs(lastOutputs)
        }

        findViewById<TextView>(R.id.tvWebToolsLink).setOnClickListener {
            openExternalUrl("https://tools.allpick.org/pdf-merge-split/")
        }

        findViewById<TextView>(R.id.tvBugReportLink).setOnClickListener {
            AppFeedbackHelper.openBugReportEmail(this)
        }

        findViewById<TextView>(R.id.tvPrivacyLink).setOnClickListener {
            openExternalUrl("https://allpick.org/allpick-pdf-converter-privacy-policy/")
        }
    }

    internal fun switchMode(mode: ConverterMode, clearList: Boolean) {
        if (isWorking) return
        activeMode = mode
        if (clearList) {
            selectedFiles.clear()
            resultContainer.visibility = View.GONE
        }

        val modeButtons = mapOf(
            ConverterMode.IMAGE_TO_PDF to btnModeImgToPdf,
            ConverterMode.PDF_TO_IMAGE to btnModePdfToImg,
            ConverterMode.MERGE_PDF to btnModeMerge,
            ConverterMode.SPLIT_PDF to btnModeSplit,
            ConverterMode.OPTIMIZE_PDF to btnModeOptimize
        )
        modeButtons.forEach { (m, btn) ->
            val selected = (m == mode)
            btn.setBackgroundColor(if (selected) Color.parseColor("#EA580C") else Color.TRANSPARENT)
            btn.setTextColor(if (selected) Color.WHITE else Color.parseColor("#334155"))
        }

        panelImgToPdfOptions.visibility = if (mode == ConverterMode.IMAGE_TO_PDF) View.VISIBLE else View.GONE
        panelPdfToImgOptions.visibility = if (mode == ConverterMode.PDF_TO_IMAGE) View.VISIBLE else View.GONE
        panelSplitOptions.visibility = if (mode == ConverterMode.SPLIT_PDF) View.VISIBLE else View.GONE
        panelOptimizeOptions.visibility = if (mode == ConverterMode.OPTIMIZE_PDF) View.VISIBLE else View.GONE

        when (mode) {
            ConverterMode.IMAGE_TO_PDF -> {
                tvModeTitle.text = getString(R.string.mode_title_img_to_pdf)
                tvModeDesc.text = getString(R.string.mode_desc_img_to_pdf)
                btnPickFiles.text = getString(R.string.btn_pick_images)
                btnConvert.text = getString(R.string.btn_convert_img_to_pdf)
            }
            ConverterMode.PDF_TO_IMAGE -> {
                tvModeTitle.text = getString(R.string.mode_title_pdf_to_img)
                tvModeDesc.text = getString(R.string.mode_desc_pdf_to_img)
                btnPickFiles.text = getString(R.string.btn_pick_pdf)
                btnConvert.text = getString(R.string.btn_convert_pdf_to_img)
            }
            ConverterMode.MERGE_PDF -> {
                tvModeTitle.text = getString(R.string.mode_title_merge)
                tvModeDesc.text = getString(R.string.mode_desc_merge)
                btnPickFiles.text = getString(R.string.btn_pick_pdfs_multi)
                btnConvert.text = getString(R.string.btn_convert_merge)
            }
            ConverterMode.SPLIT_PDF -> {
                tvModeTitle.text = getString(R.string.mode_title_split)
                tvModeDesc.text = getString(R.string.mode_desc_split)
                btnPickFiles.text = getString(R.string.btn_pick_pdf)
                btnConvert.text = getString(R.string.btn_convert_split)
            }
            ConverterMode.OPTIMIZE_PDF -> {
                tvModeTitle.text = getString(R.string.mode_title_optimize)
                tvModeDesc.text = getString(R.string.mode_desc_optimize)
                btnPickFiles.text = getString(R.string.btn_pick_pdf)
                btnConvert.text = getString(R.string.btn_convert_optimize)
            }
        }
        renderSelectedFiles()
    }

    private fun addSelectedUris(uris: List<Uri>, isPdf: Boolean) {
        lifecycleScope.launch {
            val added = withContext(Dispatchers.IO) {
                uris.map { uri ->
                    if (isPdf) {
                        val meta = PdfEngine.inspectPdf(this@MainActivity, uri)
                        SelectedFileItem(uri, meta.displayName, meta.sizeBytes, meta.pageCount)
                    } else {
                        val name = PdfStorageHelper.queryDisplayName(this@MainActivity, uri)
                        val size = PdfStorageHelper.queryFileSize(this@MainActivity, uri)
                        SelectedFileItem(uri, name, size, null)
                    }
                }
            }
            selectedFiles.addAll(added)
            resultContainer.visibility = View.GONE
            renderSelectedFiles()
        }
    }

    private fun renderSelectedFiles() {
        selectedFilesContainer.removeAllViews()
        if (selectedFiles.isEmpty()) {
            tvSelectedSummary.text = getString(R.string.selected_files_empty)
            return
        }
        val totalBytes = selectedFiles.sumOf { it.sizeBytes }
        tvSelectedSummary.text = getString(
            R.string.selected_files_summary,
            selectedFiles.size,
            PdfPageRangeParser.formatBytes(totalBytes)
        )

        val d = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        val canReorder = activeMode == ConverterMode.IMAGE_TO_PDF || activeMode == ConverterMode.MERGE_PDF

        selectedFiles.forEachIndexed { idx, item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#F8FAFC"))
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), Color.parseColor("#E2E8F0"))
                }
                setPadding(dp(10), dp(8), dp(8), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) topMargin = dp(6)
                }
            }

            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val titleTv = TextView(this).apply {
                text = "${idx + 1}. ${item.name}"
                setTextColor(Color.parseColor("#0F172A"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
            }
            val pageStr = item.pageCount?.let { " · " + getString(R.string.file_pages_suffix, it) }.orEmpty()
            val subTv = TextView(this).apply {
                text = "${PdfPageRangeParser.formatBytes(item.sizeBytes)}$pageStr"
                setTextColor(Color.parseColor("#64748B"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            }
            textCol.addView(titleTv)
            textCol.addView(subTv)
            row.addView(textCol)

            if (canReorder && selectedFiles.size > 1) {
                val upBtn = TextView(this).apply {
                    text = "▲"
                    setTextColor(if (idx > 0) Color.parseColor("#2563EB") else Color.parseColor("#CBD5E1"))
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                    setOnClickListener {
                        if (idx > 0) {
                            val moved = selectedFiles.removeAt(idx)
                            selectedFiles.add(idx - 1, moved)
                            renderSelectedFiles()
                        }
                    }
                }
                val downBtn = TextView(this).apply {
                    text = "▼"
                    setTextColor(if (idx < selectedFiles.lastIndex) Color.parseColor("#2563EB") else Color.parseColor("#CBD5E1"))
                    setPadding(dp(6), dp(4), dp(8), dp(4))
                    setOnClickListener {
                        if (idx < selectedFiles.lastIndex) {
                            val moved = selectedFiles.removeAt(idx)
                            selectedFiles.add(idx + 1, moved)
                            renderSelectedFiles()
                        }
                    }
                }
                row.addView(upBtn)
                row.addView(downBtn)
            }

            val delBtn = TextView(this).apply {
                text = "✕"
                setTextColor(Color.parseColor("#DC2626"))
                setPadding(dp(8), dp(4), dp(6), dp(4))
                setOnClickListener {
                    selectedFiles.removeAt(idx)
                    renderSelectedFiles()
                }
            }
            row.addView(delBtn)
            selectedFilesContainer.addView(row)
        }
    }

    private fun startConversion() {
        if (isWorking) return
        if (selectedFiles.isEmpty()) {
            Toast.makeText(this, getString(R.string.toast_select_file_first), Toast.LENGTH_SHORT).show()
            return
        }
        if (activeMode == ConverterMode.MERGE_PDF && selectedFiles.size < 2) {
            Toast.makeText(this, getString(R.string.toast_merge_need_two), Toast.LENGTH_SHORT).show()
            return
        }

        isWorking = true
        btnConvert.isEnabled = false
        AdManager.showBeforeAction(this) {
            if (isFinishing || isDestroyed) {
                isWorking = false
                return@showBeforeAction
            }
            executeConversion()
        }
    }

    private fun executeConversion() {
        resultContainer.visibility = View.GONE
        progressContainer.visibility = View.VISIBLE
        progressBar.progress = 5
        tvProgressStatus.text = getString(R.string.status_preparing)

        val uris = selectedFiles.map { it.uri }
        val fitA4 = rbPageA4.isChecked
        val formatPng = rbFormatPng.isChecked
        val pdfToImgRange = etPdfToImgRange.text?.toString()
        val splitRange = etSplitRange.text?.toString()
        val compressMode = when {
            rbCompressNone.isChecked -> CompressMode.NONE
            rbCompressStrong.isChecked -> CompressMode.STRONG
            else -> CompressMode.STANDARD
        }
        val rotateDeg = when {
            rbRot90.isChecked -> 90
            rbRot180.isChecked -> 180
            rbRot270.isChecked -> 270
            else -> 0
        }

        lifecycleScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    val onProg: (Int, String) -> Unit = { pct, msg ->
                        runOnUiThread {
                            progressBar.progress = pct
                            tvProgressStatus.text = msg
                        }
                    }
                    when (activeMode) {
                        ConverterMode.IMAGE_TO_PDF -> PdfEngine.imagesToPdf(this@MainActivity, uris, fitA4, onProg)
                        ConverterMode.PDF_TO_IMAGE -> PdfEngine.pdfToImages(this@MainActivity, uris.first(), pdfToImgRange, formatPng, onProg)
                        ConverterMode.MERGE_PDF -> PdfEngine.mergePdfs(this@MainActivity, uris, onProg)
                        ConverterMode.SPLIT_PDF -> PdfEngine.splitPdf(this@MainActivity, uris.first(), splitRange, onProg)
                        ConverterMode.OPTIMIZE_PDF -> PdfEngine.optimizePdf(this@MainActivity, uris.first(), compressMode, rotateDeg, onProg)
                    }
                }

                lastOutputs = res.outputs
                tvResultTitle.text = res.summaryTitle
                tvResultMeta.text = res.summaryDetail
                resultContainer.visibility = View.VISIBLE

                res.outputs.firstOrNull()?.let { first ->
                    PdfHistoryStore.append(
                        this@MainActivity,
                        HistoryEntry(
                            modeLabel = tvModeTitle.text.toString(),
                            fileName = first.displayName,
                            detail = res.summaryTitle,
                            uriString = first.uri.toString(),
                            mimeType = first.mimeType,
                            timestamp = System.currentTimeMillis()
                        )
                    )
                    renderHistory()
                }

                AdManager.showAfterAction(this@MainActivity) {
                    AppFeedbackHelper.recordSuccessAndMaybePrompt(this@MainActivity)
                }
            } catch (e: Throwable) {
                Toast.makeText(
                    this@MainActivity,
                    e.message ?: getString(R.string.toast_conversion_error),
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                isWorking = false
                btnConvert.isEnabled = true
                progressContainer.visibility = View.GONE
            }
        }
    }

    private fun renderHistory() {
        historyContainer.removeAllViews()
        val items = PdfHistoryStore.load(this)
        tvEmptyHistory.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        if (items.isEmpty()) return

        val d = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        items.forEachIndexed { idx, h ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#F8FAFC"))
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), Color.parseColor("#E2E8F0"))
                }
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) topMargin = dp(6)
                }
                setOnClickListener { openOutputUri(Uri.parse(h.uriString), h.mimeType) }
            }

            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply {
                text = h.fileName
                setTextColor(Color.parseColor("#0F172A"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
            })
            col.addView(TextView(this).apply {
                text = h.detail
                setTextColor(Color.parseColor("#64748B"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(col)
            row.addView(TextView(this).apply {
                text = getString(R.string.btn_open_short)
                setTextColor(Color.parseColor("#2563EB"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(8), dp(4), dp(4), dp(4))
            })
            historyContainer.addView(row)
        }
    }

    private fun openOutputUri(uri: Uri, mimeType: String) {
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mimeType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            )
        } catch (_: Throwable) {
            Toast.makeText(this, getString(R.string.toast_no_viewer_app), Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareOutputs(outputs: List<SavedOutput>) {
        try {
            val intent = if (outputs.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = outputs[0].mimeType
                    putExtra(Intent.EXTRA_STREAM, outputs[0].uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = outputs[0].mimeType
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(outputs.map { it.uri }))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            startActivity(Intent.createChooser(intent, getString(R.string.share_chooser_title)))
        } catch (_: Throwable) {
            Toast.makeText(this, getString(R.string.toast_no_share_app), Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleIncomingShare(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = getParcelableUri(intent, Intent.EXTRA_STREAM) ?: return
                val type = intent.type.orEmpty()
                if (type.contains("pdf", ignoreCase = true)) {
                    switchMode(ConverterMode.OPTIMIZE_PDF, clearList = true)
                    addSelectedUris(listOf(uri), isPdf = true)
                } else if (type.startsWith("image/")) {
                    switchMode(ConverterMode.IMAGE_TO_PDF, clearList = true)
                    addSelectedUris(listOf(uri), isPdf = false)
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = getParcelableUriList(intent, Intent.EXTRA_STREAM)
                if (list.isNotEmpty()) {
                    switchMode(ConverterMode.IMAGE_TO_PDF, clearList = true)
                    addSelectedUris(list, isPdf = false)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun getParcelableUri(intent: Intent, key: String): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(key, Uri::class.java)
        } else {
            intent.getParcelableExtra(key)
        }
    }

    @Suppress("DEPRECATION")
    private fun getParcelableUriList(intent: Intent, key: String): List<Uri> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(key, Uri::class.java).orEmpty()
        } else {
            intent.getParcelableArrayListExtra<Uri>(key).orEmpty()
        }
    }

    private fun openExternalUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Throwable) {
        }
    }

    internal fun applyAdFreeUi(isAdFree: Boolean) {
        if (isAdFree) {
            btnRemoveAds.text = getString(R.string.btn_ad_free_active)
            btnRemoveAds.setBackgroundResource(R.drawable.bg_ad_free_active_pill)
            btnRemoveAds.setTextColor(Color.parseColor("#065F46"))

            bannerAdView?.destroy()
            bannerAdView = null
            adBannerContainer.removeAllViews()
            adBannerContainer.visibility = View.GONE
            crossPromoContainer.removeAllViews()
            crossPromoContainer.visibility = View.GONE
            AdManager.clearInterstitial()
        } else {
            btnRemoveAds.text = getString(R.string.btn_remove_ads)
            btnRemoveAds.setBackgroundResource(R.drawable.bg_ad_free_pill)
            btnRemoveAds.setTextColor(Color.parseColor("#C2410C"))

            adBannerContainer.visibility = View.VISIBLE
            initBannerAdIfNeeded()
            AdManager.preloadInterstitial(this)
            if (crossPromoContainer.childCount == 0) {
                AllpickCrossPromo.attach(this, crossPromoContainer)
            }
        }
        ViewCompat.requestApplyInsets(window.decorView)
    }

    private fun initBannerAdIfNeeded() {
        if (Build.FINGERPRINT.contains("robolectric", ignoreCase = true)) return
        if (AdFreeBillingManager.isAdFree(this)) return
        if (bannerAdView != null) return
        try {
            val adView = AdView(this).apply {
                adUnitId = BuildConfig.ADMOB_BANNER_ID
                setAdSize(AdSize.BANNER)
            }
            adBannerContainer.removeAllViews()
            adBannerContainer.addView(adView)
            adView.loadAd(AdRequest.Builder().build())
            bannerAdView = adView
        } catch (_: Throwable) {
        }
    }
}
