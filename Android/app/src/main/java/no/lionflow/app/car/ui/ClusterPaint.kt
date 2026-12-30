package no.lionflow.app.car.ui

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min

/** A road as on a sign: its numbers ("E 6"), and its name. */
class RoadSign(val numbers: List<String>, val name: String) {
    val empty: Boolean get() = numbers.isEmpty() && name.isEmpty()
    override fun toString() = numbers.joinToString(" ") + "|" + name

    companion object {
        private val NUMBER = Regex("[A-ZÆØÅ]{0,3}[a-z]?\\.? ?\\d{1,4}[A-Za-z]{0,2}(\\(M\\))?")

        /** From the parts of a road's name: "E 6", "Strindfjordvegen". At most two numbers are kept. */
        fun of(vararg parts: String): RoadSign {
            val all = parts.flatMap { it.split(" / ", ";") }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val (n, names) = all.partition { NUMBER.matches(it) }
            return RoadSign(n.take(2), names.firstOrNull() ?: "")
        }
    }
}

/** What the driver's display shows. Texts are ready to draw. */
class ClusterModel(
    /** The range and its unit, and what it builds on ("Your driving"). */
    val range: String?, val unit: String, val rangeFrom: String,
    /** The average power ("14", "+3" when more came back than was used) and over what ("Last km"); null until it is known. */
    val kw: String?, val kwFrom: String,
    /** The road the car is on. */
    val road: RoadSign? = null,
    val turn: Turning? = null,
    /** Without a route: the next road across. */
    val cross: Crossing? = null,
) {
    /** The next thing to do on the route. */
    class Turning(
        val distance: String, val unit: String,
        /** How near it is: 0 a good way off, 1 there. */
        val near: Float,
        /** The road to take, and what the sign says it leads towards. */
        val to: RoadSign, val toward: String,
        /** Draws the arrow in a square: x, y, size, colour. */
        val arrow: (Canvas, Float, Float, Float, Int) -> Unit,
        /** Draws the lanes in a box, when they are to be shown: x, y, width, height, colour. */
        val lanes: ((Canvas, Float, Float, Float, Float, Int) -> Unit)? = null,
    )
    class Crossing(val label: String, val distance: String, val road: RoadSign)
}

/**
 * The driver's display behind the steering wheel: what to do at the next junction and how far it is, the road the car is
 * on, the range from the owner's own driving and the average power. Few and large things, always dark, as everything there.
 */
object ClusterPaint {
    private val WHITE = 0xFFF7F9FC.toInt()
    private val SOFT = 0xFF97A1B0.toInt()
    private val INK = 0xFF0C1006.toInt()
    /** Europe's roads have green signs everywhere. */
    private val GREEN = 0xFF14804A.toInt()
    private val EUROPE = Regex("E ?\\d+[a-z]?")

    /** [area] is the part of the display the car leaves free. */
    fun draw(c: Canvas, k: Kit, area: RectF, m: ClusterModel) {
        val w = area.width(); val h = area.height()
        if (w < 40f || h < 40f) return
        val a = RectF(area); val pad = min(w, h) * 0.025f; a.inset(pad, pad)
        when {
            w / h >= 1.75f -> wide(c, k, a, m)
            w / h <= 0.85f -> tall(c, k, a, m)
            else -> square(c, k, a, m)
        }
    }

    // ---------------- the three shapes ----------------

    private fun square(c: Canvas, k: Kit, a: RectF, m: ClusterModel) {
        val h = a.height(); val s = min(h, a.width() * 0.95f)
        val foot = a.bottom - s * 0.27f
        if (m.turn != null) {
            val card = RectF(a.left, a.top, a.right, foot - s * 0.155f)
            turning(c, k, card, m.turn)
            m.road?.takeIf { !it.empty }?.let { sign(c, k, it, a.centerX(), (card.bottom + foot) / 2f, a.width() * 0.94f, s * 0.066f, true) }
        } else here(c, k, RectF(a.left, a.top, a.right, foot - s * 0.03f), m)
        stats(c, k, RectF(a.left, foot, a.right, a.bottom), m)
    }

    private fun wide(c: Canvas, k: Kit, a: RectF, m: ClusterModel) {
        val h = a.height(); val split = a.left + a.width() * 0.64f; val gap = h * 0.06f
        if (m.turn != null) {
            val card = RectF(a.left, a.top, split, a.bottom - h * 0.19f)
            turning(c, k, card, m.turn)
            m.road?.takeIf { !it.empty }?.let { sign(c, k, it, card.centerX(), (card.bottom + a.bottom) / 2f + h * 0.01f, card.width() * 0.94f, h * 0.082f, true) }
        } else here(c, k, RectF(a.left, a.top, split, a.bottom), m)
        val x = split + gap; val mid = a.centerY(); val w = a.right - x
        stat(c, k, m.range, m.unit, m.rangeFrom, x + w / 2f, mid - h * 0.25f, w * 0.92f, h * 0.27f, true)
        c.drawLine(x + w * 0.12f, mid, a.right - w * 0.12f, mid, k.stroke(Kit.alpha(WHITE, 0.12f), max(1f, h * 0.004f)))
        stat(c, k, m.kw, "kW", m.kwFrom, x + w / 2f, mid + h * 0.25f, w * 0.92f, h * 0.27f, false)
    }

