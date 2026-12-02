package com.example.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/**
 * Custom futuristic Veax AI background view rendering deep navy gradients,
 * large abstract curved purple shapes, and soft neon purple glows.
 */
class VeaxBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val curvePaint1 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val curvePaint2 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bottomWavePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bottomGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val topRightCurvePath = Path()
    private val topRightOuterArcPath = Path()
    private val bottomWavePath = Path()

    private var cachedW = 0f
    private var cachedH = 0f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (w != cachedW || h != cachedH) {
            cachedW = w
            cachedH = h
            setupShadersAndPaths(w, h)
        }

        // 1. Deep navy base
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // 2. Top-left subtle neon violet halo
        canvas.drawCircle(w * 0.08f, h * 0.02f, w * 0.65f, glowPaint)

        // 3. Top-right large abstract curved purple ribbon & inner crescent
        canvas.drawPath(topRightOuterArcPath, curvePaint1)
        canvas.drawPath(topRightCurvePath, curvePaint2)

        // 4. Bottom-right smooth curved diagonal purple sweep
        canvas.drawPath(bottomWavePath, bottomWavePaint)

        // 5. Soft purple glow beneath the bottom input pill
        canvas.drawCircle(w * 0.50f, h * 0.94f, w * 0.52f, bottomGlowPaint)
    }

    private fun setupShadersAndPaths(w: Float, h: Float) {
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                Color.parseColor("#080424"),
                Color.parseColor("#05051B"),
                Color.parseColor("#040316")
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )

        glowPaint.shader = RadialGradient(
            w * 0.08f, h * 0.02f, w * 0.65f,
            intArrayOf(
                Color.parseColor("#664B00FF"),
                Color.parseColor("#227000FF"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )

        // Outer top-right sweeping arc
        topRightOuterArcPath.reset()
        topRightOuterArcPath.moveTo(w * 0.36f, 0f)
        topRightOuterArcPath.cubicTo(
            w * 0.42f, h * 0.14f,
            w * 0.68f, h * 0.18f,
            w, h * 0.17f
        )
        topRightOuterArcPath.lineTo(w, 0f)
        topRightOuterArcPath.close()

        curvePaint1.shader = LinearGradient(
            w * 0.4f, 0f, w, h * 0.18f,
            intArrayOf(
                Color.parseColor("#2A1268"),
                Color.parseColor("#7000FF"),
                Color.parseColor("#5C00D6")
            ),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )

        // Secondary overlapping top-right inner curve
        topRightCurvePath.reset()
        topRightCurvePath.moveTo(w * 0.68f, 0f)
        topRightCurvePath.cubicTo(
            w * 0.60f, h * 0.10f,
            w * 0.78f, h * 0.21f,
            w, h * 0.22f
        )
        topRightCurvePath.lineTo(w, 0f)
        topRightCurvePath.close()

        curvePaint2.shader = RadialGradient(
            w * 0.92f, h * 0.07f, w * 0.45f,
            intArrayOf(
                Color.parseColor("#668B00FF"),
                Color.parseColor("#334B00FF"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )

        // Bottom-right diagonal wave rising from lower-left to mid-right
        bottomWavePath.reset()
        bottomWavePath.moveTo(0f, h * 0.88f)
        bottomWavePath.cubicTo(
            w * 0.40f, h * 0.88f,
            w * 0.72f, h * 0.79f,
            w, h * 0.75f
        )
        bottomWavePath.lineTo(w, h)
        bottomWavePath.lineTo(0f, h)
        bottomWavePath.close()

        bottomWavePaint.shader = LinearGradient(
            w * 0.2f, h, w, h * 0.75f,
            intArrayOf(
                Color.parseColor("#110738"),
                Color.parseColor("#447000FF"),
                Color.parseColor("#554B00FF")
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )

        bottomGlowPaint.shader = RadialGradient(
            w * 0.50f, h * 0.94f, w * 0.52f,
            intArrayOf(
                Color.parseColor("#557000FF"),
                Color.parseColor("#224B00FF"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }
}
