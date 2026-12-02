package com.example.ui.voice

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class VoiceOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class Mode { IDLE, LISTENING, THINKING, SPEAKING }

    private var mode: Mode = Mode.IDLE
    private var phase = 0f
    private var audioLevel = 0.2f

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 6f
    }

    private val animator = ValueAnimator.ofFloat(0f, (2 * PI).toFloat()).apply {
        duration = 2800L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    fun setMode(newMode: Mode) {
        mode = newMode
        invalidate()
    }

    fun setAudioLevel(rmsDb: Float) {
        audioLevel = ((rmsDb + 2f) / 12f).coerceIn(0.15f, 1.0f)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val baseRadius = (minOf(width, height) * 0.28f)
        val pulseAmp = when (mode) {
            Mode.IDLE -> 0.04f
            Mode.LISTENING -> 0.14f * audioLevel
            Mode.THINKING -> 0.09f
            Mode.SPEAKING -> 0.16f
        }
        val radius = baseRadius * (1f + pulseAmp * sin(phase))

        val outerColor = when (mode) {
            Mode.SPEAKING -> Color.parseColor("#00D9FF")
            Mode.THINKING -> Color.parseColor("#8B00FF")
            else -> Color.parseColor("#7000FF")
        }

        haloPaint.shader = RadialGradient(
            cx, cy, radius * 1.95f,
            intArrayOf(
                Color.argb(140, Color.red(outerColor), Color.green(outerColor), Color.blue(outerColor)),
                Color.argb(40, 112, 0, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius * 1.95f, haloPaint)

        orbPaint.shader = RadialGradient(
            cx - radius * 0.25f, cy - radius * 0.25f, radius * 1.2f,
            intArrayOf(
                Color.parseColor("#C77DFF"),
                Color.parseColor("#7000FF"),
                Color.parseColor("#2A0080")
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, orbPaint)

        // Glowing circular audio waveform bars around orb
        val barCount = 36
        wavePaint.color = if (mode == Mode.SPEAKING) Color.parseColor("#00D9FF") else Color.parseColor("#B388FF")
        val ringRadius = radius * 1.24f
        val maxBar = when (mode) {
            Mode.IDLE -> 8f
            Mode.LISTENING -> 34f * audioLevel
            Mode.THINKING -> 20f
            Mode.SPEAKING -> 32f
        }
        for (i in 0 until barCount) {
            val angle = (2.0 * PI * i / barCount).toFloat()
            val waveFactor = 0.5f + 0.5f * sin(phase * 2f + i * 0.45f)
            val len = 6f + maxBar * waveFactor
            val sx = cx + ringRadius * cos(angle)
            val sy = cy + ringRadius * sin(angle)
            val ex = cx + (ringRadius + len) * cos(angle)
            val ey = cy + (ringRadius + len) * sin(angle)
            canvas.drawLine(sx, sy, ex, ey, wavePaint)
        }
    }
}