    private fun tall(c: Canvas, k: Kit, a: RectF, m: ClusterModel) {
        val s = a.width(); val foot = a.bottom - min(s * 0.36f, a.height() * 0.24f)
        if (m.turn != null) {
            val t = m.turn; val room = foot - a.top - s * 0.18f
            val tile = min(s * 0.62f, room * 0.46f)
            val box = RectF(a.centerX() - tile / 2f, a.top, a.centerX() + tile / 2f, a.top + tile)
            arrow(c, k, box, t)
            val size = min(s * 0.24f, room * 0.17f); val y = box.bottom + size * 0.85f
            number(c, k, t.distance, t.unit, a.centerX(), y, s, size, WHITE)
            sign(c, k, t.to, a.centerX(), y + size * 0.95f, s, size * 0.46f, true)
            nearness(c, k, a.left + s * 0.1f, a.right - s * 0.1f, y + size * 1.55f, size * 0.09f, t.near)
            m.road?.takeIf { !it.empty }?.let { sign(c, k, it, a.centerX(), foot - s * 0.10f, s, s * 0.07f, true) }
        } else here(c, k, RectF(a.left, a.top, a.right, foot - s * 0.03f), m)
        stats(c, k, RectF(a.left, foot, a.right, a.bottom), m)
    }

    // ---------------- the parts ----------------

    /** The next turn: a bright tile with the arrow, and beside it how far it is and the road to take. */
    private fun turning(c: Canvas, k: Kit, r: RectF, t: ClusterModel.Turning) {
        glass(c, k, r)
        val h = r.height(); val p = h * 0.075f; val line = h * 0.022f
        val tile = min(h - 2 * p - line * 3.2f, r.width() * 0.38f)
        val top = r.top + p + (h - 2 * p - line * 3.2f - tile) / 2f
        arrow(c, k, RectF(r.left + p, top, r.left + p + tile, top + tile), t)
        val x = r.left + p + tile + h * 0.085f; val w = r.right - p - x
        // The number and the name each get a line when there is a name, so neither is cut short.
        val apart = t.lanes == null && t.to.name.isNotEmpty() && t.to.numbers.isNotEmpty()
        val toward = t.toward.takeIf { t.lanes == null && it != t.to.name } ?: ""
        val low = t.lanes != null || apart || toward.isNotEmpty()
        val size = tile * 0.42f
        numberLeft(c, k, t.distance, t.unit, x, top + tile * (if (low) 0.25f else 0.34f), w, size)
        sign(c, k, if (apart) RoadSign(emptyList(), t.to.name) else t.to, x, top + tile * (if (low) 0.60f else 0.74f), w, tile * 0.155f, false)
        if (t.lanes != null) t.lanes.invoke(c, x, top + tile * 0.72f, w, tile * 0.28f, WHITE)
        else if (low) {
            val y = top + tile * 0.865f; val small = tile * 0.125f
            val at = if (apart) sign(c, k, RoadSign(t.to.numbers, ""), x, y, w, small, false) + small * 0.6f else 0f
            val f = pen(k, small, SOFT, Kit.medium, Paint.Align.LEFT)
            // With two numbers there may be no room left for more than a letter or two.
            if (toward.isNotEmpty() && w - at > small * 3) c.drawText(k.fit(toward, f, w - at, 0.85f), x + at, k.mid(f, y), f)
        }
        nearness(c, k, r.left + p, r.right - p, r.bottom - p * 0.75f - line / 2f, line, t.near)
    }

