package com.rvassistant.android.voice

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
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
 * Siri-inspired dark-glass floating top popup card rendered over other apps when
 * SYSTEM_ALERT_WINDOW permission is granted. Features a lightweight native animated
 * glowing light-blue orb (ValueAnimator + SweepGradient) with clean lifecycle cleanup.
 */
class RvAssistantOverlay(
    private val context: Context,
    private val onOpenApp: () -> Unit,
    private val onDismiss: () -> Unit
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: View? = null
    private var titleView: TextView? = null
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
        title: String = "AARVI",
        message: String = "Haan Boss!",
        isActiveListening: Boolean = true,
        autoHideMs: Long = 0L
    ) {
        mainHandler.post {
            if (!canShow()) return@post
            cancelAutoHide()

            if (rootView == null) {
                buildView()
                val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = dp(40)
                }
                runCatching {
                    windowManager.addView(rootView, params)
                    rootView?.alpha = 0f
                    rootView?.translationY = -dp(18).toFloat()
                    rootView?.animate()
                        ?.alpha(1f)
                        ?.translationY(0f)
                        ?.setDuration(220L)
                        ?.start()
                }.onFailure {
                    rootView = null
                    orbView = null
                    return@post
                }
            }

            titleView?.text = title
            bodyView?.text = message
            orbView?.setActive(isActiveListening)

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
            val v = rootView ?: return@post
            runCatching { windowManager.removeView(v) }
            rootView = null
            titleView = null
            bodyView = null
            orbView = null
        }
    }

    private fun cancelAutoHide() {
        autoHideRunnable?.let { mainHandler.removeCallbacks(it) }
        autoHideRunnable = null
    }

    private fun buildView() {
        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), dp(0), dp(14), dp(0))
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            elevation = dp(14).toFloat()
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(Color.parseColor("#EC0A182B"))
                setStroke(dp(1), Color.parseColor("#6638BDF8"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val orb = SiriMiniOrbView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply {
                marginEnd = dp(10)
            }
        }
        orbView = orb

        val title = TextView(context).apply {
            text = "AARVI"
            setTextColor(Color.parseColor("#EAF4FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleView = title

        val openBtn = TextView(context).apply {
            text = "Open"
            setTextColor(Color.parseColor("#061322"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#38BDF8"))
            }
            setOnClickListener {
                hide()
                onOpenApp()
            }
        }

        val closeBtn = TextView(context).apply {
            text = "Close"
            setTextColor(Color.parseColor("#F87171"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(8)
            }
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#311A20"))
                setStroke(dp(1), Color.parseColor("#5C2832"))
            }
            setOnClickListener {
                hide()
                onDismiss()
            }
        }

        headerRow.addView(orb)
        headerRow.addView(title)
        headerRow.addView(openBtn)
        headerRow.addView(closeBtn)

        val body = TextView(context).apply {
            text = "Haan Boss!"
            setTextColor(Color.parseColor("#A2BCD8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(38), dp(6), 0, 0)
        }
        bodyView = body

        val glowBar = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(3)
            ).apply {
                topMargin = dp(10)
                marginStart = dp(18)
                marginEnd = dp(18)
            }
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.parseColor("#1D4ED8"),
                    Color.parseColor("#38BDF8"),
                    Color.parseColor("#BAE6FD"),
                    Color.parseColor("#38BDF8"),
                    Color.TRANSPARENT
                )
            ).apply {
                cornerRadius = dp(2).toFloat()
            }
        }

        card.addView(headerRow)
        card.addView(body)
        card.addView(glowBar)
        outer.addView(card)
        rootView = outer
        orb.startAnimation()
    }

    /**
     * Compact Siri-inspired spinning light-blue orb rendered cleanly on a Canvas View.
     */
    private class SiriMiniOrbView(context: Context) : View(context) {
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glowMatrix = Matrix()
        private var sweepShader: SweepGradient? = null
        private var coreShader: RadialGradient? = null
        private var rotationDeg = 0f
        private var isActive = true
        private var animator: ValueAnimator? = null

        fun setActive(active: Boolean) {
            isActive = active
            animator?.duration = if (active) 1800L else 4200L
            invalidate()
        }

        fun startAnimation() {
            if (animator != null) return
            animator = ValueAnimator.ofFloat(0f, 360f).apply {
                duration = if (isActive) 1800L else 4200L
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
                    Color.parseColor("#BAE6FD"),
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
            ringPaint.strokeWidth = r * 0.24f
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
