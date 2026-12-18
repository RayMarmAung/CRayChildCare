package com.cray.childcare.child.service

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.cray.childcare.shared.model.LockWallpaper
import com.cray.childcare.shared.model.MathDifficulty
import com.cray.childcare.shared.model.MathQuizGenerator
import com.cray.childcare.shared.model.MockingStyle
import com.cray.childcare.shared.model.ReviewSheet
import com.cray.childcare.shared.ui.AnswerMatcher
import com.cray.childcare.shared.ui.MockingSoundPlayer
import com.cray.childcare.shared.ui.UnicodeFonts
import com.cray.childcare.shared.ui.VoiceRecorderHelper
import com.cray.childcare.shared.ui.PdfSheetHelper
import kotlin.math.PI
import kotlin.math.sin

/**
 * Displays an un-dismissible full-screen animated Mocking Face overlay over all other apps
 * when a child's screen time is up, bedtime starts, or parent triggers remote lockdown.
 */
class LockdownOverlayManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var audioFocusRequest: AudioFocusRequest? = null
    private var overlayView: View? = null
    private var warningBannerView: View? = null
    private var bannerAutoDismissRunnable: Runnable? = null
    private var activeVoiceRecorder: VoiceRecorderHelper? = null
    private var faceView: AnimatedMockingFaceView? = null
    private var wallpaperView: AnimatedWallpaperView? = null
    private var messageTextView: TextView? = null
    private var countdownRunnable: Runnable? = null
    private var currentStyle: MockingStyle = MockingStyle.TONGUE_OUT
    private var currentPlaySound: Boolean = true

    @Volatile
    var isShowing: Boolean = false
        private set

    /**
     * Shows a friendly non-blocking floating warning banner at the top of the screen
     * (e.g., 15 minutes, 5 minutes, or 1 minute before lockdown) for 8 seconds.
     */
    fun showWarningBanner(childName: String, minutesLeft: Int) {
        if (!Settings.canDrawOverlays(context)) return
        dismissWarningBanner()

        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#EE5B4FE8"))
            cornerRadius = dp(24).toFloat()
        }

        val banner = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }

        val label = TextView(context).apply {
            text = "⏰ Hey $childName! $minutesLeft min of screen time left!"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
        }
        banner.addView(label)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(48)
        }

        try {
            applyUnicodeFont(banner)
            windowManager.addView(banner, params)
            warningBannerView = banner
            mainHandler.postDelayed({ dismissWarningBanner() }, 8000L)
        } catch (_: Exception) {
        }
    }

    /**
     * Shows a cheerful floating "Mom / Dad is Calling!" banner at the top of the tablet
     * over YouTube or games while playing Mom/Dad's real voice or spoken message,
     * with a big kid-friendly "🎤 Talk Back" button so she can reply right away!
     */
    fun showVoiceCallBanner(
        senderName: String,
        caption: String,
        onSendVoiceReply: ((String) -> Unit)? = null
    ) {
        if (!Settings.canDrawOverlays(context)) return
        dismissWarningBanner()

        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#F5E91E63"))
            cornerRadius = dp(24).toFloat()
        }

        val banner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = bg
            setPadding(dp(20), dp(14), dp(20), dp(14))
        }

        val title = TextView(context).apply {
            text = "📞 $senderName is Calling!"
            setTextColor(Color.parseColor("#FFF59D"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        banner.addView(title)

        if (caption.isNotBlank()) {
            val body = TextView(context).apply {
                text = caption
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(8))
            }
            banner.addView(body)
        }

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        if (onSendVoiceReply != null) {
            var isRecordingReply = false
            var autoStopRunnable: Runnable? = null

            val talkBtnBg = GradientDrawable().apply {
                setColor(Color.parseColor("#4CAF50"))
                cornerRadius = dp(20).toFloat()
            }
            val talkBtn = Button(context).apply {
                text = "🎤 Talk Back"
                isAllCaps = false
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT_BOLD
                background = talkBtnBg
                setPadding(dp(18), dp(6), dp(18), dp(6))
            }

            fun finishAndSendReply() {
                autoStopRunnable?.let { mainHandler.removeCallbacks(it) }
                autoStopRunnable = null
                if (!isRecordingReply) return
                isRecordingReply = false
                val b64 = activeVoiceRecorder?.stopAndEncodeBase64().orEmpty()
                activeVoiceRecorder = null
                if (b64.isNotBlank()) {
                    talkBtnBg.setColor(Color.parseColor("#00897B"))
                    talkBtn.text = "✅ Sent to $senderName!"
                    talkBtn.isEnabled = false
                    onSendVoiceReply(b64)
                    val doneRun = Runnable { dismissWarningBanner() }
                    bannerAutoDismissRunnable = doneRun
                    mainHandler.postDelayed(doneRun, 2200L)
                } else {
                    talkBtnBg.setColor(Color.parseColor("#4CAF50"))
                    talkBtn.text = "🎤 Try Again (Hold longer)"
                }
            }

            talkBtn.setOnClickListener {
                if (!isRecordingReply) {
                    val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                        context,
                        android.Manifest.permission.RECORD_AUDIO
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (!hasMic) {
                        talkBtn.text = "⚠️ Enable Mic in Setup"
                        return@setOnClickListener
                    }
                    bannerAutoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
                    val rec = VoiceRecorderHelper()
                    if (rec.startRecording()) {
                        activeVoiceRecorder = rec
                        isRecordingReply = true
                        talkBtnBg.setColor(Color.parseColor("#D50000"))
                        talkBtn.text = "🔴 Recording... Tap to Send!"
                        val stopRun = Runnable { finishAndSendReply() }
                        autoStopRunnable = stopRun
                        mainHandler.postDelayed(stopRun, 10_000L)
                    } else {
                        talkBtn.text = "⚠️ Mic busy — try again"
                    }
                } else {
                    finishAndSendReply()
                }
            }
            btnRow.addView(talkBtn)
        }

        val closeBtnBg = GradientDrawable().apply {
            setColor(Color.parseColor("#44000000"))
            cornerRadius = dp(20).toFloat()
        }
        val closeBtn = Button(context).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            background = closeBtnBg
            setPadding(dp(14), dp(6), dp(14), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(10)
            }
            setOnClickListener { dismissWarningBanner() }
        }
        btnRow.addView(closeBtn)
        banner.addView(btnRow)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(42)
        }

        try {
            applyUnicodeFont(banner)
            windowManager.addView(banner, params)
            warningBannerView = banner
            val dismissRun = Runnable { dismissWarningBanner() }
            bannerAutoDismissRunnable = dismissRun
            mainHandler.postDelayed(dismissRun, 20_000L)
        } catch (_: Exception) {
        }
    }

    fun dismissWarningBanner() {
        bannerAutoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        bannerAutoDismissRunnable = null
        activeVoiceRecorder?.cancel()
        activeVoiceRecorder = null
        warningBannerView?.let { v ->
            try {
                windowManager.removeView(v)
            } catch (_: Exception) {
            }
        }
        warningBannerView = null
    }

    fun show(
        childName: String,
        reasonTitle: String,
        message: String,
        style: MockingStyle,
        wallpaper: LockWallpaper = LockWallpaper.PINK_CHICKS,
        playSound: Boolean,
        expectedPin: String,
        isTestPreview: Boolean = false,
        countdownUntilMs: Long = 0L,
        onCountdownFinished: () -> Unit = {},
        mathRewardMinutes: Int = 0,
        mathDifficulty: MathDifficulty = MathDifficulty.MEDIUM,
        showMathQuizOption: Boolean = true,
        reviewSheet: ReviewSheet? = null,
        onMathRewardSolved: (solvedEquation: String) -> Unit = {},
        allowedPackages: List<String> = emptyList(),
        onLaunchAllowedApp: (String) -> Unit = {},
        onRequestMoreTime: ((minutes: Int, reason: String) -> Unit)? = null,
        onParentUnlocked: () -> Unit
    ) {
        if (!Settings.canDrawOverlays(context)) return
        if (isShowing) {
            return
        }

        val isDarkBg = wallpaper == LockWallpaper.NIGHT_GALAXY
        val primaryTextColor = if (isDarkBg) Color.WHITE else Color.parseColor("#4A148C")
        val badgeTextColor = if (isDarkBg) Color.parseColor("#FFD54F") else Color.parseColor("#AD1457")
        val msgCardColor = if (isDarkBg) Color.parseColor("#44000000") else Color.parseColor("#CCFFFFFF")
        val msgTextColor = if (isDarkBg) Color.parseColor("#FFF59D") else Color.parseColor("#880E4F")

        val container = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
        }

        val bgView = AnimatedWallpaperView(context, wallpaper).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        wallpaperView = bgView
        container.addView(bgView)

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(28), dp(20), dp(28))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }
        scroll.addView(root)
        container.addView(scroll)

        val badge = TextView(context).apply {
            text = reasonTitle.uppercase()
            setTextColor(badgeTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        root.addView(badge)

        val animatedFace = AnimatedMockingFaceView(context, style).apply {
            layoutParams = LinearLayout.LayoutParams(dp(210), dp(185)).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
            }
            setOnClickListener {
                triggerBoingPop()
                if (playSound) MockingSoundPlayer.playFunnyTaunt(style)
            }
        }
        faceView = animatedFace
        root.addView(animatedFace)

        val titleView = TextView(context).apply {
            text = if (childName.isNotBlank()) "Hey $childName! ${style.emoji}" else "Time's Up! ${style.emoji}"
            setTextColor(primaryTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        root.addView(titleView)

        val msgBg = GradientDrawable().apply {
            setColor(msgCardColor)
            cornerRadius = dp(16).toFloat()
        }
        val msgView = TextView(context).apply {
            text = message.ifBlank { "Haha! Time's up! Go play outside!" }
            setTextColor(msgTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = msgBg
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(14)
            }
        }
        messageTextView = msgView
        currentStyle = style
        currentPlaySound = playSound
        root.addView(msgView)

        // Optional live countdown timer pill (used for Healthy Short Break Time!)
        if (countdownUntilMs > System.currentTimeMillis()) {
            val timerBg = GradientDrawable().apply {
                setColor(Color.parseColor("#EE2E7D32"))
                cornerRadius = dp(20).toFloat()
            }
            val timerView = TextView(context).apply {
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = timerBg
                setPadding(dp(18), dp(8), dp(18), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(12)
                }
            }
            root.addView(timerView)

            val tick = object : Runnable {
                override fun run() {
                    val remMs = countdownUntilMs - System.currentTimeMillis()
                    if (remMs <= 0L) {
                        dismiss()
                        onCountdownFinished()
                        return
                    }
                    val totalSec = (remMs / 1000L).coerceAtLeast(0L)
                    val mins = totalSec / 60L
                    val secs = totalSec % 60L
                    timerView.text = String.format("⏱️ Break ends in %02d:%02d", mins, secs)
                    mainHandler.postDelayed(this, 1000L)
                }
            }
            countdownRunnable = tick
            mainHandler.post(tick)
        }

        // Inline Built-in Numeric PIN Pad (no Android system keyboard -> zero Xiaomi flicker!)
        val pinContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }

        val enteredPin = StringBuilder()
        val pinDisplayBg = GradientDrawable().apply {
            setColor(if (isDarkBg) Color.parseColor("#66000000") else Color.parseColor("#EEFFFFFF"))
            cornerRadius = dp(12).toFloat()
        }
        val pinDisplay = TextView(context).apply {
            text = "Enter Parent PIN"
            setTextColor(primaryTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pinDisplayBg
            setPadding(dp(16), dp(8), dp(16), dp(8))
            layoutParams = LinearLayout.LayoutParams(dp(220), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        pinContainer.addView(pinDisplay)

        fun refreshPinDisplay() {
            pinDisplay.text = if (enteredPin.isEmpty()) "Enter Parent PIN" else "● ".repeat(enteredPin.length).trim()
        }

        val keypadRows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("⌫", "0", "✓")
        )
        for (rowKeys in keypadRows) {
            val rowLayout = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(6)
                }
            }
            for (key in rowKeys) {
                val keyBtn = Button(context).apply {
                    text = key
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                    setBackgroundColor(
                        when (key) {
                            "✓" -> Color.parseColor("#2E7D32")
                            "⌫" -> Color.parseColor("#C62828")
                            else -> if (isDarkBg) Color.parseColor("#44FFFFFF") else Color.parseColor("#CC6A1B9A")
                        }
                    )
                    layoutParams = LinearLayout.LayoutParams(dp(68), dp(46)).apply {
                        leftMargin = dp(4)
                        rightMargin = dp(4)
                    }
                    setOnClickListener {
                        when (key) {
                            "⌫" -> {
                                if (enteredPin.isNotEmpty()) {
                                    enteredPin.deleteCharAt(enteredPin.length - 1)
                                    refreshPinDisplay()
                                }
                            }
                            "✓" -> {
                                if (enteredPin.toString() == expectedPin) {
                                    dismiss()
                                    onParentUnlocked()
                                } else {
                                    enteredPin.clear()
                                    refreshPinDisplay()
                                    Toast.makeText(context, "Wrong Parent PIN!", Toast.LENGTH_SHORT).show()
                                    if (playSound) MockingSoundPlayer.playFunnyTaunt(style)
                                }
                            }
                            else -> {
                                if (enteredPin.length < 6) {
                                    enteredPin.append(key)
                                    refreshPinDisplay()
                                    // Auto-unlock immediately when exact PIN length matches!
                                    if (enteredPin.toString() == expectedPin) {
                                        dismiss()
                                        onParentUnlocked()
                                    }
                                }
                            }
                        }
                    }
                }
                rowLayout.addView(keyBtn)
            }
            pinContainer.addView(rowLayout)
        }

        // Optional Math Quiz Reward (1x/day bonus 5-30 min when Time's Up — 3 age-suitable questions!)
        if (mathRewardMinutes > 0 && showMathQuizOption) {
            val puzzles = MathQuizGenerator.generatePuzzles(mathDifficulty, 3)
            var currentIndex = 0
            val solvedList = mutableListOf<String>()

            val quizContainer = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                visibility = View.GONE
                val cardBg = GradientDrawable().apply {
                    setColor(if (isDarkBg) Color.parseColor("#DD2A1B5E") else Color.parseColor("#F5FFF8E1"))
                    cornerRadius = dp(18).toFloat()
                    setStroke(dp(2), Color.parseColor("#FFB300"))
                }
                background = cardBg
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(12)
                }
            }

            val progressTv = TextView(context).apply {
                setTextColor(if (isDarkBg) Color.parseColor("#B3E5FC") else Color.parseColor("#6A1B9A"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dp(4), 0, dp(4), dp(4))
            }
            quizContainer.addView(progressTv)

            val questionTv = TextView(context).apply {
                setTextColor(if (isDarkBg) Color.parseColor("#FFD54F") else Color.parseColor("#E65100"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }
            quizContainer.addView(questionTv)

            val answerBuilder = StringBuilder()
            val answerTv = TextView(context).apply {
                text = "Tap your answer below"
                setTextColor(primaryTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(6), dp(8), dp(8))
            }
            quizContainer.addView(answerTv)

            fun renderCurrentQuestion(feedback: String? = null) {
                val (pText, _) = puzzles[currentIndex]
                val dots = (0 until puzzles.size).joinToString(" ") { idx ->
                    when {
                        idx < currentIndex -> "✅"
                        idx == currentIndex -> "🔵"
                        else -> "⚪"
                    }
                }
                progressTv.text = "$dots  Question ${currentIndex + 1} of ${puzzles.size} • ${mathDifficulty.displayName} (${mathDifficulty.ageRange})"
                questionTv.text = "🧮 $pText = ?"
                answerTv.text = feedback ?: if (answerBuilder.isEmpty()) "Tap your answer below" else "$pText = $answerBuilder"
            }

            fun refreshAnswer() {
                val (pText, _) = puzzles[currentIndex]
                answerTv.text = if (answerBuilder.isEmpty()) "Tap your answer below" else "$pText = $answerBuilder"
            }

            renderCurrentQuestion()

            val quizRows = listOf(
                listOf("1", "2", "3", "4", "5"),
                listOf("6", "7", "8", "9", "0"),
                listOf("⌫ Clear", "✓ Check Answer!")
            )
            for (row in quizRows) {
                val rLayout = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(5) }
                }
                for (k in row) {
                    val isAction = k.length > 1
                    val b = Button(context).apply {
                        text = k
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isAction) 15f else 17f)
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.WHITE)
                        setBackgroundColor(
                            when {
                                k.startsWith("✓") -> Color.parseColor("#2E7D32")
                                k.startsWith("⌫") -> Color.parseColor("#E65100")
                                else -> Color.parseColor("#FF8F00")
                            }
                        )
                        layoutParams = LinearLayout.LayoutParams(
                            if (isAction) 0 else dp(52),
                            dp(44),
                            if (isAction) 1f else 0f
                        ).apply {
                            leftMargin = dp(3)
                            rightMargin = dp(3)
                        }
                        setOnClickListener {
                            when {
                                k.startsWith("⌫") -> {
                                    if (answerBuilder.isNotEmpty()) {
                                        answerBuilder.deleteCharAt(answerBuilder.length - 1)
                                        refreshAnswer()
                                    }
                                }
                                k.startsWith("✓") -> {
                                    val (pText, correctAns) = puzzles[currentIndex]
                                    val typed = answerBuilder.toString().toIntOrNull()
                                    if (typed == correctAns) {
                                        solvedList.add("$pText = $correctAns")
                                        answerBuilder.clear()
                                        if (currentIndex + 1 < puzzles.size) {
                                            currentIndex++
                                            renderCurrentQuestion("✅ Nice! Now Question ${currentIndex + 1} of ${puzzles.size}!")
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "🎉 All ${puzzles.size} solved! +${mathRewardMinutes} min reward unlocked!",
                                                Toast.LENGTH_LONG
                                            ).show()
                                            dismiss()
                                            onMathRewardSolved(solvedList.joinToString(", "))
                                        }
                                    } else {
                                        answerBuilder.clear()
                                        answerTv.text = "Oops! Try again — you can do it! 💪"
                                    }
                                }
                                else -> {
                                    if (answerBuilder.length < 4) {
                                        answerBuilder.append(k)
                                        refreshAnswer()
                                    }
                                }
                            }
                        }
                    }
                    rLayout.addView(b)
                }
                quizContainer.addView(rLayout)
            }

            val mathRewardBtn = Button(context).apply {
                text = "🧮 Solve 3 Math Questions for +${mathRewardMinutes}m Bonus!"
                setBackgroundColor(Color.parseColor("#FF8F00"))
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(dp(270), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(10)
                }
                setOnClickListener {
                    quizContainer.visibility = if (quizContainer.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                }
            }
            root.addView(mathRewardBtn)
            root.addView(quizContainer)
        }

        // Optional Class Review Sheet (PDF) Reward (1x/day bonus 5-30 min when Time's Up!)
        if (mathRewardMinutes > 0 && reviewSheet != null && reviewSheet.isReady()) {
            val sheetBmp = PdfSheetHelper.decodeBase64ToBitmap(reviewSheet.pageImageBase64)
            if (sheetBmp != null) {
                val sheetContainer = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    visibility = View.GONE
                    val cardBg = GradientDrawable().apply {
                        setColor(Color.WHITE)
                        cornerRadius = dp(18).toFloat()
                        setStroke(dp(2), Color.parseColor("#1976D2"))
                    }
                    background = cardBg
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = dp(12)
                    }
                }

                val sheetTitle = TextView(context).apply {
                    text = "📚 ${reviewSheet.title} (${reviewSheet.answerKey.size} Questions)"
                    setTextColor(Color.parseColor("#0D47A1"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, dp(8))
                }
                sheetContainer.addView(sheetTitle)

                val sheetImg = ImageView(context).apply {
                    setImageBitmap(sheetBmp)
                    adjustViewBounds = true
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = dp(10)
                    }
                }
                sheetContainer.addView(sheetImg)

                val answers = MutableList(reviewSheet.answerKey.size) { "" }
                var activeQIdx = 0

                val statusTv = TextView(context).apply {
                    setTextColor(Color.parseColor("#1B5E20"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(4), dp(4), dp(4), dp(6))
                }
                sheetContainer.addView(statusTv)

                val qButtonsRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                }
                val qButtons = mutableListOf<Button>()

                fun refreshSheetUi() {
                    val summary = answers.mapIndexed { i, a ->
                        val mark = if (i == activeQIdx) "▶" else ""
                        "${mark}Q${i + 1}: ${a.ifBlank { "_" }}"
                    }.joinToString("  |  ")
                    statusTv.text = summary
                    qButtons.forEachIndexed { i, btn ->
                        btn.setBackgroundColor(
                            if (i == activeQIdx) Color.parseColor("#1976D2")
                            else if (answers[i].isNotBlank()) Color.parseColor("#2E7D32")
                            else Color.parseColor("#757575")
                        )
                    }
                }

                for (i in reviewSheet.answerKey.indices) {
                    val qb = Button(context).apply {
                        text = "Q${i + 1}"
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                            leftMargin = dp(2)
                            rightMargin = dp(2)
                        }
                        setOnClickListener {
                            activeQIdx = i
                            refreshSheetUi()
                        }
                    }
                    qButtons.add(qb)
                    qButtonsRow.addView(qb)
                }
                sheetContainer.addView(qButtonsRow)

                // Auto-pick best built-in touch keypad: MCQ, Numbers, or Full QWERTY (words/phrases/sentences!)
                val isMcq = reviewSheet.answerKey.all {
                    it.trim().uppercase() in setOf("A", "B", "C", "D", "E", "T", "F", "TRUE", "FALSE")
                }
                val isNumeric = !isMcq && reviewSheet.answerKey.all {
                    it.trim().all { ch -> ch.isDigit() || ch == '.' || ch == '-' }
                }
                val keyRows = when {
                    isMcq -> listOf(
                        listOf("A", "B", "C", "D"),
                        listOf("T", "F", "⌫ Clear", "✓ Check!")
                    )
                    isNumeric -> listOf(
                        listOf("1", "2", "3", "4", "5"),
                        listOf("6", "7", "8", "9", "0"),
                        listOf("⌫", "✓ Check Review Sheet!")
                    )
                    else -> listOf(
                        listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"),
                        listOf("A", "S", "D", "F", "G", "H", "J", "K", "L"),
                        listOf("Z", "X", "C", "V", "B", "N", "M", "⌫"),
                        listOf("SPACE", "Clear", "✓ Check!")
                    )
                }

                for (row in keyRows) {
                    val rLay = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(4) }
                    }
                    for (key in row) {
                        val b = Button(context).apply {
                            text = if (key == "SPACE") "␣ Space" else key
                            setTextColor(Color.WHITE)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (row.size >= 8) 12f else 14f)
                            typeface = Typeface.DEFAULT_BOLD
                            setPadding(dp(2), 0, dp(2), 0)
                            setBackgroundColor(
                                when {
                                    key.startsWith("✓") -> Color.parseColor("#2E7D32")
                                    key.startsWith("⌫") || key == "Clear" -> Color.parseColor("#E65100")
                                    key == "SPACE" -> Color.parseColor("#455A64")
                                    else -> Color.parseColor("#1976D2")
                                }
                            )
                            val weight = when (key) {
                                "SPACE" -> 2f
                                "✓ Check!" -> 1.6f
                                else -> 1f
                            }
                            layoutParams = LinearLayout.LayoutParams(0, dp(40), weight).apply {
                                leftMargin = dp(1)
                                rightMargin = dp(1)
                            }
                            setOnClickListener {
                                when {
                                    key == "Clear" || key == "⌫ Clear" -> {
                                        answers[activeQIdx] = ""
                                        refreshSheetUi()
                                    }
                                    key == "⌫" -> {
                                        if (answers[activeQIdx].isNotEmpty()) {
                                            answers[activeQIdx] = answers[activeQIdx].dropLast(1)
                                            refreshSheetUi()
                                        }
                                    }
                                    key == "SPACE" -> {
                                        if (answers[activeQIdx].length < 60) {
                                            answers[activeQIdx] = answers[activeQIdx] + " "
                                            refreshSheetUi()
                                        }
                                    }
                                    key.startsWith("✓") -> {
                                        val unanswered = answers.indices.filter { answers[it].isBlank() }
                                        if (unanswered.isNotEmpty()) {
                                            statusTv.text = "Please try answering ${unanswered.joinToString(", ") { "Q${it + 1}" }} first! 💪"
                                            return@setOnClickListener
                                        }
                                        var rightCount = 0
                                        val corrections = mutableListOf<String>()
                                        reviewSheet.answerKey.forEachIndexed { idx, expected ->
                                            if (AnswerMatcher.isAnswerCorrect(answers[idx], expected)) {
                                                rightCount++
                                            } else {
                                                corrections.add("Q${idx + 1}: $expected")
                                            }
                                        }
                                        if (rightCount == reviewSheet.answerKey.size) {
                                            Toast.makeText(
                                                context,
                                                "🎉 Perfect $rightCount/${reviewSheet.answerKey.size}! +${mathRewardMinutes}m unlocked!",
                                                Toast.LENGTH_LONG
                                            ).show()
                                            dismiss()
                                            onMathRewardSolved("Class Review Sheet: ${reviewSheet.title} ($rightCount/${reviewSheet.answerKey.size})")
                                        } else {
                                            // Show correct answers for 8 seconds so she learns, then auto-extend time & unlock!
                                            isEnabled = false
                                            statusTv.setTextColor(Color.parseColor("#0D47A1"))
                                            statusTv.text = "👍 Good try! ($rightCount/${reviewSheet.answerKey.size} right)\n" +
                                                "Correct answers:\n" + corrections.joinToString("\n") +
                                                "\n\n🎁 Unlocking +${mathRewardMinutes}m in 8 seconds..."
                                            mainHandler.postDelayed({
                                                if (isShowing) {
                                                    Toast.makeText(
                                                        context,
                                                        "🎁 Good effort! +${mathRewardMinutes}m reward unlocked!",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                    dismiss()
                                                    onMathRewardSolved("Class Review Sheet: ${reviewSheet.title} ($rightCount/${reviewSheet.answerKey.size})")
                                                }
                                            }, 8000L)
                                        }
                                    }
                                    else -> {
                                        answers[activeQIdx] = if (isMcq) key
                                        else (answers[activeQIdx] + key.lowercase()).take(60)
                                        if (isMcq && activeQIdx < answers.lastIndex) activeQIdx++
                                        refreshSheetUi()
                                    }
                                }
                            }
                        }
                        rLay.addView(b)
                    }
                    sheetContainer.addView(rLay)
                }
                refreshSheetUi()

                val sheetBtn = Button(context).apply {
                    text = "📚 Do Class Review Sheet for +${mathRewardMinutes}m!"
                    setBackgroundColor(Color.parseColor("#1976D2"))
                    setTextColor(Color.WHITE)
                    typeface = Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(dp(270), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(10)
                    }
                    setOnClickListener {
                        sheetContainer.visibility = if (sheetContainer.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                    }
                }
                root.addView(sheetBtn)
                root.addView(sheetContainer)
            }
        }

        val emergencyBtn = Button(context).apply {
            text = "📞 Emergency Call / Dialer"
            setBackgroundColor(Color.parseColor("#2E7D32"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dp(230), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
            setOnClickListener {
                // Temporarily hide overlay visually while dialing, but KEEP isDeviceLocked = true
                // so pressing Back/Home immediately re-shows the Mocking Face lock screen!
                dismissForTemporaryAllowedApp()
                try {
                    val dialIntent = Intent(Intent.ACTION_DIAL).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(dialIntent)
                } catch (_: Exception) {
                }
                onLaunchAllowedApp("emergency_dialer")
            }
        }
        root.addView(emergencyBtn)

        if (allowedPackages.isNotEmpty()) {
            val allowedBtn = Button(context).apply {
                val firstPkg = allowedPackages.first()
                val appLabel = runCatching {
                    val ai = context.packageManager.getApplicationInfo(firstPkg, 0)
                    context.packageManager.getApplicationLabel(ai).toString()
                }.getOrDefault(firstPkg.substringAfterLast('.'))
                text = "📚 Open Allowed: $appLabel"
                setBackgroundColor(Color.parseColor("#1976D2"))
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(dp(230), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(10)
                }
                setOnClickListener {
                    val launch = context.packageManager.getLaunchIntentForPackage(firstPkg)
                    if (launch != null) {
                        dismissForTemporaryAllowedApp()
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launch)
                        onLaunchAllowedApp(firstPkg)
                    }
                }
            }
            root.addView(allowedBtn)
        }

        // Child "Ask Mom/Dad for More Time" quick request button (1-tap approve/deny on Admin)
        if (onRequestMoreTime != null && !isTestPreview) {
            var requestSent = false
            val reqBox = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                visibility = View.GONE
                val bg = GradientDrawable().apply {
                    setColor(if (isDarkBg) Color.parseColor("#DD1E2A4A") else Color.parseColor("#F5E3F2FD"))
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(2), Color.parseColor("#1976D2"))
                }
                background = bg
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(260), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                }
            }
            val askBtn = Button(context).apply {
                text = "🙋 Ask Mom/Dad for More Time"
                setBackgroundColor(Color.parseColor("#00897B"))
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(dp(240), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                }
                setOnClickListener {
                    if (!requestSent) {
                        reqBox.visibility = if (reqBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                    }
                }
            }
            val options = listOf(
                Triple(10, "Finishing homework 📚", "+10m • Finishing homework 📚"),
                Triple(10, "5 min left in video 🎬", "+10m • 5 min left in video 🎬"),
                Triple(15, "Please! One more game 🙏", "+15m • Please! 🙏")
            )
            options.forEach { (mins, reason, label) ->
                val optBtn = Button(context).apply {
                    text = label
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setBackgroundColor(Color.parseColor("#1976D2"))
                    setTextColor(Color.WHITE)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(4) }
                    setOnClickListener {
                        requestSent = true
                        reqBox.visibility = View.GONE
                        askBtn.text = "⏳ Asked Mom & Dad (+${mins}m)!"
                        askBtn.isEnabled = false
                        onRequestMoreTime(mins, reason)
                    }
                }
                reqBox.addView(optBtn)
            }
            root.addView(askBtn)
            root.addView(reqBox)
        }

        val unlockToggleBtn = Button(context).apply {
            text = if (isTestPreview) "Close Test Preview" else "Parent Unlock"
            setBackgroundColor(if (isDarkBg) Color.parseColor("#55FFFFFF") else Color.parseColor("#CC7B1FA2"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dp(220), LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnClickListener {
                if (isTestPreview) {
                    dismiss()
                    onParentUnlocked()
                } else {
                    pinContainer.visibility = if (pinContainer.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                }
            }
        }
        root.addView(unlockToggleBtn)
        root.addView(pinContainer)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.OPAQUE
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        }

        try {
            // 1. Immediately pause YouTube / TikTok / games by grabbing exclusive audio focus
            //    and sending the foreground media app to the Home screen behind the lock!
            pauseBackgroundMediaAndGoHome(isTestPreview)

            applyUnicodeFont(container)
            windowManager.addView(container, params)
            overlayView = container
            isShowing = true
            ChildLockAccessibilityService.isDeviceLocked = true
            bgView.startAnimation()
            animatedFace.startAnimation()
            if (playSound) {
                MockingSoundPlayer.playFunnyTaunt(style)
            }
        } catch (_: Exception) {
            isShowing = false
        }
    }

    private fun applyUnicodeFont(view: View) {
        when (view) {
            is TextView -> {
                val isBold = view.typeface?.isBold == true
                view.typeface = if (isBold) UnicodeFonts.bold(context) else UnicodeFonts.regular(context)
                view.includeFontPadding = true
                view.setLineSpacing(0f, 1.22f)
            }
            is ViewGroup -> {
                for (i in 0 until view.childCount) {
                    applyUnicodeFont(view.getChildAt(i))
                }
            }
        }
    }

    /**
     * Live-updates the displayed text on an already-visible lock screen when the parent
     * sends a new message from CRayAdmin.
     */
    fun updateMessage(newMessage: String) {
        if (!isShowing) return
        val clean = newMessage.trim()
        if (clean.isBlank()) return
        mainHandler.post {
            val tv = messageTextView ?: return@post
            if (tv.text?.toString() != clean) {
                tv.text = clean
                faceView?.triggerBoingPop()
                if (currentPlaySound) {
                    MockingSoundPlayer.playFunnyTaunt(currentStyle)
                }
            }
        }
    }

    /**
     * Hides the visual overlay while the child is inside Emergency Dialer or an Allowed Study App,
     * while keeping ChildLockAccessibilityService.isDeviceLocked = true so pressing Back/Home
     * immediately brings the Mocking Face lock screen right back!
     */
    fun dismissForTemporaryAllowedApp() {
        countdownRunnable?.let { mainHandler.removeCallbacks(it) }
        countdownRunnable = null
        faceView?.stopAnimation()
        faceView = null
        wallpaperView?.stopAnimation()
        wallpaperView = null
        messageTextView = null
        overlayView?.let { view ->
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null
        isShowing = false
        // Intentionally KEEP ChildLockAccessibilityService.isDeviceLocked = true!
    }

    private fun pauseBackgroundMediaAndGoHome(isTestPreview: Boolean) {
        try {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { }
                .build()
            audioFocusRequest = req
            audioManager.requestAudioFocus(req)
        } catch (_: Exception) {
        }

        if (!isTestPreview) {
            try {
                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(homeIntent)
            } catch (_: Exception) {
            }
        }
    }

    private fun releaseAudioFocus() {
        try {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } catch (_: Exception) {
        }
        audioFocusRequest = null
    }

    fun dismiss() {
        countdownRunnable?.let { mainHandler.removeCallbacks(it) }
        countdownRunnable = null
        releaseAudioFocus()
        faceView?.stopAnimation()
        faceView = null
        wallpaperView?.stopAnimation()
        wallpaperView = null
        messageTextView = null
        overlayView?.let { view ->
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null
        isShowing = false
        ChildLockAccessibilityService.isDeviceLocked = false
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
}

/**
 * Hardware-accelerated custom Android Canvas view rendering the animated mocking cartoon face
 * inside the system overlay window.
 */
private class AnimatedMockingFaceView(
    context: Context,
    private val style: MockingStyle
) : View(context) {

    private var phase = 0f
    private var boingBoost = 0f
    private var animator: ValueAnimator? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFF176")
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    fun triggerBoingPop() {
        boingBoost = 1f
    }

    fun startAnimation() {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, (2 * PI).toFloat()).apply {
            duration = 1100L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                if (boingBoost > 0.01f) boingBoost *= 0.90f else boingBoost = 0f
                invalidate()
            }
            start()
        }
    }

    fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val bounce = sin(phase.toDouble()).toFloat()
        val wiggle = sin((phase * 2f).toDouble()).toFloat()
        val fastWiggle = sin((phase * 4f).toDouble()).toFloat()
        val cy = h / 2f + bounce * h * 0.045f
        val r = minOf(w, h) * 0.32f

        // Floating funny comic bubbles & sparkles around the face
        drawFloatingComicBubbles(canvas, w, h, bounce, wiggle)

        // Squash-and-stretch cartoon elasticity (+ extra pop when tapped!)
        val stretch = bounce * 0.06f + boingBoost * 0.16f * fastWiggle
        val scaleX = 1f + stretch
        val scaleY = 1f - stretch * 0.85f

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(bounce * 11f + boingBoost * 12f * fastWiggle)
        canvas.scale(scaleX, scaleY)
        canvas.translate(-cx, -cy)

        when (style) {
            MockingStyle.TONGUE_OUT -> drawTongueOut(canvas, cx, cy, r, wiggle, bounce, fastWiggle)
            MockingStyle.SILLY_WINK -> drawSillyWink(canvas, cx, cy, r, wiggle, bounce)
            MockingStyle.LAUGHING_CLOWN -> drawClown(canvas, cx, cy, r, wiggle, bounce)
            MockingStyle.SLEEPY_OWL -> drawOwl(canvas, cx, cy, r, bounce)
            MockingStyle.COMO_CHICK -> drawComoChick(canvas, cx, cy, r, wiggle, bounce, fastWiggle)
            MockingStyle.LARVA_RED -> drawLarva(canvas, cx, cy, r, wiggle, bounce, fastWiggle, isRed = true)
            MockingStyle.LARVA_YELLOW -> drawLarva(canvas, cx, cy, r, wiggle, bounce, fastWiggle, isRed = false)
            MockingStyle.CHEEKY_BUNNY -> drawCheekyBunny(canvas, cx, cy, r, wiggle, bounce)
            MockingStyle.SILLY_FROG -> drawSillyFrog(canvas, cx, cy, r, wiggle, bounce)
        }

        canvas.restore()
    }

    private fun drawFloatingComicBubbles(canvas: Canvas, w: Float, h: Float, bounce: Float, wiggle: Float) {
        textPaint.textSize = minOf(w, h) * 0.085f
        textPaint.color = Color.parseColor("#FFEB3B")
        canvas.drawText("HA HA!", w * 0.18f, h * 0.17f + bounce * 10f, textPaint)
        textPaint.color = Color.parseColor("#FF80AB")
        canvas.drawText("NOPE!", w * 0.82f, h * 0.19f - bounce * 10f, textPaint)
        textPaint.textSize = minOf(w, h) * 0.095f
        canvas.drawText("⭐", w * 0.14f + wiggle * 6f, h * 0.84f, textPaint)
        canvas.drawText("🎵", w * 0.86f - wiggle * 6f, h * 0.82f, textPaint)
    }

    private fun drawTongueOut(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        wiggle: Float,
        bounce: Float,
        fastWiggle: Float
    ) {
        // Flapping "nyah-nyah!" teasing cartoon hands beside ears!
        drawTeasingHand(canvas, cx - r * 1.18f, cy - r * 0.05f, r * 0.34f, -22f + fastWiggle * 18f, isLeft = true)
        drawTeasingHand(canvas, cx + r * 1.18f, cy - r * 0.05f, r * 0.34f, 22f - fastWiggle * 18f, isLeft = false)

        // Cartoon yellow head
        fillPaint.color = Color.parseColor("#FFD54F")
        canvas.drawCircle(cx, cy, r, fillPaint)
        strokePaint.color = Color.parseColor("#FF8F00")
        strokePaint.strokeWidth = r * 0.06f
        canvas.drawCircle(cx, cy, r, strokePaint)

        // Rosy cheeks
        fillPaint.color = Color.parseColor("#99FF7043")
        canvas.drawCircle(cx - r * 0.54f, cy + r * 0.14f, r * 0.18f, fillPaint)
        canvas.drawCircle(cx + r * 0.54f, cy + r * 0.14f, r * 0.18f, fillPaint)

        // Giant goofy mismatched eyes
        val lx = cx - r * 0.35f
        val rx = cx + r * 0.35f
        val ey = cy - r * 0.22f
        fillPaint.color = Color.WHITE
        canvas.drawCircle(lx, ey, r * 0.27f, fillPaint)
        canvas.drawCircle(rx, ey, r * 0.21f, fillPaint)
        strokePaint.color = Color.parseColor("#212121")
        strokePaint.strokeWidth = r * 0.045f
        canvas.drawCircle(lx, ey, r * 0.27f, strokePaint)
        canvas.drawCircle(rx, ey, r * 0.21f, strokePaint)

        // Silly cross-eyed rolling pupils
        fillPaint.color = Color.parseColor("#1A1A1A")
        canvas.drawCircle(lx + r * 0.09f + wiggle * r * 0.05f, ey + bounce * r * 0.04f, r * 0.10f, fillPaint)
        canvas.drawCircle(rx - r * 0.08f - wiggle * r * 0.05f, ey - bounce * r * 0.04f, r * 0.085f, fillPaint)
        fillPaint.color = Color.WHITE
        canvas.drawCircle(lx + r * 0.06f, ey - r * 0.04f, r * 0.035f, fillPaint)
        canvas.drawCircle(rx - r * 0.10f, ey - r * 0.06f, r * 0.03f, fillPaint)

        // Mischievous bouncy eyebrows
        strokePaint.color = Color.parseColor("#4E342E")
        strokePaint.strokeWidth = r * 0.075f
        val lift = bounce * r * 0.08f
        canvas.drawLine(cx - r * 0.60f, cy - r * 0.50f - lift, cx - r * 0.14f, cy - r * 0.60f, strokePaint)
        canvas.drawLine(cx + r * 0.14f, cy - r * 0.60f, cx + r * 0.60f, cy - r * 0.46f + lift, strokePaint)

        // Wide open laughing mouth
        val mouth = Path().apply {
            moveTo(cx - r * 0.48f, cy + r * 0.20f)
            quadTo(cx, cy + r * 0.68f, cx + r * 0.48f, cy + r * 0.20f)
            close()
        }
        fillPaint.color = Color.parseColor("#880E4F")
        canvas.drawPath(mouth, fillPaint)

        // Big glossy wagging tongue!
        val tx = cx + fastWiggle * r * 0.14f
        val tw = r * 0.40f
        val th = r * 0.56f
        val rect = RectF(tx - tw / 2f, cy + r * 0.28f, tx + tw / 2f, cy + r * 0.28f + th)
        fillPaint.color = Color.parseColor("#FF4081")
        canvas.drawRoundRect(rect, tw / 2f, tw / 2f, fillPaint)
        // Glossy tongue highlight
        fillPaint.color = Color.parseColor("#88FF80AB")
        canvas.drawOval(RectF(tx - tw * 0.26f, cy + r * 0.36f, tx - tw * 0.06f, cy + r * 0.62f), fillPaint)
        strokePaint.color = Color.parseColor("#C2185B")
        strokePaint.strokeWidth = r * 0.04f
        canvas.drawLine(tx, cy + r * 0.34f, tx, cy + r * 0.68f, strokePaint)
    }

    private fun drawTeasingHand(canvas: Canvas, x: Float, y: Float, s: Float, angle: Float, isLeft: Boolean) {
        canvas.save()
        canvas.rotate(angle, x, y)
        fillPaint.color = Color.parseColor("#FFE082")
        strokePaint.color = Color.parseColor("#FF8F00")
        strokePaint.strokeWidth = s * 0.10f
        // Palm
        canvas.drawCircle(x, y, s * 0.52f, fillPaint)
        canvas.drawCircle(x, y, s * 0.52f, strokePaint)
        // 3 waving fingers fanned out
        val dir = if (isLeft) -1f else 1f
        for (i in -1..1) {
            val fx = x + dir * s * 0.42f
            val fy = y + i * s * 0.32f
            canvas.drawCircle(fx, fy, s * 0.24f, fillPaint)
            canvas.drawCircle(fx, fy, s * 0.24f, strokePaint)
        }
        canvas.restore()
    }

    private fun drawSillyWink(canvas: Canvas, cx: Float, cy: Float, r: Float, wiggle: Float, bounce: Float) {
        fillPaint.color = Color.parseColor("#FFCA28")
        canvas.drawCircle(cx, cy, r, fillPaint)
        strokePaint.color = Color.parseColor("#F57F17")
        strokePaint.strokeWidth = r * 0.06f
        canvas.drawCircle(cx, cy, r, strokePaint)

        val wink = Path().apply {
            moveTo(cx - r * 0.52f, cy - r * 0.18f)
            quadTo(cx - r * 0.30f, cy - r * 0.40f, cx - r * 0.12f, cy - r * 0.14f)
        }
        strokePaint.color = Color.parseColor("#212121")
        strokePaint.strokeWidth = r * 0.09f
        canvas.drawPath(wink, strokePaint)

        val rx = cx + r * 0.34f
        val ey = cy - r * 0.22f
        fillPaint.color = Color.WHITE
        canvas.drawCircle(rx, ey, r * 0.27f, fillPaint)
        strokePaint.strokeWidth = r * 0.045f
        canvas.drawCircle(rx, ey, r * 0.27f, strokePaint)
        fillPaint.color = Color.parseColor("#1A1A1A")
        canvas.drawCircle(rx + wiggle * r * 0.09f, ey + bounce * r * 0.07f, r * 0.11f, fillPaint)

        val smile = Path().apply {
            moveTo(cx - r * 0.46f, cy + r * 0.20f)
            quadTo(cx, cy + r * 0.58f, cx + r * 0.46f, cy + r * 0.16f)
        }
        strokePaint.color = Color.parseColor("#4E342E")
        strokePaint.strokeWidth = r * 0.085f
        canvas.drawPath(smile, strokePaint)

        val rect = RectF(
            cx + r * 0.10f + wiggle * r * 0.08f,
            cy + r * 0.30f,
            cx + r * 0.38f + wiggle * r * 0.08f,
            cy + r * 0.70f
        )
        fillPaint.color = Color.parseColor("#FF5252")
        canvas.drawRoundRect(rect, r * 0.14f, r * 0.14f, fillPaint)
    }

    private fun drawClown(canvas: Canvas, cx: Float, cy: Float, r: Float, wiggle: Float, bounce: Float) {
        fillPaint.color = Color.parseColor("#FF5252")
        canvas.drawCircle(cx - r * 0.92f, cy - r * 0.25f, r * 0.30f, fillPaint)
        fillPaint.color = Color.parseColor("#448AFF")
        canvas.drawCircle(cx + r * 0.92f, cy - r * 0.25f, r * 0.30f, fillPaint)
        fillPaint.color = Color.parseColor("#69F0AE")
        canvas.drawCircle(cx - r * 0.80f, cy - r * 0.62f, r * 0.24f, fillPaint)
        fillPaint.color = Color.parseColor("#FFAB40")
        canvas.drawCircle(cx + r * 0.80f, cy - r * 0.62f, r * 0.24f, fillPaint)

        fillPaint.color = Color.parseColor("#FFF8E1")
        canvas.drawCircle(cx, cy, r, fillPaint)

        strokePaint.color = Color.parseColor("#263238")
        strokePaint.strokeWidth = r * 0.085f
        val leftEye = Path().apply {
            moveTo(cx - r * 0.52f, cy - r * 0.20f)
            quadTo(cx - r * 0.34f, cy - r * 0.46f, cx - r * 0.16f, cy - r * 0.20f)
        }
        val rightEye = Path().apply {
            moveTo(cx + r * 0.16f, cy - r * 0.20f)
            quadTo(cx + r * 0.34f, cy - r * 0.46f, cx + r * 0.52f, cy - r * 0.20f)
        }
        canvas.drawPath(leftEye, strokePaint)
        canvas.drawPath(rightEye, strokePaint)

        fillPaint.color = Color.parseColor("#D50000")
        canvas.drawCircle(cx + wiggle * r * 0.05f, cy + r * 0.02f, r * (0.22f + bounce * 0.04f), fillPaint)
        fillPaint.color = Color.parseColor("#99FFFFFF")
        canvas.drawCircle(cx - r * 0.06f, cy - r * 0.04f, r * 0.055f, fillPaint)

        val mouth = Path().apply {
            moveTo(cx - r * 0.54f, cy + r * 0.28f)
            quadTo(cx, cy + r * 0.82f, cx + r * 0.54f, cy + r * 0.28f)
            close()
        }
        fillPaint.color = Color.parseColor("#D50000")
        canvas.drawPath(mouth, fillPaint)
    }

    private fun drawOwl(canvas: Canvas, cx: Float, cy: Float, r: Float, bounce: Float) {
        fillPaint.color = Color.parseColor("#7986CB")
        canvas.drawCircle(cx, cy, r, fillPaint)
        fillPaint.color = Color.parseColor("#E8EAF6")
        canvas.drawCircle(cx - r * 0.34f, cy - r * 0.14f, r * 0.31f, fillPaint)
        canvas.drawCircle(cx + r * 0.34f, cy - r * 0.14f, r * 0.31f, fillPaint)

        strokePaint.color = Color.parseColor("#283593")
        strokePaint.strokeWidth = r * 0.085f
        canvas.drawLine(cx - r * 0.58f, cy - r * 0.14f, cx - r * 0.10f, cy - r * 0.14f, strokePaint)
        canvas.drawLine(cx + r * 0.10f, cy - r * 0.14f, cx + r * 0.58f, cy - r * 0.14f, strokePaint)

        val beak = Path().apply {
            moveTo(cx - r * 0.14f, cy + r * 0.10f)
            lineTo(cx + r * 0.14f, cy + r * 0.10f)
            lineTo(cx, cy + r * 0.34f)
            close()
        }
        fillPaint.color = Color.parseColor("#FFB300")
        canvas.drawPath(beak, fillPaint)

        fillPaint.color = Color.parseColor("#3F51B5")
        canvas.drawCircle(cx, cy + r * 0.52f, r * (0.11f + bounce * 0.05f), fillPaint)
    }

    /** Cute chubby Como-style yellow baby chick with bouncy top tuft, rosy cheeks & cheeky tongue! */
    private fun drawComoChick(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        wiggle: Float,
        bounce: Float,
        fastWiggle: Float
    ) {
        val wingFlap = fastWiggle * r * 0.14f
        fillPaint.color = Color.parseColor("#FFEE58")
        strokePaint.color = Color.parseColor("#F9A825")
        strokePaint.strokeWidth = r * 0.05f
        val leftWing = RectF(cx - r * 1.26f, cy - r * 0.05f - wingFlap, cx - r * 0.78f, cy + r * 0.50f - wingFlap)
        val rightWing = RectF(cx + r * 0.78f, cy - r * 0.05f + wingFlap, cx + r * 1.26f, cy + r * 0.50f + wingFlap)
        canvas.drawOval(leftWing, fillPaint)
        canvas.drawOval(leftWing, strokePaint)
        canvas.drawOval(rightWing, fillPaint)
        canvas.drawOval(rightWing, strokePaint)

        // Iconic curly Como feather tuft on top
        val tuft = Path().apply {
            moveTo(cx - r * 0.05f, cy - r * 0.94f)
            quadTo(cx - r * 0.30f, cy - r * 1.38f, cx - r * 0.05f, cy - r * 1.24f)
            quadTo(cx + r * 0.28f, cy - r * 1.48f, cx + r * 0.14f, cy - r * 0.94f)
        }
        fillPaint.color = Color.parseColor("#FFF176")
        canvas.drawPath(tuft, fillPaint)
        canvas.drawPath(tuft, strokePaint)

        // Chubby round yellow chick head/body
        val bodyRect = RectF(cx - r * 1.05f, cy - r * 0.96f, cx + r * 1.05f, cy + r * 0.98f)
        fillPaint.color = Color.parseColor("#FFF176")
        canvas.drawOval(bodyRect, fillPaint)
        strokePaint.strokeWidth = r * 0.06f
        canvas.drawOval(bodyRect, strokePaint)

        // Big cute rosy cheeks
        fillPaint.color = Color.parseColor("#AAFF80AB")
        canvas.drawOval(RectF(cx - r * 0.78f, cy + r * 0.04f, cx - r * 0.40f, cy + r * 0.28f), fillPaint)
        canvas.drawOval(RectF(cx + r * 0.40f, cy + r * 0.04f, cx + r * 0.78f, cy + r * 0.28f), fillPaint)

        // Sparkly left eye + cheeky winking right eye
        fillPaint.color = Color.parseColor("#212121")
        canvas.drawCircle(cx - r * 0.36f, cy - r * 0.16f, r * 0.17f, fillPaint)
        fillPaint.color = Color.WHITE
        canvas.drawCircle(cx - r * 0.41f, cy - r * 0.21f, r * 0.065f, fillPaint)
        canvas.drawCircle(cx - r * 0.31f, cy - r * 0.11f, r * 0.03f, fillPaint)

        strokePaint.color = Color.parseColor("#212121")
        strokePaint.strokeWidth = r * 0.08f
        val wink = Path().apply {
            moveTo(cx + r * 0.19f, cy - r * 0.14f)
            quadTo(cx + r * 0.36f, cy - r * 0.36f, cx + r * 0.53f, cy - r * 0.12f)
        }
        canvas.drawPath(wink, strokePaint)

        // Open cute orange beak + tiny wiggling pink tongue
        val upperBeak = Path().apply {
            moveTo(cx - r * 0.24f, cy + r * 0.08f)
            quadTo(cx, cy - r * 0.08f, cx + r * 0.24f, cy + r * 0.08f)
            quadTo(cx, cy + r * 0.22f, cx - r * 0.24f, cy + r * 0.08f)
            close()
        }
        fillPaint.color = Color.parseColor("#FF7043")
        canvas.drawPath(upperBeak, fillPaint)
        val lowerBeak = Path().apply {
            moveTo(cx - r * 0.18f, cy + r * 0.14f)
            quadTo(cx, cy + r * 0.46f, cx + r * 0.18f, cy + r * 0.14f)
            close()
        }
        fillPaint.color = Color.parseColor("#E64A19")
        canvas.drawPath(lowerBeak, fillPaint)

        val tx = cx + wiggle * r * 0.07f
        val tongueRect = RectF(tx - r * 0.12f, cy + r * 0.20f, tx + r * 0.12f, cy + r * 0.54f + bounce * r * 0.06f)
        fillPaint.color = Color.parseColor("#FF4081")
        canvas.drawRoundRect(tongueRect, r * 0.12f, r * 0.12f, fillPaint)
    }

    /** Hilarious Larva-style Red or Yellow caterpillar with giant googly eyes & goofy buck-tooth grin! */
    private fun drawLarva(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        wiggle: Float,
        bounce: Float,
        fastWiggle: Float,
        isRed: Boolean
    ) {
        val bodyCol = Color.parseColor(if (isRed) "#FF3D3D" else "#FFEB3B")
        val bellyCol = Color.parseColor(if (isRed) "#FFCC80" else "#FFF9C4")
        val outCol = Color.parseColor(if (isRed) "#B71C1C" else "#F57F17")

        // Bouncy antennae
        val antWobble = fastWiggle * r * 0.13f
        strokePaint.color = outCol
        strokePaint.strokeWidth = r * 0.085f
        fillPaint.color = bodyCol
        if (isRed) {
            canvas.drawLine(cx - r * 0.26f, cy - r * 0.96f, cx - r * 0.45f + antWobble, cy - r * 1.34f, strokePaint)
            canvas.drawLine(cx + r * 0.26f, cy - r * 0.96f, cx + r * 0.45f - antWobble, cy - r * 1.34f, strokePaint)
            canvas.drawCircle(cx - r * 0.45f + antWobble, cy - r * 1.34f, r * 0.11f, fillPaint)
            canvas.drawCircle(cx + r * 0.45f - antWobble, cy - r * 1.34f, r * 0.11f, fillPaint)
        } else {
            canvas.drawLine(cx, cy - r * 0.96f, cx + antWobble * 1.4f, cy - r * 1.36f, strokePaint)
            canvas.drawCircle(cx + antWobble * 1.4f, cy - r * 1.36f, r * 0.13f, fillPaint)
        }

        // Chubby pill caterpillar body
        val bodyRect = RectF(cx - r * 0.86f, cy - r * 1.02f, cx + r * 0.86f, cy + r * 1.02f)
        fillPaint.color = bodyCol
        canvas.drawRoundRect(bodyRect, r * 0.86f, r * 0.86f, fillPaint)
        fillPaint.color = bellyCol
        canvas.drawOval(RectF(cx - r * 0.58f, cy + r * 0.46f, cx + r * 0.58f, cy + r * 0.94f), fillPaint)
        strokePaint.color = outCol
        strokePaint.strokeWidth = r * 0.06f
        canvas.drawRoundRect(bodyRect, r * 0.86f, r * 0.86f, strokePaint)

        // Giant mismatched Larva googly eyes!
        val lx = cx - r * 0.34f
        val rx = cx + r * 0.34f
        val ey = cy - r * 0.34f
        val lr = if (isRed) r * 0.35f else r * 0.30f
        val rr = if (isRed) r * 0.26f else r * 0.35f
        fillPaint.color = Color.WHITE
        canvas.drawCircle(lx, ey, lr, fillPaint)
        canvas.drawCircle(rx, ey, rr, fillPaint)
        strokePaint.color = Color.parseColor("#212121")
        strokePaint.strokeWidth = r * 0.045f
        canvas.drawCircle(lx, ey, lr, strokePaint)
        canvas.drawCircle(rx, ey, rr, strokePaint)

        // Crazy rolling tiny pupils
        fillPaint.color = Color.parseColor("#111111")
        canvas.drawCircle(lx + r * 0.08f + wiggle * r * 0.06f, ey + bounce * r * 0.05f, r * 0.095f, fillPaint)
        canvas.drawCircle(rx - r * 0.08f - wiggle * r * 0.06f, ey - bounce * r * 0.05f, r * 0.09f, fillPaint)

        // Giant hilarious open mouth + buck tooth + floppy tongue
        val mouth = Path().apply {
            moveTo(cx - r * 0.56f, cy + r * 0.14f)
            quadTo(cx, cy + r * 0.82f, cx + r * 0.56f, cy + r * 0.14f)
            close()
        }
        fillPaint.color = Color.parseColor("#6A0026")
        canvas.drawPath(mouth, fillPaint)

        fillPaint.color = Color.WHITE
        canvas.drawRoundRect(RectF(cx - r * 0.18f, cy + r * 0.15f, cx + r * 0.04f, cy + r * 0.33f), r * 0.05f, r * 0.05f, fillPaint)

        val tx = cx + fastWiggle * r * 0.14f
        fillPaint.color = Color.parseColor("#FF4081")
        canvas.drawRoundRect(RectF(tx - r * 0.20f, cy + r * 0.32f, tx + r * 0.20f, cy + r * 0.84f), r * 0.20f, r * 0.20f, fillPaint)
    }

    /** Cute pastel Cheeky Bunny with one floppy bouncing ear & teasing tongue! */
    private fun drawCheekyBunny(canvas: Canvas, cx: Float, cy: Float, r: Float, wiggle: Float, bounce: Float) {
        // Tall left ear
        fillPaint.color = Color.parseColor("#FFF8FA")
        strokePaint.color = Color.parseColor("#EC407A")
        strokePaint.strokeWidth = r * 0.05f
        val leftEar = RectF(cx - r * 0.62f, cy - r * 1.62f, cx - r * 0.20f, cy - r * 0.66f)
        canvas.drawOval(leftEar, fillPaint)
        canvas.drawOval(leftEar, strokePaint)
        fillPaint.color = Color.parseColor("#F48FB1")
        canvas.drawOval(RectF(cx - r * 0.52f, cy - r * 1.48f, cx - r * 0.30f, cy - r * 0.80f), fillPaint)

        // Floppy right ear bouncing
        canvas.save()
        canvas.rotate(32f + wiggle * 11f, cx + r * 0.38f, cy - r * 0.85f)
        fillPaint.color = Color.parseColor("#FFF8FA")
        val rightEar = RectF(cx + r * 0.20f, cy - r * 1.58f, cx + r * 0.62f, cy - r * 0.66f)
        canvas.drawOval(rightEar, fillPaint)
        canvas.drawOval(rightEar, strokePaint)
        fillPaint.color = Color.parseColor("#F48FB1")
        canvas.drawOval(RectF(cx + r * 0.30f, cy - r * 1.44f, cx + r * 0.52f, cy - r * 0.80f), fillPaint)
        canvas.restore()

        // Bunny head
        fillPaint.color = Color.parseColor("#FFF8FA")
        canvas.drawCircle(cx, cy + r * 0.05f, r * 0.95f, fillPaint)
        strokePaint.strokeWidth = r * 0.055f
        canvas.drawCircle(cx, cy + r * 0.05f, r * 0.95f, strokePaint)

        // Rosy cheeks
        fillPaint.color = Color.parseColor("#99FF80AB")
        canvas.drawCircle(cx - r * 0.55f, cy + r * 0.22f, r * 0.19f, fillPaint)
        canvas.drawCircle(cx + r * 0.55f, cy + r * 0.22f, r * 0.19f, fillPaint)

        // Winking left eye + sparkly right eye
        strokePaint.color = Color.parseColor("#3E2723")
        strokePaint.strokeWidth = r * 0.075f
        val wink = Path().apply {
            moveTo(cx - r * 0.50f, cy - r * 0.08f)
            quadTo(cx - r * 0.32f, cy - r * 0.28f, cx - r * 0.14f, cy - r * 0.08f)
        }
        canvas.drawPath(wink, strokePaint)
        fillPaint.color = Color.parseColor("#3E2723")
        canvas.drawCircle(cx + r * 0.34f, cy - r * 0.10f, r * 0.15f, fillPaint)
        fillPaint.color = Color.WHITE
        canvas.drawCircle(cx + r * 0.29f, cy - r * 0.15f, r * 0.055f, fillPaint)

        // Twitching pink nose
        fillPaint.color = Color.parseColor("#FF4081")
        canvas.drawOval(RectF(cx - r * 0.13f, cy + r * 0.06f + bounce * r * 0.03f, cx + r * 0.13f, cy + r * 0.23f + bounce * r * 0.03f), fillPaint)

        // Cheeky smile + side tongue
        strokePaint.color = Color.parseColor("#4E342E")
        strokePaint.strokeWidth = r * 0.065f
        val smile = Path().apply {
            moveTo(cx - r * 0.32f, cy + r * 0.32f)
            quadTo(cx, cy + r * 0.56f, cx + r * 0.32f, cy + r * 0.32f)
        }
        canvas.drawPath(smile, strokePaint)
        fillPaint.color = Color.parseColor("#FF4081")
        canvas.drawRoundRect(
            RectF(cx + r * 0.04f + wiggle * r * 0.06f, cy + r * 0.38f, cx + r * 0.28f + wiggle * r * 0.06f, cy + r * 0.70f),
            r * 0.12f, r * 0.12f, fillPaint
        )
    }

    /** Chubby green Silly Frog with giant top eyes & long bouncy teasing frog tongue! */
    private fun drawSillyFrog(canvas: Canvas, cx: Float, cy: Float, r: Float, wiggle: Float, bounce: Float) {
        val lx = cx - r * 0.52f
        val rx = cx + r * 0.52f
        val ey = cy - r * 0.66f

        fillPaint.color = Color.parseColor("#66BB6A")
        strokePaint.color = Color.parseColor("#2E7D32")
        strokePaint.strokeWidth = r * 0.055f
        canvas.drawCircle(lx, ey, r * 0.42f, fillPaint)
        canvas.drawCircle(rx, ey, r * 0.42f, fillPaint)
        canvas.drawCircle(lx, ey, r * 0.42f, strokePaint)
        canvas.drawCircle(rx, ey, r * 0.42f, strokePaint)

        val headRect = RectF(cx - r * 1.08f, cy - r * 0.62f, cx + r * 1.08f, cy + r * 0.94f)
        canvas.drawOval(headRect, fillPaint)
        canvas.drawOval(headRect, strokePaint)

        // Giant white eyeballs + silly rolling pupils
        fillPaint.color = Color.WHITE
        canvas.drawCircle(lx, ey, r * 0.29f, fillPaint)
        canvas.drawCircle(rx, ey, r * 0.29f, fillPaint)
        fillPaint.color = Color.parseColor("#1B1B1B")
        canvas.drawCircle(lx + wiggle * r * 0.07f, ey + bounce * r * 0.04f, r * 0.12f, fillPaint)
        canvas.drawCircle(rx - wiggle * r * 0.07f, ey - bounce * r * 0.04f, r * 0.12f, fillPaint)
        fillPaint.color = Color.WHITE
        canvas.drawCircle(lx - r * 0.05f, ey - r * 0.06f, r * 0.045f, fillPaint)
        canvas.drawCircle(rx - r * 0.05f, ey - r * 0.06f, r * 0.045f, fillPaint)

        // Rosy cheeks
        fillPaint.color = Color.parseColor("#99FF8A80")
        canvas.drawCircle(cx - r * 0.68f, cy + r * 0.16f, r * 0.19f, fillPaint)
        canvas.drawCircle(cx + r * 0.68f, cy + r * 0.16f, r * 0.19f, fillPaint)

        // Wide frog grin
        strokePaint.color = Color.parseColor("#1B5E20")
        strokePaint.strokeWidth = r * 0.075f
        val grin = Path().apply {
            moveTo(cx - r * 0.66f, cy + r * 0.18f)
            quadTo(cx, cy + r * 0.64f, cx + r * 0.66f, cy + r * 0.18f)
        }
        canvas.drawPath(grin, strokePaint)

        // Long bouncy pink frog tongue!
        val tongueLen = r * (0.48f + (bounce + 1f) * 0.14f)
        val tx = cx + wiggle * r * 0.10f
        fillPaint.color = Color.parseColor("#FF4081")
        canvas.drawRoundRect(RectF(tx - r * 0.16f, cy + r * 0.34f, tx + r * 0.16f, cy + r * 0.34f + tongueLen), r * 0.16f, r * 0.16f, fillPaint)
    }
}

