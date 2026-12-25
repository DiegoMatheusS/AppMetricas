package br.com.medidor.app.ui

import android.opengl.GLES11Ext
import android.opengl.GLES20
import br.com.medidor.app.domain.ViewLens
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

internal class ArCameraBackground {
    var texture = 0
        private set
    private var backgroundProgram = 0
    /** Only created when a lens is shown for the first time. */
    private var lensProgram = 0
    private val quad = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    private val uv = FloatArray(8)
    private val quadBuffer by lazy { floatBuffer(quad) }
    private val uvBuffer by lazy { floatBuffer(uv) }

    fun initialize() {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        texture = ids[0]
        lensProgram = 0
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        backgroundProgram = createProgram(
            """
            attribute vec2 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = vec4(aPosition.xy, 0.0, 1.0);
                vTexCoord = aTexCoord;
            }
            """.trimIndent(),
            """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTexture;
            varying vec2 vTexCoord;
            void main() { gl_FragColor = texture2D(uTexture, vTexCoord); }
            """.trimIndent()
        )
    }

    fun draw(frame: Frame) {
        if (frame.timestamp == 0L) return
        frame.transformCoordinates2d(
            Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
            quad,
            Coordinates2d.TEXTURE_NORMALIZED,
            uv
        )
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        GLES20.glUseProgram(backgroundProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(backgroundProgram, "uTexture"), 0)
        val position = GLES20.glGetAttribLocation(backgroundProgram, "aPosition")
        val coordinate = GLES20.glGetAttribLocation(backgroundProgram, "aTexCoord")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glEnableVertexAttribArray(coordinate)
        quadBuffer.position(0)
        uvBuffer.clear()
        uvBuffer.put(uv)
        uvBuffer.position(0)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, quadBuffer)
        GLES20.glVertexAttribPointer(coordinate, 2, GLES20.GL_FLOAT, false, 0, uvBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(coordinate)
        GLES20.glDepthMask(true)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    /** Repeats part of the image that [draw] has just shown, enlarged inside a circle. */
    fun magnify(lens: ViewLens, width: Int, height: Int) {
        if (lensProgram == 0) lensProgram = createProgram(
            """
            attribute vec2 aPosition;
            attribute vec2 aTexCoord;
            attribute vec2 aInside;
            varying vec2 vTexCoord;
            varying vec2 vInside;
            void main() {
                gl_Position = vec4(aPosition.xy, 0.0, 1.0);
                vTexCoord = aTexCoord;
                vInside = aInside;
            }
            """.trimIndent(),
            """
            #extension GL_OES_EGL_image_external : require
            precision highp float;
            uniform samplerExternalOES uTexture;
            varying vec2 vTexCoord;
            varying vec2 vInside;
            void main() {
                if (dot(vInside, vInside) > 1.0) discard;
                gl_FragColor = texture2D(uTexture, vTexCoord);
            }
            """.trimIndent()
        )
        fun corners(x: Float, y: Float, half: Float) = FloatArray(8) {
            if (it % 2 == 0) (x + quad[it] * half) / width * 2 - 1 else 1 - (y - quad[it] * half) / height * 2
        }
        // The image is only scaled, rotated and cropped in the view, so three of its corners describe it.
        val source = corners(lens.sourceX, lens.sourceY, lens.reach)
        val seen = FloatArray(8) {
            val axis = it % 2
            val right = (source[it - axis] + 1) / 2
            val up = (source[it - axis + 1] + 1) / 2
            uv[axis] + (uv[2 + axis] - uv[axis]) * right + (uv[4 + axis] - uv[axis]) * up
        }
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glUseProgram(lensProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(lensProgram, "uTexture"), 0)
        val values = listOf("aPosition" to corners(lens.x, lens.y, lens.radius), "aTexCoord" to seen, "aInside" to quad)
        val attributes = values.map { (name, data) ->
            GLES20.glGetAttribLocation(lensProgram, name).also {
                GLES20.glEnableVertexAttribArray(it)
                GLES20.glVertexAttribPointer(it, 2, GLES20.GL_FLOAT, false, 0, floatBuffer(data))
            }
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        attributes.forEach(GLES20::glDisableVertexAttribArray)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }
}

internal fun floatBuffer(data: FloatArray): FloatBuffer =
    ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder())
        .asFloatBuffer().apply { put(data); position(0) }

internal fun createProgram(vertexShader: String, fragmentShader: String): Int {
    fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { "Falha shader: ${GLES20.glGetShaderInfoLog(shader)}" }
        return shader
    }
    val vertex = compile(GLES20.GL_VERTEX_SHADER, vertexShader)
    val fragment = compile(GLES20.GL_FRAGMENT_SHADER, fragmentShader)
    val program = GLES20.glCreateProgram()
    GLES20.glAttachShader(program, vertex)
    GLES20.glAttachShader(program, fragment)
    GLES20.glLinkProgram(program)
    val ok = IntArray(1)
    GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0)
    check(ok[0] != 0) { "Falha na ligação GLSL: ${GLES20.glGetProgramInfoLog(program)}" }
    GLES20.glDeleteShader(vertex)
    GLES20.glDeleteShader(fragment)
    return program
}
