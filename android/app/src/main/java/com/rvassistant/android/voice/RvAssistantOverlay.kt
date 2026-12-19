package com.rvassistant.android.voice

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Apple Intelligence / Siri-inspired full-screen glowing light-blue border overlay
 * (touch-pass-through) paired with a minimal bottom glass pill containing only the
 * spinning light-blue mini-orb and concise live text.
 */
class RvAssistantOverlay(
    private val context: Context,
    private val onOpenApp: () -> Unit,
    private val onDismiss: () -> Unit
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var borderView: SiriEdgeBorderView? = null
    private var pillView: View? = null
    private var bodyView: TextView? = null
    private var orbView: SiriMiniOrbView? = null
    private var autoHideRunnable: Runnable? = null

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()

    fun canShow(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }

    fun show(
        title: String = "Vini",
        message: String = "Bolo...",
        isActiveListening: Boolean = true,
        autoHideMs: Long = 0L
    ) {
        mainHandler.post {
            if (!canShow()) return@post
            cancelAutoHide()

            val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            if (borderView == null) {
                val edge = SiriEdgeBorderView(context)
                val edgeParams = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    windowType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT
                )
                runCatching {
                    windowManager.addView(edge, edgeParams)
                    edge.alpha = 0f
                    edge.animate().alpha(1f).setDuration(140L).start()
                    edge.startAnimation()
                    borderView = edge
                }.onFailure {
                    borderView = null
                }
            }

            if (pillView == null) {
                buildPillView()
                val pillParams = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    windowType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    y = dp(42)
                }
                runCatching {
                    windowManager.addView(pillView, pillParams)
                    pillView?.alpha = 0f
                    pillView?.translationY = dp(16).toFloat()
                    pillView?.animate()
                        ?.alpha(1f)
                        ?.translationY(0f)
                        ?.setDuration(160L)
                        ?.start()
                }.onFailure {
                    pillView = null
                    orbView = null
                    return@post
                }
            }

            val cleanText = message.ifBlank { title }
            bodyView?.text = cleanText
            orbView?.setActive(isActiveListening)
            borderView?.setActive(isActiveListening)

            if (autoHideMs > 0L) {
                val r = Runnable { hide() }
                autoHideRunnable = r
                mainHandler.postDelayed(r, autoHideMs)
            }
        }
    }

    fun hide() {
        mainHandler.post {
            cancelAutoHide()
            orbView?.stopAnimation()
            borderView?.stopAnimation()
            borderView?.let { v -> runCatching { windowManager.removeView(v) } }
            pillView?.let { v -> runCatching { windowManager.removeView(v) } }
            borderView = null
            pillView = null
            bodyView = null
            orbView = null
        }
    }

    private fun cancelAutoHide() {
        autoHideRunnable?.let { mainHandler.removeCallbacks(it) }
        autoHideRunnable = null
    }

    private fun buildPillView() {
        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(9), dp(16), dp(9))
            elevation = dp(16).toFloat()
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(Color.parseColor("#E6071426"))
                setStroke(dp(1), Color.parseColor("#8838BDF8"))
            }
            setOnClickListener {
                hide()
                onOpenApp()
            }
            setOnLongClickListener {
                hide()
                onDismiss()
                true
            }
        }

        val orb = SiriMiniOrbView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply {
                marginEnd = dp(10)
            }
        }
        orbView = orb

        val body = TextView(context).apply {
            text = "Bolo..."
            setTextColor(Color.parseColor("#EAF4FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTypeface(null, Typeface.NORMAL)
            maxLines = 2
            maxWidth = dp(280)
            ellipsize = TextUtils.TruncateAt.END
        }
        bodyView = body

        pill.addView(orb)
        pill.addView(body)
        pillView = pill
        orb.startAnimation()
    }

    /**
     * Full-screen touch-pass-through glowing light-blue border line inspired by Siri / Apple Intelligence.
     */
    private class SiriEdgeBorderView(context: Context) : View(context) {
        private val outerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val midGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val crispEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val glowMatrix = Matrix()
        private val borderRect = RectF()
        private var sweepShader: SweepGradient? = null
        private var rotationDeg = 0f
        private var pulse = 1f
        private var isActive = true
        private var animator: ValueAnimator? = null

        private val cornerPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 28f, context.resources.displayMetrics
        )
        private val outerStrokePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 18f, context.resources.displayMetrics
        )
        private val midStrokePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 8f, context.resources.displayMetrics
        )
        private val crispStrokePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 3.2f, context.resources.displayMetrics
        )

        fun setActive(active: Boolean) {
            isActive = active
            animator?.duration = if (active) 2200L else 4200L
            invalidate()
        }

        fun startAnimation() {
            if (animator != null) return
            animator = ValueAnimator.ofFloat(0f, 360f).apply {
                duration = if (isActive) 2200L else 4200L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { anim ->
                    rotationDeg = anim.animatedValue as Float
                    val rad = Math.toRadians((rotationDeg * 2f).toDouble())
                    pulse = 0.78f + 0.22f * ((kotlin.math.sin(rad) + 1.0) / 2.0).toFloat()
                    invalidate()
                }
                start()
            }
        }

        fun stopAnimation() {
            animator?.cancel()
            animator = null
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val cx = w / 2f
            val cy = h / 2f
            sweepShader = SweepGradient(
                cx,
                cy,
                intArrayOf(
                    Color.parseColor("#38BDF8"),
                    Color.parseColor("#1D4ED8"),
                    Color.parseColor("#BAE6FD"),
                    Color.parseColor("#0EA5E9"),
                    Color.parseColor("#7DD3FC"),
                    Color.parseColor("#38BDF8")
                ),
                null
            )
            outerGlowPaint.shader = sweepShader
            midGlowPaint.shader = sweepShader
            crispEdgePaint.shader = sweepShader
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val cx = w / 2f
            val cy = h / 2f

            glowMatrix.setRotate(rotationDeg, cx, cy)
            sweepShader?.setLocalMatrix(glowMatrix)

            val activeBoost = if (isActive) 1f else 0.55f
            val inset = crispStrokePx / 2f
            borderRect.set(inset, inset, w - inset, h - inset)

            outerGlowPaint.strokeWidth = outerStrokePx * (0.85f + 0.2f * pulse)
            outerGlowPaint.alpha = (62 * pulse * activeBoost).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(borderRect, cornerPx, cornerPx, outerGlowPaint)

            midGlowPaint.strokeWidth = midStrokePx
            midGlowPaint.alpha = (130 * pulse * activeBoost).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(borderRect, cornerPx, cornerPx, midGlowPaint)

            crispEdgePaint.strokeWidth = crispStrokePx
            crispEdgePaint.alpha = (235 * activeBoost).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(borderRect, cornerPx, cornerPx, crispEdgePaint)
        }

        override fun onDetachedFromWindow() {
            stopAnimation()
            super.onDetachedFromWindow()
        }
    }

    /**
     * Compact Siri-inspired spinning light-blue orb rendered cleanly inside the floating pill.
     */
    private class SiriMiniOrbView(context: Context) : View(context) {
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glowMatrix = Matrix()
        private var sweepShader: SweepGradient? = null
        private var coreShader: RadialGradient? = null
        private var rotationDeg = 0f
        private var isActive = true
        private var animator: ValueAnimator? = null

        fun setActive(active: Boolean) {
            isActive = active
            animator?.duration = if (active) 1400L else 3600L
            invalidate()
        }

        fun startAnimation() {
            if (animator != null) return
            animator = ValueAnimator.ofFloat(0f, 360f).apply {
                duration = if (isActive) 1400L else 3600L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { anim ->
                    rotationDeg = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun stopAnimation() {
            animator?.cancel()
            animator = null
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val cx = w / 2f
            val cy = h / 2f
            val r = minOf(cx, cy)
            sweepShader = SweepGradient(
                cx,
                cy,
                intArrayOf(
                    Color.parseColor("#38BDF8"),
                    Color.parseColor("#1D4ED8"),
                    Color.parseColor("#BAE6FD"),
                    Color.parseColor("#0EA5E9"),
                    Color.parseColor("#38BDF8")
                ),
                null
            )
            coreShader = RadialGradient(
                cx * 0.85f,
                cy * 0.8f,
                r * 0.8f,
                intArrayOf(
                    Color.parseColor("#E0F2FE"),
                    Color.parseColor("#38BDF8"),
                    Color.parseColor("#0B355C")
                ),
                null,
                Shader.TileMode.CLAMP
            )
            ringPaint.shader = sweepShader
            corePaint.shader = coreShader
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val r = minOf(cx, cy)
            if (r <= 0f) return
            ringPaint.strokeWidth = r * 0.26f
            glowMatrix.setRotate(rotationDeg, cx, cy)
            sweepShader?.setLocalMatrix(glowMatrix)
            canvas.drawCircle(cx, cy, r * 0.82f, ringPaint)
            canvas.drawCircle(cx, cy, r * 0.56f, corePaint)
        }

        override fun onDetachedFromWindow() {
            stopAnimation()
            super.onDetachedFromWindow()
        }
    }
}
