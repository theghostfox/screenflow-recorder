package com.screenflow.recorder.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.screenflow.recorder.util.RecordingMath
import kotlin.math.abs

/**
 * Leichtgewichtiges, frei verschiebbares Overlay-Steuerungsmenue ueber anderen Apps.
 * Bietet Live-Timer, Pause/Fortsetzen, Stopp und Einklapp-Funktion.
 */
class FloatingControlOverlay(
    private val context: Context,
    private val onPauseResumeClick: () -> Unit,
    private val onStopClick: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: LinearLayout? = null
    private var timerText: TextView? = null
    private var pauseButton: TextView? = null
    private var stopButton: TextView? = null
    private var statusDot: View? = null
    private var isExpanded = true
    private var isShowing = false

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (isShowing || !Settings.canDrawOverlays(context)) return

        val density = context.resources.displayMetrics.density
        val dp = { value: Int -> (value * density).toInt() }

        val windowParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(140)
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            elevation = dp(8).toFloat()
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6111827"))
                cornerRadius = dp(28).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
        }

        val dot = View(context).apply {
            this.layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply {
                marginEnd = dp(8)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#EF4444"))
            }
        }

        val timer = TextView(context).apply {
            text = "00:00"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, 0, dp(10), 0)
        }

        val pauseBtn = createChipButton(dp, "⏸", Color.parseColor("#374151")) {
            onPauseResumeClick()
        }

        val stopBtn = createChipButton(dp, "⏹", Color.parseColor("#DC2626")) {
            onStopClick()
        }.apply {
            (this.layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)
        }

        container.addView(dot)
        container.addView(timer)
        container.addView(pauseBtn)
        container.addView(stopBtn)

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = windowParams.x
                    initialY = windowParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    windowParams.x = initialX + dx
                    windowParams.y = initialY + dy
                    runCatching { windowManager.updateViewLayout(container, windowParams) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        toggleExpanded()
                    }
                    true
                }
                else -> false
            }
        }

        rootView = container
        timerText = timer
        pauseButton = pauseBtn
        stopButton = stopBtn
        statusDot = dot

        runCatching {
            windowManager.addView(container, windowParams)
            isShowing = true
        }
    }

    private fun createChipButton(
        dp: (Int) -> Int,
        symbol: String,
        bgColor: Int,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = symbol
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(bgColor)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun toggleExpanded() {
        isExpanded = !isExpanded
        val visibility = if (isExpanded) View.VISIBLE else View.GONE
        pauseButton?.visibility = visibility
        stopButton?.visibility = visibility
    }

    fun updateState(elapsedMillis: Long, paused: Boolean) {
        if (!isShowing) return
        timerText?.post {
            timerText?.text = RecordingMath.formatDuration(elapsedMillis)
            pauseButton?.text = if (paused) "▶" else "⏸"
            val dotColor = if (paused) Color.parseColor("#F59E0B") else Color.parseColor("#EF4444")
            (statusDot?.background as? GradientDrawable)?.setColor(dotColor)
        }
    }

    fun updateCountdown(seconds: Int) {
        if (!isShowing) return
        timerText?.post {
            timerText?.text = "Start in ${seconds}s"
        }
    }

    fun hide() {
        if (!isShowing) return
        rootView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        rootView = null
        timerText = null
        pauseButton = null
        stopButton = null
        statusDot = null
        isShowing = false
    }
}
