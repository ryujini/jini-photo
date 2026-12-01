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
import android.provider.OpenableColumns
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
import com.ryujini.jiniphoto.engine.Engine
import com.ryujini.jiniphoto.engine.EngineStore
import com.ryujini.jiniphoto.engine.OnDeviceEditor
import com.ryujini.jiniphoto.image.BitmapLoader
import com.ryujini.jiniphoto.image.ImageSaver
import com.ryujini.jiniphoto.mask.MaskBitmap
import com.ryujini.jiniphoto.mask.MaskCompositor
import com.ryujini.jiniphoto.mask.MaskGeometry
import com.ryujini.jiniphoto.mask.MaskOverlayView
import com.ryujini.jiniphoto.modelshare.ModelShareClient
import com.ryujini.jiniphoto.modelshare.ModelShareContract
import com.ryujini.jiniphoto.modelshare.ModelShareSize
import com.ryujini.jiniphoto.modelshare.SharedModelDownloader
import com.ryujini.jiniphoto.modelshare.SharedModelStore
import com.ryujini.jiniphoto.net.GeminiErrors
import com.ryujini.jiniphoto.net.GeminiImageClient
import com.ryujini.jiniphoto.net.GeminiModels
import com.ryujini.jiniphoto.ocr.TextOcr
import com.ryujini.jiniphoto.update.Releases
import com.ryujini.jiniphoto.update.UpdateClient
import java.util.concurrent.Executors

/** 앱의 네 가지 기능. */
enum class EditMode { NONE, CARICATURE, RETOUCH, ERASER, OCR }

