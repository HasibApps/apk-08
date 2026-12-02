package com.veax.ai.utils

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View

/**
 * Subtle press animation (scale down on touch, spring back on release).
 * Returns false from the touch listener so normal click handling is unaffected.
 */
@SuppressLint("ClickableViewAccessibility")
fun View.applyPressAnimation(pressedScale: Float = 0.94f) {
    setOnTouchListener { v, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN ->
                v.animate().scaleX(pressedScale).scaleY(pressedScale).setDuration(90).start()

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
        }
        false
    }
}

/** Cross-fades between two views with a small scale pop, used for the voice <-> send swap. */
fun crossfade(show: View, hide: View) {
    hide.animate().cancel()
    show.animate().cancel()

    hide.animate()
        .alpha(0f).scaleX(0.6f).scaleY(0.6f)
        .setDuration(110)
        .withEndAction { if (hide.alpha == 0f) hide.visibility = View.GONE }
        .start()

    show.apply {
        visibility = View.VISIBLE
        alpha = 0f
        scaleX = 0.6f
        scaleY = 0.6f
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start()
    }
}