    private fun arrow(c: Canvas, k: Kit, r: RectF, t: ClusterModel.Turning) {
        val size = r.width()
        // A soft light around the tile, growing as the turn comes nearer.
        for (i in 3 downTo 1) { val g = size * 0.022f * i; c.drawPath(k.squircle(RectF(r.left - g, r.top - g, r.right + g, r.bottom + g), size * 0.36f + g), k.fill(Kit.alpha(k.pal.accent, 0.03f + 0.07f * t.near))) }
        c.drawPath(k.squircle(r, size * 0.36f), Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(r.left, r.top, r.right, r.bottom, Kit.mix(k.pal.accent, 0xFFFFFFFF.toInt(), 0.22f), Kit.mix(k.pal.accent, 0xFF000000.toInt(), 0.12f), Shader.TileMode.CLAMP)
        })
        val i = size * 0.09f
        t.arrow(c, r.left + i, r.top + i, size - 2 * i, INK)
    }

    /** A thin line that fills as the turn comes nearer. */
    private fun nearness(c: Canvas, k: Kit, x0: Float, x1: Float, y: Float, width: Float, near: Float) {
        c.drawLine(x0 + width / 2, y, x1 - width / 2, y, k.stroke(Kit.alpha(WHITE, 0.10f), width))
        val n = near.coerceIn(0f, 1f)
        if (n > 0.01f) c.drawLine(x0 + width / 2, y, x0 + width / 2 + (x1 - x0 - width) * n, y, k.stroke(k.pal.accent, width))
    }

    /** Without a route: the road the car is on, large, and the next road across. */
    private fun here(c: Canvas, k: Kit, r: RectF, m: ClusterModel) {
        glass(c, k, r)
        val h = r.height(); val s = min(h, r.width() * 0.75f); val w = r.width() * 0.88f
        val road = m.road?.takeIf { !it.empty }; val x = m.cross
        val cy = r.centerY() - (if (x != null) s * 0.15f else 0f)
        if (road == null) { c.drawCircle(r.centerX(), cy, s * 0.035f, k.fill(k.pal.accent)); c.drawCircle(r.centerX(), cy, s * 0.09f, k.fill(Kit.alpha(k.pal.accent, 0.18f))) }
        else if (road.name.isEmpty()) sign(c, k, road, r.centerX(), cy, w, s * 0.22f, true)
        else {
            val p = pen(k, s * 0.17f, WHITE, Kit.bold)
            if (road.numbers.isEmpty()) lines(c, k, road.name, p, r.centerX(), cy, w)
            else {
                sign(c, k, RoadSign(road.numbers, ""), r.centerX(), cy - s * 0.17f, w, s * 0.115f, true)
                lines(c, k, road.name, p, r.centerX(), cy + s * 0.09f, w)
            }
        }
        if (x != null) {
            val y = r.bottom - s * 0.185f
            c.drawLine(r.left + r.width() * 0.08f, r.bottom - s * 0.36f, r.right - r.width() * 0.08f, r.bottom - s * 0.36f, k.stroke(Kit.alpha(WHITE, 0.10f), max(1f, s * 0.005f)))
            val left = r.left + r.width() * 0.08f; val room = r.width() * 0.84f
            val l = pen(k, s * 0.062f, SOFT, Kit.medium, Paint.Align.LEFT)
            c.drawText(k.fit(x.label, l, room * 0.62f, 0.8f), left, y - s * 0.055f, l)
            val d = pen(k, s * 0.125f, k.pal.accent, Kit.bold, Paint.Align.RIGHT); val dw = d.measureText(x.distance)
            c.drawText(x.distance, left + room, y + s * 0.05f, d)
            sign(c, k, x.road, left, y + s * 0.055f, room - dw - s * 0.06f, s * 0.085f, false)
        }
    }

    private fun lines(c: Canvas, k: Kit, s: String, p: Paint, cx: Float, cy: Float, w: Float) {
        if (p.measureText(s) * 0.78f <= w) { val t = k.fit(s, p, w, 0.76f); c.drawText(t, cx, k.mid(p, cy), p); return }
        p.textSize *= 0.72f
        val l = k.wrap(s, p, w, 2); val step = p.textSize * 1.12f
        l.forEachIndexed { i, t -> c.drawText(t, cx, k.mid(p, cy + (i - (l.size - 1) / 2f) * step), p) }
    }

    /** The range and the power side by side. */
    private fun stats(c: Canvas, k: Kit, r: RectF, m: ClusterModel) {
        val w = r.width() / 2f; val h = r.height()
        stat(c, k, m.range, m.unit, m.rangeFrom, r.left + w * 0.5f, r.centerY(), w * 0.9f, min(h * 0.52f, w * 0.34f), true)
        stat(c, k, m.kw, "kW", m.kwFrom, r.right - w * 0.5f, r.centerY(), w * 0.9f, min(h * 0.52f, w * 0.34f), false)
        c.drawLine(r.centerX(), r.top + h * 0.2f, r.centerX(), r.bottom - h * 0.16f, k.stroke(Kit.alpha(WHITE, 0.12f), max(1f, h * 0.008f)))
    }

    private fun stat(c: Canvas, k: Kit, v: String?, unit: String, label: String, cx: Float, cy: Float, w: Float, size: Float, first: Boolean) {
        number(c, k, v ?: "–", unit, cx, cy - size * 0.20f, w, size, if (first) WHITE else if (v?.startsWith("+") == true) k.pal.accent else WHITE)
        val l = pen(k, size * 0.31f, SOFT, Kit.medium)
        c.drawText(k.fit(label, l, w, 0.72f), cx, cy + size * 0.70f, l)
    }

    private fun number(c: Canvas, k: Kit, s: String, unit: String, cx: Float, cy: Float, room: Float, size: Float, color: Int) {
        val n = pen(k, size, color, Kit.bold, Paint.Align.LEFT); val u = pen(k, size * 0.42f, SOFT, Kit.medium, Paint.Align.LEFT)
        val w = width(n, u, s, unit, room)
        val y = k.mid(n, cy)
        c.drawText(s, cx - w / 2f, y, n); c.drawText(unit, cx - w / 2f + n.measureText(s) + n.textSize * 0.13f, y, u)
    }

    private fun numberLeft(c: Canvas, k: Kit, s: String, unit: String, x: Float, cy: Float, room: Float, size: Float) {
        val n = pen(k, size, WHITE, Kit.bold, Paint.Align.LEFT); val u = pen(k, size * 0.46f, SOFT, Kit.medium, Paint.Align.LEFT)
        width(n, u, s, unit, room)
        val y = k.mid(n, cy)
        c.drawText(s, x, y, n); c.drawText(unit, x + n.measureText(s) + n.textSize * 0.13f, y, u)
    }

    /** Makes the figure and its unit smaller when they don't fit, and tells how wide they are. */
    private fun width(n: Paint, u: Paint, s: String, unit: String, room: Float): Float {
        val w = n.measureText(s) + n.textSize * 0.13f + u.measureText(unit)
        if (w <= room) return w
        n.textSize *= room / w; u.textSize *= room / w
        return room
    }

    /** Road numbers on small signs, and the name after them. In the middle at [x], or from [x] on. Tells how wide it became. */
    private fun sign(c: Canvas, k: Kit, s: RoadSign, x: Float, cy: Float, room: Float, size: Float, middle: Boolean): Float {
        if (s.empty) return 0f
        val b = pen(k, size * 0.86f, WHITE, Kit.bold); val p = pen(k, size, WHITE, Kit.medium, Paint.Align.LEFT)
        val air = size * 0.42f; val gap = size * 0.36f
        val boxes = s.numbers.map { b.measureText(it) + 2 * air }
        var numbers = boxes.sum() + gap * max(0, boxes.size - 1)
        // A long name matters more than a second number.
        val count = if (boxes.size > 1 && s.name.isNotEmpty() && numbers > room * 0.5f) 1 else boxes.size
        if (count < boxes.size) numbers = boxes.take(count).sum()
        val left = room - numbers - (if (count > 0) gap * 1.3f else 0f)
        val name = if (s.name.isEmpty()) "" else k.fit(s.name, p, left, 0.72f)
        val w = numbers + (if (name.isEmpty()) 0f else (if (count > 0) gap * 1.3f else 0f) + p.measureText(name))
        var at = if (middle) x - w / 2f else x
        for (i in 0 until count) {
            val n = s.numbers[i]; val green = EUROPE.matches(n)
            val r = RectF(at, cy - size * 0.72f, at + boxes[i], cy + size * 0.72f)
            c.drawPath(k.squircle(r, size * 0.42f), k.fill(if (green) GREEN else WHITE))
            b.color = if (green) WHITE else INK
            c.drawText(n, r.centerX(), k.mid(b, cy), b)
            at += boxes[i] + (if (i < count - 1) gap else gap * 1.3f)
        }
        if (name.isNotEmpty()) c.drawText(name, at, k.mid(p, cy), p)
        return w
    }

    /** A dark sheet of glass: a little lighter at the top, with a fine bright edge. */
    private fun glass(c: Canvas, k: Kit, r: RectF) {
        val s = min(r.width(), r.height()) * 0.17f
        c.drawPath(k.squircle(r, s), Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, r.top, 0f, r.bottom, 0xFF1B1F26.toInt(), 0xFF0D0F13.toInt(), Shader.TileMode.CLAMP) })
        val w = max(1f, s * 0.018f); val e = RectF(r); e.inset(w / 2, w / 2)
        c.drawPath(k.squircle(e, s - w / 2), k.stroke(0, w).apply { color = WHITE; shader = LinearGradient(0f, r.top, 0f, r.bottom, Kit.alpha(WHITE, 0.20f), Kit.alpha(WHITE, 0.04f), Shader.TileMode.CLAMP) })
    }

    private fun pen(k: Kit, size: Float, color: Int, face: Typeface, align: Paint.Align = Paint.Align.CENTER) = k.text(1f, color, face, align).apply { textSize = size }
}