class MainActivity : AppCompatActivity(), MaskOverlayView.Listener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var keyStore: ApiKeyStore
    private lateinit var engineStore: EngineStore
    private lateinit var modelStore: SharedModelStore
    private lateinit var shareClient: ModelShareClient
    private val updateClient by lazy { UpdateClient(this) }

    /** 열려 있는 설정 창. 진행률·상태 글자를 여기에 바로 반영합니다. */
    private var settingsBinding: DialogSettingsBinding? = null
    private var pendingUpdate: Releases.Info? = null
    private var modelDownloader: SharedModelDownloader? = null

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

    /** 공유 모델 파일을 직접 고를 때(기기에 이미 받아 둔 .litertlm 등). */
    private val importModel =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) importSharedModel(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        keyStore = ApiKeyStore(this)
        engineStore = EngineStore(this)
        modelStore = SharedModelStore(this)
        shareClient = ModelShareClient(this)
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
        binding.btnApplyMask.setOnClickListener { runEdit(EditMode.ERASER) }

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
            EditMode.CARICATURE -> runEdit(EditMode.CARICATURE)
            EditMode.RETOUCH -> runEdit(EditMode.RETOUCH)
            EditMode.ERASER -> Unit
            EditMode.OCR -> Unit
            EditMode.NONE -> Unit
        }
    }

    /** 설정에서 고른 처리 방식으로 보냅니다: 폰 안(기본) 또는 Gemini. */
    private fun runEdit(target: EditMode) {
        if (engineStore.engine == Engine.GEMINI) {
            runGemini(target)
        } else {
            runOnDevice(target)
        }
    }

    /**
     * 온디바이스 처리. 인터넷도 API 키도 쓰지 않고 폰 안에서만 계산합니다.
     * 결과는 원본과 같은 크기의 사진으로 돌아옵니다.
     */
    private fun runOnDevice(target: EditMode) {
        val source = currentImage ?: return
        if (busy) return

        val workingText = when (target) {
            EditMode.CARICATURE -> getString(R.string.working_on_device_caricature)
            EditMode.RETOUCH -> getString(R.string.working_on_device_retouch)
            EditMode.ERASER -> getString(R.string.working_on_device_eraser)
            else -> return
        }

        var mask: BooleanArray? = null
        if (target == EditMode.ERASER) {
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
            val raw = MaskBitmap.binaryMask(
                source.width,
                source.height,
                binding.maskView.strokes.toList(),
                fit
            )
            val grown = MaskBitmap.dilate(raw, source.width, source.height, 1)
            if (grown.none { it }) {
                toast(getString(R.string.error_no_mask))
                return
            }
            mask = grown
        }

        busy = true
        showProgress(workingText)
        val eraseMask = mask
        executor.execute {
            val result = try {
                when (target) {
                    EditMode.CARICATURE -> OnDeviceEditor.caricature(source)
                    EditMode.RETOUCH -> OnDeviceEditor.retouch(source)
                    EditMode.ERASER -> eraseMask?.let { OnDeviceEditor.erase(source, it) }
                    else -> null
                }
            } catch (e: OutOfMemoryError) {
                null
            } catch (e: Exception) {
                null
            }
            mainHandler.post {
                busy = false
                hideProgress()
                if (result == null) {
                    showAlert(getString(R.string.error_generic, "폰 안에서 처리하지 못했습니다"))
                } else {
                    applyEditedImage(result)
                }
            }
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
        settingsBinding = dialogBinding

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

        refreshEngineCards(dialogBinding)
        refreshModelShareStatus(dialogBinding)

        dialogBinding.engineOnDevice.setOnClickListener {
            engineStore.engine = Engine.ON_DEVICE
            refreshEngineCards(dialogBinding)
            toast(getString(R.string.notice_on_device))
        }
        dialogBinding.engineGemini.setOnClickListener {
            engineStore.engine = Engine.GEMINI
            refreshEngineCards(dialogBinding)
        }
        dialogBinding.btnModelFind.setOnClickListener { findSharedModel(dialogBinding) }
        dialogBinding.btnModelDownload.setOnClickListener { downloadSharedModel(dialogBinding) }
        dialogBinding.btnModelImport.setOnClickListener { importModel.launch(arrayOf("*/*")) }
        dialogBinding.btnCheckUpdate.setOnClickListener { checkForUpdate(dialogBinding) }
        dialogBinding.btnInstallUpdate.setOnClickListener { startUpdateInstall(dialogBinding) }

        val dialog = AlertDialog.Builder(this)
            .setView(dialogBinding.root)
            .create()
        dialog.setOnDismissListener {
            if (settingsBinding === dialogBinding) settingsBinding = null
        }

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

    // ---------------------------------------------------------------- 설정: 처리 방식

    private fun refreshEngineCards(dialogBinding: DialogSettingsBinding) {
        val onDevice = engineStore.engine == Engine.ON_DEVICE
        dialogBinding.engineOnDevice.setBackgroundResource(
            if (onDevice) R.drawable.bg_mode_selected else R.drawable.bg_mode
        )
        dialogBinding.engineGemini.setBackgroundResource(
            if (onDevice) R.drawable.bg_mode else R.drawable.bg_mode_selected
        )
        // Gemini 를 고르지 않았으면 키·모델 칸은 흐리게 둡니다.
        dialogBinding.geminiSection.alpha = if (onDevice) 0.55f else 1f
    }

    // ---------------------------------------------------------------- 설정: 공유 모델

    private fun refreshModelShareStatus(dialogBinding: DialogSettingsBinding) {
        dialogBinding.modelShareStatus.setText(R.string.modelshare_checking)
        executor.execute {
            val model = modelStore.activeModel()
            val text = when {
                model == null -> getString(R.string.modelshare_none)
                model.authority == ModelShareContract.LOCAL_AUTHORITY ->
                    getString(R.string.modelshare_local, ModelShareSize.text(model.sizeBytes))
                else -> getString(
                    R.string.modelshare_linked,
                    model.appLabel,
                    ModelShareSize.text(model.sizeBytes)
                )
            }
            mainHandler.post {
                if (settingsBinding === dialogBinding) dialogBinding.modelShareStatus.text = text
            }
        }
    }

    private fun findSharedModel(dialogBinding: DialogSettingsBinding) {
        if (modelStore.localModel() != null) {
            toast(getString(R.string.modelshare_downloaded))
            return
        }
        dialogBinding.modelShareStatus.setText(R.string.modelshare_checking)
        executor.execute {
            val found = shareClient.firstReady()
            mainHandler.post {
                if (settingsBinding !== dialogBinding) return@post
                if (found == null) {
                    dialogBinding.modelShareStatus.setText(R.string.modelshare_not_found)
                } else {
                    modelStore.setLinked(found)
                    dialogBinding.modelShareStatus.text = getString(
                        R.string.modelshare_found,
                        found.appLabel,
                        found.sizeText
                    )
                }
            }
        }
    }

    private fun downloadSharedModel(dialogBinding: DialogSettingsBinding) {
        if (busy) return
        if (modelStore.localModel() != null) {
            toast(getString(R.string.modelshare_downloaded))
            return
        }
        busy = true
        modelDownloader?.cancel()
        val downloader = SharedModelDownloader(modelStore)
        modelDownloader = downloader
        dialogBinding.modelShareStatus.text = getString(R.string.modelshare_downloading, 0)

        executor.execute {
            downloader.download(
                SharedModelDownloader.DEFAULT_MODEL_URL,
                SharedModelDownloader.DEFAULT_MODEL_NAME
            ) { event ->
                when (event) {
                    is SharedModelDownloader.Event.Started -> mainHandler.post {
                        if (settingsBinding === dialogBinding) {
                            dialogBinding.modelShareStatus.text = getString(
                                R.string.modelshare_downloading,
                                0
                            )
                        }
                    }

                    is SharedModelDownloader.Event.Progress -> {
                        val percent = if (event.totalBytes > 0L) {
                            ((event.downloaded * 100L) / event.totalBytes).toInt().coerceIn(0, 100)
                        } else {
                            -1
                        }
                        mainHandler.post {
                            if (settingsBinding === dialogBinding) {
                                dialogBinding.modelShareStatus.text = if (percent >= 0) {
                                    getString(R.string.modelshare_downloading, percent)
                                } else {
                                    getString(
                                        R.string.modelshare_downloading,
                                        0
                                    ) + " " + ModelShareSize.text(event.downloaded)
                                }
                            }
                        }
                    }

                    is SharedModelDownloader.Event.Done -> mainHandler.post {
                        busy = false
                        modelDownloader = null
                        toast(getString(R.string.modelshare_downloaded))
                        if (settingsBinding === dialogBinding) {
                            refreshModelShareStatus(dialogBinding)
                        }
                    }

                    is SharedModelDownloader.Event.Failed -> mainHandler.post {
                        busy = false
                        modelDownloader = null
                        if (settingsBinding === dialogBinding) {
                            dialogBinding.modelShareStatus.text = getString(
                                R.string.modelshare_failed,
                                event.message
                            )
                        }
                        showAlert(getString(R.string.modelshare_failed, event.message))
                    }
                }
            }
        }
    }

    private fun importSharedModel(uri: Uri) {
        val dialogBinding = settingsBinding
        dialogBinding?.modelShareStatus?.setText(R.string.modelshare_checking)
        busy = true
        executor.execute {
            val name = displayNameOf(uri) ?: SharedModelStore.DEFAULT_NAME
            val outcome = runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    modelStore.importStream(input, name)
                } ?: throw IllegalStateException("파일을 열지 못했습니다")
            }
            mainHandler.post {
                busy = false
                val error = outcome.exceptionOrNull()
                if (error != null) {
                    val message = getString(R.string.modelshare_failed, error.message ?: "")
                    dialogBinding?.modelShareStatus?.text = message
                    showAlert(message)
                } else {
                    toast(getString(R.string.modelshare_downloaded))
                    dialogBinding?.let { refreshModelShareStatus(it) }
                }
            }
        }
    }

    private fun displayNameOf(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else {
                    null
                }
            }
    } catch (e: Exception) {
        null
    }

    // ---------------------------------------------------------------- 설정: 업데이트

    private fun checkForUpdate(dialogBinding: DialogSettingsBinding) {
        dialogBinding.updateStatus.setText(R.string.update_idle)
        dialogBinding.btnInstallUpdate.visibility = View.GONE
        executor.execute {
            val check = updateClient.check(BuildConfig.VERSION_NAME)
            mainHandler.post {
                pendingUpdate = check.info?.takeIf { check.newer }
                if (settingsBinding === dialogBinding) {
                    dialogBinding.updateStatus.text = Releases.statusText(
                        check.info,
                        BuildConfig.VERSION_NAME,
                        check.error
                    )
                    dialogBinding.btnInstallUpdate.visibility =
                        if (pendingUpdate != null) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private fun startUpdateInstall(dialogBinding: DialogSettingsBinding) {
        val info = pendingUpdate ?: return
        val cached = updateClient.cachedApk(info)
        if (cached != null) {
            launchInstall(cached)
            return
        }
        if (apkMissing(info)) return
        dialogBinding.updateStatus.text = getString(R.string.update_downloading, 0)
        executor.execute {
            val outcome = updateClient.download(info) { done, total ->
                val percent = if (total > 0L) ((done * 100L) / total).toInt().coerceIn(0, 100) else -1
                mainHandler.post {
                    if (settingsBinding === dialogBinding) {
                        dialogBinding.updateStatus.text = if (percent >= 0) {
                            getString(R.string.update_downloading, percent)
                        } else {
                            getString(R.string.update_downloading, 0)
                        }
                    }
                }
            }
            mainHandler.post {
                when (outcome) {
                    is UpdateClient.Download.Done -> {
                        dialogBinding.updateStatus.text = info.name
                        launchInstall(outcome.file)
                    }

                    is UpdateClient.Download.Failed -> {
                        val message = getString(R.string.update_failed, outcome.message)
                        dialogBinding.updateStatus.text = message
                        showAlert(message)
                    }
                }
            }
        }
    }

    private fun apkMissing(info: Releases.Info): Boolean {
        if (info.apkUrl.isNullOrBlank()) {
            toast(getString(R.string.update_failed, "릴리스에 APK 파일이 없습니다"))
            return true
        }
        return false
    }

    private fun launchInstall(file: java.io.File) {
        if (!updateClient.canInstallPackages()) {
            AlertDialog.Builder(this)
                .setMessage(R.string.update_need_permission)
                .setPositiveButton(R.string.update_open_settings) { _, _ ->
                    runCatching { startActivity(updateClient.unknownSourcesIntent()) }
                        .onFailure { toast(getString(R.string.update_failed, it.message ?: "")) }
                }
                .setNegativeButton(R.string.close, null)
                .show()
            return
        }
        runCatching { startActivity(updateClient.installIntent(file)) }
            .onFailure { toast(getString(R.string.update_failed, it.message ?: "")) }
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
        modelDownloader?.cancel()
        modelDownloader = null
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
