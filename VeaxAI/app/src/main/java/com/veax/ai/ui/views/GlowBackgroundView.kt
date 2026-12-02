package com.veax.ai.ui.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/**
 * Full-screen decorative background: deep navy base, large purple curved shapes in the
 * top-right and bottom-right corners, and soft neon glows. Everything is computed from the
 * view size so it scales to any screen, and it is drawn once per size change (no animation,
 * no battery cost).
 */
class GlowBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val topLeftGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blobOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blobInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blobEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * resources.displayMetrics.density
    }
    private val bottomGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val waveEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * resources.displayMetrics.density
    }

    private val blobOuterPath = Path()
    private val blobInnerPath = Path()
    private val blobEdgePath = Path()
    private val wavePath = Path()
    private val waveEdgePath = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        val wf = w.toFloat()
        val hf = h.toFloat()

        // Base: navy, slightly lighter at the very top and bottom.
        basePaint.shader = LinearGradient(
            0f, 0f, 0f, hf,
            intArrayOf(0xFF0A0443.toInt(), 0xFF040222.toInt(), 0xFF020016.toInt(), 0xFF05032A.toInt(), 0xFF0C0548.toInt()),
            floatArrayOf(0f, 0.17f, 0.5f, 0.84f, 1f),
            Shader.TileMode.CLAMP
        )

        // Soft glow in the top-left corner.
        topLeftGlowPaint.shader = RadialGradient(
            0f, 0f, wf * 0.55f,
            intArrayOf(0x806000FF.toInt(), 0x00000000),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        // Top-right: a large darker shape with a brighter shape layered on it.
        blobOuterPath.reset()
        blobOuterPath.moveTo(wf * 0.42f, 0f)
        blobOuterPath.cubicTo(wf * 0.56f, hf * 0.075f, wf * 0.80f, hf * 0.14f, wf, hf * 0.168f)
        blobOuterPath.lineTo(wf, 0f)
        blobOuterPath.close()
        blobOuterPaint.shader = LinearGradient(
            wf * 0.42f, 0f, wf, hf * 0.17f,
            0xCC1B0A6E.toInt(), 0xE63A10C0.toInt(),
            Shader.TileMode.CLAMP
        )

        blobInnerPath.reset()
        blobInnerPath.moveTo(wf * 0.70f, 0f)
        blobInnerPath.cubicTo(wf * 0.70f, hf * 0.095f, wf * 0.86f, hf * 0.15f, wf, hf * 0.156f)
        blobInnerPath.lineTo(wf, 0f)
        blobInnerPath.close()
        blobInnerPaint.shader = LinearGradient(
            wf * 0.7f, 0f, wf, hf * 0.16f,
            0xE64B00FF.toInt(), 0xF27000FF.toInt(),
            Shader.TileMode.CLAMP
        )

        blobEdgePath.reset()
        blobEdgePath.moveTo(wf * 0.70f, 0f)
        blobEdgePath.cubicTo(wf * 0.70f, hf * 0.095f, wf * 0.86f, hf * 0.15f, wf, hf * 0.156f)
        blobEdgePaint.shader = LinearGradient(
            wf * 0.7f, 0f, wf, hf * 0.16f,
            0x00A56BFF, 0xB38B5CFF.toInt(),
            Shader.TileMode.CLAMP
        )

        // Bottom: soft purple glow rising from the bottom edge.
        bottomGlowPaint.shader = RadialGradient(
            wf * 0.5f, hf, wf * 0.85f,
            intArrayOf(0x664B00FF, 0x00000000),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        // Bottom-right: a swooping curved shape.
        wavePath.reset()
        wavePath.moveTo(0f, hf * 0.965f)
        wavePath.cubicTo(wf * 0.38f, hf * 0.93f, wf * 0.72f, hf * 0.87f, wf, hf * 0.793f)
        wavePath.lineTo(wf, hf)
        wavePath.lineTo(0f, hf)
        wavePath.close()
        wavePaint.shader = LinearGradient(
            wf, hf * 0.79f, wf * 0.2f, hf,
            0x8C6A1BFF.toInt(), 0x1A4B00FF,
            Shader.TileMode.CLAMP
        )

        waveEdgePath.reset()
        waveEdgePath.moveTo(0f, hf * 0.965f)
        waveEdgePath.cubicTo(wf * 0.38f, hf * 0.93f, wf * 0.72f, hf * 0.87f, wf, hf * 0.793f)
        waveEdgePaint.shader = LinearGradient(
            0f, 0f, wf, 0f,
            0x007000FF, 0x998B5CFF.toInt(),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val wf = width.toFloat()
        val hf = height.toFloat()
        canvas.drawRect(0f, 0f, wf, hf, basePaint)
        canvas.drawRect(0f, 0f, wf, hf, topLeftGlowPaint)
        canvas.drawPath(blobOuterPath, blobOuterPaint)
        canvas.drawPath(blobInnerPath, blobInnerPaint)
        canvas.drawPath(blobEdgePath, blobEdgePaint)
        canvas.drawRect(0f, 0f, wf, hf, bottomGlowPaint)
        canvas.drawPath(wavePath, wavePaint)
        canvas.drawPath(waveEdgePath, waveEdgePaint)
    }
}
