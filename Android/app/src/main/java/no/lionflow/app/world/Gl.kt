package no.lionflow.app.world

import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The part of OpenGL ES 3.0 the 3D world is drawn with. On the phone it goes straight to the graphics chip
 * ([PhoneGl]); on a computer the same drawing code can be run and looked at with another one.
 */
interface Gl {
    fun createShader(type: Int): Int
    fun shaderSource(s: Int, src: String)
    fun compileShader(s: Int)
    fun shaderOk(s: Int): Boolean
    fun shaderLog(s: Int): String
    fun createProgram(): Int
    fun attachShader(p: Int, s: Int)
    fun linkProgram(p: Int)
    fun programOk(p: Int): Boolean
    fun programLog(p: Int): String
    fun deleteShader(s: Int)
    fun useProgram(p: Int)
    fun uniformAt(p: Int, name: String): Int
    fun uniform1i(l: Int, v: Int)
    fun uniform1f(l: Int, v: Float)
    fun uniform2f(l: Int, a: Float, b: Float)
    fun uniform3f(l: Int, a: Float, b: Float, c: Float)
    fun uniform4f(l: Int, a: Float, b: Float, c: Float, d: Float)
    fun uniformMatrix(l: Int, m: FloatArray)
    fun genBuffer(): Int
    fun bindBuffer(target: Int, b: Int)
    fun bufferData(target: Int, size: Int, data: Buffer?, usage: Int)
    fun deleteBuffer(b: Int)
    fun genVertexArray(): Int
    fun bindVertexArray(v: Int)
    fun deleteVertexArray(v: Int)
    fun enableVertexAttrib(i: Int)
    fun vertexAttribPointer(i: Int, size: Int, type: Int, norm: Boolean, stride: Int, off: Int)
    fun vertexAttribDivisor(i: Int, d: Int)
    fun genTexture(): Int
    fun activeTexture(unit: Int)
    fun bindTexture(target: Int, t: Int)
    fun texImage2D(target: Int, level: Int, internal: Int, w: Int, h: Int, format: Int, type: Int, data: Buffer?)
    fun texParameteri(target: Int, name: Int, v: Int)
    fun generateMipmap(target: Int)
    fun deleteTexture(t: Int)
    fun genFramebuffer(): Int
    fun deleteFramebuffer(f: Int)
    fun bindFramebuffer(target: Int, f: Int)
    fun framebufferTexture2D(target: Int, att: Int, texTarget: Int, t: Int, level: Int)
    fun framebufferOk(): Boolean
    fun drawBuffersNone()
    fun viewport(x: Int, y: Int, w: Int, h: Int)
    fun clearColor(r: Float, g: Float, b: Float, a: Float)
    fun clear(mask: Int)
    fun enable(cap: Int)
    fun disable(cap: Int)
    fun depthFunc(f: Int)
    fun depthMask(on: Boolean)
    fun colorMask(on: Boolean)
    fun blendFunc(a: Int, b: Int)
    fun cullFace(m: Int)
    fun polygonOffset(a: Float, b: Float)
    fun drawArrays(mode: Int, first: Int, n: Int)
    fun drawElements(mode: Int, n: Int, type: Int, off: Int)
    fun drawElementsInstanced(mode: Int, n: Int, type: Int, off: Int, count: Int)
    /** Waits until everything asked for has been drawn. */
    fun finish()
    fun error(): Int

    companion object {
        const val VERTEX_SHADER = 0x8B31; const val FRAGMENT_SHADER = 0x8B30
        const val ARRAY = 0x8892; const val ELEMENTS = 0x8893
        const val STATIC = 0x88E4; const val DYNAMIC = 0x88E8
        const val FLOAT = 0x1406; const val UBYTE = 0x1401; const val BYTE = 0x1400; const val UINT = 0x1405; const val USHORT = 0x1403
        const val TRIANGLES = 4; const val STRIP = 5
        const val TEX2D = 0x0DE1; const val TEXTURE0 = 0x84C0
        const val RGBA = 0x1908; const val RGBA8 = 0x8058; const val DEPTH = 0x1902; const val DEPTH24 = 0x81A6
        const val MIN = 0x2801; const val MAG = 0x2800; const val WRAP_S = 0x2802; const val WRAP_T = 0x2803
        const val LINEAR = 0x2601; const val NEAREST = 0x2600; const val MIPMAP = 0x2703; const val CLAMP = 0x812F; const val REPEAT = 0x2901
        const val COMPARE_MODE = 0x884C; const val COMPARE_FUNC = 0x884D; const val COMPARE_REF = 0x884E
        const val FRAMEBUFFER = 0x8D40; const val DEPTH_ATTACHMENT = 0x8D00
        const val COLOR_BIT = 0x4000; const val DEPTH_BIT = 0x100
        const val DEPTH_TEST = 0x0B71; const val BLEND = 0x0BE2; const val CULL = 0x0B44; const val OFFSET_FILL = 0x8037
        const val LEQUAL = 0x0203; const val GREATER = 0x0204; const val LESS = 0x0201
        const val ONE = 1; const val SRC_ALPHA = 0x0302; const val ONE_MINUS_SRC_ALPHA = 0x0303
        const val BACK = 0x0405; const val FRONT = 0x0404
    }
}

