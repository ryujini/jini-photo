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
import com.ryujini.jiniphoto.engine.net.AndroidNetworkGate
import com.ryujini.jiniphoto.engine.net.NetworkGate
import com.ryujini.jiniphoto.engine.net.NetworkSettings
import com.ryujini.jiniphoto.image.BitmapLoader
import com.ryujini.jiniphoto.image.ImageSaver
import com.ryujini.jiniphoto.mask.MaskOverlayView
import com.ryujini.jiniphoto.ocr.TextOcr
import com.ryujini.jiniphoto.retouch.DetailSlider
import com.ryujini.jiniphoto.retouch.IdPhotoSpec
import com.ryujini.jiniphoto.retouch.PreviewTiming
import com.ryujini.jiniphoto.retouch.RetouchJobUi
import com.ryujini.jiniphoto.retouch.RetouchNotifications
import com.ryujini.jiniphoto.retouch.RetouchPreset
import com.ryujini.jiniphoto.retouch.RetouchPreviewer
import com.ryujini.jiniphoto.retouch.RetouchQuality
import com.ryujini.jiniphoto.retouch.RetouchService
import com.ryujini.jiniphoto.retouch.RetouchSettings
import com.ryujini.jiniphoto.retouch.RetouchStore
import com.ryujini.jiniphoto.retouch.withSpec
import com.ryujini.jiniphoto.update.Releases
import com.ryujini.jiniphoto.update.UpdateApkFiles
import com.ryujini.jiniphoto.update.UpdateClient
import com.ryujini.jiniphoto.update.UpdateDownloadService
import com.ryujini.jiniphoto.update.UpdateDownloadUi
import com.ryujini.jiniphoto.update.UpdateNotifications
import com.ryujini.jiniphoto.update.UpdatePrefs
import java.io.File
import java.util.concurrent.Executors

/** 앱의 두 가지 기능. */
enum class EditMode { NONE, RETOUCH, OCR }

