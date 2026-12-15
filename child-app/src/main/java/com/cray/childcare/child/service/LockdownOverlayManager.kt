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
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.cray.childcare.shared.model.LockWallpaper
import com.cray.childcare.shared.model.MockingStyle
import com.cray.childcare.shared.ui.MockingSoundPlayer
import kotlin.math.PI
import kotlin.math.sin

/**
 * Displays an un-dismissible full-screen animated Mocking Face overlay over all other apps
 * when a child's screen time is up, bedtime starts, or parent triggers remote lockdown.
 */
class LockdownOverlayManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var overlayView: View? = null
    private var warningBannerView: View? = null
    private var faceView: AnimatedMockingFaceView? = null
    private var wallpaperView: AnimatedWallpaperView? = null
    private var messageTextView: TextView? = null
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
            windowManager.addView(banner, params)
            warningBannerView = banner
            mainHandler.postDelayed({ dismissWarningBanner() }, 8000L)
        } catch (_: Exception) {
        }
    }

    fun dismissWarningBanner() {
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
        allowedPackages: List<String> = emptyList(),
        onLaunchAllowedApp: (String) -> Unit = {},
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

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(44), dp(24), dp(32))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        container.addView(root)

        val badge = TextView(context).apply {
            text = reasonTitle.uppercase()
            setTextColor(badgeTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(6), dp(16), dp(6))
        }
        root.addView(badge)

        val animatedFace = AnimatedMockingFaceView(context, style).apply {
            layoutParams = LinearLayout.LayoutParams(dp(280), dp(250)).apply {
                topMargin = dp(6)
                bottomMargin = dp(6)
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        root.addView(titleView)

        val msgBg = GradientDrawable().apply {
            setColor(msgCardColor)
            cornerRadius = dp(18).toFloat()
        }
        val msgView = TextView(context).apply {
            text = message.ifBlank { "Haha! Time's up! Go play outside!" }
            setTextColor(msgTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = msgBg
            setPadding(dp(18), dp(12), dp(18), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(20)
            }
        }
        messageTextView = msgView
        currentStyle = style
        currentPlaySound = playSound
        root.addView(msgView)

        // Inline Parent PIN Unlock container (hidden until tapped)
        val pinContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        }

        val pinInput = EditText(context).apply {
            hint = "Enter Parent PIN"
            setHintTextColor(if (isDarkBg) Color.parseColor("#BDBDBD") else Color.parseColor("#6A1B9A"))
            setTextColor(primaryTextColor)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            layoutParams = LinearLayout.LayoutParams(dp(200), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        pinContainer.addView(pinInput)

        val verifyBtn = Button(context).apply {
            text = "Unlock Device"
            setBackgroundColor(Color.parseColor("#00A896"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dp(200), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            }
            setOnClickListener {
                if (pinInput.text.toString().trim() == expectedPin) {
                    dismiss()
                    onParentUnlocked()
                } else {
                    pinInput.setText("")
                    Toast.makeText(context, "Wrong Parent PIN!", Toast.LENGTH_SHORT).show()
                    if (playSound) MockingSoundPlayer.playFunnyTaunt(style)
                }
            }
        }
        pinContainer.addView(verifyBtn)

        val emergencyBtn = Button(context).apply {
            text = "📞 Emergency Call / Dialer"
            setBackgroundColor(Color.parseColor("#2E7D32"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dp(230), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
            setOnClickListener {
                dismiss()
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
                        dismiss()
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launch)
                        onLaunchAllowedApp(firstPkg)
                    }
                }
            }
            root.addView(allowedBtn)
        }

        val unlockToggleBtn = Button(context).apply {
            text = "Parent Unlock"
            setBackgroundColor(if (isDarkBg) Color.parseColor("#33FFFFFF") else Color.parseColor("#CC7B1FA2"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dp(180), LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnClickListener {
                pinContainer.visibility = if (pinContainer.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }
        root.addView(unlockToggleBtn)
        root.addView(pinContainer)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_FULLSCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        try {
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

    fun dismiss() {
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
    private var animator: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    fun startAnimation() {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, (2 * PI).toFloat()).apply {
            duration = 2400L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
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
        if (w <= 0f || h <= 0f) return

        // Base background gradient
        val colors = when (wallpaper) {
            LockWallpaper.PINK_CHICKS -> intArrayOf(
                Color.parseColor("#FCE4EC"),
                Color.parseColor("#F8BBD0"),
                Color.parseColor("#F48FB1")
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
}
