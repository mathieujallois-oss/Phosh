package com.phosh.launcher
import android.content.Context
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
/** Icône squircle brillante façon Maemo 5 / Hildon. */
object MaemoIcon {
    private val cache = HashMap<Int, BitmapDrawable>()
    fun apply(ctx: Context, icon: Drawable?): Drawable? {
        if (icon == null) return null
        val key = System.identityHashCode(icon)
        cache[key]?.let { return it }
        if (cache.size > 300) cache.clear()
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(0f, 0f, size.toFloat(), size.toFloat())
        val path = Path().apply { addRoundRect(rect, size * 0.26f, size * 0.26f, Path.Direction.CW) }
        canvas.save(); canvas.clipPath(path)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, size.toFloat(),
                Color.parseColor("#4A4A4A"), Color.parseColor("#161616"), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(rect, bg)
        val zoom = 1.30f; val inset = ((zoom - 1f) * size / 2f).toInt()
        val clone = icon.constantState?.newDrawable()?.mutate() ?: icon
        clone.setBounds(-inset, -inset, size + inset, size + inset)
        clone.draw(canvas)
        val gloss = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, size * 0.55f,
                Color.argb(90, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size * 0.55f, gloss)
        canvas.restore()
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = size * 0.014f
            color = Color.argb(120, 0, 0, 0)
        }
        canvas.drawPath(path, stroke)
        val out = BitmapDrawable(ctx.resources, bmp)
        cache[key] = out
        return out
    }
}
