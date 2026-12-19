/*
 * Ad Astra adaptation of Freefall's floating HUD mark renderer.
 * Original: https://github.com/colonelpanic8/freefall
 * Copyright (c) 2026 Ivan Malison; MIT License. See THIRD_PARTY_LICENSES.md.
 */
package com.astra.agent.automation

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import androidx.core.graphics.PathParser
import androidx.core.graphics.withTranslation

internal class AstraMarkView(context: Context) : View(context) {
    private val path: Path = PathParser.createPathFromPathData(MARK_PATH).apply {
        fillType = Path.FillType.EVEN_ODD
    }
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = AstraOverlayPalette.BLUE
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFF702D.toInt()
    }

    var markColor: Int = AstraOverlayPalette.BLUE
        set(value) {
            field = value
            markPaint.color = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom).toFloat()
        if (size <= 0f) return
        val scale = size / 128f
        canvas.withTranslation(
            paddingLeft + (width - paddingLeft - paddingRight - size) / 2f,
            paddingTop + (height - paddingTop - paddingBottom - size) / 2f,
        ) {
            scale(scale, scale)
            drawPath(path, markPaint)
            drawCircle(96.5f, 98.5f, 13.5f, dotPaint)
        }
    }

    private companion object {
        const val MARK_PATH =
            "M3,113 L17,73 H6 L13,52 H24 C33,25 47,14 72,14 Q55,27 47,52 H63 Q75,14 105,14 H124 " +
            "L117,35 H105 Q92,35 87,52 H111 L104,73 H80 L74,90 C70,102 60,111 42,113 L56,73 " +
            "H40 L34,90 C30,102 20,111 3,113 Z"
    }
}
