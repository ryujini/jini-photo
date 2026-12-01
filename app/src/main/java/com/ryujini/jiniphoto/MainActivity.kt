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
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.ryujini.jiniphoto.databinding.ActivityMainBinding
import com.ryujini.jiniphoto.databinding.DialogOcrBinding
import com.ryujini.jiniphoto.databinding.DialogSettingsBinding
import com.ryujini.jiniphoto.engine.EditSession
import com.ryujini.jiniphoto.engine.OnDeviceEditor
import com.ryujini.jiniphoto.engine.caricature.AnimeGanStylizer
import com.ryujini.jiniphoto.engine.inpaint.AutoDownloadPolicy
import com.ryujini.jiniphoto.engine.inpaint.InpaintingFacade
import com.ryujini.jiniphoto.engine.inpaint.LamaModelStore
import com.ryujini.jiniphoto.engine.inpaint.ModelInstaller
import com.ryujini.jiniphoto.engine.net.AndroidNetworkGate
import com.ryujini.jiniphoto.engine.net.NetworkGate
import com.ryujini.jiniphoto.image.BitmapLoader
import com.ryujini.jiniphoto.image.ImageSaver
import com.ryujini.jiniphoto.mask.MaskBitmap
import com.ryujini.jiniphoto.mask.MaskGeometry
import com.ryujini.jiniphoto.mask.MaskOverlayView
import com.ryujini.jiniphoto.ocr.TextOcr
import com.ryujini.jiniphoto.retouch.MlKitPortraitEnhancer
import com.ryujini.jiniphoto.update.Releases
import com.ryujini.jiniphoto.update.UpdateApkFiles
import com.ryujini.jiniphoto.update.UpdateClient
import com.ryujini.jiniphoto.update.UpdateDownloadService
import com.ryujini.jiniphoto.update.UpdateDownloadUi
import com.ryujini.jiniphoto.update.UpdateNotifications
import com.ryujini.jiniphoto.update.UpdatePrefs
import java.io.File
import java.util.concurrent.Executors

/** 앱의 네 가지 기능. */
enum class EditMode { NONE, CARICATURE, RETOUCH, ERASER, OCR }

