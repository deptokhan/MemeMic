package com.mememic.app

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.TextView

/** Shared look for the app screen and the in-game panel: dark "gaming" theme with gradient tiles. */
object Ui {
    const val BG = 0xFF0B0B0F.toInt()
    const val SURFACE = 0xFF16151A.toInt()
    const val SURFACE2 = 0xFF222027.toInt()
    const val STROKE = 0xFF3D3422.toInt()
    const val TEXT = 0xFFFAF6EC.toInt()
    const val MUTED = 0xFFA9A290.toInt()
    const val ACCENT1 = 0xFFD99A14.toInt()
    const val ACCENT2 = 0xFFA8660A.toInt()
    const val GOLD_EDGE = 0x99E8B84A.toInt()
    const val GREEN = 0xFF2ED47A.toInt()
    const val RED = 0xFFFF4D5E.toInt()
    const val AMBER = 0xFFFFC93C.toInt()

    /** Gradient pairs for meme tiles */
    private val TILE = arrayOf(
        intArrayOf(0xFF3B2F7E.toInt(), 0xFF17132E.toInt()),
        intArrayOf(0xFF0B4F6C.toInt(), 0xFF0A1F2E.toInt()),
        intArrayOf(0xFF0F5C46.toInt(), 0xFF08231C.toInt()),
        intArrayOf(0xFF7A4A08.toInt(), 0xFF2A1A05.toInt()),
        intArrayOf(0xFF6E1F52.toInt(), 0xFF270B1E.toInt()),
        intArrayOf(0xFF7F1D2D.toInt(), 0xFF2B0A10.toInt()),
        intArrayOf(0xFF1E3A8A.toInt(), 0xFF0C1638.toInt()),
        intArrayOf(0xFF4A4458.toInt(), 0xFF1A1822.toInt()),
    )

    /** Same sound -> same colors everywhere (based on its id) */
    fun tileColors(id: String) = TILE[(id.hashCode() and 0x7fffffff) % TILE.size]

    fun dp(ctx: Context, v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics)
    fun dpi(ctx: Context, v: Float) = dp(ctx, v).toInt()

    fun rounded(color: Int, radius: Float, stroke: Int = 0, strokeW: Int = 0) = GradientDrawable().apply {
        cornerRadius = radius; setColor(color)
        if (strokeW > 0) setStroke(strokeW, stroke)
    }

    fun gradient(c1: Int, c2: Int, radius: Float, orientation: GradientDrawable.Orientation = GradientDrawable.Orientation.TL_BR) =
        GradientDrawable(orientation, intArrayOf(c1, c2)).apply { cornerRadius = radius }