class MainActivity : AppCompatActivity(), MaskOverlayView.Listener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var updateClient: UpdateClient
    private lateinit var networkGate: NetworkGate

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
    private val retouchStateListener: (RetouchJobUi.State) -> Unit = { state -> onRetouchState(state) }

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var mode: EditMode = EditMode.NONE
    private var regionSelecting = false
    private var busy = false
    private var ocrEngine: TextOcr? = null

    /** 스튜디오 보정 품질(빠른 보정 / 고퀄리티). */
    internal var retouchQuality: RetouchQuality = RetouchQuality.HQ
        private set

    /** 지금 적용할 보정 수치. */
    internal var retouchSettings: RetouchSettings = RetouchPreset.STUDIO_PORTRAIT.settings
        private set

    /** 지금 눌려 있는 프리셋. '상세 조절'은 null. */
    internal var selectedPreset: RetouchPreset? = RetouchPreset.STUDIO_PORTRAIT
        private set

    /** 증명·여권 프리셋에서 고른 규격. */
    internal var idSpec: IdPhotoSpec = IdPhotoSpec.ID_CARD
        private set

    /** 상세 조절 시트가 펼쳐져 있는지. */
    internal var detailOpen: Boolean = false
        private set

    /** 슬라이더를 프로그램으로 채우는 중인지(그때는 값을 되돌려 쓰지 않음). */
    private var fillingDetail = false

    /** 이미 화면에 올린 보정 결과 파일(같은 결과를 두 번 올리지 않음). */
    private var appliedRetouchPath: String? = null

    /** 상세 조절 슬라이더의 실시간 미리보기 계산기(사진마다 하나). */
    private var previewer: RetouchPreviewer? = null
    private val previewHandler = Handler(Looper.getMainLooper())
    private var previewDebounceRunnable: Runnable? = null
    private var previewSettleRunnable: Runnable? = null

    /** 마지막에 화면에 올린 미리보기가 고해상도였는지. */
    internal var fullPreviewApplied: Boolean = false
        private set

    /** 그 고해상도 미리보기가 어떤 수치로 만들어졌는지. */
    private var fullPreviewSettings: RetouchSettings? = null

    /** 미리보기 저장을 기다리는 중인지(고해상도 결과가 나오면 바로 저장). */
    private var saveAfterPreview = false

    private val presetButtons: List<Pair<Int, RetouchPreset>> by lazy {
        listOf(
            R.id.btnPresetIdPhoto to RetouchPreset.ID_PHOTO,
            R.id.btnPresetStudio to RetouchPreset.STUDIO_PORTRAIT,
            R.id.btnPresetFullBody to RetouchPreset.FULL_BODY,
            R.id.btnPresetSelfie to RetouchPreset.BEAUTY_SELFIE,
            R.id.btnPresetSkin to RetouchPreset.SKIN_ONLY
        )
    }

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
        binding.maskView.listener = this
        // 영역 지정 좌표는 사진 보기 화면(확대·이동 반영)이 계산합니다.
        binding.maskView.mapper = binding.photoView
        binding.maskView.gestureTarget = binding.photoView

        setupClicks()
        setupDetailSliders()
        updateUiForMode()

        UpdateNotifications.ensureChannels(this)
        RetouchNotifications.ensureChannel(this)
        startAutoUpdateCheck()
        handleRetouchIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleRetouchIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        UpdateDownloadUi.appVisible = true
        UpdateDownloadUi.addListener(updateStateListener)
        RetouchJobUi.appVisible = true
        RetouchJobUi.addListener(retouchStateListener)
        // 서비스가 도중에 죽었는데 화면이 계속 잠겨 있지 않도록 확인합니다.
        if (RetouchJobUi.state.phase == RetouchJobUi.Phase.RUNNING && !RetouchService.isRunning()) {
            busy = false
            hideProgress()
            RetouchJobUi.idle()
        } else {
            // 앱을 닫아 둔 사이에 끝난 보정이 있으면 이어서 올립니다.
            onRetouchState(RetouchJobUi.state)
        }
    }

    override fun onStop() {
        UpdateDownloadUi.appVisible = false
        UpdateDownloadUi.removeListener(updateStateListener)
        RetouchJobUi.appVisible = false
        RetouchJobUi.removeListener(retouchStateListener)
        super.onStop()
    }

    // ---------------------------------------------------------------- UI 설정

    private fun setupClicks() {
        binding.btnPickHeader.setOnClickListener { pickPhoto.launch("image/*") }
        binding.btnPickEmpty.setOnClickListener { pickPhoto.launch("image/*") }
        binding.btnSettings.setOnClickListener { showSettingsDialog() }

        binding.modeCardRetouch.setOnClickListener { selectMode(EditMode.RETOUCH) }
        binding.modeCardOcr.setOnClickListener { selectMode(EditMode.OCR) }

        binding.btnUndo.setOnClickListener { undoEdit() }
        binding.btnCompare.setOnTouchListener { view, event -> handleCompareTouch(view, event) }
        binding.btnSave.setOnClickListener { requestSave() }
        binding.btnShare.setOnClickListener { shareImage() }

        binding.btnQualityFast.setOnClickListener { selectQuality(RetouchQuality.FAST) }
        binding.btnQualityHq.setOnClickListener { selectQuality(RetouchQuality.HQ) }
        presetButtons.forEach { (id, preset) ->
            binding.root.findViewById<View>(id).setOnClickListener { selectPreset(preset) }
        }
        binding.btnPresetDetail.setOnClickListener { openDetail() }
        binding.btnDetailClose.setOnClickListener { closeDetail() }
        binding.btnApplyDetail.setOnClickListener {
            closeDetail()
            ensureFullQuality()
        }
        binding.btnSpecIdCard.setOnClickListener { selectIdSpec(IdPhotoSpec.ID_CARD) }
        binding.btnSpecPassport.setOnClickListener { selectIdSpec(IdPhotoSpec.PASSPORT) }

        binding.btnOcrAll.setOnClickListener { runOcrAll() }
        binding.btnOcrRegion.setOnClickListener { toggleRegionSelection() }
        binding.btnOcrRegionApply.setOnClickListener { runOcrRegion() }
    }

    /** 상세 조절 슬라이더 7개. 손가락이 움직이는 동안 바로 수치가 바뀌고, 사진에도 곷 반영됩니다. */
    private fun setupDetailSliders() {
        val sliders = listOf(
            binding.seekJaw, binding.seekCheek, binding.seekChin, binding.seekBody,
            binding.seekBlemish, binding.seekTone, binding.seekTexture
        )
        for (slider in sliders) {
            slider.max = DetailSlider.MAX
            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    // 슬라이더를 채워 넣는 중에는 값을 되돌려 쓰지 않습니다.
                    if (!fillingDetail && detailOpen) {
                        applyDetailSliders()
                        // '적용'을 누르지 않아도 사진에 바로 반영합니다.
                        schedulePreview()
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    if (!fillingDetail && detailOpen) schedulePreview()
                }
            })
        }
    }

    private fun updateModeCards() {
        binding.modeCardRetouch.setBackgroundResource(
            if (mode == EditMode.RETOUCH) R.drawable.bg_mode_selected else R.drawable.bg_mode
        )
        binding.modeCardOcr.setBackgroundResource(
            if (mode == EditMode.OCR) R.drawable.bg_mode_selected else R.drawable.bg_mode
        )
    }

    private fun updateUiForMode() {
        val hasPhoto = session.current != null

        binding.emptyState.visibility = if (hasPhoto) View.GONE else View.VISIBLE
        binding.photoView.visibility = if (hasPhoto) View.VISIBLE else View.INVISIBLE

        binding.retouchPanel.visibility =
            if (hasPhoto && mode == EditMode.RETOUCH) View.VISIBLE else View.GONE
        binding.ocrPanel.visibility =
            if (hasPhoto && mode == EditMode.OCR) View.VISIBLE else View.GONE

        val overlayNeeded = hasPhoto && regionSelecting
        binding.maskView.visibility = if (overlayNeeded) View.VISIBLE else View.GONE
        binding.maskView.mode =
            if (regionSelecting) MaskOverlayView.Mode.REGION else MaskOverlayView.Mode.NONE
        // 영역을 그리는 동안에는 사진이 따라 움직이지 않게 합니다.
        binding.photoView.panEnabled = !regionSelecting

        updateModeCards()
        updateRetouchPanel()
        updateSaveUi()

        when {
            mode == EditMode.RETOUCH -> setStatus(getString(R.string.notice_retouch))
            regionSelecting -> setStatus(getString(R.string.notice_ocr_region))
            else -> setStatus(if (session.dirty) getString(R.string.notice_unsaved) else null)
        }
    }

    /** 보정 패널: 품질 토글 · 프리셋 5종 + 상세 조절 · (증명·여권일 때) 규격. */
    private fun updateRetouchPanel() {
        binding.btnQualityFast.setBackgroundResource(
            if (retouchQuality == RetouchQuality.FAST) R.drawable.bg_mode_selected else R.drawable.bg_chip
        )
        binding.btnQualityHq.setBackgroundResource(
            if (retouchQuality == RetouchQuality.HQ) R.drawable.bg_mode_selected else R.drawable.bg_chip
        )
        binding.retouchHint.text = if (retouchQuality == RetouchQuality.HQ) {
            getString(R.string.retouch_hint_hq)
        } else {
            getString(R.string.retouch_hint_fast)
        }

        presetButtons.forEach { (id, preset) ->
            val view = binding.root.findViewById<View>(id)
            view.setBackgroundResource(
                if (!detailOpen && selectedPreset == preset) R.drawable.bg_mode_selected else R.drawable.bg_chip
            )
        }
        binding.btnPresetDetail.setBackgroundResource(
            if (detailOpen) R.drawable.bg_mode_selected else R.drawable.bg_chip
        )

        val idSpecVisible = !detailOpen && selectedPreset == RetouchPreset.ID_PHOTO
        binding.idSpecRow.visibility = if (idSpecVisible) View.VISIBLE else View.GONE
        if (idSpecVisible) {
            val cardSelected = idSpec == IdPhotoSpec.ID_CARD
            binding.btnSpecIdCard.setBackgroundResource(
                if (cardSelected) R.drawable.bg_mode_selected else R.drawable.bg_chip
            )
            binding.btnSpecPassport.setBackgroundResource(
                if (!cardSelected) R.drawable.bg_mode_selected else R.drawable.bg_chip
            )
        }

        // 상세 조절은 화면 아래에 겹쳐 띄워 사진 크기를 줄이지 않습니다.
        binding.detailSheet.visibility = if (detailOpen) View.VISIBLE else View.GONE
        binding.detailScroll.visibility = if (detailOpen) View.VISIBLE else View.GONE
    }

    private fun selectQuality(quality: RetouchQuality) {
        retouchQuality = quality
        updateRetouchPanel()
        if (retouchQuality == RetouchQuality.FAST) {
            toast(getString(R.string.retouch_fast_notice))
        }
    }

    /** 프리셋을 고르면 그 수치로 바로 보정합니다. (테스트에서도 부릅니다) */
    internal fun selectPreset(preset: RetouchPreset) {
        if (busy) return
        if (session.base == null) {
            toast(getString(R.string.need_photo))
            return
        }
        var settings = preset.settings
        if (settings.idPhoto) {
            // 증명·여권은 규격 크롭과 배경 정리가 필요해서 항상 고퀄리티로 처리합니다.
            settings = settings.withSpec(idSpec)
            if (retouchQuality != RetouchQuality.HQ) retouchQuality = RetouchQuality.HQ
        }
        retouchSettings = settings
        selectedPreset = preset
        detailOpen = false
        updateRetouchPanel()
        runRetouch()
    }

    /** 증명·여권 규격을 바꾸면 그 규격으로 다시 보정합니다. */
    internal fun selectIdSpec(spec: IdPhotoSpec) {
        if (idSpec == spec && retouchSettings.idPhoto) return
        idSpec = spec
        retouchSettings = retouchSettings.withSpec(spec)
        updateRetouchPanel()
        if (!busy && session.base != null) runRetouch()
    }

    /** '상세 조절' — 지금 수치에서 시작하는 슬라이더를 펼칩니다. */
    internal fun openDetail() {
        if (session.current == null) {
            toast(getString(R.string.need_photo))
            return
        }
        selectedPreset = null
        detailOpen = true
        fillDetailSliders(retouchSettings)
        updateRetouchPanel()
        setStatus(getString(R.string.notice_detail))
    }

    internal fun closeDetail() {
        cancelPendingPreview()
        detailOpen = false
        updateRetouchPanel()
        updateUiForMode()
        // 끄는 동안 만든 빠른 미리보기가 남아 있으면, 닫을 때 고해상도로 한 번 더 그립니다.
        if (session.previewing && !fullPreviewApplied && previewer != null && !busy) {
            requestPreview(full = true)
        }
    }

    /**
     * 슬라이더 값이 바뀌면 부릅니다.
     *
     * - [PreviewTiming.DEBOUNCE_MS] 뒤에 작은 사본으로 바로 사진에 반영하고,
     * - [PreviewTiming.SETTLE_MS] 동안 손이 멈추면 고해상도(2048px)로 다시 계산해 바꿉니다.
     */
    private fun schedulePreview() {
        if (busy || Build.FINGERPRINT.contains("robolectric", ignoreCase = true)) return
        if (session.base == null) return
        previewDebounceRunnable?.let { previewHandler.removeCallbacks(it) }
        previewSettleRunnable?.let { previewHandler.removeCallbacks(it) }
        val fast = Runnable { requestPreview(full = false) }
        val settle = Runnable { requestPreview(full = true) }
        previewDebounceRunnable = fast
        previewSettleRunnable = settle
        previewHandler.postDelayed(fast, PreviewTiming.DEBOUNCE_MS)
        previewHandler.postDelayed(settle, PreviewTiming.SETTLE_MS)
    }

    private fun requestPreview(full: Boolean) {
        if (Build.FINGERPRINT.contains("robolectric", ignoreCase = true)) return
        val base = session.base ?: return
        val settings = retouchSettings
        val engine = previewer ?: RetouchPreviewer(
            context = this,
            onResult = { bitmap, applied, isFull -> onPreviewResult(bitmap, applied, isFull) }
        ).also { previewer = it }
        engine.setSource(base)
        engine.request(settings, full)
        if (full) setStatus(getString(R.string.preview_rendering))
    }

    /** 미리보기가 완성되면 사진에 올립니다(되돌리기 기록에는 쌓지 않음). */
    private fun onPreviewResult(bitmap: Bitmap, settings: RetouchSettings, full: Boolean): Boolean {
        // 다른 사진을 불러와 계산기를 닫았거나, 값이 또 바뀌었으면 올리지 않습니다.
        if (previewer?.isActive() != true) return false
        if (settings != retouchSettings) return false
        if (busy) return false
        session.preview(bitmap)
        fullPreviewApplied = full
        fullPreviewSettings = if (full) settings else null
        refreshPhoto(keepZoom = true)
        updateSaveUi()
        if (full) {
            setStatus(getString(R.string.preview_done))
            if (saveAfterPreview) {
                saveAfterPreview = false
                saveToGallery()
            }
        }
        return true
    }

    private fun cancelPendingPreview() {
        previewDebounceRunnable?.let { previewHandler.removeCallbacks(it) }
        previewSettleRunnable?.let { previewHandler.removeCallbacks(it) }
        previewDebounceRunnable = null
        previewSettleRunnable = null
    }

    private fun resetPreview() {
        cancelPendingPreview()
        runCatching { previewer?.close() }
        previewer = null
        fullPreviewApplied = false
        fullPreviewSettings = null
        saveAfterPreview = false
    }

    /** 상세 조절을 멈췄을 때 화면에 보이는 사진이 정말 고해상도 결과인지 확인합니다. */
    private fun ensureFullQuality() {
        if (fullPreviewApplied && fullPreviewSettings == retouchSettings) return
        if (previewer?.isWorking() == true) return
        if (session.previewing) setStatus(getString(R.string.preview_wait))
        runRetouch()
    }

    private fun fillDetailSliders(settings: RetouchSettings) {
        val blemish = DetailSlider.blemish(settings.fineMix, settings.broadMix)
        fillingDetail = true
        binding.seekJaw.progress = DetailSlider.jawProgress(settings.jawSlimStrength)
        binding.seekCheek.progress = DetailSlider.cheekProgress(settings.cheekSlimStrength)
        binding.seekChin.progress = DetailSlider.chinProgress(settings.chinLengthOffset)
        binding.seekBody.progress = DetailSlider.bodyProgress(settings.bodySlimStrength)
        binding.seekBlemish.progress = DetailSlider.blemishProgress(blemish)
        binding.seekTone.progress = DetailSlider.toneProgress(settings.skinTone)
        binding.seekTexture.progress = DetailSlider.textureProgress(settings.highFreqTextureGain)
        fillingDetail = false
        updateDetailValues()
    }

    private fun applyDetailSliders() {
        retouchSettings = DetailSlider.apply(
            base = retouchSettings,
            jawProgress = binding.seekJaw.progress,
            cheekProgress = binding.seekCheek.progress,
            chinProgress = binding.seekChin.progress,
            bodyProgress = binding.seekBody.progress,
            blemishProgress = binding.seekBlemish.progress,
            toneProgress = binding.seekTone.progress,
            textureProgress = binding.seekTexture.progress
        )
        updateDetailValues()
    }

    private fun updateDetailValues() {
        binding.valueJaw.text = getString(R.string.detail_value_percent, retouchSettings.jawSlimStrength * 100f)
        binding.valueCheek.text = getString(R.string.detail_value_percent, retouchSettings.cheekSlimStrength * 100f)
        binding.valueChin.text = getString(R.string.detail_value_percent, retouchSettings.chinLengthOffset * 100f)
        binding.valueBody.text = getString(R.string.detail_value_percent, retouchSettings.bodySlimStrength * 100f)
        binding.valueBlemish.text = getString(
            R.string.detail_value_percent,
            DetailSlider.blemish(retouchSettings.fineMix, retouchSettings.broadMix) * 100f
        )
        binding.valueTone.text = getString(R.string.detail_value_percent, retouchSettings.skinTone * 100f)
        binding.valueTexture.text = getString(R.string.detail_value_percent, retouchSettings.highFreqTextureGain * 100f)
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
        appliedRetouchPath = null
        resetPreview()
        binding.maskView.reset()
        binding.photoView.resetZoom()
        refreshPhoto()
        updateUiForMode()
        setStatus(getString(R.string.zoom_hint))
    }

    /**
     * 화면에 지금 사진을 올립니다.
     *
     * [keepZoom] 이 true 면 확대·이동해 둔 상태를 그대로 둡니다. (원본 비교·미리보기 갱신)
     * 사진을 새로 불러올 때만 배율을 처음으로 돌립니다.
     */
    private fun refreshPhoto(keepZoom: Boolean = false) {
        val image = session.current
        if (keepZoom) {
            binding.photoView.setImageBitmapKeepingZoom(image)
        } else {
            binding.photoView.setImageBitmap(image)
        }
    }

    // ---------------------------------------------------------------- 모드 선택

    /**
     * 모드 탭을 눌렀을 때.
     *
     * 요구사항 v1.1.1-2: 저장하지 않은 편집이 있는데 **다른 탭**으로 옮기면
     * 그 편집을 버리고 원본(마지막으로 저장한 사진)으로 되돌립니다.
     *
     * 글자 추출 탭에서는 사진 위 끌기가 곧 '영역 지정'이 되도록 바로 켜 둡니다.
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
        regionSelecting = selected == EditMode.OCR
        binding.maskView.reset()
        updateUiForMode()
    }

    // ---------------------------------------------------------------- 스튜디오 인물 보정

    /**
     * 지금 수치·품질로 보정합니다.
     *
     * - **항상 원본 사진([EditSession.base])에서 새로 처리합니다.** 프리셋을 바꿔도
     *   이전 보정 결과 위에 겹쳐 쌓이지 않습니다.
     * - 처리는 [RetouchService](포그라운드 서비스)가 맡아서, 다른 앱을 보거나 화면을 잠가도
     *   계속되고 끝나면 알림으로 알려 줍니다.
     */
    internal fun runRetouch() {
        if (busy || RetouchService.isRunning()) {
            if (RetouchService.isRunning()) toast(getString(R.string.retouch_already_running))
            return
        }
        // Robolectric 단위 테스트에서는 MediaPipe·서비스를 띄우지 않습니다.
        if (Build.FINGERPRINT.contains("robolectric", ignoreCase = true)) return
        val source = session.base ?: run {
            toast(getString(R.string.need_photo))
            return
        }
        withNotificationPermission { startBackgroundRetouch(source) }
    }

    private fun startBackgroundRetouch(source: Bitmap) {
        val settings = retouchSettings
        val quality = retouchQuality
        val original = session.current !== session.base
        busy = true
        showProgress(getString(R.string.working_studio_retouch))
        setStatus(getString(R.string.retouch_running))
        executor.execute {
            val file = RetouchStore.sourceFile(cacheDir)
            val written = RetouchStore.write(source, file)
            mainHandler.post {
                if (!written) {
                    busy = false
                    hideProgress()
                    showAlert(getString(R.string.error_generic, getString(R.string.retouch_failed_save)))
                    return@post
                }
                val started = runCatching {
                    ContextCompat.startForegroundService(
                        this,
                        RetouchService.startIntent(this, file.absolutePath, settings, quality)
                    )
                }.isSuccess
                if (!started) {
                    busy = false
                    hideProgress()
                    showAlert(getString(R.string.error_generic, "보정 서비스를 시작하지 못했어요"))
                }
            }
        }
        if (original) {
            // 원본에서 새로 시작한다는 것을 상태줄로도 알려 줍니다.
            setStatus(getString(R.string.retouch_from_original))
        }
    }

    /** 편집 결과를 화면과 세션에 반영합니다. (테스트에서도 부릅니다) */
    internal fun applyEditedImage(
        bitmap: Bitmap,
        message: String = getString(R.string.done_edit),
        keepZoom: Boolean = false
    ) {
        session.applyEdit(bitmap)
        fullPreviewApplied = false
        fullPreviewSettings = null
        regionSelecting = false
        binding.maskView.reset()
        refreshPhoto(keepZoom = keepZoom)
        updateUiForMode()
        setStatus(message)
        toast(message)
    }

    /** 백그라운드 보정 결과를 화면에 올립니다(앱 안·알림 양쪽에서 부릅니다). */
    private fun applyRetouchResult(resultPath: String, sourcePath: String, summary: String) {
        if (appliedRetouchPath == resultPath) return
        appliedRetouchPath = resultPath
        val needsBase = session.base == null
        executor.execute {
            val bitmap = RetouchStore.read(File(resultPath))
            val base = if (needsBase && sourcePath.isNotBlank()) {
                RetouchStore.read(File(sourcePath))
            } else {
                null
            }
            mainHandler.post {
                busy = false
                hideProgress()
                if (bitmap == null) {
                    toast(getString(R.string.retouch_result_missing))
                    return@post
                }
                if (session.base == null) {
                    if (base == null) {
                        toast(getString(R.string.retouch_need_photo_again))
                        return@post
                    }
                    // 앱을 닫아 둔 사이에 끝난 결과: 원본을 다시 올린 뒤 결과를 얹습니다.
                    applyLoadedPhoto(base)
                    mode = EditMode.RETOUCH
                    updateUiForMode()
                }
                applyEditedImage(
                    bitmap,
                    summary.ifBlank { getString(R.string.done_edit) },
                    keepZoom = true
                )
            }
        }
    }

    private fun onRetouchState(state: RetouchJobUi.State) {
        when (state.phase) {
            RetouchJobUi.Phase.RUNNING -> {
                busy = true
                showProgress(state.message.ifBlank { getString(R.string.working_studio_retouch) })
            }

            RetouchJobUi.Phase.DONE -> {
                busy = false
                hideProgress()
                RetouchNotifications.cancel(this, RetouchNotifications.ID_DONE)
                val path = state.resultPath
                if (path != null) {
                    applyRetouchResult(path, state.sourcePath, state.summary)
                }
                RetouchJobUi.idle()
            }

            RetouchJobUi.Phase.FAILED -> {
                busy = false
                hideProgress()
                RetouchNotifications.cancel(this, RetouchNotifications.ID_FAILED)
                showAlert(state.error ?: getString(R.string.error_on_device))
                RetouchJobUi.idle()
            }

            RetouchJobUi.Phase.IDLE -> Unit
        }
    }

    private fun handleRetouchIntent(intent: Intent?) {
        val result = intent?.getStringExtra(RetouchStore.EXTRA_RESULT) ?: return
        val source = intent.getStringExtra(RetouchStore.EXTRA_SOURCE).orEmpty()
        intent.removeExtra(RetouchStore.EXTRA_RESULT)
        val summary = RetouchJobUi.state.summary
        applyRetouchResult(result, source, summary)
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
                    // 확대해 둔 배율·위치를 그대로 둔 체 원본으로 바꿉니다.
                    binding.photoView.setImageBitmapKeepingZoom(original)
                    setStatus(getString(R.string.original_label))
                }
                true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                view.isPressed = false
                refreshPhoto(keepZoom = true)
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
        // 화면에 빠른 미리보기가 걸려 있으면, 고해상도로 한 번 더 만든 뒤 저장합니다.
        if (session.previewing && !fullPreviewApplied && previewer != null) {
            saveAfterPreview = true
            requestPreview(full = true)
            toast(getString(R.string.preview_before_save))
            return
        }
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
        mode = EditMode.OCR
        binding.maskView.clearRegion()
        updateUiForMode()
    }

    private fun runOcrAll() {
        val image = session.current ?: return
        runOcrOn(image)
    }

    private fun runOcrRegion() {
        val image = session.current ?: return
        // overlay 가 사진 픽셀 좌표로 영역을 들고 있습니다(확대·이동해도 정확).
        val rect = binding.maskView.regionPixels()
        if (rect == null) {
            toast(getString(R.string.error_no_region))
            return
        }
        val cropped = BitmapLoader.crop(image, rect)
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

    private fun showSettingsDialog() {
        val dialogBinding = DialogSettingsBinding.inflate(layoutInflater)
        settingsBinding = dialogBinding

        val allowed = NetworkSettings.isAllowed(this)
        dialogBinding.switchNetwork.isChecked = allowed
        dialogBinding.networkHint.setText(if (allowed) R.string.network_on else R.string.network_off)
        applyNetworkUi(dialogBinding, allowed)

        dialogBinding.switchNetwork.setOnCheckedChangeListener { _, checked ->
            NetworkSettings.setAllowed(this, checked)
            dialogBinding.networkHint.setText(if (checked) R.string.network_on else R.string.network_off)
            applyNetworkUi(dialogBinding, checked)
            if (!checked) {
                stopUpdateDownload()
                dialogBinding.updateStatus.setText(R.string.network_off_hint)
            }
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

    /** 외부 인터넷 연결이 꺼져 있으면 업데이트 버튼을 흐리게 하고 누를 수 없게 합니다. */
    private fun applyNetworkUi(dialogBinding: DialogSettingsBinding, allowed: Boolean) {
        dialogBinding.btnCheckUpdate.isEnabled = allowed
        dialogBinding.btnCheckUpdate.alpha = if (allowed) 1f else 0.4f
        dialogBinding.btnInstallUpdate.alpha = if (allowed) 1f else 0.4f
        if (!allowed) dialogBinding.btnInstallUpdate.visibility = View.GONE
    }

    private fun stopUpdateDownload() {
        UpdateDownloadService.cancel(this)
        UpdateDownloadUi.idle()
        UpdateNotifications.cancel(this, UpdateNotifications.ID_PROGRESS)
        UpdateNotifications.cancel(this, UpdateNotifications.ID_READY)
    }

    // ---------------------------------------------------------------- 업데이트

    /** 앱을 열 때 조용한 확인. 새 버전이 있으면 와이파이에서 미리 받아 둡니다. */
    private fun startAutoUpdateCheck() {
        if (autoUpdateChecked) return
        autoUpdateChecked = true
        // '외부 인터넷 연결 허용'이 꺼져 있으면 아무것도 요청하지 않습니다.
        if (!NetworkSettings.isAllowed(this)) return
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
        if (!NetworkSettings.isAllowed(this)) return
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
        if (!NetworkSettings.isAllowed(this)) {
            dialogBinding.updateStatus.setText(R.string.network_off_hint)
            return
        }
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
        if (!NetworkSettings.isAllowed(this)) {
            if (autoInstall) toast(getString(R.string.network_off_hint))
            return false
        }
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
        if (!NetworkSettings.isAllowed(this)) {
            dialogBinding.updateStatus.setText(R.string.network_off_update)
            return
        }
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
                dialogBinding.btnInstallUpdate.visibility =
                    if (info != null && NetworkSettings.isAllowed(this)) View.VISIBLE else View.GONE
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
        if (detailOpen) {
            closeDetail()
            return
        }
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
        resetPreview()
        previewHandler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        ocrEngine?.close()
        ocrEngine = null
    }

    // ---------------------------------------------------------------- MaskOverlayView.Listener

    override fun onRegionChanged(rect: RectF?) {
        binding.btnOcrRegionApply.visibility = if (rect != null) View.VISIBLE else View.GONE
    }
}
