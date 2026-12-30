package no.lionflow.app.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.core.graphics.drawable.IconCompat
import no.lionflow.app.nav.LaneWay
import no.lionflow.app.nav.NavLane
import no.lionflow.app.nav.NavStep
import no.lionflow.app.nav.Turn
import kotlin.math.cos
import kotlin.math.sin

/** The arrows of the navigation: one picture per manoeuvre, and the lanes before a junction. Drawn once and kept. */
internal object TurnArt {
    private const val SIZE = 128
    private val kept = HashMap<String, Bitmap>()

    fun icon(s: NavStep): CarIcon = CarIcon.Builder(IconCompat.createWithBitmap(picture(s, 0xFFFFFFFF.toInt()))).setTint(CarColor.DEFAULT).build()

    fun picture(s: NavStep, color: Int): Bitmap {
        val round = s.turn == Turn.ROUNDABOUT
        val angle = if (round) (s.exitAngle / 15) * 15 else 0
        val key = "${s.turn}:$angle:${if (round) s.roundaboutExit else 0}:${s.clockwise}:$color"
        synchronized(kept) {
            return kept.getOrPut(key) {
                if (kept.size > 80) kept.clear()
                val b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
                draw(Canvas(b), SIZE.toFloat(), s.turn, angle, s.roundaboutExit, s.clockwise, color)
                b
            }
        }
    }

    /** Drawn straight onto [c], sharp at any size. */
    fun paint(c: Canvas, s: NavStep, x: Float, y: Float, size: Float, color: Int) {
        c.save(); c.translate(x, y)
        draw(c, size, s.turn, if (s.turn == Turn.ROUNDABOUT) (s.exitAngle / 15) * 15 else 0, s.roundaboutExit, s.clockwise, color)
        c.restore()
    }

    /** The lanes side by side in a box of this size, drawn straight onto [c]. */
    fun paintLanes(c: Canvas, l: List<NavLane>, x: Float, y: Float, width: Float, height: Float, color: Int) {
        if (l.isEmpty()) return
        val each = minOf(height * 1.05f, width / l.size); val s = minOf(height, each)
        l.forEachIndexed { i, lane ->
            c.save(); c.translate(x + each * i + (each - s) / 2f, y + (height - s) / 2f); arrows(c, s, lane, color); c.restore()
            if (i > 0) c.drawLine(x + each * i, y + height * 0.16f, x + each * i, y + height * 0.84f, line((color and 0x00FFFFFF) or 0x40000000, s * 0.025f))
        }
    }

    private fun arrows(c: Canvas, s: Float, lane: NavLane, color: Int) {
        // First what else the lane allows, faintly; then the way to take in it.
        for (way in LaneWay.ALL) if (lane.ways and way != 0 && lane.take and way == 0) laneArrow(c, s, way, faint(color))
        for (way in LaneWay.ALL) if (lane.take and way != 0) laneArrow(c, s, way, color)
    }

    private fun faint(color: Int) = (color and 0x00FFFFFF) or 0x66000000

    private fun line(color: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; this.color = color; strokeWidth = w; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = color }

    /** An arrow head with its point at ([x], [y]), pointing [deg] degrees clockwise from up. */
    private fun head(c: Canvas, x: Float, y: Float, deg: Double, size: Float, p: Paint) {
        c.save(); c.rotate(deg.toFloat(), x, y)
        c.drawPath(Path().apply { moveTo(x, y); lineTo(x - size * 0.62f, y + size); lineTo(x + size * 0.62f, y + size); close() }, p)
        c.restore()
    }

    /** Up from the bottom, then [deg] degrees clockwise from straight ahead, with an arrow head at the end. */
    private fun bent(c: Canvas, s: Float, deg: Double, color: Int, x0: Float = 0.5f, y1: Float = 0.52f, len: Float = 0.36f) {
        val w = s * 0.105f
        val a = Math.toRadians(deg)
        val px = x0 * s; val py = y1 * s
        val ex = px + (sin(a) * len * s).toFloat(); val ey = py - (cos(a) * len * s).toFloat()
        val h = s * 0.24f
        // The line ends inside the head.
        val lx = ex - (sin(a) * h * 0.7).toFloat(); val ly = ey + (cos(a) * h * 0.7).toFloat()
        c.drawPath(Path().apply { moveTo(px, s * 0.9f); lineTo(px, py + s * 0.1f); quadTo(px, py, px + (sin(a) * 0.1 * s).toFloat(), py - (cos(a) * 0.1 * s).toFloat()); lineTo(lx, ly) }, line(color, w))
        head(c, ex, ey, deg, h, fill(color))
    }