/** A growing list of numbers for the graphics chip: decimals and packed colours side by side, as they are kept in memory. */
class Verts(start: Int = 4096) {
    var a = IntArray(start); private set
    var n = 0; private set
    private fun room(k: Int) { if (n + k > a.size) a = a.copyOf(maxOf(a.size * 2, n + k)) }
    fun f(v: Float): Verts { room(1); a[n++] = v.toRawBits(); return this }
    fun f(v: Double): Verts = f(v.toFloat())
    fun i(v: Int): Verts { room(1); a[n++] = v; return this }
    fun buffer(): ByteBuffer { val b = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()); b.asIntBuffer().put(a, 0, n); return b }
    companion object {
        /** Four small numbers (0–255 each) in one. */
        fun pack(r: Int, g: Int, b: Int, a: Int) = (r and 255) or ((g and 255) shl 8) or ((b and 255) shl 16) or ((a and 255) shl 24)
        /** A direction and a small whole number, as signed bytes. */
        fun dir(x: Double, y: Double, z: Double, w: Int) = pack((x * 127).toInt(), (y * 127).toInt(), (z * 127).toInt(), w)
    }
}

/** A program on the graphics chip with its settings by name. */
class Prog(private val gl: Gl, name: String, vs: String, fs: String) {
    val id: Int
    private val at = HashMap<String, Int>()

    init {
        fun make(type: Int, src: String): Int {
            val s = gl.createShader(type)
            gl.shaderSource(s, src); gl.compileShader(s)
            if (!gl.shaderOk(s)) throw IllegalStateException("$name ${if (type == Gl.VERTEX_SHADER) "vertex" else "fragment"}: ${gl.shaderLog(s).take(400)}")
            return s
        }
        val v = make(Gl.VERTEX_SHADER, vs); val f = make(Gl.FRAGMENT_SHADER, fs)
        id = gl.createProgram()
        gl.attachShader(id, v); gl.attachShader(id, f); gl.linkProgram(id)
        if (!gl.programOk(id)) throw IllegalStateException("$name: ${gl.programLog(id).take(400)}")
        gl.deleteShader(v); gl.deleteShader(f)
    }

    private fun at(n: String) = at.getOrPut(n) { gl.uniformAt(id, n) }
    fun use(): Prog { gl.useProgram(id); return this }
    fun i(n: String, v: Int) = gl.uniform1i(at(n), v)
    fun f(n: String, v: Float) = gl.uniform1f(at(n), v)
    fun f(n: String, a: Float, b: Float) = gl.uniform2f(at(n), a, b)
    fun f(n: String, a: Float, b: Float, c: Float) = gl.uniform3f(at(n), a, b, c)
    fun f(n: String, a: Float, b: Float, c: Float, d: Float) = gl.uniform4f(at(n), a, b, c, d)
    fun v3(n: String, v: FloatArray) = gl.uniform3f(at(n), v[0], v[1], v[2])
    fun m(n: String, m: FloatArray) = gl.uniformMatrix(at(n), m)
}

/** One number (or a few) each corner of a shape has: how many, what kind, and whether 0–255 means 0–1. */
class Attr(val at: Int, val size: Int, val type: Int, val norm: Boolean, val off: Int)

/** A shape on the graphics chip. */
class Shape(private val gl: Gl, v: ByteBuffer, idx: ByteBuffer, stride: Int, attrs: List<Attr>, dynamic: Boolean = false) {
    constructor(gl: Gl, v: Verts, idx: IntArray, idxN: Int, stride: Int, attrs: List<Attr>, dynamic: Boolean = false) : this(gl, v.buffer(), numbers(idx, idxN), stride, attrs, dynamic)
    val vao = gl.genVertexArray()
    private val vbo = gl.genBuffer()
    private val ibo = gl.genBuffer()
    val count = idx.capacity() / 4

    init {
        gl.bindVertexArray(vao)
        gl.bindBuffer(Gl.ARRAY, vbo)
        gl.bufferData(Gl.ARRAY, v.capacity(), v, if (dynamic) Gl.DYNAMIC else Gl.STATIC)
        for (a in attrs) { gl.enableVertexAttrib(a.at); gl.vertexAttribPointer(a.at, a.size, a.type, a.norm, stride, a.off) }
        gl.bindBuffer(Gl.ELEMENTS, ibo); gl.bufferData(Gl.ELEMENTS, idx.capacity(), idx, Gl.STATIC)
        gl.bindVertexArray(0)
    }

    fun draw(from: Int = 0, n: Int = count) { if (n <= 0) return; gl.bindVertexArray(vao); gl.drawElements(Gl.TRIANGLES, n, Gl.UINT, from * 4) }
    fun free() { gl.deleteVertexArray(vao); gl.deleteBuffer(vbo); gl.deleteBuffer(ibo) }
}

/** Whole numbers, ready to be sent to the graphics chip. */
fun numbers(a: IntArray, n: Int = a.size): ByteBuffer { val b = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()); b.asIntBuffer().put(a, 0, n); return b }