    /** Background with touch ripple */
    fun pressable(bg: android.graphics.drawable.Drawable, radius: Float) =
        RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), bg, rounded(Color.WHITE, radius))

    fun label(ctx: Context, text: String, sp: Float, color: Int = TEXT, bold: Boolean = false) = TextView(ctx).apply {
        this.text = text; textSize = sp; setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        includeFontPadding = false
    }

    /**
     * A meme tile: gradient background, name, and a white progress fill that sweeps across while the
     * sound plays. Call [Tile.playing] with the clip length to animate it.
     */
    interface Playable {
        val id: String
        val isPlaying: Boolean
        fun playing(ms: Long)
        fun stop()
    }

    class Tile(ctx: Context, override val id: String, name: String, private val radius: Float, textSp: Float, sub: String? = null) : FrameLayout(ctx), Playable {
        private val bg: GradientDrawable
        private var frame: GradientDrawable
        private val clip = ClipDrawable(ColorDrawable(0x55FFC93C), Gravity.START, ClipDrawable.HORIZONTAL)
        private var anim: ValueAnimator? = null
        private val strokeW = dpi(ctx, 2f)
        val title: TextView

        init {
            val c = tileColors(id)
            bg = gradient(c[0], c[1], radius)
            frame = bg
            frame.setStroke(dpi(ctx, 1.2f), GOLD_EDGE)
            val layers = LayerDrawable(arrayOf(bg, clip))
            background = pressable(layers, radius)
            clipToOutline = true
            title = label(ctx, name, textSp, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setShadowLayer(dp(ctx, 3f), 0f, dp(ctx, 1f), 0x66000000)
            }
            addView(title, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
                val p = dpi(ctx, 8f)
                if (sub != null) setMargins(p, dpi(ctx, 30f), p, dpi(ctx, 28f)) else setMargins(dpi(ctx, 5f), dpi(ctx, 1f), dpi(ctx, 5f), dpi(ctx, 1f))
            })
            if (sub != null) addView(label(ctx, sub, 11f, 0xD9FFFFFF.toInt(), true),
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
                    bottomMargin = dpi(ctx, 10f); marginStart = dpi(ctx, 12f)
                })
        }

        /** Show a picture behind the name; progress and border are then drawn on top of it */
        fun setImage(bmp: android.graphics.Bitmap) {
            addView(android.widget.ImageView(context).apply {
                setImageBitmap(bmp); scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                setColorFilter(0x40000000, android.graphics.PorterDuff.Mode.SRC_ATOP)
            }, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            frame = rounded(Color.TRANSPARENT, radius, GOLD_EDGE, dpi(context, 1.2f))
            foreground = LayerDrawable(arrayOf(frame, clip))
        }

        override fun playing(ms: Long) {
            anim?.cancel()
            frame.setStroke(strokeW, Color.WHITE)
            anim = ValueAnimator.ofInt(0, 10000).apply {
                duration = ms.coerceAtLeast(200); interpolator = LinearInterpolator()
                addUpdateListener { clip.level = it.animatedValue as Int }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: android.animation.Animator) { reset() }
                    override fun onAnimationCancel(a: android.animation.Animator) { reset() }
                })
                start()
            }
            animate().scaleX(0.94f).scaleY(0.94f).setDuration(70).withEndAction { animate().scaleX(1f).scaleY(1f).setDuration(110) }
        }

        override fun stop() { anim?.cancel(); reset() }
        override val isPlaying get() = anim?.isRunning == true
        private fun reset() { clip.level = 0; frame.setStroke(dpi(context, 1.2f), GOLD_EDGE) }
    }

    /**
     * Compact list row for the in-game panel: colour dot, name (one line), length. While playing, the
     * row fills with the meme's colour from left to right and shows ■ (tap again to stop).
     */
    class Row(ctx: Context, override val id: String, name: String, lengthMs: Long, k: Float, fav: Boolean = false, compact: Boolean = false) : android.widget.LinearLayout(ctx), Playable {
        private val base = rounded(SURFACE2, dp(ctx, 10f * k))
        private val c = tileColors(id)
        private val fill = ClipDrawable(gradient((c[0] and 0x00FFFFFF) or 0x99000000.toInt(), (c[1] and 0x00FFFFFF) or 0x99000000.toInt(),
            dp(ctx, 10f * k), GradientDrawable.Orientation.LEFT_RIGHT), Gravity.START, ClipDrawable.HORIZONTAL)
        private var anim: ValueAnimator? = null
        private val tail: TextView
        private val len = if (compact) "" else "%.1fs".format(lengthMs / 1000f)
        override val isPlaying get() = anim?.isRunning == true

        init {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = pressable(LayerDrawable(arrayOf(base, fill)), dp(ctx, 10f * k))
            val px = dpi(ctx, 9f * k)
            setPadding(px, 0, px, 0)
            if (fav) addView(label(ctx, "★", 11f * k, 0xFFFFD54A.toInt(), true), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dpi(ctx, 6f * k) })
            else addView(View(ctx).apply { background = gradient(c[0], c[1], dp(ctx, 4f * k)) },
                LayoutParams(dpi(ctx, 8f * k), dpi(ctx, 8f * k)).apply { marginEnd = dpi(ctx, 8f * k) })
            addView(label(ctx, name, 12.5f * k, TEXT, true).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            tail = label(ctx, len, 10.5f * k, MUTED, true)
            addView(tail, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dpi(ctx, if (compact) 2f else 6f * k) })
        }

        override fun playing(ms: Long) {
            anim?.cancel()
            base.setStroke(dpi(context, 1.5f), c[0])
            tail.text = "■"; tail.setTextColor(Color.WHITE)
            anim = ValueAnimator.ofInt(0, 10000).apply {
                duration = ms.coerceAtLeast(200); interpolator = LinearInterpolator()
                addUpdateListener { fill.level = it.animatedValue as Int }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: android.animation.Animator) { reset() }
                    override fun onAnimationCancel(a: android.animation.Animator) { reset() }
                })
                start()
            }
        }

        override fun stop() { anim?.cancel(); reset() }
        private fun reset() { fill.level = 0; base.setStroke(0, Color.TRANSPARENT); tail.text = len; tail.setTextColor(MUTED) }
    }

    /** Sideways-scrolling row of playlist tabs */
    fun tabs(ctx: Context, names: List<String>, selected: String, k: Float, onPick: (String) -> Unit,
             onLong: ((String) -> Unit)? = null, onAdd: (() -> Unit)? = null): View {
        val row = android.widget.LinearLayout(ctx)
        fun chip(text: String, on: Boolean, click: () -> Unit) = label(ctx, text, 12f * k, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; maxLines = 1
            setPadding(dpi(ctx, 12f * k), 0, dpi(ctx, 12f * k), 0)
            val r = dp(ctx, 14f * k)
            background = pressable(if (on) gradient(ACCENT1, ACCENT2, r) else rounded(SURFACE2, r), r)
            setOnClickListener { click() }
            row.addView(this, android.widget.LinearLayout.LayoutParams(-2, -1).apply { marginEnd = dpi(ctx, 6f * k) })
        }
        for (key in listOf("-", "*") + names + "") {
            val c = chip(when (key) { "" -> "All"; "-" -> "New"; "*" -> "★"; else -> key }, key == selected) { onPick(key) }
            if (onLong != null && key in names) c.setOnLongClickListener { onLong(key); true }
        }
        if (onAdd != null) chip("+ Playlist", false, onAdd)
        return android.widget.HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(row, -2, -1) }
    }

    /** White mic + sound-wave icon, drawn in code */
    class MicIcon(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
        private val s = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val path = Path()
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val u = minOf(w, h) / 24f
            val cx = w / 2 - u * 1.5f; val cy = h / 2
            s.strokeWidth = u * 1.8f
            c.drawRoundRect(RectF(cx - u * 3, cy - u * 8, cx + u * 3, cy + u * 2), u * 3, u * 3, p)
            path.reset(); path.addArc(RectF(cx - u * 5.5f, cy - u * 5, cx + u * 5.5f, cy + u * 4.5f), 0f, 180f)
            c.drawPath(path, s)
            c.drawLine(cx, cy + u * 4.5f, cx, cy + u * 7.5f, s)
            c.drawArc(RectF(cx + u * 4f, cy - u * 6f, cx + u * 10f, cy + u * 0f), -60f, 120f, false, s)
            c.drawArc(RectF(cx + u * 4f, cy - u * 9f, cx + u * 13f, cy + u * 3f), -55f, 110f, false, s)
        }
    }

    /** Horizontal level meter (0..1), green -> amber -> red */
    class Meter(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        var level = 0f
            set(v) { field = v.coerceIn(0f, 1f); invalidate() }
        override fun onDraw(c: Canvas) {
            val n = 20; val gap = width * 0.012f
            val bw = (width - gap * (n - 1)) / n
            val lit = (level * n).toInt()
            for (i in 0 until n) {
                p.color = when {
                    i >= lit -> STROKE
                    i < n * 0.6 -> GREEN
                    i < n * 0.85 -> AMBER
                    else -> RED
                }
                val x = i * (bw + gap)
                c.drawRoundRect(RectF(x, 0f, x + bw, height.toFloat()), bw / 3, bw / 3, p)
            }
        }
    }

    fun pulse(v: View): ObjectAnimator = ObjectAnimator.ofFloat(v, View.ALPHA, 1f, 0.35f).apply {
        duration = 700; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE; start()
    }
}