    private fun draw(c: Canvas, s: Float, turn: Turn, exitAngle: Int, exit: Int, clockwise: Boolean, color: Int) {
        val w = s * 0.105f; val dim = faint(color)
        when (turn) {
            Turn.START, Turn.STRAIGHT, Turn.KEEP_STRAIGHT, Turn.RAMP -> bent(c, s, 0.0, color, y1 = 0.55f, len = 0.44f)
            Turn.SLIGHT_RIGHT -> bent(c, s, 40.0, color); Turn.SLIGHT_LEFT -> bent(c, s, -40.0, color)
            Turn.RIGHT -> bent(c, s, 90.0, color, x0 = 0.36f, y1 = 0.4f, len = 0.52f); Turn.LEFT -> bent(c, s, -90.0, color, x0 = 0.64f, y1 = 0.4f, len = 0.52f)
            Turn.SHARP_RIGHT -> bent(c, s, 135.0, color, x0 = 0.34f, y1 = 0.26f, len = 0.5f); Turn.SHARP_LEFT -> bent(c, s, -135.0, color, x0 = 0.66f, y1 = 0.26f, len = 0.5f)
            Turn.UTURN_RIGHT, Turn.UTURN_LEFT -> {
                val m = if (turn == Turn.UTURN_LEFT) -1f else 1f
                c.save(); c.scale(m, 1f, s / 2, s / 2)
                c.drawPath(Path().apply { moveTo(s * 0.3f, s * 0.9f); lineTo(s * 0.3f, s * 0.36f); arcTo(RectF(s * 0.3f, s * 0.14f, s * 0.7f, s * 0.54f), 180f, 180f, false); lineTo(s * 0.7f, s * 0.52f) }, line(color, w))
                head(c, s * 0.7f, s * 0.76f, 180.0, s * 0.24f, fill(color))
                c.restore()
            }
            // The road that goes on is shown faintly beside the one to take.
            Turn.KEEP_RIGHT, Turn.RAMP_RIGHT, Turn.EXIT_RIGHT -> { c.drawLine(s * 0.42f, s * 0.9f, s * 0.42f, s * 0.14f, line(dim, w)); bent(c, s, if (turn == Turn.KEEP_RIGHT) 28.0 else 42.0, color, x0 = 0.42f, y1 = 0.56f, len = 0.44f) }
            Turn.KEEP_LEFT, Turn.RAMP_LEFT, Turn.EXIT_LEFT -> { c.drawLine(s * 0.58f, s * 0.9f, s * 0.58f, s * 0.14f, line(dim, w)); bent(c, s, if (turn == Turn.KEEP_LEFT) -28.0 else -42.0, color, x0 = 0.58f, y1 = 0.56f, len = 0.44f) }
            Turn.MERGE, Turn.MERGE_RIGHT, Turn.MERGE_LEFT -> {
                // Merging to the left comes in from the right, and the other way round.
                val from = if (turn == Turn.MERGE_RIGHT) 0.24f else 0.76f
                c.drawLine(s * 0.5f, s * 0.9f, s * 0.5f, s * 0.6f, line(dim, w))
                c.drawPath(Path().apply { moveTo(s * from, s * 0.9f); cubicTo(s * from, s * 0.66f, s * 0.5f, s * 0.7f, s * 0.5f, s * 0.46f); lineTo(s * 0.5f, s * 0.26f) }, line(color, w))
                head(c, s * 0.5f, s * 0.08f, 0.0, s * 0.26f, fill(color))
            }
            Turn.ROUNDABOUT -> {
                val cx = s * 0.5f; val cy = s * 0.46f; val r = s * 0.2f
                val dir = if (clockwise) 1f else -1f
                c.drawCircle(cx, cy, r, line(dim, w))
                c.drawLine(cx, s * 0.93f, cx, cy + r, line(color, w))
                // Round from the bottom to where the way out is. Straight ahead is up, so the way out sits at its own angle.
                val target = (exitAngle % 360).toFloat()
                var sweep = if (clockwise) (target + 180f) % 360f else (540f - target) % 360f
                if (sweep < 20f) sweep = 340f
                c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 90f, dir * sweep, false, line(color, w))
                val a = Math.toRadians(target.toDouble())
                val ex = cx + (sin(a) * s * 0.44).toFloat(); val ey = cy - (cos(a) * s * 0.44).toFloat()
                c.drawLine(cx + (sin(a) * r).toFloat(), cy - (cos(a) * r).toFloat(), cx + (sin(a) * s * 0.3).toFloat(), cy - (cos(a) * s * 0.3).toFloat(), line(color, w))
                head(c, ex, ey, target.toDouble(), s * 0.2f, fill(color))
                if (exit > 0) {
                    val t = fill(color).apply { textAlign = Paint.Align.CENTER; textSize = s * 0.22f; typeface = Typeface.create("sans-serif", Typeface.BOLD) }
                    c.drawText("$exit", cx, cy + t.textSize * 0.355f, t)
                }
            }
            Turn.FERRY, Turn.FERRY_OFF -> {
                c.drawPath(Path().apply { moveTo(s * 0.12f, s * 0.56f); lineTo(s * 0.88f, s * 0.56f); lineTo(s * 0.74f, s * 0.76f); lineTo(s * 0.26f, s * 0.76f); close() }, fill(color))
                c.drawRoundRect(RectF(s * 0.3f, s * 0.36f, s * 0.7f, s * 0.52f), s * 0.03f, s * 0.03f, fill(color))
                c.drawRect(RectF(s * 0.45f, s * 0.2f, s * 0.55f, s * 0.34f), fill(color))
                c.drawPath(Path().apply { moveTo(s * 0.1f, s * 0.88f); quadTo(s * 0.23f, s * 0.8f, s * 0.36f, s * 0.88f); quadTo(s * 0.5f, s * 0.96f, s * 0.63f, s * 0.88f); quadTo(s * 0.77f, s * 0.8f, s * 0.9f, s * 0.88f) }, line(color, s * 0.06f))
            }
            Turn.DESTINATION, Turn.DESTINATION_RIGHT, Turn.DESTINATION_LEFT -> {
                val cx = s * 0.5f; val cy = s * 0.4f; val r = s * 0.27f
                c.drawPath(Path().apply {
                    moveTo(cx, s * 0.94f); cubicTo(cx - s * 0.06f, s * 0.78f, cx - r, s * 0.6f, cx - r, cy)
                    arcTo(RectF(cx - r, cy - r, cx + r, cy + r), 180f, 180f, false); cubicTo(cx + r, s * 0.6f, cx + s * 0.06f, s * 0.78f, cx, s * 0.94f); close()
                    addCircle(cx, cy, r * 0.4f, Path.Direction.CCW)
                    fillType = Path.FillType.EVEN_ODD
                }, fill(color))
            }
        }
    }

    /** The lanes side by side: the ones to be in are bright, the others faint. */
    fun lanes(l: List<NavLane>): CarIcon {
        val h = 74; val w = h
        val b = Bitmap.createBitmap((w * l.size).coerceAtMost(500), h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val each = b.width.toFloat() / l.size
        val white = 0xFFFFFFFF.toInt()
        l.forEachIndexed { i, lane ->
            c.save(); c.translate(each * i + (each - h) / 2f, 0f)
            arrows(c, h.toFloat(), lane, white)
            c.restore()
            if (i > 0) c.drawLine(each * i, h * 0.12f, each * i, h * 0.88f, line(0x55FFFFFF, 2f))
        }
        return CarIcon.Builder(IconCompat.createWithBitmap(b)).setTint(CarColor.DEFAULT).build()
    }

    private fun laneArrow(c: Canvas, s: Float, way: Int, color: Int) {
        val deg = when (way) {
            LaneWay.THROUGH -> 0.0; LaneWay.SLIGHT_LEFT -> -40.0; LaneWay.LEFT -> -90.0; LaneWay.SHARP_LEFT -> -135.0
            LaneWay.SLIGHT_RIGHT -> 40.0; LaneWay.RIGHT -> 90.0; LaneWay.SHARP_RIGHT -> 135.0; else -> -170.0
        }
        bent(c, s, deg, color, y1 = 0.46f, len = 0.4f)
    }
}
