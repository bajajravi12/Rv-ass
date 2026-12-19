package com.rvassistant.android.voice

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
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
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Hey-Google-style floating top popup card rendered over other apps when
 * SYSTEM_ALERT_WINDOW permission is granted. Uses pure native Android Views so it
 * stays ultra-lightweight and crash-free inside a background Service.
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
    private var dotView: View? = null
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
        title: String = "RV Assistant",
        message: String = "Listening...",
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
                    y = dp(38)
                }
                runCatching {
                    windowManager.addView(rootView, params)
                }.onFailure {
                    rootView = null
                    return@post
                }
            }

            titleView?.text = title
            bodyView?.text = message
            dotView?.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (isActiveListening) Color.parseColor("#1D4ED8") else Color.parseColor("#16A34A"))
            }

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
            val v = rootView ?: return@post
            runCatching { windowManager.removeView(v) }
            rootView = null
            titleView = null
            bodyView = null
            dotView = null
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
            elevation = dp(10).toFloat()
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#FFFFFF"))
                setStroke(dp(1), Color.parseColor("#DCE3EE"))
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

        val dot = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply {
                marginEnd = dp(8)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#1D4ED8"))
            }
        }
        dotView = dot

        val title = TextView(context).apply {
            text = "RV Assistant"
            setTextColor(Color.parseColor("#0E1117"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleView = title

        val openBtn = TextView(context).apply {
            text = "Open"
            setTextColor(Color.parseColor("#1D4ED8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#EFF6FF"))
            }
            setOnClickListener {
                hide()
                onOpenApp()
            }
        }

        val closeBtn = TextView(context).apply {
            text = "Close"
            setTextColor(Color.parseColor("#DC2626"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(8)
            }
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#FEF2F2"))
            }
            setOnClickListener {
                hide()
                onDismiss()
            }
        }

        headerRow.addView(dot)
        headerRow.addView(title)
        headerRow.addView(openBtn)
        headerRow.addView(closeBtn)

        val body = TextView(context).apply {
            text = "Listening..."
            setTextColor(Color.parseColor("#334155"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(8), 0, 0)
        }
        bodyView = body

        card.addView(headerRow)
        card.addView(body)
        outer.addView(card)
        rootView = outer
    }
}
