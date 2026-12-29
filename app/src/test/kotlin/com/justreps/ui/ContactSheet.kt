package com.justreps.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import java.io.File

/** Labelled grids of screenshots for review (Robolectric native graphics). */
internal object ContactSheet {
    private const val CELL = 300
    private const val CAPTION = 30
    private const val GAP = 12
    private const val TITLE = 48

    /** One titled block: shots scaled to [CELL] px tall with captions, [perRow] per row. */
    fun strip(title: String, shots: List<Pair<String, Bitmap>>, perRow: Int = 8): Bitmap {
        val rows = shots.chunked(perRow)
        val cellW = CELL + GAP
        val rowH = CELL + CAPTION + GAP
        val out = Bitmap.createBitmap(perRow * cellW + GAP, TITLE + rows.size * rowH + GAP, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(android.graphics.Color.rgb(24, 24, 24))
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 19f }
        val head = Paint(text).apply { textSize = 30f; isFakeBoldText = true }
        c.drawText(title, GAP.toFloat(), TITLE - 12f, head)
        val scale = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        rows.forEachIndexed { ri, row ->
            row.forEachIndexed { ci, (name, bmp) ->
                val x = GAP + ci * cellW
                val y = TITLE + ri * rowH
                val w = (bmp.width * CELL.toFloat() / bmp.height).toInt().coerceAtMost(CELL)
                c.drawBitmap(bmp, null, Rect(x, y, x + w, y + CELL), scale)
                c.drawText(name, x.toFloat(), (y + CELL + CAPTION - 8).toFloat(), text)
            }
        }
        return out
    }

    /** Stacks the existing [strips] top to bottom into [out]. */
    fun stack(strips: List<File>, out: File) {
        val images = strips.filter { it.exists() }.map { BitmapFactory.decodeFile(it.path) }
        if (images.isEmpty()) return
        val sheet = Bitmap.createBitmap(images.maxOf { it.width }, images.sumOf { it.height }, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet)
        c.drawColor(android.graphics.Color.rgb(24, 24, 24))
        var y = 0
        images.forEach { c.drawBitmap(it, 0f, y.toFloat(), null); y += it.height }
        out.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
