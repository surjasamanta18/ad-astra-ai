package com.astra.agent.automation

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.roundToInt

/**
 * A non-interactive, visual pointer for an explicitly started Ad Astra session.
 *
 * The window never receives touch input and never performs actions itself. All
 * actual interaction must go through the separately permissioned accessibility
 * action dispatcher and its approval policy.
 */
internal class AstraCursorOverlay(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(WindowManager::class.java)
        ?: error("WindowManager unavailable")
    private val density = appContext.resources.displayMetrics.density
    private var view: CursorView? = null
    private var params: WindowManager.LayoutParams? = null

    val isVisible: Boolean get() = view?.isAttachedToWindow == true

    /** Adds the cursor only after the user has granted Android overlay access. */
    fun show(x: Float, y: Float): Boolean {
        if (!Settings.canDrawOverlays(appContext)) return false
        val existing = view
        if (existing != null) {
            moveTo(x, y)
            existing.visibility = View.VISIBLE
            return true
        }

        val cursor = CursorView(appContext, density)
        val size = (28f * density).roundToInt()
        val layout = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x.roundToInt().coerceAtLeast(0)
            this.y = y.roundToInt().coerceAtLeast(0)
            title = "Ad Astra cursor"
        }

        return try {
            manager.addView(cursor, layout)
            view = cursor
            params = layout
            activeOverlay = this
            true
        } catch (_: SecurityException) {
            false
        } catch (_: WindowManager.BadTokenException) {
            false
        } catch (_: WindowManager.InvalidDisplayException) {
            false
        }
    }

    /** Updates the visual pointer position; coordinates are screen pixels. */
    fun moveTo(x: Float, y: Float): Boolean {
        val cursor = view ?: return false
        val layout = params ?: return false
        layout.x = x.roundToInt().coerceAtLeast(0)
        layout.y = y.roundToInt().coerceAtLeast(0)
        return try {
            manager.updateViewLayout(cursor, layout)
            true
        } catch (_: IllegalArgumentException) {
            close()
            false
        } catch (_: SecurityException) {
            close()
            false
        }
    }

    fun hide() {
        view?.visibility = View.INVISIBLE
    }

    fun setVisible(visible: Boolean) {
        view?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    /** Removes the overlay and releases its WindowManager reference. */
    fun close() {
        val cursor = view ?: return
        view = null
        params = null
        if (activeOverlay === this) activeOverlay = null
        runCatching { manager.removeViewImmediate(cursor) }
    }

    companion object {
        @Volatile private var activeOverlay: AstraCursorOverlay? = null

        /** Moves the visible pointer to a screen-space target selected by an approved action. */
        fun moveActiveTo(x: Float, y: Float): Boolean = activeOverlay?.moveTo(x, y) == true

        fun hideActive() { activeOverlay?.hide() }
    }

    private class CursorView(
        context: Context,
        private val density: Float,
    ) : View(context) {
        private val outer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF071A38.toInt()
            style = Paint.Style.FILL
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF55B8FF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2f * density
        }
        private val center = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.FILL
        }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x22006BFF)
            }
            contentDescription = "Ad Astra visual cursor"
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = minOf(width, height) * 0.38f
            canvas.drawCircle(cx, cy, radius + density, outer)
            canvas.drawCircle(cx, cy, radius, ring)
            canvas.drawCircle(cx, cy, 3f * density, center)
        }
    }
}
