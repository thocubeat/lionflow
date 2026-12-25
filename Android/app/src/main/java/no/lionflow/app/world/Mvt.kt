package no.lionflow.app.world

/** Reads map data in the "vector tile" form (roads, houses, water as lines and areas) that OpenStreetMap maps come in. */
class Mvt private constructor(val layers: Map<String, Layer>) {
    class Layer(val name: String, val extent: Int, private val keys: List<String>, private val values: List<Any>, val features: List<Feature>) {
        fun get(f: Feature, key: String): Any? { val t = f.tags; var i = 0; while (i + 1 < t.size) { if (keys.getOrNull(t[i]) == key) return values.getOrNull(t[i + 1]); i += 2 }; return null }
        fun text(f: Feature, key: String): String = get(f, key) as? String ?: ""
        fun num(f: Feature, key: String): Double? = when (val v = get(f, key)) { is Number -> v.toDouble(); is Boolean -> if (v) 1.0 else 0.0; is String -> v.toDoubleOrNull(); else -> null }
    }

    /** [parts]: x and y by turns, in the tile's own units; one list for each line or ring. */
    class Feature(val id: Long, val type: Int, val tags: IntArray, val parts: List<IntArray>)

    private class In(val b: ByteArray, var p: Int, val end: Int) {
        fun more() = p < end
        fun num(): Long { var r = 0L; var s = 0; while (true) { val x = b[p++].toInt(); r = r or ((x and 127).toLong() shl s); if (x >= 0) return r; s += 7; if (s > 63) throw IllegalArgumentException("bad number") } }
        fun int() = num().toInt()
        fun sub(): In { val n = int(); if (n < 0 || p + n > end) throw IllegalArgumentException("cut short"); val i = In(b, p, p + n); p += n; return i }
        fun text(): String { val n = int(); val s = String(b, p, n, Charsets.UTF_8); p += n; return s }
        fun skip(kind: Int) { when (kind) { 0 -> num(); 1 -> p += 8; 2 -> { val n = int(); p += n }; 5 -> p += 4; else -> throw IllegalArgumentException("unknown part") } }
        fun bits(n: Int): Long { var r = 0L; for (i in 0 until n) r = r or ((b[p + i].toLong() and 255) shl (8 * i)); p += n; return r }
    }

    companion object {
        const val POINT = 1; const val LINE = 2; const val AREA = 3

        /** Reads the layers named in [want]; the others are passed over. */
        fun read(bytes: ByteArray, want: Set<String>): Mvt {
            val out = HashMap<String, Layer>()
            val t = In(bytes, 0, bytes.size)
            while (t.more()) { val tag = t.int(); if (tag ushr 3 == 3 && tag and 7 == 2) layer(t.sub(), want)?.let { out[it.name] = it } else t.skip(tag and 7) }
            return Mvt(out)
        }

        private fun layer(src: In, want: Set<String>): Layer? {
            // The name may come after the features, so it is looked for first.
            var name = ""; var extent = 4096
            val scan = In(src.b, src.p, src.end)
            while (scan.more()) { val tag = scan.int(); when (tag ushr 3) { 1 -> name = scan.text(); 5 -> extent = scan.int(); else -> scan.skip(tag and 7) } }
            if (name !in want) return null
            val keys = ArrayList<String>(); val values = ArrayList<Any>(); val feats = ArrayList<Feature>()
            while (src.more()) {
                val tag = src.int()
                when (tag ushr 3) {
                    2 -> feats += feature(src.sub())
                    3 -> keys += src.text()
                    4 -> values += value(src.sub())
                    else -> src.skip(tag and 7)
                }
            }
            return Layer(name, extent, keys, values, feats)
        }

        private fun value(v: In): Any {
            var r: Any = ""
            while (v.more()) {
                val tag = v.int()
                r = when (tag ushr 3) {
                    1 -> v.text(); 2 -> Float.fromBits(v.bits(4).toInt()).toDouble(); 3 -> Double.fromBits(v.bits(8))
                    4, 5 -> v.num(); 6 -> { val n = v.num(); (n ushr 1) xor -(n and 1) }; 7 -> v.num() != 0L
                    else -> { v.skip(tag and 7); r }
                }
            }
            return r
        }

        private fun ints(v: In): IntArray { var a = IntArray(16); var n = 0; while (v.more()) { if (n == a.size) a = a.copyOf(n * 2); a[n++] = v.int() }; return a.copyOf(n) }

        private fun feature(f: In): Feature {
            var id = 0L; var type = 0; var tags = IntArray(0); var geo = IntArray(0)
            while (f.more()) { val tag = f.int(); when (tag ushr 3) { 1 -> id = f.num(); 2 -> tags = ints(f.sub()); 3 -> type = f.int(); 4 -> geo = ints(f.sub()); else -> f.skip(tag and 7) } }
            val parts = ArrayList<IntArray>()
            var x = 0; var y = 0; var i = 0
            var cur = IntArray(64); var n = 0
            fun close() { if (n > 0) parts += cur.copyOf(n); n = 0 }
            while (i < geo.size) {
                val cmd = geo[i] and 7; val times = geo[i] ushr 3; i++
                if (cmd == 7) continue
                for (k in 0 until times) {
                    if (i + 1 >= geo.size) break
                    x += (geo[i] ushr 1) xor -(geo[i] and 1); y += (geo[i + 1] ushr 1) xor -(geo[i + 1] and 1); i += 2
                    if (cmd == 1) close()
                    if (n + 2 > cur.size) cur = cur.copyOf(n * 2)
                    cur[n++] = x; cur[n++] = y
                }
            }
            close()
            return Feature(id, type, tags, parts)
        }
    }
}

