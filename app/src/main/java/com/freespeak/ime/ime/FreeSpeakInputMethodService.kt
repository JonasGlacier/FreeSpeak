package com.freespeak.ime.ime

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.animation.ValueAnimator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.doOnPreDraw
import androidx.core.widget.ImageViewCompat
import kotlin.math.roundToInt
import kotlin.math.abs
import com.freespeak.ime.FreeSpeakApplication
import com.freespeak.ime.R
import com.freespeak.ime.audio.AudioRecorder
import com.freespeak.ime.data.RecordInteractionMode
import com.freespeak.ime.data.UserSettings
import com.freespeak.ime.engine.AsrInferenceOptions
import com.freespeak.ime.engine.AsrInputTooLongException
import com.freespeak.ime.engine.EngineRuntimeStatus
import com.freespeak.ime.model.ModelManifest
import com.freespeak.ime.model.optionsFor
import com.freespeak.ime.ui.MainActivity
import com.freespeak.ime.ui.MainTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Pure-voice offline Android InputMethodService.
 * Strictly zero network requests inside the IME service flow — all audio stays in local RAM.
 */
class FreeSpeakInputMethodService : InputMethodService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var audioRecorder: AudioRecorder
    private var clipboardManager: ClipboardManager? = null
    private var knownEmptyPrimaryClip = false
    private var currentSettings = UserSettings()

    // Views
    private var imeRoot: View? = null
    private var quickBarScroll: HorizontalScrollView? = null
    private var quickBarContainer: LinearLayout? = null
    private var quickBarItemViews: List<TextView> = emptyList()
    private var renderedQuickMode: QuickInputMode? = null
    private var bottomRow: View? = null
    private var btnUndo: ImageButton? = null
    private var btnRedo: ImageButton? = null
    private var btnSettings: ImageButton? = null
    private var btnPaste: ImageButton? = null
    private var btnQuickMode: ImageButton? = null
    private var btnTargetIme: ImageButton? = null
    private var btnCancelRecording: ImageButton? = null
    private var btnSpace: TextView? = null
    private var btnBackspace: ImageButton? = null
    private var micAnimator: ValueAnimator? = null
    private var activePalette: ImePanelPalette? = null

    private data class UndoEntry(
        val insertedText: String,
        val replacedText: String = "",
    )

    // Undo / redo of text inserted by speech recognition or clipboard paste
    private val undoStack = ArrayDeque<UndoEntry>()
    private val redoStack = ArrayDeque<UndoEntry>()
    private var lastTextUsesCjk: Boolean? = null
    private val quickBarController = QuickInputBarController()
    private var pendingResetQuickBarScroll = true
    private var tvStatus: TextView? = null
    private var waveformView: VoiceWaveformView? = null
    private var btnMic: ImageButton? = null
    private var btnEnter: TextView? = null
    private var enterKeyCursorGesture: EnterKeyCursorGesture? = null

    private val clipboardChangedListener = ClipboardManager.OnPrimaryClipChangedListener {
        knownEmptyPrimaryClip = false
        updatePanelMode(animate = false)
    }

    // Touch / Recording state
    private var isTapSessionRecording = false
    private var isHoldSessionRecording = false
    private var isSlideCancelArmed = false
    private var touchDownY = 0f
    private var isTranscribingNow = false

    private val holdTriggerRunnable = Runnable {
        if (!isTapSessionRecording && !isHoldSessionRecording && !isTranscribingNow) {
            if (currentSettings.interactionMode != RecordInteractionMode.TAP_ONLY) {
                isHoldSessionRecording = true
                startVoiceCapture(isHoldGesture = true)
            }
        }
    }

    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            performBackspaceOnce()
            mainHandler.postDelayed(this, BACKSPACE_REPEAT_INTERVAL_MS)
        }
    }

    private val app: FreeSpeakApplication
        get() = application as FreeSpeakApplication

    override fun onCreate() {
        super.onCreate()
        audioRecorder = AudioRecorder(this)
        clipboardManager = (getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.also { cm ->
            runCatching { cm.addPrimaryClipChangedListener(clipboardChangedListener) }
        }

        serviceScope.launch {
            app.preferencesRepository.settingsFlow.collect { settings ->
                currentSettings = settings
                applyPanelTheme()
                updateToolbarAndPunctuation()
                if (!isTapSessionRecording && !isHoldSessionRecording && !isTranscribingNow) {
                    tvStatus?.text = defaultIdleHint(settings.interactionMode)
                }
            }
        }

        serviceScope.launch {
            combine(
                audioRecorder.rmsLevel,
                audioRecorder.isSpeechDetected,
            ) { rms, speech -> rms to speech }.collect { (rms, speech) ->
                waveformView?.pushAudioFrame(rms, speech)
            }
        }

        serviceScope.launch {
            app.engineManager.status.collect { status ->
                updateEngineStatusUi(status)
            }
        }

        serviceScope.launch {
            app.modelRepository.models.collect {
                updateToolbarAndPunctuation()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.ime_voice_panel, null)
        imeRoot = view.findViewById(R.id.imeRootContainer)
        quickBarScroll = view.findViewById(R.id.quickBarScroll)
        quickBarContainer = view.findViewById(R.id.quickBarContainer)
        renderedQuickMode = null
        quickBarItemViews = emptyList()
        bottomRow = view.findViewById(R.id.bottomRow)
        btnUndo = view.findViewById(R.id.btnUndo)
        btnRedo = view.findViewById(R.id.btnRedo)
        btnSettings = view.findViewById(R.id.btnOpenSettings)
        btnPaste = view.findViewById(R.id.btnPaste)
        btnQuickMode = view.findViewById(R.id.btnQuickMode)
        btnTargetIme = view.findViewById(R.id.btnTargetIme)
        btnCancelRecording = view.findViewById(R.id.btnCancelRecording)
        btnSpace = view.findViewById(R.id.btnSpace)
        btnBackspace = view.findViewById(R.id.btnBackspace)
        tvStatus = view.findViewById(R.id.tvImeStatus)
        waveformView = view.findViewById(R.id.waveformView)
        btnMic = view.findViewById(R.id.btnMic)
        btnEnter = view.findViewById(R.id.btnEnter)

        btnPaste?.setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            performPasteFromClipboard()
        }

        btnQuickMode?.setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            quickBarController.cycleMode()
            updateToolbarAndPunctuation(scrollToEnd = true)
        }

        val baseBottomPad = view.paddingBottom
        val canvasHeight = view.findViewById<View>(R.id.panelCanvas).layoutParams.height
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            // Navigation bar visibility can change during the IME show animation. Reserve its
            // full space even in those intermediate frames, rather than shrinking the panel.
            val navBottom = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars()).bottom
            val bottomPadding = baseBottomPad + navBottom
            val panelHeight = canvasHeight + v.paddingTop + bottomPadding
            val lp = v.layoutParams
            if (v.paddingBottom != bottomPadding || lp.height != panelHeight) {
                v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, bottomPadding)
                lp.height = panelHeight
                v.layoutParams = lp
                // Insets may arrive during an existing layout pass. Ask the IME frame to
                // measure again on the next turn so the bottom row cannot remain clipped.
                v.post {
                    if (v === imeRoot && v.isAttachedToWindow) {
                        v.requestLayout()
                        v.parent?.requestLayout()
                    }
                }
            }
            insets
        }
        view.doOnAttach { ViewCompat.requestApplyInsets(it) }

        btnUndo?.setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            performUndo()
        }
        btnRedo?.setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            performRedo()
        }
        btnTargetIme?.setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            switchToTargetIme()
        }
        btnCancelRecording?.setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            if (isTapSessionRecording || isHoldSessionRecording) {
                mainHandler.removeCallbacks(holdTriggerRunnable)
                cancelCaptureSession()
            }
        }

        view.findViewById<View>(R.id.btnOpenSettings)?.setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            openMainApp(MainTab.SETTINGS)
        }

        view.findViewById<View>(R.id.btnSpace)?.setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            clearUndoHistory()
            currentInputConnection?.commitText(" ", 1)
        }

        view.findViewById<View>(R.id.btnBackspace)?.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    performBackspaceOnce()
                    mainHandler.removeCallbacks(backspaceRepeatRunnable)
                    mainHandler.postDelayed(backspaceRepeatRunnable, BACKSPACE_INITIAL_DELAY_MS)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    mainHandler.removeCallbacks(backspaceRepeatRunnable)
                    true
                }
                else -> false
            }
        }

        btnEnter?.let { key ->
            enterKeyCursorGesture = EnterKeyCursorGesture(
                touchSlop = ViewConfiguration.get(key.context).scaledTouchSlop.toFloat(),
                stepDistance = 12f * key.resources.displayMetrics.density,
            )
            key.setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                performSmartEnter()
            }
            key.setOnTouchListener { v, event -> handleEnterKeyTouch(v, event) }
        }

        btnMic?.setOnTouchListener { v, event ->
            handleMicTouchEvent(v, event)
        }

        applyPanelTheme()
        pendingResetQuickBarScroll = false
        updateToolbarAndPunctuation(scrollToEnd = true)
        updateEnterKeyLabel(currentInputEditorInfo)
        updatePanelMode(animate = false)
        return view
    }

    private fun currentPalette(): ImePanelPalette {
        return activePalette ?: ImePanelTheme.resolvePalette(this, currentSettings.imeColorScheme)
            .also { activePalette = it }
    }

    private fun applyPanelTheme() {
        val palette = ImePanelTheme.resolvePalette(this, currentSettings.imeColorScheme)
        activePalette = palette
        val density = resources.displayMetrics.density

        imeRoot?.setBackgroundColor(palette.panelBg)
        tvStatus?.setTextColor(palette.statusText)

        quickBarContainer?.dividerDrawable = ImePanelTheme.quickBarDividerDrawable(palette.quickBarDivider, density)
        quickBarItemViews.forEach { tv ->
            tv.background = ImePanelTheme.quickBarItemDrawable(palette.keyRipple, density)
            tv.setTextColor(palette.keyFg)
        }
        btnSpace?.apply {
            background = ImePanelTheme.pillKeyDrawable(palette.keyBg, palette.keyRipple, density)
            setTextColor(palette.keyFg)
        }
        btnEnter?.apply {
            background = ImePanelTheme.pillKeyDrawable(palette.keyBg, palette.keyRipple, density)
            setTextColor(palette.keyFg)
        }
        btnBackspace?.apply {
            background = ImePanelTheme.pillKeyDrawable(palette.keyBg, palette.keyRipple, density)
            ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(palette.keyFg))
        }

        val roundFgTint = ColorStateList.valueOf(palette.roundKeyFg)
        listOfNotNull(btnUndo, btnRedo, btnSettings, btnPaste, btnQuickMode, btnTargetIme, btnCancelRecording).forEach { btn ->
            btn.background = ImePanelTheme.ovalKeyDrawable(palette.roundKeyBg, palette.keyRipple)
            ImageViewCompat.setImageTintList(btn, roundFgTint)
        }

        applyMicStyle(palette)
        applyNavBarIconTint(palette)
    }

    private fun applyMicStyle(palette: ImePanelPalette = currentPalette()) {
        val density = resources.displayMetrics.density
        val bg = if (isSlideCancelArmed) palette.micCancelBg else palette.micBg
        val fg = if (isSlideCancelArmed) palette.micCancelFg else palette.micFg
        btnMic?.apply {
            background = ImePanelTheme.micDrawable(bg, palette.micRipple, density)
            ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(fg))
        }
        waveformView?.setForegroundColor(fg)
    }

    /** Match system nav icons (hide / IME switcher) to actual panel luminance and remove nav scrim. */
    private fun applyNavBarIconTint(palette: ImePanelPalette = currentPalette()) {
        val w = window?.window ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            @Suppress("DEPRECATION")
            w.navigationBarColor = Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            w.isNavigationBarContrastEnforced = false
        }
        val isLightPanel = ColorUtils.calculateLuminance(palette.panelBg) > 0.5
        WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightNavigationBars = isLightPanel
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyPanelTheme()
        updateToolbarAndPunctuation(scrollToEnd = true)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        knownEmptyPrimaryClip = false
        applyPanelTheme()
        updateEnterKeyLabel(info)
        val shouldScrollEnd = pendingResetQuickBarScroll && !restarting
        pendingResetQuickBarScroll = false
        updateToolbarAndPunctuation(scrollToEnd = shouldScrollEnd)
        app.engineManager.onImeShown(
            preferredModelId = currentSettings.selectedModelId,
            numThreads = currentSettings.cpuThreads,
        )
    }

    override fun onWindowShown() {
        super.onWindowShown()
        applyNavBarIconTint()
        updatePanelMode(animate = false)
        // The input view is reused across editors and IME switches; refresh after the window
        // is visible so we do not retain the previous window's inset/measurement state.
        imeRoot?.let { root ->
            root.post {
                if (root === imeRoot && root.isAttachedToWindow) {
                    ViewCompat.requestApplyInsets(root)
                    root.requestLayout()
                    root.parent?.requestLayout()
                }
            }
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        cancelEnterKeyTouch()
        if (!restarting) {
            clearUndoHistory()
            quickBarController.resetPairedStates()
            pendingResetQuickBarScroll = true
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        cancelEnterKeyTouch()
        if (isTapSessionRecording || isHoldSessionRecording) {
            serviceScope.launch {
                audioRecorder.cancel()
                resetMicVisualState()
            }
        }
        app.engineManager.onImeHidden(currentSettings.idleUnloadMinutes)
    }

    override fun onDestroy() {
        runCatching { clipboardManager?.removePrimaryClipChangedListener(clipboardChangedListener) }
        mainHandler.removeCallbacksAndMessages(null)
        audioRecorder.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun handleMicTouchEvent(view: View, event: MotionEvent): Boolean {
        if (isTranscribingNow) return true
        val cancelSlideThresholdPx = 56f * resources.displayMetrics.density

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownY = event.rawY
                isSlideCancelArmed = false
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)

                when (currentSettings.interactionMode) {
                    RecordInteractionMode.HOLD_ONLY -> {
                        isHoldSessionRecording = true
                        startVoiceCapture(isHoldGesture = true)
                    }
                    RecordInteractionMode.TAP_ONLY -> Unit
                    RecordInteractionMode.HYBRID -> {
                        if (!isTapSessionRecording) {
                            mainHandler.removeCallbacks(holdTriggerRunnable)
                            mainHandler.postDelayed(holdTriggerRunnable, HOLD_DETECTION_MS)
                        }
                    }
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (isHoldSessionRecording) {
                    val dy = event.rawY - touchDownY
                    val shouldCancel = dy < -cancelSlideThresholdPx
                    if (shouldCancel != isSlideCancelArmed) {
                        isSlideCancelArmed = shouldCancel
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        if (shouldCancel) {
                            tvStatus?.setText(R.string.status_slide_cancel)
                        } else {
                            tvStatus?.setText(R.string.status_recording_hold)
                        }
                        applyMicStyle()
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                mainHandler.removeCallbacks(holdTriggerRunnable)
                if (isHoldSessionRecording) {
                    val cancelNow = isSlideCancelArmed
                    isHoldSessionRecording = false
                    isSlideCancelArmed = false
                    if (cancelNow) {
                        cancelCaptureSession()
                    } else {
                        finishCaptureAndTranscribe()
                    }
                } else {
                    if (currentSettings.interactionMode == RecordInteractionMode.HOLD_ONLY) {
                        tvStatus?.setText(R.string.status_idle_hold)
                    } else if (isTapSessionRecording) {
                        isTapSessionRecording = false
                        finishCaptureAndTranscribe()
                    } else {
                        isTapSessionRecording = true
                        startVoiceCapture(isHoldGesture = false)
                    }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(holdTriggerRunnable)
                if (isHoldSessionRecording) {
                    isHoldSessionRecording = false
                    isSlideCancelArmed = false
                    cancelCaptureSession()
                }
                return true
            }
        }
        return false
    }

    private fun startVoiceCapture(isHoldGesture: Boolean) {
        if (!hasRecordPermission()) {
            isTapSessionRecording = false
            isHoldSessionRecording = false
            tvStatus?.setText(R.string.status_need_permission)
            openMainApp(MainTab.HOME)
            return
        }

        val installedModels = app.modelRepository.listInstalledManifests()
        if (installedModels.isEmpty()) {
            isTapSessionRecording = false
            isHoldSessionRecording = false
            tvStatus?.setText(R.string.status_need_model)
            openMainApp(MainTab.MODELS)
            return
        }

        val startRes = audioRecorder.start(
            scope = serviceScope,
            vadEnabled = currentSettings.vadFilterEnabled,
            vadThreshold = currentSettings.vadThreshold,
        )
        if (startRes.isFailure) {
            isTapSessionRecording = false
            isHoldSessionRecording = false
            tvStatus?.text = startRes.exceptionOrNull()?.message.orEmpty()
            return
        }

        applyMicStyle()
        waveformView?.setVisualMode(VoiceWaveformView.VisualMode.LISTENING)
        updatePanelMode()
        tvStatus?.setText(
            if (isHoldGesture) R.string.status_recording_hold else R.string.status_recording_tap
        )
    }

    private fun cancelCaptureSession() {
        serviceScope.launch {
            audioRecorder.cancel()
            resetMicVisualState()
        }
    }

    private fun finishCaptureAndTranscribe() {
        serviceScope.launch {
            isTranscribingNow = true
            applyMicStyle()
            waveformView?.setVisualMode(VoiceWaveformView.VisualMode.TRANSCRIBING)
            tvStatus?.setText(R.string.status_transcribing)
            updatePanelMode()

            val audioResult = audioRecorder.stop()
            if (!audioResult.hasVoiceActivity || audioResult.samples.isEmpty()) {
                isTranscribingNow = false
                waveformView?.setVisualMode(VoiceWaveformView.VisualMode.IDLE)
                tvStatus?.setText(R.string.status_no_speech)
                applyMicStyle()
                updatePanelMode()
                return@launch
            }

            val settingsSnapshot = currentSettings
            val model = activeManifest()
            val modelOpts = settingsSnapshot.optionsFor(model)
            val transcribeResult = app.engineManager.transcribe(
                pcm16k = audioResult.samples,
                preferredModelId = model?.id ?: settingsSnapshot.selectedModelId,
                options = AsrInferenceOptions(
                    language = modelOpts.language,
                    numThreads = settingsSnapshot.cpuThreads,
                    chineseOutputMode = settingsSnapshot.chineseOutputMode,
                    targetLanguage = modelOpts.targetLanguage,
                    rumbleFormatting = modelOpts.rumbleFormatting,
                    fluidCleanMode = modelOpts.fluidCleanMode,
                    itnEnabled = settingsSnapshot.itnEnabled,
                    removeFillerWordsEnabled = settingsSnapshot.removeFillerWordsEnabled,
                    preferredLanguages = settingsSnapshot.preferredLanguages,
                )
            )

            isTranscribingNow = false
            waveformView?.setVisualMode(VoiceWaveformView.VisualMode.IDLE)
            applyMicStyle()
            updatePanelMode()

            transcribeResult.fold(
                onSuccess = { res ->
                    val text = res.text.trim()
                    if (text.isNotEmpty()) {
                        lastTextUsesCjk = text.any { it in '\u3000'..'\u9FFF' }
                        updateToolbarAndPunctuation()
                        val commitStr = if (shouldAppendTrailingSpace(text, modelOpts.language)) "$text " else text
                        val ic = currentInputConnection
                        val replaced = ic?.getSelectedText(0)?.toString().orEmpty()
                        ic?.commitText(commitStr, 1)
                        pushUndo(commitStr, replaced)
                        val donePrefix = getString(R.string.status_done_latency, res.inferenceTimeMs)
                        tvStatus?.text = if (res.outputLimited) getString(R.string.status_output_limited)
                            else "$donePrefix · ${defaultIdleHint(currentSettings.interactionMode)}"
                    } else {
                        tvStatus?.setText(if (res.outputLimited) R.string.status_output_limited else R.string.status_no_speech)
                    }
                },
                onFailure = { err ->
                    tvStatus?.text = if (err is AsrInputTooLongException) getString(R.string.status_input_too_long)
                        else err.message.orEmpty()
                }
            )
        }
    }

    private fun shouldAppendTrailingSpace(text: String, asrLang: String): Boolean {
        if (text.isEmpty()) return false
        val lastChar = text.last()
        val isAsciiEnd = lastChar.code in 0x21..0x7E
        val hasCjk = text.any { it.code in 0x3000..0x9FFF || it.code in 0xFF00..0xFFEF }
        return isAsciiEnd && !hasCjk && asrLang !in setOf("zh", "yue", "ja")
    }

    private fun resetMicVisualState() {
        isTapSessionRecording = false
        isHoldSessionRecording = false
        isSlideCancelArmed = false
        isTranscribingNow = false
        applyMicStyle()
        waveformView?.setVisualMode(VoiceWaveformView.VisualMode.IDLE)
        tvStatus?.text = defaultIdleHint(currentSettings.interactionMode)
        updatePanelMode()
    }

    private fun updateEngineStatusUi(status: EngineRuntimeStatus) {
        if (isTapSessionRecording || isHoldSessionRecording) return
        when (status) {
            is EngineRuntimeStatus.Loading -> {
                tvStatus?.text = getString(R.string.status_loading_model, status.modelName)
            }
            is EngineRuntimeStatus.Error -> {
                tvStatus?.text = status.message
            }
            is EngineRuntimeStatus.Ready -> {
                if (!isTranscribingNow) {
                    tvStatus?.text = defaultIdleHint(currentSettings.interactionMode)
                }
            }
            else -> Unit
        }
    }

    private fun updateToolbarAndPunctuation(scrollToEnd: Boolean = false) {
        val useCjkPunct = lastTextUsesCjk
            ?: (resources.configuration.locales[0].language in setOf("zh", "ja"))
        quickBarController.updateUseCjk(useCjkPunct)

        val currentMode = quickBarController.mode
        val palette = currentPalette()
        btnQuickMode?.apply {
            setImageResource(currentMode.nextModeIconRes)
            contentDescription = getString(currentMode.nextModeContentDescRes)
            ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(palette.roundKeyFg))
        }

        val container = quickBarContainer
        if (container != null) {
            val labels = quickBarController.currentLabels()
            if (renderedQuickMode != currentMode || quickBarItemViews.size != labels.size) {
                val density = resources.displayMetrics.density
                val itemWidthPx = (QUICK_BAR_ITEM_WIDTH_DP * density).roundToInt()
                val textSizeSp = if (currentMode == QuickInputMode.EMOJI) 19f else 18f
                val mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

                container.removeAllViews()
                container.dividerDrawable = ImePanelTheme.quickBarDividerDrawable(palette.quickBarDivider, density)

                val views = ArrayList<TextView>(labels.size)
                labels.forEachIndexed { index, label ->
                    val tv = TextView(this).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            itemWidthPx,
                            LinearLayout.LayoutParams.MATCH_PARENT,
                        )
                        gravity = Gravity.CENTER
                        includeFontPadding = false
                        maxLines = 1
                        typeface = mediumTypeface
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
                        setTextColor(palette.keyFg)
                        background = ImePanelTheme.quickBarItemDrawable(palette.keyRipple, density)
                        text = label
                        setOnClickListener { v ->
                            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            clearUndoHistory()
                            val tapResult = quickBarController.onItemTapped(index) ?: return@setOnClickListener
                            currentInputConnection?.commitText(tapResult.committedText, 1)
                            (v as? TextView)?.text = tapResult.updatedLabel
                        }
                    }
                    container.addView(tv)
                    views.add(tv)
                }
                quickBarItemViews = views
                renderedQuickMode = currentMode
            } else {
                quickBarItemViews.forEachIndexed { idx, tv ->
                    tv.text = labels[idx]
                }
            }

            if (scrollToEnd) {
                scrollQuickBarToRightEnd()
            }
        }

        updatePanelMode(animate = false)
    }

    private fun scrollQuickBarToRightEnd() {
        val scrollView = quickBarScroll ?: return
        val container = quickBarContainer ?: return
        if (scrollView.width > 0 && container.width > 0 && !container.isLayoutRequested && !scrollView.isLayoutRequested) {
            scrollView.scrollTo((container.width - scrollView.width).coerceAtLeast(0), 0)
            return
        }
        container.doOnPreDraw {
            if (scrollView === quickBarScroll && container === quickBarContainer) {
                val maxScroll = (container.width - scrollView.width).coerceAtLeast(0)
                scrollView.scrollTo(maxScroll, 0)
            }
        }
        container.invalidate()
    }

    private val isRecordingUi: Boolean
        get() = isTapSessionRecording || isHoldSessionRecording || isTranscribingNow

    private fun hasTargetIme(): Boolean {
        val id = currentSettings.targetImeId
        if (id.isEmpty()) return false
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return false
        return imm.enabledInputMethodList.any { it.id == id }
    }

    private fun hasPasteableClip(): Boolean {
        if (knownEmptyPrimaryClip) return false
        val cm = clipboardManager ?: return false
        return runCatching {
            if (!cm.hasPrimaryClip()) return@runCatching false
            val desc = cm.primaryClipDescription ?: return@runCatching false
            desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
                desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML) ||
                desc.hasMimeType("text/*")
        }.getOrDefault(false)
    }

    /** Shows the idle panel or the focused recording panel, and refreshes conditional buttons. */
    private fun updatePanelMode(animate: Boolean = true) {
        val recording = isRecordingUi
        val idleVis = if (recording) View.GONE else View.VISIBLE
        val undoVisible = !recording && undoStack.isNotEmpty()
        val redoVisible = !recording && redoStack.isNotEmpty()
        val targetImeVisible = !recording && hasTargetIme()
        val quickModeTopDp = if (targetImeVisible) SIDE_COL_MIDDLE_TOP_DP else SIDE_COL_BOTTOM_TOP_DP
        val pasteTopDp = quickModeTopDp - SIDE_COL_STEP_DP
        val redoTopDp = if (undoVisible) SIDE_COL_MIDDLE_TOP_DP - SIDE_COL_STEP_DP else SIDE_COL_MIDDLE_TOP_DP
        val density = resources.displayMetrics.density

        quickBarScroll?.visibility = idleVis
        tvStatus?.visibility = idleVis
        bottomRow?.visibility = idleVis
        btnSettings?.visibility = idleVis
        btnUndo?.visibility = if (undoVisible) View.VISIBLE else View.GONE
        btnRedo?.apply {
            visibility = if (redoVisible) View.VISIBLE else View.GONE
            (layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                val desiredTopPx = (redoTopDp * density).roundToInt()
                if (lp.topMargin != desiredTopPx) {
                    lp.topMargin = desiredTopPx
                    layoutParams = lp
                }
            }
        }
        btnTargetIme?.visibility = if (targetImeVisible) View.VISIBLE else View.GONE
        btnQuickMode?.apply {
            visibility = idleVis
            (layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                val desiredTopPx = (quickModeTopDp * density).roundToInt()
                if (lp.topMargin != desiredTopPx) {
                    lp.topMargin = desiredTopPx
                    layoutParams = lp
                }
            }
        }
        btnPaste?.apply {
            visibility = if (!recording && hasPasteableClip()) View.VISIBLE else View.GONE
            (layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                val desiredTopPx = (pasteTopDp * density).roundToInt()
                if (lp.topMargin != desiredTopPx) {
                    lp.topMargin = desiredTopPx
                    layoutParams = lp
                }
            }
        }
        btnCancelRecording?.visibility =
            if (recording && !isTranscribingNow) View.VISIBLE else View.GONE
        waveformView?.visibility = if (recording) View.VISIBLE else View.GONE
        btnMic?.apply {
            if (recording) setImageDrawable(null) else setImageResource(R.drawable.ic_mic)
        }
        animateMic(if (recording) MIC_CIRCLE_DP else MIC_PILL_DP, animate)
    }

    private fun animateMic(targetDp: Int, animate: Boolean) {
        val mic = btnMic ?: return
        val density = resources.displayMetrics.density
        val lp = mic.layoutParams as? FrameLayout.LayoutParams ?: return
        val targetPx = (targetDp * density).toInt()
        val centerPx = MIC_CENTER_DP * density
        micAnimator?.cancel()
        fun applyHeight(h: Int) {
            lp.height = h
            lp.topMargin = (centerPx - h / 2f).toInt()
            mic.layoutParams = lp
        }
        if (!animate || lp.height == targetPx) {
            applyHeight(targetPx)
            return
        }
        micAnimator = ValueAnimator.ofInt(lp.height, targetPx).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener { applyHeight(it.animatedValue as Int) }
            start()
        }
    }

    private fun performPasteFromClipboard() {
        val ic = currentInputConnection ?: return
        val clip = runCatching { clipboardManager?.primaryClip }.getOrNull()
        if (clip == null || clip.itemCount == 0) {
            knownEmptyPrimaryClip = true
            updatePanelMode(animate = false)
            return
        }
        val rawText = (0 until clip.itemCount)
            .firstNotNullOfOrNull { idx ->
                val item = clip.getItemAt(idx)
                (item?.text?.toString() ?: item?.coerceToText(this)?.toString())
                    ?.takeIf { it.isNotEmpty() }
            }
            .orEmpty()
        val pasteText = rawText.replace("\r\n", "\n").replace('\r', '\n')
        if (pasteText.isEmpty()) {
            knownEmptyPrimaryClip = true
            updatePanelMode(animate = false)
            return
        }
        val replaced = ic.getSelectedText(0)?.toString().orEmpty()
        ic.beginBatchEdit()
        ic.commitText(pasteText, 1)
        ic.endBatchEdit()
        pushUndo(pasteText, replaced)
    }

    private fun pushUndo(insertedText: String, replacedText: String = "") {
        undoStack.addLast(UndoEntry(insertedText = insertedText, replacedText = replacedText))
        while (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        redoStack.clear()
        updatePanelMode(animate = false)
    }

    private fun clearUndoHistory() {
        if (undoStack.isEmpty() && redoStack.isEmpty()) return
        undoStack.clear()
        redoStack.clear()
        updatePanelMode(animate = false)
    }

    private fun performUndo() {
        val entry = undoStack.lastOrNull() ?: return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(entry.insertedText.length, 0)?.toString()
        val matchesInserted = before == entry.insertedText ||
            (before != null && before.length >= 512 && entry.insertedText.endsWith(before))
        if (!matchesInserted || !ic.getSelectedText(0).isNullOrEmpty()) {
            // The cursor moved or the text was edited elsewhere: history is stale.
            clearUndoHistory()
            return
        }
        ic.beginBatchEdit()
        ic.deleteSurroundingText(entry.insertedText.length, 0)
        if (entry.replacedText.isNotEmpty()) {
            ic.commitText(entry.replacedText, 1)
        }
        ic.endBatchEdit()
        undoStack.removeLast()
        redoStack.addLast(entry)
        updatePanelMode(animate = false)
    }

    private fun performRedo() {
        val entry = redoStack.lastOrNull() ?: return
        val ic = currentInputConnection ?: return
        if (entry.replacedText.isNotEmpty()) {
            val before = ic.getTextBeforeCursor(entry.replacedText.length, 0)?.toString()
            if (before != entry.replacedText || !ic.getSelectedText(0).isNullOrEmpty()) {
                clearUndoHistory()
                return
            }
            ic.beginBatchEdit()
            ic.deleteSurroundingText(entry.replacedText.length, 0)
            ic.commitText(entry.insertedText, 1)
            ic.endBatchEdit()
        } else {
            ic.commitText(entry.insertedText, 1)
        }
        redoStack.removeLast()
        undoStack.addLast(entry)
        updatePanelMode(animate = false)
    }

    private fun switchToTargetIme() {
        val id = currentSettings.targetImeId
        if (id.isEmpty()) return
        var ok = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ok = runCatching { switchInputMethod(id) }.isSuccess
        } else {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            val token = window?.window?.attributes?.token
            if (imm != null && token != null) {
                @Suppress("DEPRECATION")
                imm.setInputMethod(token, id)
                ok = true
            }
        }
        if (!ok) showImePicker()
    }

    private fun performBackspaceOnce() {
        clearUndoHistory()
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingTextInCodePoints(1, 0)
        }
    }

    private fun updateEnterKeyLabel(info: EditorInfo?) {
        val action = extractImeAction(info)
        val resId = when (action) {
            EditorInfo.IME_ACTION_SEND -> R.string.ime_key_send
            EditorInfo.IME_ACTION_SEARCH -> R.string.ime_key_search
            EditorInfo.IME_ACTION_GO -> R.string.ime_key_go
            EditorInfo.IME_ACTION_NEXT -> R.string.ime_key_next
            EditorInfo.IME_ACTION_DONE -> R.string.ime_key_done
            else -> R.string.ime_key_return
        }
        btnEnter?.setText(resId)
    }

    private fun handleEnterKeyTouch(view: View, event: MotionEvent): Boolean {
        val gesture = enterKeyCursorGesture ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                gesture.start(event.rawX, event.rawY)
                view.isPressed = true
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                // Check the release coordinates too: a quick flick may have no MOVE event.
                val steps = gesture.move(event.rawX, event.rawY)
                val released = event.actionMasked == MotionEvent.ACTION_UP
                val click = released && gesture.finish()
                view.isPressed = !released && gesture.isPressed
                if (steps != 0) {
                    moveCursor(steps)
                } else if (click) {
                    view.performClick()
                }
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> cancelEnterKeyTouch()
        }
        return true
    }

    private fun cancelEnterKeyTouch() {
        enterKeyCursorGesture?.cancel()
        btnEnter?.isPressed = false
    }

    private fun moveCursor(steps: Int) {
        // Undo entries are relative to the cursor, so they are stale after navigation.
        clearUndoHistory()
        val keyCode = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(abs(steps)) { sendDownUpKeyEvents(keyCode) }
    }

    private fun performSmartEnter() {
        clearUndoHistory()
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo
        val action = extractImeAction(info)
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            if (!ic.performEditorAction(action)) {
                ic.commitText("\n", 1)
            }
        } else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }

    private fun extractImeAction(info: EditorInfo?): Int {
        if (info == null) return EditorInfo.IME_ACTION_NONE
        val noEnterAction = (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (noEnterAction) return EditorInfo.IME_ACTION_NONE
        return info.imeOptions and EditorInfo.IME_MASK_ACTION
    }

    private fun activeManifest(): ModelManifest? {
        val installed = app.modelRepository.listInstalledManifests()
        return installed.find { it.id == currentSettings.selectedModelId } ?: installed.firstOrNull()
    }

    private fun showImePicker() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showInputMethodPicker()
    }

    private fun openMainApp(tab: MainTab) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_TAB, tab.name)
        }
        startActivity(intent)
    }

    private fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun defaultIdleHint(mode: RecordInteractionMode): String {
        return when (mode) {
            RecordInteractionMode.HYBRID -> getString(R.string.status_idle_hybrid)
            RecordInteractionMode.TAP_ONLY -> getString(R.string.status_idle_tap)
            RecordInteractionMode.HOLD_ONLY -> getString(R.string.status_idle_hold)
        }
    }

    companion object {
        private const val HOLD_DETECTION_MS = 240L
        private const val BACKSPACE_INITIAL_DELAY_MS = 380L
        private const val BACKSPACE_REPEAT_INTERVAL_MS = 55L
        private const val MAX_UNDO = 30
        private const val MIC_PILL_DP = 68
        private const val MIC_CIRCLE_DP = 164
        private const val MIC_CENTER_DP = 104f
        private const val QUICK_BAR_ITEM_WIDTH_DP = 38f
        private const val SIDE_COL_MIDDLE_TOP_DP = 116f
        private const val SIDE_COL_BOTTOM_TOP_DP = 160f
        private const val SIDE_COL_STEP_DP = 44f
    }
}