/**
 * Draws the animated selectable lock-screen wallpaper behind the mocking face.
 * Default: PINK_CHICKS — soft pastel pink gradient with cute hopping small yellow baby chickens!
 */
private class AnimatedWallpaperView(
    context: Context,
    private val wallpaper: LockWallpaper
) : View(context) {

    private var phase = 0f
    private var lastDrawMs = 0L
    private var animator: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun startAnimation() {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, (2 * PI).toFloat()).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val now = System.currentTimeMillis()
                if (now - lastDrawMs >= 50L) {
                    lastDrawMs = now
                    phase = it.animatedValue as Float
                    invalidate()
                }
            }
            start()
        }
    }

    fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Base background gradient
        val colors = when (wallpaper) {
            LockWallpaper.PINK_CHICKS -> intArrayOf(
                Color.parseColor("#FCE4EC"),
                Color.parseColor("#F8BBD0"),
                Color.parseColor("#F48FB1")
            )
            LockWallpaper.COMO_GARDEN -> intArrayOf(
                Color.parseColor("#FFFDE7"),
                Color.parseColor("#FFF9C4"),
                Color.parseColor("#DCEDC8")
            )
            LockWallpaper.LARVA_DUO -> intArrayOf(
                Color.parseColor("#FFF3E0"),
                Color.parseColor("#FFE0B2"),
                Color.parseColor("#FFCCBC")
            )
            LockWallpaper.BUNNY_MEADOW -> intArrayOf(
                Color.parseColor("#FCE4EC"),
                Color.parseColor("#F3E5F5"),
                Color.parseColor("#E1BEE7")
            )
            LockWallpaper.FROG_POND -> intArrayOf(
                Color.parseColor("#E8F5E9"),
                Color.parseColor("#C8E6C9"),
                Color.parseColor("#80CBC4")
            )
            LockWallpaper.RAINBOW_HEARTS -> intArrayOf(
                Color.parseColor("#FFCDD2"),
                Color.parseColor("#FFF9C4"),
                Color.parseColor("#B3E5FC"),
                Color.parseColor("#E1BEE7")
            )
            LockWallpaper.SKY_CLOUDS -> intArrayOf(
                Color.parseColor("#E1F5FE"),
                Color.parseColor("#B3E5FC"),
                Color.parseColor("#81D4FA")
            )
            LockWallpaper.MINT_STARS -> intArrayOf(
                Color.parseColor("#E0F2F1"),
                Color.parseColor("#B2DFDB"),
                Color.parseColor("#80CBC4")
            )
            LockWallpaper.SUNSET_CANDY -> intArrayOf(
                Color.parseColor("#FFE0B2"),
                Color.parseColor("#F8BBD0"),
                Color.parseColor("#D1C4E9")
            )
            LockWallpaper.NIGHT_GALAXY -> intArrayOf(
                Color.parseColor("#3B1E7A"),
                Color.parseColor("#1B1447"),
                Color.parseColor("#0F0C29")
            )
        }

        val grad = android.graphics.LinearGradient(
            0f, 0f, 0f, h, colors, null, android.graphics.Shader.TileMode.CLAMP
        )
        paint.shader = grad
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        when (wallpaper) {
            LockWallpaper.PINK_CHICKS -> drawCutePinkChicksPattern(canvas, w, h)
            LockWallpaper.COMO_GARDEN -> drawComoGardenPattern(canvas, w, h)
            LockWallpaper.LARVA_DUO -> drawLarvaDuoPattern(canvas, w, h)
            LockWallpaper.BUNNY_MEADOW -> drawBunnyMeadowPattern(canvas, w, h)
            LockWallpaper.FROG_POND -> drawFrogPondPattern(canvas, w, h)
            LockWallpaper.RAINBOW_HEARTS -> drawRainbowHeartsPattern(canvas, w, h)
            LockWallpaper.SKY_CLOUDS -> drawSkyCloudsPattern(canvas, w, h)
            LockWallpaper.MINT_STARS -> drawMintStarsPattern(canvas, w, h)
            LockWallpaper.SUNSET_CANDY -> drawSunsetCandyPattern(canvas, w, h)
            LockWallpaper.NIGHT_GALAXY -> drawNightGalaxyPattern(canvas, w, h)
        }
    }

    /** Soft pink background covered with small cute hopping baby chickens & tiny hearts! */
    private fun drawCutePinkChicksPattern(canvas: Canvas, w: Float, h: Float) {
        val cols = 4
        val rows = 6
        val cellW = w / cols
        val cellH = h / rows
        val chickR = minOf(cellW, cellH) * 0.21f

        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val staggerX = if (row % 2 == 1) cellW * 0.45f else 0f
                val cx = col * cellW + cellW * 0.30f + staggerX
                val cy = row * cellH + cellH * 0.50f
                if (cx > w + chickR) continue

                val hop = kotlin.math.abs(sin((phase + row * 0.9f + col * 1.3f).toDouble())).toFloat()
                val y = cy - hop * chickR * 0.55f
                drawSmallCuteChick(canvas, cx, y, chickR, hop)

                // Tiny pastel white polka dot / heart accent nearby
                paint.color = Color.parseColor("#88FFFFFF")
                canvas.drawCircle(cx + chickR * 1.5f, cy - chickR * 0.9f, chickR * 0.16f, paint)
            }
        }
    }

    private fun drawSmallCuteChick(canvas: Canvas, cx: Float, cy: Float, r: Float, hop: Float) {
        // Tiny orange feet
        strokePaint.color = Color.parseColor("#FF8F00")
        strokePaint.strokeWidth = r * 0.14f
        canvas.drawLine(cx - r * 0.28f, cy + r * 0.85f, cx - r * 0.36f, cy + r * 1.15f, strokePaint)
        canvas.drawLine(cx + r * 0.28f, cy + r * 0.85f, cx + r * 0.36f, cy + r * 1.15f, strokePaint)

        // Fluffy yellow chick body
        paint.color = Color.parseColor("#FFF176")
        canvas.drawCircle(cx, cy, r, paint)
        strokePaint.color = Color.parseColor("#FBC02D")
        strokePaint.strokeWidth = r * 0.09f
        canvas.drawCircle(cx, cy, r, strokePaint)

        // Cute little head feather tuft on top
        canvas.drawLine(cx, cy - r * 0.95f, cx - r * 0.18f, cy - r * 1.30f, strokePaint)
        canvas.drawLine(cx, cy - r * 0.95f, cx + r * 0.18f, cy - r * 1.26f, strokePaint)

        // Tiny flapping wings
        val wingLift = hop * r * 0.25f
        paint.color = Color.parseColor("#FFEE58")
        canvas.drawOval(
            RectF(cx - r * 1.25f, cy - r * 0.10f - wingLift, cx - r * 0.72f, cy + r * 0.42f - wingLift),
            paint
        )
        canvas.drawOval(
            RectF(cx + r * 0.72f, cy - r * 0.10f - wingLift, cx + r * 1.25f, cy + r * 0.42f - wingLift),
            paint
        )

        // Cute rosy cheeks
        paint.color = Color.parseColor("#99FF80AB")
        canvas.drawCircle(cx - r * 0.48f, cy + r * 0.12f, r * 0.18f, paint)
        canvas.drawCircle(cx + r * 0.48f, cy + r * 0.12f, r * 0.18f, paint)

        // Cute shiny black dot eyes
        paint.color = Color.parseColor("#212121")
        canvas.drawCircle(cx - r * 0.30f, cy - r * 0.14f, r * 0.13f, paint)
        canvas.drawCircle(cx + r * 0.30f, cy - r * 0.14f, r * 0.13f, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(cx - r * 0.34f, cy - r * 0.18f, r * 0.045f, paint)
        canvas.drawCircle(cx + r * 0.26f, cy - r * 0.18f, r * 0.045f, paint)

        // Tiny cute orange triangle beak
        val beak = Path().apply {
            moveTo(cx - r * 0.18f, cy + r * 0.04f)
            lineTo(cx + r * 0.18f, cy + r * 0.04f)
            lineTo(cx, cy + r * 0.32f)
            close()
        }
        paint.color = Color.parseColor("#FF7043")
        canvas.drawPath(beak, paint)
    }

    private fun drawSkyCloudsPattern(canvas: Canvas, w: Float, h: Float) {
        val drift = sin(phase.toDouble()).toFloat() * 24f
        paint.color = Color.parseColor("#CCFFFFFF")
        val positions = listOf(
            0.18f to 0.12f, 0.78f to 0.18f, 0.22f to 0.44f,
            0.82f to 0.56f, 0.16f to 0.80f, 0.75f to 0.88f
        )
        for ((idx, pos) in positions.withIndex()) {
            val cx = pos.first * w + (if (idx % 2 == 0) drift else -drift)
            val cy = pos.second * h
            val r = w * 0.075f
            canvas.drawCircle(cx, cy, r, paint)
            canvas.drawCircle(cx - r * 0.8f, cy + r * 0.2f, r * 0.75f, paint)
            canvas.drawCircle(cx + r * 0.8f, cy + r * 0.2f, r * 0.75f, paint)
        }
    }

    private fun drawMintStarsPattern(canvas: Canvas, w: Float, h: Float) {
        for (i in 0 until 20) {
            val cx = ((i * 197) % 100) / 100f * w
            val cy = ((i * 313) % 100) / 100f * h
            val twinkle = 0.55f + 0.45f * sin((phase + i * 0.8f).toDouble()).toFloat()
            paint.color = if (i % 2 == 0) Color.parseColor("#FFD54F") else Color.WHITE
            paint.alpha = (twinkle * 220).toInt().coerceIn(60, 255)
            canvas.drawCircle(cx, cy, (10f + (i % 4) * 4f) * twinkle, paint)
        }
        paint.alpha = 255
    }

    private fun drawSunsetCandyPattern(canvas: Canvas, w: Float, h: Float) {
        for (i in 0 until 18) {
            val cx = ((i * 173) % 100) / 100f * w
            val cy = ((i * 271) % 100) / 100f * h + sin((phase + i).toDouble()).toFloat() * 14f
            paint.color = when (i % 3) {
                0 -> Color.parseColor("#88FFFFFF")
                1 -> Color.parseColor("#88FF80AB")
                else -> Color.parseColor("#88FFF176")
            }
            canvas.drawCircle(cx, cy, 16f + (i % 3) * 8f, paint)
        }
    }

    private fun drawNightGalaxyPattern(canvas: Canvas, w: Float, h: Float) {
        for (i in 0 until 28) {
            val cx = ((i * 163) % 100) / 100f * w
            val cy = ((i * 257) % 100) / 100f * h
            val twinkle = 0.4f + 0.6f * sin((phase + i * 0.6f).toDouble()).toFloat()
            paint.color = Color.parseColor("#FFF59D")
            paint.alpha = (twinkle * 230).toInt().coerceIn(50, 255)
            canvas.drawCircle(cx, cy, 5f + (i % 3) * 3f, paint)
        }
        paint.alpha = 255
    }

    /** Sunny pastel Como Garden with hopping chubby Como baby chicks & little daisies! */
    private fun drawComoGardenPattern(canvas: Canvas, w: Float, h: Float) {
        val cols = 4
        val rows = 6
        val cellW = w / cols
        val cellH = h / rows
        val r = minOf(cellW, cellH) * 0.22f
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val staggerX = if (row % 2 == 1) cellW * 0.45f else 0f
                val cx = col * cellW + cellW * 0.28f + staggerX
                val cy = row * cellH + cellH * 0.50f
                if (cx > w + r) continue
                val hop = kotlin.math.abs(sin((phase + row * 0.8f + col * 1.4f).toDouble())).toFloat()
                if ((row + col) % 2 == 0) {
                    drawSmallCuteChick(canvas, cx, cy - hop * r * 0.6f, r, hop)
                } else {
                    // Cute floating white daisy flower
                    val fx = cx
                    val fy = cy + sin((phase + row + col).toDouble()).toFloat() * r * 0.3f
                    paint.color = Color.WHITE
                    for (p in 0 until 5) {
                        val angle = p * (2 * PI / 5) + phase * 0.3
                        canvas.drawCircle(
                            fx + (kotlin.math.cos(angle) * r * 0.55f).toFloat(),
                            fy + (kotlin.math.sin(angle) * r * 0.55f).toFloat(),
                            r * 0.34f,
                            paint
                        )
                    }
                    paint.color = Color.parseColor("#FFCA28")
                    canvas.drawCircle(fx, fy, r * 0.32f, paint)
                }
            }
        }
    }

    /** Playful comic background with bouncing Red & Yellow Larva caterpillars! */
    private fun drawLarvaDuoPattern(canvas: Canvas, w: Float, h: Float) {
        val cols = 4
        val rows = 6
        val cellW = w / cols
        val cellH = h / rows
        val r = minOf(cellW, cellH) * 0.20f
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val staggerX = if (row % 2 == 1) cellW * 0.48f else 0f
                val cx = col * cellW + cellW * 0.28f + staggerX
                val cy = row * cellH + cellH * 0.52f
                if (cx > w + r) continue
                val isRed = (row + col) % 2 == 0
                val wiggle = sin((phase * 2f + row + col * 1.2f).toDouble()).toFloat()
                val hop = kotlin.math.abs(sin((phase + row * 1.1f + col * 0.7f).toDouble())).toFloat()
                val y = cy - hop * r * 0.55f

                // Mini Larva pill body
                paint.color = Color.parseColor(if (isRed) "#FF5252" else "#FFEB3B")
                canvas.drawRoundRect(RectF(cx - r * 0.75f, y - r * 0.95f, cx + r * 0.75f, y + r * 0.95f), r * 0.75f, r * 0.75f, paint)
                strokePaint.color = Color.parseColor(if (isRed) "#C62828" else "#F57F17")
                strokePaint.strokeWidth = r * 0.10f
                canvas.drawRoundRect(RectF(cx - r * 0.75f, y - r * 0.95f, cx + r * 0.75f, y + r * 0.95f), r * 0.75f, r * 0.75f, strokePaint)

                // Tiny antenna
                canvas.drawLine(cx, y - r * 0.95f, cx + wiggle * r * 0.35f, y - r * 1.35f, strokePaint)

                // Giant googly eyes
                paint.color = Color.WHITE
                canvas.drawCircle(cx - r * 0.28f, y - r * 0.28f, r * 0.30f, paint)
                canvas.drawCircle(cx + r * 0.28f, y - r * 0.28f, r * 0.24f, paint)
                paint.color = Color.parseColor("#111111")
                canvas.drawCircle(cx - r * 0.24f + wiggle * r * 0.08f, y - r * 0.28f, r * 0.11f, paint)
                canvas.drawCircle(cx + r * 0.24f - wiggle * r * 0.08f, y - r * 0.28f, r * 0.10f, paint)

                // Goofy smile + mini pink tongue
                paint.color = Color.parseColor("#FF4081")
                canvas.drawCircle(cx + wiggle * r * 0.12f, y + r * 0.36f, r * 0.22f, paint)
            }
        }
    }

    /** Soft lavender-pink Bunny Meadow with hopping cute white bunnies & floating mini carrots! */
    private fun drawBunnyMeadowPattern(canvas: Canvas, w: Float, h: Float) {
        val cols = 4
        val rows = 6
        val cellW = w / cols
        val cellH = h / rows
        val r = minOf(cellW, cellH) * 0.20f
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val staggerX = if (row % 2 == 1) cellW * 0.45f else 0f
                val cx = col * cellW + cellW * 0.30f + staggerX
                val cy = row * cellH + cellH * 0.52f
                if (cx > w + r) continue
                val hop = kotlin.math.abs(sin((phase + row * 0.9f + col * 1.3f).toDouble())).toFloat()
                val y = cy - hop * r * 0.65f

                // Mini white bunny ears
                paint.color = Color.WHITE
                canvas.drawOval(RectF(cx - r * 0.58f, y - r * 1.55f, cx - r * 0.18f, y - r * 0.55f), paint)
                canvas.drawOval(RectF(cx + r * 0.18f, y - r * 1.55f, cx + r * 0.58f, y - r * 0.55f), paint)
                paint.color = Color.parseColor("#F8BBD0")
                canvas.drawOval(RectF(cx - r * 0.48f, y - r * 1.40f, cx - r * 0.28f, y - r * 0.72f), paint)
                canvas.drawOval(RectF(cx + r * 0.28f, y - r * 1.40f, cx + r * 0.48f, y - r * 0.72f), paint)

                // Mini bunny head
                paint.color = Color.WHITE
                canvas.drawCircle(cx, y, r * 0.88f, paint)
                paint.color = Color.parseColor("#88FF80AB")
                canvas.drawCircle(cx - r * 0.48f, y + r * 0.14f, r * 0.18f, paint)
                canvas.drawCircle(cx + r * 0.48f, y + r * 0.14f, r * 0.18f, paint)
                paint.color = Color.parseColor("#3E2723")
                canvas.drawCircle(cx - r * 0.30f, y - r * 0.12f, r * 0.12f, paint)
                canvas.drawCircle(cx + r * 0.30f, y - r * 0.12f, r * 0.12f, paint)
                paint.color = Color.parseColor("#FF4081")
                canvas.drawCircle(cx, y + r * 0.10f, r * 0.11f, paint)
            }
        }
    }

    /** Fresh minty Frog Pond with cute smiling frogs on lily pads & rising bubbles! */
    private fun drawFrogPondPattern(canvas: Canvas, w: Float, h: Float) {
        val cols = 4
        val rows = 6
        val cellW = w / cols
        val cellH = h / rows
        val r = minOf(cellW, cellH) * 0.20f
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val staggerX = if (row % 2 == 1) cellW * 0.45f else 0f
                val cx = col * cellW + cellW * 0.30f + staggerX
                val cy = row * cellH + cellH * 0.52f
                if (cx > w + r) continue
                val bob = sin((phase + row * 1.1f + col * 0.9f).toDouble()).toFloat() * r * 0.35f
                val y = cy + bob

                // Lily pad
                paint.color = Color.parseColor("#81C784")
                canvas.drawOval(RectF(cx - r * 1.35f, y + r * 0.35f, cx + r * 1.35f, y + r * 1.05f), paint)

                // Cute little green frog
                paint.color = Color.parseColor("#4CAF50")
                canvas.drawCircle(cx - r * 0.42f, y - r * 0.52f, r * 0.32f, paint)
                canvas.drawCircle(cx + r * 0.42f, y - r * 0.52f, r * 0.32f, paint)
                canvas.drawOval(RectF(cx - r * 0.85f, y - r * 0.48f, cx + r * 0.85f, y + r * 0.68f), paint)
                paint.color = Color.WHITE
                canvas.drawCircle(cx - r * 0.42f, y - r * 0.52f, r * 0.20f, paint)
                canvas.drawCircle(cx + r * 0.42f, y - r * 0.52f, r * 0.20f, paint)
                paint.color = Color.parseColor("#1B1B1B")
                canvas.drawCircle(cx - r * 0.42f, y - r * 0.52f, r * 0.09f, paint)
                canvas.drawCircle(cx + r * 0.42f, y - r * 0.52f, r * 0.09f, paint)
                paint.color = Color.parseColor("#88FF8A80")
                canvas.drawCircle(cx - r * 0.52f, y + r * 0.14f, r * 0.16f, paint)
                canvas.drawCircle(cx + r * 0.52f, y + r * 0.14f, r * 0.16f, paint)
            }
        }
    }

    /** Cheerful pastel Rainbow Hearts with floating puffy hearts & twinkling sparkles! */
    private fun drawRainbowHeartsPattern(canvas: Canvas, w: Float, h: Float) {
        val heartColors = intArrayOf(
            Color.parseColor("#BBFF4081"),
            Color.parseColor("#BBFFAB40"),
            Color.parseColor("#BB7C4DFF"),
            Color.parseColor("#BB40C4FF"),
            Color.parseColor("#BB69F0AE")
        )
        for (i in 0 until 22) {
            val cx = ((i * 179) % 94 + 3) / 100f * w
            val cy = ((i * 263) % 94 + 3) / 100f * h + sin((phase + i * 0.9f).toDouble()).toFloat() * 18f
            val r = 14f + (i % 4) * 5f
            paint.color = heartColors[i % heartColors.size]
            val heart = Path().apply {
                moveTo(cx, cy + r * 0.9f)
                cubicTo(cx - r * 1.4f, cy, cx - r * 0.9f, cy - r * 1.1f, cx, cy - r * 0.35f)
                cubicTo(cx + r * 0.9f, cy - r * 1.1f, cx + r * 1.4f, cy, cx, cy + r * 0.9f)
                close()
            }
            canvas.drawPath(heart, paint)
        }
    }
}