/**
 * Cuts an area with holes into triangles, by "ear clipping". After Mapbox' earcut (ISC licence, Copyright (c) 2016, Mapbox:
 * permission to use, copy, modify, and/or distribute this software for any purpose with or without fee is hereby granted,
 * provided that the above copyright notice and this permission notice appear in all copies. The software is provided "as
 * is" and the author disclaims all warranties with regard to it, including all implied warranties of merchantability and
 * fitness. In no event shall the author be liable for any special, direct, indirect, or consequential damages or any
 * damages whatsoever resulting from loss of use, data or profits, whether in an action of contract, negligence or other
 * tortious action, arising out of or in connection with the use or performance of this software).
 */
object Earcut {
    private class Node(val i: Int, val x: Double, val y: Double) { lateinit var prev: Node; lateinit var next: Node; var steiner = false }

    /** [xy]: the outer ring and then the holes; [holes]: where each hole starts (counted in corners). Gives corner numbers, three by three. */
    fun cut(xy: DoubleArray, holes: IntArray): IntArray {
        val out = ArrayList<Int>()
        val outer = if (holes.isEmpty()) xy.size / 2 else holes[0]
        var start = ring(xy, 0, outer, true) ?: return IntArray(0)
        if (start.next === start.prev) return IntArray(0)
        if (holes.isNotEmpty()) start = bridge(xy, holes, start)
        clip(start, out, 0)
        return out.toIntArray()
    }

    private fun ring(xy: DoubleArray, a: Int, b: Int, clockwise: Boolean): Node? {
        var sum = 0.0; var j = b - 1
        for (i in a until b) { sum += (xy[2 * j] - xy[2 * i]) * (xy[2 * i + 1] + xy[2 * j + 1]); j = i }
        var last: Node? = null
        fun add(i: Int) { val n = Node(i, xy[2 * i], xy[2 * i + 1]); val l = last; if (l == null) { n.prev = n; n.next = n } else { n.next = l.next; n.prev = l; l.next.prev = n; l.next = n }; last = n }
        if (clockwise == (sum > 0)) for (i in a until b) add(i) else for (i in b - 1 downTo a) add(i)
        val l = last ?: return null
        if (l !== l.next && same(l, l.next)) { drop(l); return l.next }
        return l
    }

    private fun drop(p: Node) { p.next.prev = p.prev; p.prev.next = p.next }
    private fun same(a: Node, b: Node) = a.x == b.x && a.y == b.y
    private fun area(p: Node, q: Node, r: Node) = (q.y - p.y) * (r.x - q.x) - (q.x - p.x) * (r.y - q.y)

    private fun tidy(start: Node, end0: Node = start): Node {
        var end = end0; var p = start; var again: Boolean
        do {
            again = false
            if (!p.steiner && (same(p, p.next) || area(p.prev, p, p.next) == 0.0)) { drop(p); end = p.prev; p = end; if (p === p.next) break; again = true } else p = p.next
        } while (again || p !== end)
        return end
    }

    private fun clip(first: Node, out: ArrayList<Int>, pass: Int) {
        var ear = first; var stop = ear; var guard = 0
        while (ear.prev !== ear.next) {
            if (guard++ > 200_000) return
            val prev = ear.prev; val next = ear.next
            if (isEar(ear)) { out += prev.i; out += ear.i; out += next.i; drop(ear); ear = next.next; stop = next.next; continue }
            ear = next
            if (ear === stop) {
                if (pass == 0) clip(tidy(ear), out, 1)
                else if (pass == 1) { val e = heal(tidy(ear), out); clip(e, out, 2) }
                else if (pass == 2) split(ear, out)
                break
            }
        }
    }

    private fun isEar(ear: Node): Boolean {
        val a = ear.prev; val c = ear.next
        if (area(a, ear, c) >= 0) return false
        var p = c.next
        while (p !== a) { if (inside(a, ear, c, p) && area(p.prev, p, p.next) >= 0) return false; p = p.next }
        return true
    }

    private fun inside(a: Node, b: Node, c: Node, p: Node) =
        (c.x - p.x) * (a.y - p.y) >= (a.x - p.x) * (c.y - p.y) && (a.x - p.x) * (b.y - p.y) >= (b.x - p.x) * (a.y - p.y) && (b.x - p.x) * (c.y - p.y) >= (c.x - p.x) * (b.y - p.y)