class MainActivity : AppCompatActivity(), MaskOverlayView.Listener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var updateClient: UpdateClient
    private lateinit var networkGate: NetworkGate
    private lateinit var lamaStore: LamaModelStore

    /** 편집 중인 사진의 상태(원본 · 저장본 · 지금 화면 · 저장 여부). */
    internal val session = EditSession<Bitmap>()

    private var settingsBinding: DialogSettingsBinding? = null
    private var pendingUpdate: Releases.Info? = null

    /** 시작할 때 조용한 업데이트 확인을 한 번만 합니다. */
    private var autoUpdateChecked = false

    /** 이번에 이미 물어본 버전('나중에'를 눌러도 다시 묻지 않음). */
    private val promptedUpdates = mutableSetOf<String>()

    /** Android 13+ 알림 권한을 물어본 뒤 이어서 할 일. */
    private var afterNotificationAnswer: (() -> Unit)? = null

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            val action = afterNotificationAnswer
            afterNotificationAnswer = null
            action?.invoke()
        }

    private val updateStateListener: (UpdateDownloadUi.State) -> Unit = { state -> onUpdateState(state) }

    private val executor = Executors.newSingleThreadExecutor()
    private val downloadExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var mode: EditMode = EditMode.NONE
    private var regionSelecting = false
    private var busy = false
    private var ocrEngine: TextOcr? = null

    private var stylizer: AnimeGanStylizer? = null

    // 무거운 모델은 처음 쓸 때만 엽니다(앱을 닫을 때 괜히 새로 열지 않도록 null 로 둡니다).
    private var inpainter: InpaintingFacade? = null
    private var portraitEnhancer: MlKitPortraitEnhancer? = null

    private var downloadingLama = false
    private var lamaPercent = -1
    private var lamaError: String? = null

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

        updateClient = UpdateClient(this)
        networkGate = AndroidNetworkGate(this)
        lamaStore = LamaModelStore(File(filesDir, "models"))
        binding.maskView.listener = this

        setupClicks()
        setupBrush()
        updateUiForMode()
        startLamaAutoDownload()

        UpdateNotifications.ensureChannels(this)
        startAutoUpdateCheck()
    }

    override fun onStart() {
        super.onStart()
        UpdateDownloadUi.appVisible = true
        UpdateDownloadUi.addListener(updateStateListener)
    }

    override fun onStop() {
        UpdateDownloadUi.appVisible = false
        UpdateDownloadUi.removeListener(updateStateListener)
        super.onStop()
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
        val hasPhoto = session.current != null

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
        updateSaveUi()

        when {
            mode == EditMode.ERASER -> setStatus(getString(R.string.notice_mask))
            regionSelecting -> setStatus(getString(R.string.notice_ocr_region))
            else -> setStatus(if (session.dirty) getString(R.string.notice_unsaved) else null)
        }
    }

    /** 저장 버튼을 한눈에 보이게: 저장할 것이 있으면 색을 채우고 글자도 바꿉니다. */
    private fun updateSaveUi() {
        val dirty = session.dirty
        val hasPhoto = session.current != null
        binding.btnSave.setBackgroundResource(
            if (hasPhoto && dirty) R.drawable.bg_save_active else R.drawable.bg_save
        )
        binding.btnSave.setText(if (dirty) R.string.save_now else R.string.save)
        binding.btnSave.alpha = if (hasPhoto) 1f else 0.5f
        binding.btnSave.contentDescription = getString(
            if (dirty) R.string.save_needed_description else R.string.save_description
        )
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
                applyLoadedPhoto(bitmap)
            }
        }
    }

    /** 불러온 사진을 편집 세션과 화면에 올립니다. (테스트에서도 부릅니다) */
    internal fun applyLoadedPhoto(bitmap: Bitmap) {
        session.load(bitmap)
        mode = EditMode.NONE
        regionSelecting = false
        binding.maskView.reset()
        refreshPhoto()
        updateUiForMode()
        setStatus(null)
    }

    private fun refreshPhoto() {
        binding.photoView.setImageBitmap(session.current)
    }

    // ---------------------------------------------------------------- 모드 선택

    /**
     * 모드 탭을 눌렀을 때.
     *
     * 요구사항 v1.1.1-2: 저장하지 않은 편집이 있는데 **다른 탭**으로 옮기면
     * 그 편집을 버리고 원본(마지막으로 저장한 사진)으로 되돌립니다.
     */
    private fun selectMode(selected: EditMode) {
        if (session.current == null) {
            toast(getString(R.string.need_photo))
            return
        }
        if (busy) return

        val changedTab = selected != mode
        if (changedTab && session.discardUnsaved()) {
            binding.maskView.reset()
            refreshPhoto()
            toast(getString(R.string.restored_original))
        }

        mode = selected
        regionSelecting = false
        binding.maskView.reset()
        updateUiForMode()

        when (selected) {
            EditMode.CARICATURE, EditMode.RETOUCH -> runEdit(selected)
            EditMode.ERASER, EditMode.OCR, EditMode.NONE -> Unit
        }
    }

    private fun runEdit(target: EditMode) {
        val source = session.current ?: return
        if (busy) return

        val workingText = when (target) {
            EditMode.CARICATURE -> getString(R.string.working_on_device_caricature)
            EditMode.RETOUCH -> getString(R.string.working_on_device_retouch)
            EditMode.ERASER -> getString(R.string.working_on_device_eraser)
            else -> return
        }

        var mask: BooleanArray? = null
        if (target == EditMode.ERASER) {
            mask = currentEraseMask(source) ?: return
        }

        busy = true
        showProgress(workingText)
        val eraseMask = mask
        executor.execute {
            val result = try {
                when (target) {
                    EditMode.CARICATURE -> caricature(source)
                    EditMode.RETOUCH -> portrait().enhance(source) { message ->
                        mainHandler.post { if (busy) binding.progressText.text = message }
                    }
                    EditMode.ERASER -> eraseMask?.let { inpaint(source, it) }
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
                    showAlert(getString(R.string.error_generic, getString(R.string.error_on_device)))
                } else {
                    applyEditedImage(result)
                }
            }
        }
    }

    private fun caricature(source: Bitmap): Bitmap {
        val engine = stylizer ?: AnimeGanStylizer.open(this).also { stylizer = it }
        return engine.stylize(source)
    }

    private fun inpaint(source: Bitmap, mask: BooleanArray): Bitmap {
        val work = OnDeviceEditor.workCopy(source)
        val workMask = if (work.width == source.width && work.height == source.height) {
            mask
        } else {
            com.ryujini.jiniphoto.engine.PixelOps.resampleMask(
                mask,
                source.width,
                source.height,
                work.width,
                work.height
            )
        }
        val outcome = inpaintFacade().inpaint(work, workMask)
        lastInpaintLabel = outcome.engineLabel
        return outcome.bitmap
    }

    private fun inpaintFacade(): InpaintingFacade =
        inpainter ?: InpaintingFacade(this, lamaStore).also { inpainter = it }

    private fun portrait(): MlKitPortraitEnhancer =
        portraitEnhancer ?: MlKitPortraitEnhancer().also { portraitEnhancer = it }

    /** 지금 화면의 지우개 표시를 사진 좌표 마스크로. 비어 있으면 안내하고 null. */
    private fun currentEraseMask(source: Bitmap): BooleanArray? {
        if (!binding.maskView.hasMask()) {
            toast(getString(R.string.error_no_mask))
            return null
        }
        if (binding.maskView.width <= 0 || binding.maskView.height <= 0) {
            toast(getString(R.string.error_no_mask))
            return null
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
            return null
        }
        return grown
    }

    private var lastInpaintLabel: String = ""

    /** 편집 결과를 화면과 세션에 반영합니다. (테스트에서도 부릅니다) */
    internal fun applyEditedImage(bitmap: Bitmap) {
        session.applyEdit(bitmap)
        regionSelecting = false
        binding.maskView.reset()
        refreshPhoto()
        updateUiForMode()
        val done = if (mode == EditMode.ERASER && lastInpaintLabel.isNotEmpty()) {
            getString(R.string.done_eraser, lastInpaintLabel)
        } else {
            getString(R.string.done_edit)
        }
        setStatus(done)
        toast(done)
    }

    // ---------------------------------------------------------------- 되돌리기 · 원본 비교

    private fun undoEdit() {
        if (busy) return
        val previous = session.undo()
        if (previous == null) {
            toast(getString(R.string.undo_empty))
            return
        }
        binding.maskView.reset()
        regionSelecting = false
        refreshPhoto()
        updateUiForMode()
    }

    private fun handleCompareTouch(view: View, event: MotionEvent): Boolean {
        val original = session.base ?: return false
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (session.current != null) {
                    view.isPressed = true
                    binding.photoView.setImageBitmap(original)
                    setStatus(getString(R.string.original_label))
                }
                true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                view.isPressed = false
                refreshPhoto()
                updateUiForMode()
                true
            }

            else -> false
        }
    }

    // ---------------------------------------------------------------- 저장 · 공유

    private fun requestSave() {
        if (session.current == null) {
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
        val image = session.current ?: return
        if (busy) return
        busy = true
        showProgress(getString(R.string.saving))
        executor.execute {
            val result = ImageSaver.saveToGallery(this, image)
            mainHandler.post {
                busy = false
                hideProgress()
                if (result.ok) {
                    onImageSaved()
                    toast(getString(R.string.saved))
                } else {
                    showAlert(getString(R.string.save_failed, result.error ?: ""))
                }
            }
        }
    }

    /** 저장을 마쳤습니다. 이제 이 사진이 '저장된 상태'가 되어 탭을 옮겨도 그대로 남습니다. */
    internal fun onImageSaved() {
        session.markSaved()
        updateSaveUi()
        setStatus(getString(R.string.saved_keep))
    }

    private fun shareImage() {
        val image = session.current ?: run {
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
        if (session.current == null) {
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
        val image = session.current ?: return
        runOcrOn(image)
    }

    private fun runOcrRegion() {
        val image = session.current ?: return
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

    // ---------------------------------------------------------------- 고화질 지우개 모델

    /** 와이파이이고 아직 없으면, 사용자를 방해하지 않고 조용히 받아 둡니다. */
    private fun startLamaAutoDownload() {
        if (!AutoDownloadPolicy.shouldStart(lamaStore.isReady(), networkGate.isUnmetered(), downloadingLama)) {
            return
        }
        downloadLama(background = true)
    }

    private fun downloadLama(background: Boolean) {
        if (downloadingLama) return
        downloadingLama = true
        lamaPercent = 0
        lamaError = null
        refreshLamaStatus()

        val installer = ModelInstaller(
            modelFile = lamaStore.modelFile,
            zipFile = lamaStore.zipPart,
            tflitePart = lamaStore.tflitePart,
            spec = LamaModelStore.SPEC
        )
        downloadExecutor.execute {
            var lastPercent = -1
            val result = installer.install { done, total ->
                val percent = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else -1
                if (percent != lastPercent) {
                    lastPercent = percent
                    mainHandler.post {
                        lamaPercent = percent
                        refreshLamaStatus()
                    }
                }
            }
            mainHandler.post {
                downloadingLama = false
                when (result) {
                    is ModelInstaller.Result.Ready -> {
                        lamaPercent = -1
                        refreshLamaStatus()
                        if (!isFinishing) toast(getString(R.string.lama_ready))
                    }

                    is ModelInstaller.Result.Failed -> {
                        lamaPercent = -1
                        lamaError = result.message
                        refreshLamaStatus()
                        if (!background && !isFinishing) {
                            showAlert(getString(R.string.lama_failed, result.message))
                        }
                    }
                }
            }
        }
    }

    private fun refreshLamaStatus() {
        val dialogBinding = settingsBinding ?: return
        dialogBinding.lamaStatus.text = lamaStatusText()
        dialogBinding.btnLamaDownload.visibility =
            if (lamaStore.isReady() || downloadingLama) View.GONE else View.VISIBLE
        dialogBinding.btnLamaDelete.visibility =
            if (lamaStore.isReady()) View.VISIBLE else View.GONE
    }

    private fun lamaStatusText(): String = when {
        downloadingLama && lamaPercent >= 0 -> getString(R.string.lama_downloading, lamaPercent)
        downloadingLama -> getString(R.string.lama_downloading_unknown)
        lamaStore.isReady() -> getString(R.string.lama_ready_status, lamaStore.sizeText())
        lamaError != null -> getString(R.string.lama_failed, lamaError ?: "")
        else -> getString(R.string.lama_none)
    }

    // ---------------------------------------------------------------- 다이얼로그

    private fun showAlert(message: String) {
        if (isFinishing) return
        AlertDialog.Builder(this)
            .setMessage(message)
            .setPositiveButton(R.string.close, null)
            .show()
    }

    private fun showSettingsDialog() {
        val dialogBinding = DialogSettingsBinding.inflate(layoutInflater)
        settingsBinding = dialogBinding

        refreshLamaStatus()
        dialogBinding.btnLamaDownload.setOnClickListener { downloadLama(background = false) }
        dialogBinding.btnLamaDelete.setOnClickListener {
            AlertDialog.Builder(this)
                .setMessage(R.string.lama_delete_confirm)
                .setPositiveButton(R.string.lama_delete) { _, _ ->
                    lamaStore.delete()
                    refreshLamaStatus()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        dialogBinding.btnCheckUpdate.setOnClickListener { checkForUpdate(dialogBinding) }
        dialogBinding.btnInstallUpdate.setOnClickListener { startUpdateInstall(dialogBinding) }

        val dialog = AlertDialog.Builder(this)
            .setView(dialogBinding.root)
            .create()
        dialog.setOnDismissListener {
            if (settingsBinding === dialogBinding) settingsBinding = null
        }
        dialogBinding.btnSettingsClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    // ---------------------------------------------------------------- 업데이트

    /** 앱을 열 때 조용한 확인. 새 버전이 있으면 와이파이에서 미리 받아 둡니다. */
    private fun startAutoUpdateCheck() {
        if (autoUpdateChecked) return
        autoUpdateChecked = true
        // Robolectric 단위 테스트에서는 실제 GitHub 에 접속하지 않습니다.
        if (Build.FINGERPRINT.contains("robolectric", ignoreCase = true)) return
        executor.execute {
            val check = updateClient.check(BuildConfig.VERSION_NAME)
            val info = check.info?.takeIf { check.newer } ?: return@execute
            mainHandler.post { onUpdateFound(info) }
        }
    }

    private fun onUpdateFound(info: Releases.Info) {
        if (isFinishing) return
        val known = pendingUpdate
        if (known == null || Releases.compare(info.version, known.version) > 0) pendingUpdate = info
        if (UpdatePrefs.dismissedVersion(this) == info.version) return

        // 이미 다 받아 둔 파일이 있으면 바로 물어봅니다.
        val ready = updateClient.cachedApk(info)
        if (ready != null) {
            promptUpdateReady(info, ready)
            return
        }
        if (UpdateDownloadUi.state.isDownloading) return
        // 모바일 데이터 요금이 나가지 않도록 와이파이(요금 없는 연결)일 때만 조용히 미리 받습니다.
        if (!networkGate.isUnmetered()) return
        startUpdateDownload(info, autoInstall = false)
    }

    /** 직접 시작한 내려받기. 끝나면 묻지 않고 바로 설치 화면을 엽니다. */
    private fun startUpdateInstall(dialogBinding: DialogSettingsBinding) {
        val info = pendingUpdate ?: return
        val ready = updateClient.cachedApk(info)
        if (ready != null) {
            launchInstall(ready)
            return
        }
        if (apkMissing(info)) return
        withNotificationPermission {
            if (startUpdateDownload(info, autoInstall = true)) {
                if (settingsBinding === dialogBinding) {
                    dialogBinding.updateStatus.text = getString(R.string.update_background_downloading, 0)
                }
            }
        }
    }

    private fun startUpdateDownload(info: Releases.Info, autoInstall: Boolean): Boolean {
        val url = info.apkUrl
        if (url.isNullOrBlank()) {
            if (autoInstall) toast(getString(R.string.update_failed, "릴리스에 APK 파일이 없습니다"))
            return false
        }
        val state = UpdateDownloadUi.state
        if (state.isDownloading && state.version == info.version) return true
        return runCatching {
            ContextCompat.startForegroundService(
                this,
                UpdateDownloadService.startIntent(this, url, info.version, info.apkSize, autoInstall)
            )
        }.isSuccess
    }

    private fun checkForUpdate(dialogBinding: DialogSettingsBinding) {
        UpdatePrefs.clearDismissed(this)
        dialogBinding.updateStatus.setText(R.string.update_idle)
        dialogBinding.btnInstallUpdate.visibility = View.GONE
        executor.execute {
            val check = updateClient.check(BuildConfig.VERSION_NAME)
            mainHandler.post {
                val info = check.info?.takeIf { check.newer }
                pendingUpdate = info
                if (settingsBinding !== dialogBinding) return@post
                val ready = info?.let { updateClient.cachedApk(it) }
                dialogBinding.updateStatus.text = if (info != null && ready != null) {
                    getString(R.string.update_ready_status, info.version)
                } else {
                    Releases.statusText(check.info, BuildConfig.VERSION_NAME, check.error)
                }
                dialogBinding.btnInstallUpdate.visibility = if (info != null) View.VISIBLE else View.GONE
                dialogBinding.btnInstallUpdate.setText(
                    if (ready != null) R.string.update_install_now else R.string.update_install
                )
            }
        }
    }

    /** 내려받기 서비스가 알려 주는 진행 상태를 화면에 반영합니다. */
    private fun onUpdateState(state: UpdateDownloadUi.State) {
        val dialogBinding = settingsBinding
        when (state.phase) {
            UpdateDownloadUi.Phase.DOWNLOADING -> {
                val info = pendingUpdate
                if (dialogBinding != null && (info == null || info.version == state.version)) {
                    dialogBinding.updateStatus.text = getString(
                        R.string.update_background_downloading,
                        state.percent.coerceAtLeast(0)
                    )
                }
            }

            UpdateDownloadUi.Phase.READY -> {
                UpdateNotifications.cancel(this, UpdateNotifications.ID_READY)
                val info = pendingUpdate?.takeIf { it.version == state.version }
                val file = UpdateApkFiles.readyFile(cacheDir, state.version)
                if (info != null && file != null) {
                    if (state.autoInstall) {
                        dialogBinding?.updateStatus?.text = info.name
                        launchInstall(file)
                    } else {
                        promptUpdateReady(info, file)
                    }
                }
                UpdateDownloadUi.idle()
            }

            UpdateDownloadUi.Phase.FAILED -> {
                val message = getString(R.string.update_failed, state.message ?: "")
                if (state.autoInstall) {
                    dialogBinding?.updateStatus?.text = message
                    showAlert(message)
                }
                UpdateDownloadUi.idle()
            }

            UpdateDownloadUi.Phase.IDLE -> Unit
        }
    }

    /** "새 버전(vX.Y.Z)이 준비됐어요" — '나중에'를 누르면 이 버전은 다시 묻지 않습니다. */
    private fun promptUpdateReady(info: Releases.Info, file: File) {
        if (isFinishing || promptedUpdates.contains(info.version)) return
        promptedUpdates.add(info.version)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.update_ready_title, info.version))
            .setMessage(R.string.update_ready_message)
            .setPositiveButton(R.string.update_now) { _, _ -> launchInstall(file) }
            .setNegativeButton(R.string.update_later) { _, _ -> UpdatePrefs.dismiss(this, info.version) }
            .show()
    }

    private fun withNotificationPermission(action: () -> Unit) {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
            return
        }
        afterNotificationAnswer = action
        val launched = runCatching {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }.isSuccess
        if (!launched) {
            afterNotificationAnswer = null
            action()
        }
    }

    private fun apkMissing(info: Releases.Info): Boolean {
        if (info.apkUrl.isNullOrBlank()) {
            toast(getString(R.string.update_failed, "릴리스에 APK 파일이 없습니다"))
            return true
        }
        return false
    }

    private fun launchInstall(file: File) {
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
        downloadExecutor.shutdownNow()
        executor.shutdownNow()
        ocrEngine?.close()
        ocrEngine = null
        stylizer?.close()
        stylizer = null
        inpainter?.let { runCatching { it.close() } }
        inpainter = null
        portraitEnhancer?.let { runCatching { it.close() } }
        portraitEnhancer = null
    }

    // ---------------------------------------------------------------- MaskOverlayView.Listener

    override fun onMaskChanged(hasContent: Boolean) {
        binding.btnApplyMask.alpha = if (hasContent) 1f else 0.45f
    }

    override fun onRegionChanged(rect: RectF?) {
        binding.btnOcrRegionApply.visibility = if (rect != null) View.VISIBLE else View.GONE
    }
}
