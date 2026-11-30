package com.ryujini.jiniphoto

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.ArrayAdapter
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.ryujini.jiniphoto.ai.PromptTemplates
import com.ryujini.jiniphoto.data.ApiKeyResolver
import com.ryujini.jiniphoto.data.ApiKeyStore
import com.ryujini.jiniphoto.databinding.ActivityMainBinding
import com.ryujini.jiniphoto.databinding.DialogOcrBinding
import com.ryujini.jiniphoto.databinding.DialogSettingsBinding
import com.ryujini.jiniphoto.image.BitmapLoader
import com.ryujini.jiniphoto.image.ImageSaver
import com.ryujini.jiniphoto.mask.MaskCompositor
import com.ryujini.jiniphoto.mask.MaskGeometry
import com.ryujini.jiniphoto.mask.MaskOverlayView
import com.ryujini.jiniphoto.net.GeminiErrors
import com.ryujini.jiniphoto.net.GeminiImageClient
import com.ryujini.jiniphoto.net.GeminiModels
import com.ryujini.jiniphoto.ocr.TextOcr
import java.util.concurrent.Executors

/** 앱의 네 가지 기능. */
enum class EditMode { NONE, CARICATURE, RETOUCH, ERASER, OCR }

class MainActivity : AppCompatActivity(), MaskOverlayView.Listener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var keyStore: ApiKeyStore

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 갤러리에서 불러온 그대로의 사진(원본 비교용). */
    private var baseImage: Bitmap? = null

    /** 지금 화면에 보이는(편집이 반영된) 사진. */
    private var currentImage: Bitmap? = null

    /** 되돌리기용 이전 상태들(최대 4단계). */
    private val history = ArrayDeque<Bitmap>()

    private var mode: EditMode = EditMode.NONE
    private var regionSelecting = false
    private var busy = false
    private var ocrEngine: TextOcr? = null
    private var pendingAfterKey: (() -> Unit)? = null

    private val pickPhoto =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) loadPhoto(uri)
        }

    private val storagePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted: Boolean ->
            if (granted) {
                saveToGallery()
            } else {
                toast(getString(R.string.storage_permission))
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        keyStore = ApiKeyStore(this)
        binding.maskView.listener = this

        setupClicks()
        setupBrush()
        updateUiForMode()
    }

    // ---------------------------------------------------------------- UI 설정

    private fun setupClicks() {
        binding.btnPickHeader.setOnClickListener { pickPhoto.launch("image/*") }
        binding.btnPickEmpty.setOnClickListener { pickPhoto.launch("image/*") }
        binding.btnSettings.setOnClickListener { showSettingsDialog() }

        binding.modeCardCaricature.setOnClickListener { selectMode(EditMode.CARICATURE) }
        binding.modeCardRetouch.setOnClickListener { selectMode(EditMode.RETOUCH) }
        binding.modeCardEraser.setOnClickListener { selectMode(EditMode.ERASER) }
        binding.modeCardOcr.setOnClickListener { selectMode(EditMode.OCR) }

        binding.btnUndo.setOnClickListener { undoEdit() }
        binding.btnCompare.setOnTouchListener { view, event -> handleCompareTouch(view, event) }
        binding.btnSave.setOnClickListener { requestSave() }
        binding.btnShare.setOnClickListener { shareImage() }

        binding.btnMaskUndo.setOnClickListener {
            binding.maskView.undoStroke()
            refreshMaskTools()
        }
        binding.btnMaskClear.setOnClickListener {
            binding.maskView.clearMask()
            refreshMaskTools()
        }
        binding.btnApplyMask.setOnClickListener { runGemini(EditMode.ERASER) }

        binding.btnOcrAll.setOnClickListener { runOcrAll() }
        binding.btnOcrRegion.setOnClickListener { toggleRegionSelection() }
        binding.btnOcrRegionApply.setOnClickListener { runOcrRegion() }
    }

    private fun setupBrush() {
        binding.brushSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val density = resources.displayMetrics.density
                binding.maskView.brushRadiusPx = (8f + progress / 100f * 30f) * density
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        val density = resources.displayMetrics.density
        binding.maskView.brushRadiusPx = (8f + binding.brushSeek.progress / 100f * 30f) * density
    }

    private fun updateModeCards() {
        binding.modeCardCaricature.setBackgroundResource(
            if (mode == EditMode.CARICATURE) R.drawable.bg_mode_selected else R.drawable.bg_mode
        )
        binding.modeCardRetouch.setBackgroundResource(
            if (mode == EditMode.RETOUCH) R.drawable.bg_mode_selected else R.drawable.bg_mode
        )
        binding.modeCardEraser.setBackgroundResource(
            if (mode == EditMode.ERASER) R.drawable.bg_mode_selected else R.drawable.bg_mode
        )
        binding.modeCardOcr.setBackgroundResource(
            if (mode == EditMode.OCR) R.drawable.bg_mode_selected else R.drawable.bg_mode
        )
    }

    private fun updateUiForMode() {
        val hasPhoto = currentImage != null

        binding.emptyState.visibility = if (hasPhoto) View.GONE else View.VISIBLE
        binding.photoView.visibility = if (hasPhoto) View.VISIBLE else View.INVISIBLE

        binding.eraserPanel.visibility =
            if (hasPhoto && mode == EditMode.ERASER) View.VISIBLE else View.GONE
        binding.ocrPanel.visibility =
            if (hasPhoto && mode == EditMode.OCR) View.VISIBLE else View.GONE

        val overlayNeeded = hasPhoto && (mode == EditMode.ERASER || regionSelecting)
        binding.maskView.visibility = if (overlayNeeded) View.VISIBLE else View.GONE
        binding.maskView.mode = when {
            mode == EditMode.ERASER -> MaskOverlayView.Mode.BRUSH
            regionSelecting -> MaskOverlayView.Mode.REGION
            else -> MaskOverlayView.Mode.NONE
        }

        refreshMaskTools()
        updateModeCards()

        when {
            mode == EditMode.ERASER -> setStatus(getString(R.string.notice_mask))
            regionSelecting -> setStatus(getString(R.string.notice_ocr_region))
            else -> setStatus(null)
        }
    }

    private fun refreshMaskTools() {
        binding.btnApplyMask.alpha = if (binding.maskView.hasMask()) 1f else 0.45f
        binding.btnOcrRegionApply.visibility =
            if (binding.maskView.hasRegion()) View.VISIBLE else View.GONE
    }

    private fun setStatus(text: String?) {
        if (text.isNullOrBlank()) {
            binding.statusChip.visibility = View.GONE
        } else {
            binding.statusChip.text = text
            binding.statusChip.visibility = View.VISIBLE
        }
    }

    private fun showProgress(text: String) {
        binding.progressText.text = text
        binding.progressOverlay.visibility = View.VISIBLE
    }

    private fun hideProgress() {
        binding.progressOverlay.visibility = View.GONE
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private fun errorText(kind: GeminiErrors.Kind, raw: String): String = when (kind) {
        GeminiErrors.Kind.INVALID_KEY -> getString(R.string.error_invalid_key)
        GeminiErrors.Kind.QUOTA -> getString(R.string.error_quota)
        GeminiErrors.Kind.BLOCKED -> getString(R.string.error_blocked)
        GeminiErrors.Kind.NETWORK -> getString(R.string.error_network)
        GeminiErrors.Kind.NO_IMAGE -> getString(R.string.error_no_image_in_response)
        GeminiErrors.Kind.MODEL_UNAVAILABLE -> getString(R.string.error_generic, raw)
        GeminiErrors.Kind.UNKNOWN -> getString(R.string.error_generic, raw)
    }

    // ---------------------------------------------------------------- 사진 불러오기

    private fun loadPhoto(uri: Uri) {
        if (busy) return
        busy = true
        showProgress(getString(R.string.loading_photo))
        executor.execute {
            val bitmap = BitmapLoader.load(this, uri, 2048)
            mainHandler.post {
                busy = false
                hideProgress()
                if (bitmap == null) {
                    showAlert(getString(R.string.photo_open_failed))
                    return@post
                }
                baseImage = bitmap
                currentImage = bitmap
                history.clear()
                regionSelecting = false
                mode = EditMode.NONE
                binding.photoView.setImageBitmap(bitmap)
                binding.maskView.reset()
                updateUiForMode()
                setStatus(null)
            }
        }
    }

    // ---------------------------------------------------------------- 모드와 Gemini

    private fun selectMode(selected: EditMode) {
        if (currentImage == null) {
            toast(getString(R.string.need_photo))
            return
        }
        if (busy) return

        mode = selected
        regionSelecting = false
        binding.maskView.reset()
        updateUiForMode()

        when (selected) {
            EditMode.CARICATURE -> runGemini(EditMode.CARICATURE)
            EditMode.RETOUCH -> runGemini(EditMode.RETOUCH)
            EditMode.ERASER -> Unit
            EditMode.OCR -> Unit
            EditMode.NONE -> Unit
        }
    }

    private fun runGemini(target: EditMode) {
        val source = currentImage ?: return
        if (busy) return

        val key = ApiKeyResolver.resolve(keyStore.savedKey, BuildConfig.GEMINI_API_KEY)
        if (key.isNullOrBlank()) {
            pendingAfterKey = { runGemini(target) }
            showNeedKeyDialog()
            return
        }

        val prompt: String
        val workingText: String
        var sendBitmap: Bitmap = source

        when (target) {
            EditMode.CARICATURE -> {
                prompt = PromptTemplates.caricature()
                workingText = getString(R.string.working_caricature)
            }

            EditMode.RETOUCH -> {
                prompt = PromptTemplates.portraitRetouch()
                workingText = getString(R.string.working_retouch)
            }

            EditMode.ERASER -> {
                if (!binding.maskView.hasMask()) {
                    toast(getString(R.string.error_no_mask))
                    return
                }
                if (binding.maskView.width <= 0 || binding.maskView.height <= 0) {
                    toast(getString(R.string.error_no_mask))
                    return
                }
                val fit = MaskGeometry.fitCenter(
                    binding.maskView.width,
                    binding.maskView.height,
                    source.width,
                    source.height
                )
                val annotated = MaskCompositor.annotate(
                    source,
                    binding.maskView.strokes.toList(),
                    fit
                )
                val bounds = MaskGeometry.strokesBounds(binding.maskView.strokes.toList(), fit)
                sendBitmap = annotated
                prompt = PromptTemplates.objectRemoval(bounds) + "\n\n" + PromptTemplates.maskHint()
                workingText = getString(R.string.working_eraser)
            }

            EditMode.OCR, EditMode.NONE -> return
        }

        val apiBitmap = BitmapLoader.fitForApi(sendBitmap, 1536)
        busy = true
        showProgress(workingText)

        executor.execute {
            val outcome = GeminiImageClient(key).edit(apiBitmap, prompt, keyStore.model)
            mainHandler.post {
                busy = false
                hideProgress()
                when (outcome) {
                    is GeminiImageClient.Outcome.Success -> applyEditedImage(outcome.bitmap)
                    is GeminiImageClient.Outcome.Failure -> handleFailure(outcome, target)
                }
            }
        }
    }

    private fun applyEditedImage(bitmap: Bitmap) {
        val previous = currentImage
        if (previous != null) {
            history.addLast(previous)
            while (history.size > 4) history.removeFirst()
        }
        currentImage = bitmap
        regionSelecting = false
        binding.photoView.setImageBitmap(bitmap)
        binding.maskView.reset()
        updateUiForMode()
        setStatus(getString(R.string.done_edit))
        toast(getString(R.string.done_edit))
    }

    private fun handleFailure(failure: GeminiImageClient.Outcome.Failure, target: EditMode) {
        val message = errorText(failure.kind, failure.message)
        if (failure.kind == GeminiErrors.Kind.INVALID_KEY) {
            pendingAfterKey = { runGemini(target) }
            showNeedKeyDialog()
            return
        }
        showAlert(message)
    }

    // ---------------------------------------------------------------- 되돌리기 · 원본 비교

    private fun undoEdit() {
        if (busy) return
        val previous = history.removeLastOrNull()
        if (previous == null) {
            toast(getString(R.string.undo_empty))
            return
        }
        currentImage = previous
        binding.photoView.setImageBitmap(previous)
        binding.maskView.reset()
        regionSelecting = false
        updateUiForMode()
    }

    private fun handleCompareTouch(view: View, event: MotionEvent): Boolean {
        val original = baseImage ?: return false
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (currentImage != null) {
                    view.isPressed = true
                    binding.photoView.setImageBitmap(original)
                    setStatus(getString(R.string.original_label))
                }
                true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                view.isPressed = false
                binding.photoView.setImageBitmap(currentImage)
                updateUiForMode()
                true
            }

            else -> false
        }
    }

    // ---------------------------------------------------------------- 저장 · 공유

    private fun requestSave() {
        if (currentImage == null) {
            toast(getString(R.string.need_photo))
            return
        }
        if (busy) return
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        saveToGallery()
    }

    private fun saveToGallery() {
        val image = currentImage ?: return
        if (busy) return
        busy = true
        showProgress(getString(R.string.save))
        executor.execute {
            val result = ImageSaver.saveToGallery(this, image)
            mainHandler.post {
                busy = false
                hideProgress()
                if (result.ok) {
                    toast(getString(R.string.saved))
                } else {
                    showAlert(getString(R.string.save_failed, result.error ?: ""))
                }
            }
        }
    }

    private fun shareImage() {
        val image = currentImage ?: run {
            toast(getString(R.string.need_photo))
            return
        }
        if (busy) return
        busy = true
        executor.execute {
            val uri = ImageSaver.shareUri(this, image)
            mainHandler.post {
                busy = false
                if (uri == null) {
                    showAlert(getString(R.string.error_generic, "공유 파일을 만들지 못했습니다"))
                    return@post
                }
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(send, getString(R.string.share)))
            }
        }
    }

    // ---------------------------------------------------------------- OCR

    private fun toggleRegionSelection() {
        if (currentImage == null) {
            toast(getString(R.string.need_photo))
            return
        }
        regionSelecting = !regionSelecting
        if (regionSelecting) {
            binding.maskView.clearRegion()
            mode = EditMode.OCR
        }
        updateUiForMode()
    }

    private fun runOcrAll() {
        val image = currentImage ?: return
        runOcrOn(image)
    }

    private fun runOcrRegion() {
        val image = currentImage ?: return
        val rect = binding.maskView.regionRect
        if (rect == null) {
            toast(getString(R.string.error_no_region))
            return
        }
        if (binding.maskView.width <= 0 || binding.maskView.height <= 0) {
            toast(getString(R.string.error_no_region))
            return
        }
        val fit = MaskGeometry.fitCenter(
            binding.maskView.width,
            binding.maskView.height,
            image.width,
            image.height
        )
        val cropRect = MaskGeometry.viewRectToImageRect(
            floatArrayOf(rect.left, rect.top, rect.right, rect.bottom),
            fit,
            image.width,
            image.height
        )
        val cropped = BitmapLoader.crop(image, cropRect)
        if (cropped == null) {
            toast(getString(R.string.error_no_region))
            return
        }
        runOcrOn(cropped)
    }

    private fun runOcrOn(bitmap: Bitmap) {
        if (busy) return
        busy = true
        showProgress(getString(R.string.working_ocr))
        val engine = ocrEngine ?: TextOcr().also { ocrEngine = it }
        engine.recognize(
            bitmap,
            onDone = { text ->
                mainHandler.post {
                    busy = false
                    hideProgress()
                    if (text.isNullOrBlank()) {
                        showAlert(getString(R.string.ocr_empty))
                    } else {
                        showOcrDialog(text)
                    }
                }
            },
            onError = { message ->
                mainHandler.post {
                    busy = false
                    hideProgress()
                    showAlert(message)
                }
            }
        )
    }

    private fun showOcrDialog(text: String) {
        val dialogBinding = DialogOcrBinding.inflate(layoutInflater)
        dialogBinding.ocrText.text = text
        val dialog = AlertDialog.Builder(this)
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnOcrClose.setOnClickListener { dialog.dismiss() }
        dialogBinding.btnOcrCopy.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.ocr_dialog_title), text))
            toast(getString(R.string.copied))
        }
        dialog.show()
    }

    // ---------------------------------------------------------------- 다이얼로그

    private fun showAlert(message: String) {
        if (isFinishing) return
        AlertDialog.Builder(this)
            .setMessage(message)
            .setPositiveButton(R.string.close, null)
            .show()
    }

    private fun showNeedKeyDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.need_key_title)
            .setMessage(R.string.need_key_body)
            .setPositiveButton(R.string.enter_key_now) { _, _ -> showSettingsDialog() }
            .setNegativeButton(R.string.cancel) { _, _ -> pendingAfterKey = null }
            .show()
    }

    private fun showSettingsDialog() {
        val dialogBinding = DialogSettingsBinding.inflate(layoutInflater)
        val buildKey = BuildConfig.GEMINI_API_KEY
        val savedKey = keyStore.savedKey
        val effective = ApiKeyResolver.resolve(savedKey, buildKey)

        val sourceLabel = when (ApiKeyResolver.source(savedKey, buildKey)) {
            ApiKeyResolver.Source.SAVED -> getString(R.string.api_key_source_saved)
            ApiKeyResolver.Source.BUILD -> getString(R.string.api_key_source_build)
            ApiKeyResolver.Source.NONE -> getString(R.string.api_key_source_none)
        }
        dialogBinding.keySourceText.text = getString(
            R.string.api_key_current,
            "$sourceLabel (${ApiKeyResolver.mask(effective)})"
        )
        dialogBinding.keyInput.hint = if (savedKey.isNullOrBlank()) {
            getString(R.string.api_key_hint)
        } else {
            "저장됨 · ${ApiKeyResolver.mask(savedKey)}"
        }

        val models = GeminiModels.known
        val labels = models.map { GeminiModels.labelOf(it) }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        dialogBinding.modelSpinner.adapter = adapter
        val currentIndex = models.indexOf(keyStore.model).let { if (it >= 0) it else 0 }
        dialogBinding.modelSpinner.setSelection(currentIndex)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnSaveKey.setOnClickListener {
            val typed = dialogBinding.keyInput.text.toString().trim()
            if (typed.isNotEmpty()) {
                keyStore.savedKey = typed
                toast(getString(R.string.key_saved))
            }
            val index = dialogBinding.modelSpinner.selectedItemPosition.coerceIn(0, models.size - 1)
            keyStore.model = models[index]
            dialog.dismiss()
            val pending = pendingAfterKey
            pendingAfterKey = null
            pending?.invoke()
        }

        dialogBinding.btnClearKey.setOnClickListener {
            keyStore.clearKey()
            dialogBinding.keyInput.setText("")
            dialogBinding.keySourceText.text = getString(
                R.string.api_key_current,
                getString(R.string.api_key_source_none)
            )
            toast(getString(R.string.api_key_cleared))
        }

        dialog.show()
    }

    // ---------------------------------------------------------------- 생명주기

    override fun onBackPressed() {
        if (mode != EditMode.NONE || regionSelecting) {
            mode = EditMode.NONE
            regionSelecting = false
            binding.maskView.reset()
            updateUiForMode()
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
        ocrEngine?.close()
        ocrEngine = null
    }

    // ---------------------------------------------------------------- MaskOverlayView.Listener

    override fun onMaskChanged(hasContent: Boolean) {
        binding.btnApplyMask.alpha = if (hasContent) 1f else 0.45f
    }

    override fun onRegionChanged(rect: RectF?) {
        binding.btnOcrRegionApply.visibility = if (rect != null) View.VISIBLE else View.GONE
    }
}
