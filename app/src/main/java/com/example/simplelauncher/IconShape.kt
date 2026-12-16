package com.example.simplelauncher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable

/** Corner radius as this fraction of the icon edge; the on-screen shape uses the same fraction. */
const val ICON_CORNER_FRACTION = 0.2f

/**
 * Converts an app icon into a rounded-square bitmap. For adaptive icons the raw layers are
 * drawn and clipped to this shape; legacy icons are centered on a white square.
 */
fun roundedIcon(icon: Drawable, px: Int): Bitmap {
    val content = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(content)
    if (icon is AdaptiveIconDrawable) {
        // Layers are 108dp; the visible area is the central 72dp. Draw with 25% overflow on each side.
        val extra = px / 4
        for (layer in listOfNotNull(icon.background, icon.foreground)) {
            layer.setBounds(-extra, -extra, px + extra, px + extra)
            layer.draw(canvas)
        }
    } else {
        canvas.drawColor(AndroidColor.WHITE)
        val inset = (px * 0.2f).toInt()
        icon.setBounds(inset, inset, px - inset, px - inset)
        icon.draw(canvas)
    }
    // Draw the anti-aliased shape first, then stamp the icon only onto it (SRC_IN).
    val result = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    Canvas(result).apply {
        val r = px * ICON_CORNER_FRACTION
        drawRoundRect(0f, 0f, px.toFloat(), px.toFloat(), r, r, Paint(Paint.ANTI_ALIAS_FLAG))
        drawBitmap(content, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) })
    }
    content.recycle()
    return result
}
