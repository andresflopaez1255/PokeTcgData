package com.hefestsoft.poketcgdata.presentation.fragments

import android.graphics.Rect
import android.text.InputType
import android.widget.EditText
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.content.pm.ApplicationInfo
import android.util.Log
import android.util.Size
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.content.res.ColorStateList
import android.content.DialogInterface
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.hefestsoft.poketcgdata.R
import com.hefestsoft.poketcgdata.databinding.BottomSheetCardScannerBinding
import com.hefestsoft.poketcgdata.presentation.viewsModels.CardScannerLookupState
import com.hefestsoft.poketcgdata.presentation.viewsModels.CardScannerViewModel
import com.hefestsoft.poketcgdata.core.AppPreferencesManager
import com.hefestsoft.poketcgdata.domain.scanner.summarizeScannerPrices
import javax.inject.Inject
import com.hefestsoft.poketcgdata.presentation.views.lists.ScannerCardAdapter
import com.hefestsoft.poketcgdata.presentation.views.lists.ScannerCardRow
import com.hefestsoft.poketcgdata.utils.CardOcrParser
import com.hefestsoft.poketcgdata.utils.CardNumberCrop
import com.hefestsoft.poketcgdata.utils.GuideCropCalculator
import com.hefestsoft.poketcgdata.utils.NumberScanGate
import com.hefestsoft.poketcgdata.utils.ScannedCardInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import com.hefestsoft.poketcgdata.utils.CardScanAccumulator
import dagger.hilt.android.AndroidEntryPoint
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@AndroidEntryPoint
class CardScannerBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetCardScannerBinding? = null
    private val binding get() = _binding!!

    private val viewModel: CardScannerViewModel by viewModels(ownerProducer = { requireParentFragment() })
    @Inject lateinit var preferences: AppPreferencesManager
    private val scanAccumulator = CardScanAccumulator()
    private lateinit var queueAdapter: ScannerCardAdapter
    private val numberScanGate = NumberScanGate()
    private val liveCodeGate = NumberScanGate()
    private var numberMode = false

    private var cameraController: LifecycleCameraController? = null
    private var textRecognizer: TextRecognizer? = null
    private val isAnalyzingFrame = AtomicBoolean(false)
    private var frameCounter = 0
    private var debugMetricsEnabled = false
    @Volatile private var scanStartedAtMs = 0L

    @Volatile private var cachedPreviewWidth = 0
    @Volatile private var cachedPreviewHeight = 0
    @Volatile private var cachedGuideRect: Rect? = null

    private var isTorchEnabled = false
    private var isScannerPaused = false
    private var resumeAfterTotals = false
    private var isCapturingPhoto = false
    private var autoCaptureAttempted = false
    private var activeSearchQuery: String? = null
    private var activeCardId: String? = null
    private var scanGeneration = 0
    private var zoomRequestGeneration = 0

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            analyzeImageFromUri(uri)
        }
    }

    override fun getTheme(): Int = R.style.ThemeOverlay_PokeTcgData_BottomSheet

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetCardScannerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        val sheetDialog = dialog as? BottomSheetDialog
        sheetDialog?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let { sheet ->
            sheet.layoutParams = sheet.layoutParams.apply { height = ViewGroup.LayoutParams.MATCH_PARENT }
        }
        sheetDialog?.behavior?.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel.resetLookup()
        debugMetricsEnabled = requireContext().applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        scanStartedAtMs = SystemClock.elapsedRealtime()
        queueAdapter = ScannerCardAdapter { position ->
            val card = viewModel.scannedCards.value?.getOrNull(position) ?: return@ScannerCardAdapter
            parentFragmentManager.setFragmentResult(REQUEST_KEY, bundleOf(RESULT_CARD_ID to card.id))
            dismiss()
        }
        binding.rvScannedQueue.layoutManager = LinearLayoutManager(requireContext())
        binding.rvScannedQueue.adapter = queueAdapter
        viewModel.scannedCards.observe(viewLifecycleOwner) { cards ->
            binding.txtScannedQueueTitle.isVisible = cards.isNotEmpty()
            binding.rvScannedQueue.isVisible = cards.isNotEmpty()
            binding.txtScannedQueueTitle.text = "${getString(R.string.camera_scanner_queue_title, cards.size)} · ${preferences.getPreferredPriceSource().label}"
            queueAdapter.submit(cards.map { ScannerCardRow(it.name, it.imageUrl, it.codeText, it.rarity, it.pricesText) })
            binding.btnTotals.isVisible = cards.isNotEmpty()
            val summary = summarizeScannerPrices(cards.map { it.prices }, preferences.getPreferredPriceSource())
            val amount = summary.amounts.firstOrNull()?.display() ?: getString(R.string.scanner_price_unavailable)
            val more = if (summary.amounts.size > 1) " +…" else ""
            val coverage = if (summary.available < summary.total) " (${summary.available}/${summary.total})" else ""
            binding.btnTotals.text = "$amount$more$coverage  ›"
            if (cards.isNotEmpty()) binding.rvScannedQueue.scrollToPosition(cards.lastIndex)
        }
        observeGuideBounds()
        setupListeners()
        observeLookupState()
        startCameraScanner()
    }

    private fun observeGuideBounds() {
        binding.previewView.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            cachedPreviewWidth = v.width
            cachedPreviewHeight = v.height
        }
        binding.scannerGuideBox.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            if (right > left && bottom > top) {
                cachedGuideRect = Rect(left, top, right, bottom)
            }
        }
    }

    private fun setupListeners() {
        binding.btnTotals.setOnClickListener {
            if (childFragmentManager.findFragmentByTag("scanner_totals") == null) {
                resumeAfterTotals = !isScannerPaused
                isScannerPaused = true
                ScannerTotalsDialog().show(childFragmentManager, "scanner_totals")
            }
        }
        listOf(binding.btnZoomOne to 1f, binding.btnZoomMid to 1.5f, binding.btnZoomTwo to 2f).forEach { (button, ratio) ->
            button.setOnClickListener {
                val controller = cameraController ?: return@setOnClickListener
                val zoom = controller.cameraInfo?.zoomState?.value ?: return@setOnClickListener
                applyZoomAndRefocus(controller, ratio.coerceIn(zoom.minZoomRatio, zoom.maxZoomRatio))
            }
        }
        binding.btnClose.setOnClickListener {
            dismiss()
        }

        binding.btnGallery.setOnClickListener {
            pickImageLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }

        binding.btnTorch.setOnClickListener {
            val controller = cameraController ?: return@setOnClickListener
            isTorchEnabled = !isTorchEnabled
            controller.enableTorch(isTorchEnabled)
            binding.btnTorch.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(requireContext(), if (isTorchEnabled) R.color.filter_chip_selected else R.color.text_secondary))
            binding.btnTorch.contentDescription = getString(if (isTorchEnabled) R.string.camera_scanner_flash_on else R.string.camera_scanner_flash_off)
        }

        binding.btnCapture.setOnClickListener {
            captureHighResPhoto()
        }

        binding.btnScanAgain.setOnClickListener {
            resetScanner()
        }

        binding.btnNumberMode.setOnClickListener {
            numberMode = !numberMode
            resetScanner()
            updateScanMode()
        }

        binding.btnEnterCode.setOnClickListener {
            val input = EditText(requireContext()).apply {
                hint = "217/197"
                inputType = InputType.TYPE_CLASS_TEXT
                setSingleLine()
            }
            val dialog = MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.camera_scanner_enter_code)
                .setView(input)
                .setNegativeButton(R.string.camera_scanner_close, null)
                .setPositiveButton(R.string.camera_scanner_use_result, null)
                .create()
            dialog.setOnShowListener {
                dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val text = input.text.toString().trim()
                    val valid = Regex("""[A-Za-z0-9]{1,7}\s*[/]\s*[A-Za-z0-9]{1,7}""").matches(text)
                    val code = if (valid) CardOcrParser.extractCodePair(text) else null
                    if (code == null) {
                        input.error = getString(R.string.camera_scanner_code_invalid)
                    } else {
                        scanGeneration++
                        isScannerPaused = true
                        scanAccumulator.reset()
                        viewModel.lookupCard(ScannedCardInfo(localId = code.first, setTotal = code.second), force = true)
                        dialog.dismiss()
                    }
                }
            }
            dialog.show()
        }

        binding.btnSearchScanned.setOnClickListener {
            val query = activeSearchQuery ?: return@setOnClickListener
            parentFragmentManager.setFragmentResult(
                REQUEST_KEY,
                bundleOf(RESULT_CARD_NAME to query)
            )
            dismiss()
        }
    }

    private fun observeLookupState() {
        viewModel.lookupState.observe(viewLifecycleOwner) { state ->
            binding.btnScanAgain.isVisible = state is CardScannerLookupState.Found ||
                state is CardScannerLookupState.NotFound || state is CardScannerLookupState.Candidates ||
                state is CardScannerLookupState.Error
            when (state) {
                CardScannerLookupState.Idle -> {
                    activeCardId = null
                    activeSearchQuery = null
                    binding.scannerLookupProgress.isVisible = false
                    binding.btnSearchScanned.isEnabled = false
                    binding.btnScanAgain.isEnabled = false
                    binding.txtDetectedCard.setText(if (numberMode) R.string.camera_scanner_number_detecting else R.string.camera_scanner_detecting)
                }

                is CardScannerLookupState.Loading -> {
                    activeSearchQuery = state.searchQuery
                    binding.scannerLookupProgress.isVisible = true
                    binding.txtDetectedCard.text =
                        getString(R.string.camera_scanner_searching, state.detectedLabel)
                    binding.btnSearchScanned.isEnabled = state.searchQuery.isNotBlank()
                    binding.btnScanAgain.isEnabled = true
                }

                is CardScannerLookupState.Candidates -> {
                    isScannerPaused = true
                    activeCardId = null
                    activeSearchQuery = state.searchQuery
                    binding.scannerLookupProgress.isVisible = false
                    binding.btnSearchScanned.isEnabled = state.searchQuery.isNotBlank()
                    binding.btnScanAgain.isEnabled = true
                    binding.txtDetectedCard.text = getString(R.string.camera_scanner_choose_candidate)
                    val list = RecyclerView(requireContext()).apply {
                        layoutManager = LinearLayoutManager(requireContext())
                        setPadding(16.dp(), 0, 16.dp(), 0)
                        clipToPadding = false
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 400.dp())
                    }
                    val dialog = MaterialAlertDialogBuilder(requireContext(), R.style.ThemeOverlay_PokeTcgData_ScannerDialog)
                        .setTitle(R.string.camera_scanner_choose_candidate)
                        .setView(list)
                        .setNegativeButton(R.string.camera_scanner_scan_again) { _, _ -> resetScanner() }
                        .create()
                    val candidatesAdapter = ScannerCardAdapter { position ->
                        val card = state.cards.getOrNull(position) ?: return@ScannerCardAdapter
                        dialog.dismiss()
                        viewModel.selectCandidate(card, state.searchQuery)
                    }
                    list.adapter = candidatesAdapter
                    candidatesAdapter.submit(state.cards.map { ScannerCardRow(it.name, it.image.orEmpty(), "${it.set.name} • #${it.code ?: "${it.localID}/${it.set.total}"}", it.rarity.orEmpty()) })
                    dialog.show()
                    dialog.window?.apply {
                        setBackgroundDrawableResource(R.drawable.scanner_dialog_background)
                        setLayout((resources.displayMetrics.widthPixels - 32.dp()).coerceAtLeast(1), ViewGroup.LayoutParams.WRAP_CONTENT)
                    }
                }

                is CardScannerLookupState.Error -> {
                    isScannerPaused = true
                    activeCardId = null
                    activeSearchQuery = state.searchQuery
                    binding.scannerLookupProgress.isVisible = false
                    binding.btnSearchScanned.isEnabled = state.searchQuery.isNotBlank()
                    binding.btnScanAgain.isEnabled = true
                    binding.txtDetectedCard.text = getString(R.string.camera_scanner_network_error)
                }

                is CardScannerLookupState.Found -> {
                    val card = state.card
                    isScannerPaused = true
                    activeCardId = card.id
                    activeSearchQuery = card.searchQuery
                    binding.scannerLookupProgress.isVisible = false
                    binding.txtDetectedCard.text =
                        getString(R.string.camera_scanner_detected_format, card.name)

                    binding.btnSearchScanned.isEnabled = card.searchQuery.isNotBlank()
                    binding.btnScanAgain.isEnabled = true
                }

                is CardScannerLookupState.NotFound -> {
                    isScannerPaused = true
                    activeCardId = null
                    activeSearchQuery = state.searchQuery
                    binding.scannerLookupProgress.isVisible = false
                    binding.txtDetectedCard.text = if (state.detectedLabel.isBlank())
                        getString(R.string.camera_scanner_no_text_detected)
                    else getString(R.string.camera_scanner_not_found, state.detectedLabel)
                    binding.btnSearchScanned.isEnabled = state.searchQuery.isNotBlank()
                    binding.btnScanAgain.isEnabled = true
                }
            }
        }
    }

    private fun startCameraScanner() {
        val context = requireContext()
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        textRecognizer = recognizer

        val highResSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(1920, 1440),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                )
            )
            .build()

        val controller = LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS)
            imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
            imageAnalysisResolutionSelector = highResSelector
            imageCaptureResolutionSelector = highResSelector
            isTapToFocusEnabled = true
            isPinchToZoomEnabled = true
        }

        controller.setImageAnalysisAnalyzer(SCANNER_ANALYSIS_EXECUTOR) { imageProxy ->
            processLiveFrame(imageProxy, recognizer, mainExecutor)
        }

        try {
            controller.bindToLifecycle(viewLifecycleOwner)
            binding.previewView.controller = controller
            cameraController = controller
            controller.initializationFuture.addListener({
                if (_binding != null && cameraController === controller) {
                    applyModeZoom(controller)
                    binding.btnTorch.isEnabled = controller.cameraInfo?.hasFlashUnit() == true
                    binding.btnTorch.alpha = if (binding.btnTorch.isEnabled) 1f else 0.35f
                    binding.btnTorch.contentDescription = getString(R.string.camera_scanner_flash_off)
                    controller.cameraInfo?.zoomState?.observe(viewLifecycleOwner) { zoom ->
                        val options = listOf(binding.btnZoomOne to 1f, binding.btnZoomMid to 1.5f, binding.btnZoomTwo to 2f)
                        val closest = options.minByOrNull { kotlin.math.abs(it.second - zoom.zoomRatio) }?.second
                        options.forEach { (button, ratio) ->
                            button.isEnabled = ratio >= zoom.minZoomRatio && ratio <= zoom.maxZoomRatio
                            button.alpha = if (button.isEnabled) 1f else 0.4f
                            button.isActivated = ratio == closest
                        }
                    }
                }
            }, mainExecutor)
        } catch (e: Exception) {
            Log.e(TAG, "Error starting CameraX scanner: ${e.message}", e)
            binding.txtDetectedCard.text = getString(R.string.camera_unavailable)
            binding.btnCapture.isEnabled = false
            binding.btnSearchScanned.isEnabled = false
        }
    }

    private fun processLiveFrame(
        imageProxy: ImageProxy,
        recognizer: TextRecognizer,
        mainExecutor: java.util.concurrent.Executor
    ) {
        if (isScannerPaused || isCapturingPhoto || !isAnalyzingFrame.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        val generation = scanGeneration
        val isNumberOnlyMode = numberMode
        val previewW = cachedPreviewWidth
        val previewH = cachedPreviewHeight
        val guideRect = cachedGuideRect

        val oriented = try {
            val raw = imageProxy.toBitmap()
            val rotation = imageProxy.imageInfo.rotationDegrees
            if (rotation == 0) raw else Bitmap.createBitmap(
                raw, 0, 0, raw.width, raw.height,
                Matrix().apply { postRotate(rotation.toFloat()) }, true
            ).also { if (it !== raw) raw.recycle() }
        } catch (_: Exception) {
            null
        } finally {
            imageProxy.close()
        }

        if (oriented == null || previewW <= 0 || previewH <= 0 || guideRect == null) {
            oriented?.recycle()
            isAnalyzingFrame.set(false)
            return
        }

        val guideRegion = GuideCropCalculator.compute(
            bitmapWidth = oriented.width,
            bitmapHeight = oriented.height,
            previewWidth = previewW,
            previewHeight = previewH,
            guideLeft = guideRect.left,
            guideTop = guideRect.top,
            guideRight = guideRect.right,
            guideBottom = guideRect.bottom,
            marginFraction = if (isNumberOnlyMode) 0.08f else 0.03f
        )

        if (guideRegion == null) {
            oriented.recycle()
            isAnalyzingFrame.set(false)
            return
        }

        if (isNumberOnlyMode) {
            val codeOnlyBitmap = try {
                GuideCropCalculator.cropRegion(oriented, guideRegion, upscaleToMinWidth = 1400, maxScale = 2.5f)
            } catch (_: Exception) {
                null
            } finally {
                oriented.recycle()
            }
            if (codeOnlyBitmap == null) {
                isAnalyzingFrame.set(false)
                return
            }
            val ocrStartedAt = SystemClock.elapsedRealtime()
            try {
                recognizer.process(InputImage.fromBitmap(codeOnlyBitmap, 0))
                .addOnCompleteListener(mainExecutor) { task ->
                    logOcrDuration(ocrStartedAt, task.isSuccessful, "number")
                    val text = if (task.isSuccessful) task.result.text else null
                    codeOnlyBitmap.recycle()
                    isAnalyzingFrame.set(false)
                    mainExecutor.execute {
                        if (_binding == null || generation != scanGeneration || isScannerPaused) return@execute
                        val pair = text?.let { CardOcrParser.extractCodePair(it, allowSpaceSeparatedPair = true) }
                        val gated = numberScanGate.observe(pair)
                        if (gated != null) {
                            logConfirmedCode()
                            isScannerPaused = true
                            autoCaptureAttempted = true
                            val setCode = text?.let { CardOcrParser.extractSetCode(it) }
                            viewModel.lookupCard(gated.copy(setCode = setCode), force = true)
                        }
                    }
                }
            } catch (e: Exception) {
                codeOnlyBitmap.recycle()
                isAnalyzingFrame.set(false)
                Log.w(TAG, "Unable to start number recognition", e)
            }
            return
        }

        val frameIndex = ++frameCounter
        val useRightCorner = frameIndex % 4 == 3
        val codeBand = if (useRightCorner) {
            GuideCropCalculator.computeCodeCornerBand(
                guideRegion,
                leftFraction = 0.42f,
                rightFraction = 1.0f,
                topFraction = 0.75f,
                bottomFraction = 1.0f
            )
        } else {
            GuideCropCalculator.computeCodeCornerBand(
                guideRegion,
                leftFraction = 0.0f,
                rightFraction = 0.62f,
                topFraction = 0.75f,
                bottomFraction = 1.0f
            )
        }
        val codeMaskBitmap = try {
            codeBand?.let {
                val base = GuideCropCalculator.cropRegion(oriented, it, upscaleToMinWidth = 1400, maxScale = 4.0f)
                when (frameIndex % 4) {
                    1 -> CardNumberCrop.invertColors(base).also { inverted ->
                        if (inverted !== base) base.recycle()
                    }
                    2 -> CardNumberCrop.increaseContrast(base).also { enhanced ->
                        if (enhanced !== base) base.recycle()
                    }
                    else -> base
                }
            }
        } catch (_: Exception) {
            null
        }

        oriented.recycle()

        if (codeMaskBitmap == null) {
            isAnalyzingFrame.set(false)
            return
        }

        val ocrStartedAt = SystemClock.elapsedRealtime()
        try {
            recognizer.process(InputImage.fromBitmap(codeMaskBitmap, 0)).addOnCompleteListener(mainExecutor) { codeTask ->
            // Sample across all four crop/filter variants rather than always the same one.
            if (frameIndex % 19 == 0) logOcrDuration(ocrStartedAt, codeTask.isSuccessful, "footer_${frameIndex % 4}")
            val codeText = if (codeTask.isSuccessful) codeTask.result else null
            codeMaskBitmap.recycle()
            isAnalyzingFrame.set(false)

            val codePair = codeText?.let { extractCodeFromMaskText(it) }
            val setCode = codeText?.let { CardOcrParser.extractSetCode(it.text) }
            mainExecutor.execute {
                val currentBinding = _binding ?: return@execute
                if (generation != scanGeneration || isScannerPaused) return@execute
                if (codePair == null) {
                    liveCodeGate.observe(null)
                    return@execute
                }

                val parsed = ScannedCardInfo(
                    localId = codePair.first,
                    setTotal = codePair.second,
                    setCode = setCode
                )
                val bufferState = scanAccumulator.addReading(parsed)
                val liveGated = liveCodeGate.observe(codePair)

                val ready = bufferState.readyToSearch
                if (ready != null && !autoCaptureAttempted) {
                    logConfirmedCode()
                    isScannerPaused = true
                    autoCaptureAttempted = true
                    viewModel.lookupCard(ready.copy(setCode = ready.setCode ?: setCode), force = true)
                    return@execute
                }

                val totalDigits = liveGated?.setTotal?.filter { it.isDigit() }?.toIntOrNull() ?: 0
                if (liveGated != null && totalDigits >= 15 && !autoCaptureAttempted) {
                    logConfirmedCode()
                    isScannerPaused = true
                    autoCaptureAttempted = true
                    viewModel.lookupCard(
                        liveGated.copy(
                            name = bufferState.extractedName,
                            setCode = setCode
                        ),
                        force = true
                    )
                    return@execute
                }

                if (viewModel.lookupState.value !is CardScannerLookupState.Loading) {
                    updateExtractionHint(currentBinding, bufferState.extractedName, bufferState.extractedCode)
                }
            }
        }
        } catch (e: Exception) {
            codeMaskBitmap.recycle()
            isAnalyzingFrame.set(false)
            Log.w(TAG, "Unable to start card number recognition", e)
        }
    }

    private fun extractCodeFromMaskText(visionText: Text): Pair<String, String>? {
        val bottomUpLines = visionText.textBlocks
            .flatMap { it.lines }
            .sortedByDescending { it.boundingBox?.bottom ?: 0 }
        return bottomUpLines.firstNotNullOfOrNull { CardOcrParser.extractCodePair(it.text, allowSpaceSeparatedPair = true) }
            ?: CardOcrParser.extractCodePair(visionText.text, allowSpaceSeparatedPair = true)
    }

    private fun updateScanMode() {
        val params = binding.scannerGuideBox.layoutParams as ConstraintLayout.LayoutParams
        params.dimensionRatio = if (numberMode) "3:1" else "63:88"
        binding.scannerGuideBox.layoutParams = params
        binding.scannerCodeMaskBox.isVisible = !numberMode
        binding.txtScannerHint.setText(if (numberMode) R.string.camera_scanner_number_hint else R.string.camera_scanner_hint)
        binding.btnNumberMode.setText(if (numberMode) R.string.camera_scanner_card_mode else R.string.camera_scanner_number_mode)
        binding.btnCapture.isEnabled = !numberMode && cameraController != null
        binding.btnGallery.isEnabled = !numberMode
        binding.txtDetectedCard.setText(if (numberMode) R.string.camera_scanner_number_detecting else R.string.camera_scanner_detecting)
        cameraController?.let { applyModeZoom(it) }
    }

    private fun applyModeZoom(controller: LifecycleCameraController) {
        val state = controller.cameraInfo?.zoomState?.value
        val desired = if (numberMode) NUMBER_MODE_ZOOM_RATIO else CARD_MODE_ZOOM_RATIO
        applyZoomAndRefocus(controller, desired.coerceIn(state?.minZoomRatio ?: 1f, state?.maxZoomRatio ?: 1f))
    }

    private fun applyZoomAndRefocus(controller: LifecycleCameraController, ratio: Float) {
        val request = ++zoomRequestGeneration
        val future = controller.setZoomRatio(ratio)
        future.addListener({
            try {
                future.get()
                val preview = _binding?.previewView ?: return@addListener
                preview.postDelayed({
                    val guide = cachedGuideRect
                    if (_binding == null || cameraController !== controller || request != zoomRequestGeneration ||
                        guide == null || preview.width == 0 || preview.height == 0) return@postDelayed
                    try {
                        val point = preview.meteringPointFactory.createPoint(guide.exactCenterX(), guide.exactCenterY())
                        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                            .setAutoCancelDuration(3, TimeUnit.SECONDS)
                            .build()
                        controller.cameraControl?.startFocusAndMetering(action)
                    } catch (e: Exception) {
                        Log.w(TAG, "Unable to refocus after zoom", e)
                    }
                }, 300L)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to apply camera zoom", e)
            }
        }, ContextCompat.getMainExecutor(requireContext()))
    }

    private fun updateExtractionHint(
        currentBinding: BottomSheetCardScannerBinding,
        extractedName: String?,
        extractedCode: String?
    ) {
        if (!extractedName.isNullOrBlank()) {
            activeSearchQuery = extractedName
            currentBinding.btnSearchScanned.isEnabled = true
        }
        currentBinding.txtDetectedCard.text = when {
            !extractedName.isNullOrBlank() && !extractedCode.isNullOrBlank() ->
                getString(R.string.camera_scanner_extracted_ready, extractedName, extractedCode)
            !extractedName.isNullOrBlank() ->
                getString(R.string.camera_scanner_extracting_name_only, extractedName)
            !extractedCode.isNullOrBlank() ->
                getString(R.string.camera_scanner_detected_format, extractedCode)
            else ->
                getString(R.string.camera_scanner_detecting)
        }
    }

    private fun captureHighResPhoto() {
        if (isCapturingPhoto) return
        val controller = cameraController ?: return
        val recognizer = textRecognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also {
            textRecognizer = it
        }
        val mainExecutor = ContextCompat.getMainExecutor(requireContext())

        val generation = ++scanGeneration
        isCapturingPhoto = true
        isScannerPaused = true
        scanAccumulator.reset()
        binding.btnCapture.isEnabled = false
        binding.scannerLookupProgress.isVisible = true
        binding.btnScanAgain.isEnabled = true
        binding.txtDetectedCard.text = getString(R.string.camera_scanner_capturing)

        controller.takePicture(
            mainExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val rawBitmap = image.toBitmap()
                        val rotation = image.imageInfo.rotationDegrees
                        val oriented = if (rotation == 0) rawBitmap else Bitmap.createBitmap(
                            rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height,
                            Matrix().apply { postRotate(rotation.toFloat()) }, true
                        )
                        if (oriented !== rawBitmap) rawBitmap.recycle()

                        val currentBinding = _binding
                        val cropped = if (currentBinding != null) {
                            val croppedResult = GuideCropCalculator.cropToGuide(
                                bitmap = oriented,
                                previewWidth = currentBinding.previewView.width,
                                previewHeight = currentBinding.previewView.height,
                                guideRect = buildGuideRect(currentBinding),
                                marginFraction = 0.06f
                            )
                            if (croppedResult !== oriented) oriented.recycle()
                            croppedResult
                        } else {
                            oriented
                        }

                        image.close()
                        isCapturingPhoto = false
                        _binding?.btnCapture?.isEnabled = !numberMode
                        finishImageOcr(recognizer, cropped, null, generation)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error converting captured image: ${e.message}", e)
                        image.close()
                        isCapturingPhoto = false
                        isScannerPaused = false
                        _binding?.let {
                            it.btnCapture.isEnabled = !numberMode
                            it.scannerLookupProgress.isVisible = false
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Image capture failed: ${exception.message}", exception)
                    isCapturingPhoto = false
                    isScannerPaused = false
                    _binding?.let {
                        it.btnCapture.isEnabled = !numberMode
                        it.scannerLookupProgress.isVisible = false
                        it.txtDetectedCard.text = getString(R.string.camera_scanner_no_text_detected)
                    }
                }
            }
        )
    }

    private fun analyzeImageFromUri(uri: Uri) {
        val recognizer = textRecognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also {
            textRecognizer = it
        }
        val generation = ++scanGeneration
        isScannerPaused = true
        scanAccumulator.reset()
        viewLifecycleOwner.lifecycleScope.launch {
            val bitmap = try {
                withContext(Dispatchers.IO) {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(requireContext().contentResolver, uri)) { decoder, _, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                }
            } catch (e: Exception) { null }
            if (generation != scanGeneration || _binding == null) {
                bitmap?.recycle()
            } else if (bitmap != null) {
                finishImageOcr(recognizer, bitmap, null, generation)
            } else {
                isScannerPaused = false
                _binding?.txtDetectedCard?.text = getString(R.string.camera_scanner_no_text_detected)
            }
        }
    }

    private fun finishImageOcr(
        recognizer: TextRecognizer, bitmap: Bitmap,
        parsed: ScannedCardInfo?, generation: Int
    ) {
        if (_binding == null || generation != scanGeneration) {
            bitmap.recycle()
            return
        }
        CardNumberCrop.recognize(recognizer, bitmap, 0, parsed) { result ->
            if (_binding == null || generation != scanGeneration) {
                bitmap.recycle()
            } else if (result?.fullCode == null) {
                bitmap.recycle()
                isScannerPaused = false
                _binding?.scannerLookupProgress?.isVisible = false
                _binding?.txtDetectedCard?.setText(R.string.camera_scanner_no_text_detected)
            } else {
                bitmap.recycle()
                viewModel.lookupCard(result, force = true)
            }
        }
    }

    private fun resetScanner() {
        scanGeneration++
        scanStartedAtMs = SystemClock.elapsedRealtime()
        autoCaptureAttempted = false
        frameCounter = 0
        numberScanGate.reset()
        liveCodeGate.reset()
        isScannerPaused = false
        scanAccumulator.reset()
        viewModel.resetLookup()
    }

    internal fun onTotalsClosed() {
        if (resumeAfterTotals && _binding != null) isScannerPaused = false
        resumeAfterTotals = false
    }

    private fun logOcrDuration(startedAt: Long, success: Boolean, mode: String) {
        if (debugMetricsEnabled) {
            Log.d(TAG, "benchmark ocr mode=$mode ms=${SystemClock.elapsedRealtime() - startedAt} success=$success")
        }
    }

    private fun logConfirmedCode() {
        if (debugMetricsEnabled) {
            Log.d(TAG, "benchmark code_confirmed elapsed_ms=${SystemClock.elapsedRealtime() - scanStartedAtMs}")
        }
    }

    private fun buildGuideRect(currentBinding: BottomSheetCardScannerBinding): Rect? {
        val guide = currentBinding.scannerGuideBox
        if (guide.width == 0 || guide.height == 0) return null
        return Rect(guide.left, guide.top, guide.right, guide.bottom)
    }

    private fun Int.dp(): Int = (this * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        scanGeneration++
        zoomRequestGeneration++
        super.onDestroyView()
        cameraController?.unbind()
        cameraController = null
        textRecognizer?.close()
        textRecognizer = null
        _binding = null
    }

    override fun onDismiss(dialog: DialogInterface) {
        if (activity?.isChangingConfigurations != true) {
            viewModel.clearScannedCards()
            viewModel.resetLookup()
        }
        super.onDismiss(dialog)
    }

    companion object {
        private const val TAG = "CardScannerBottomSheet"
        private const val CARD_MODE_ZOOM_RATIO = 1f
        private const val NUMBER_MODE_ZOOM_RATIO = 1.8f
        private val SCANNER_ANALYSIS_EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor()
        const val REQUEST_KEY = "card_scanner_result"
        const val RESULT_CARD_ID = "result_card_id"
        const val RESULT_CARD_NAME = "result_card_name"

        fun newInstance(): CardScannerBottomSheet = CardScannerBottomSheet()
    }
}