    private fun heal(s: Node, out: ArrayList<Int>): Node {
        var start = s; var p = s
        do {
            val a = p.prev; val b = p.next.next
            if (!same(a, b) && cross(a, p, p.next, b) && local(a, b) && local(b, a)) { out += a.i; out += p.i; out += b.i; drop(p); drop(p.next); p = b; start = b }
            p = p.next
        } while (p !== start)
        return tidy(p)
    }

    private fun split(start: Node, out: ArrayList<Int>) {
        var a = start
        do {
            var b = a.next.next
            while (b !== a.prev) {
                if (a.i != b.i && diagonal(a, b)) { var c = join(a, b); val a2 = tidy(a, a.next); c = tidy(c, c.next); clip(a2, out, 0); clip(c, out, 0); return }
                b = b.next
            }
            a = a.next
        } while (a !== start)
    }

    private fun bridge(xy: DoubleArray, holes: IntArray, outer0: Node): Node {
        var outer = outer0
        val q = ArrayList<Node>()
        for (k in holes.indices) {
            val l = ring(xy, holes[k], if (k < holes.size - 1) holes[k + 1] else xy.size / 2, false) ?: continue
            if (l === l.next) l.steiner = true
            var p = l; var m = l
            do { if (p.x < m.x || (p.x == m.x && p.y < m.y)) m = p; p = p.next } while (p !== l)
            q += m
        }
        q.sortBy { it.x }
        for (h in q) { val b = seek(h, outer) ?: continue; val r = join(b, h); tidy(r, r.next); outer = tidy(b, b.next) }
        return outer
    }

    private fun seek(hole: Node, outer: Node): Node? {
        var p = outer; val hx = hole.x; val hy = hole.y; var qx = Double.NEGATIVE_INFINITY; var m: Node? = null
        do {
            if (hy <= p.y && hy >= p.next.y && p.next.y != p.y) {
                val x = p.x + (hy - p.y) * (p.next.x - p.x) / (p.next.y - p.y)
                if (x <= hx && x > qx) { qx = x; m = if (p.x < p.next.x) p else p.next; if (x == hx) return m }
            }
            p = p.next
        } while (p !== outer)
        var best = m ?: return null
        val stop = best; val mx = best.x; val my = best.y; var tan = Double.POSITIVE_INFINITY
        p = best
        do {
            if (hx >= p.x && p.x >= mx && hx != p.x && tri(if (hy < my) hx else qx, hy, mx, my, if (hy < my) qx else hx, hy, p.x, p.y)) {
                val t = kotlin.math.abs(hy - p.y) / (hx - p.x)
                if (local(p, hole) && (t < tan || (t == tan && p.x > best.x))) { best = p; tan = t }
            }
            p = p.next
        } while (p !== stop)
        return best
    }

    private fun tri(ax: Double, ay: Double, bx: Double, by: Double, cx: Double, cy: Double, px: Double, py: Double) =
        (cx - px) * (ay - py) >= (ax - px) * (cy - py) && (ax - px) * (by - py) >= (bx - px) * (ay - py) && (bx - px) * (cy - py) >= (cx - px) * (by - py)

    private fun sign(v: Double) = if (v > 0) 1 else if (v < 0) -1 else 0
    private fun cross(p1: Node, q1: Node, p2: Node, q2: Node) = sign(area(p1, q1, p2)) != sign(area(p1, q1, q2)) && sign(area(p2, q2, p1)) != sign(area(p2, q2, q1))
    private fun local(a: Node, b: Node) = if (area(a.prev, a, a.next) < 0) area(a, b, a.next) >= 0 && area(a, a.prev, b) >= 0 else area(a, b, a.prev) < 0 || area(a, a.next, b) < 0
    private fun diagonal(a: Node, b: Node): Boolean {
        if (a.next.i == b.i || a.prev.i == b.i) return false
        var p = a
        do { if (p.i != a.i && p.next.i != a.i && p.i != b.i && p.next.i != b.i && cross(p, p.next, a, b)) return false; p = p.next } while (p !== a)
        if (!local(a, b) || !local(b, a)) return false
        var inside = false; val px = (a.x + b.x) / 2; val py = (a.y + b.y) / 2; p = a
        do { if ((p.y > py) != (p.next.y > py) && p.next.y != p.y && px < (p.next.x - p.x) * (py - p.y) / (p.next.y - p.y) + p.x) inside = !inside; p = p.next } while (p !== a)
        return inside
    }
    private fun join(a: Node, b: Node): Node {
        val a2 = Node(a.i, a.x, a.y); val b2 = Node(b.i, b.x, b.y); val an = a.next; val bp = b.prev
        a.next = b; b.prev = a; a2.next = an; an.prev = a2; b2.next = a2; a2.prev = b2; bp.next = b2; b2.prev = bp
        return b2
    }
}
