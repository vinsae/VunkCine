package com.lumora.pro.effects

import android.opengl.GLES11Ext
import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer

/** Draws an external camera texture through a warpable grid. GL thread only. */
class FrameRenderer {
    private val program = buildProgram()
    private val positions: FloatBuffer = floatBuffer(VERTEX_COUNT * 2)
    private val texCoords: FloatBuffer = floatBuffer(VERTEX_COUNT * 2)
    private val indices: ShortBuffer = gridIndices()

    private var lutTexture = 0
    private var lutSize = 0

    init {
        for (row in 0..GRID) {
            for (column in 0..GRID) {
                positions.put(2f * column / GRID - 1f)
                positions.put(2f * row / GRID - 1f)
            }
        }
        positions.position(0)
    }

    fun createTexture(): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES
        GLES20.glBindTexture(target, ids[0])
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    fun deleteTexture(id: Int) = GLES20.glDeleteTextures(1, intArrayOf(id), 0)

    /** @param atlas RGBA bytes from Lut3D.toAtlas, or null to draw without a LUT. */
    fun setLut(atlas: ByteArray?, size: Int) {
        if (atlas == null) {
            lutSize = 0
            return
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        if (lutTexture == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            lutTexture = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexture)
        val pixels = ByteBuffer.allocateDirect(atlas.size).put(atlas)
        pixels.position(0)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, size * size, size, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels,
        )
        lutSize = size
    }

    /** @param coords texture coordinates, two per vertex, row by row from the bottom. */
    fun draw(textureId: Int, coords: FloatArray, width: Int, height: Int) {
        texCoords.position(0)
        texCoords.put(coords)
        texCoords.position(0)

        GLES20.glViewport(0, 0, width, height)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexture)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTexture"), 0)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uLut"), 1)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uLutSize"), lutSize.toFloat())

        val position = GLES20.glGetAttribLocation(program, "aPosition")
        val texCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, positions)
        GLES20.glEnableVertexAttribArray(texCoord)
        GLES20.glVertexAttribPointer(texCoord, 2, GLES20.GL_FLOAT, false, 0, texCoords)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indices.capacity(), GLES20.GL_UNSIGNED_SHORT, indices)
    }

    fun release() {
        if (lutTexture != 0) deleteTexture(lutTexture)
        GLES20.glDeleteProgram(program)
    }

    private fun gridIndices(): ShortBuffer {
        val buffer = ByteBuffer.allocateDirect(GRID * GRID * 6 * Short.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
        val stride = GRID + 1
        for (row in 0 until GRID) {
            for (column in 0 until GRID) {
                val a = row * stride + column
                val b = a + stride
                intArrayOf(a, b, a + 1, a + 1, b, b + 1).forEach { buffer.put(it.toShort()) }
            }
        }
        buffer.position(0)
        return buffer
    }

    private fun floatBuffer(size: Int): FloatBuffer =
        ByteBuffer.allocateDirect(size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()

    private fun buildProgram(): Int {
        val vertex = compile(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fragment = compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        val id = GLES20.glCreateProgram()
        GLES20.glAttachShader(id, vertex)
        GLES20.glAttachShader(id, fragment)
        GLES20.glLinkProgram(id)
        val status = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "Link shader gagal: ${GLES20.glGetProgramInfoLog(id)}" }
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)
        return id
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "Compile shader gagal: ${GLES20.glGetShaderInfoLog(shader)}" }
        return shader
    }

    companion object {
        /** Quads per side of the warp grid. */
        const val GRID = 32
        const val VERTEX_COUNT = (GRID + 1) * (GRID + 1)

        private const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
                vTexCoord = aTexCoord;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform samplerExternalOES uTexture;
            uniform sampler2D uLut;
            uniform float uLutSize;
            varying vec2 vTexCoord;
            void main() {
                vec4 color = texture2D(uTexture, vTexCoord);
                if (uLutSize > 0.0) {
                    float n = uLutSize;
                    vec3 c = clamp(color.rgb, 0.0, 1.0);
                    float slice = c.b * (n - 1.0);
                    float low = floor(slice);
                    float high = min(low + 1.0, n - 1.0);
                    float x = (c.r * (n - 1.0) + 0.5) / (n * n);
                    float y = (c.g * (n - 1.0) + 0.5) / n;
                    vec3 a = texture2D(uLut, vec2(x + low / n, y)).rgb;
                    vec3 b = texture2D(uLut, vec2(x + high / n, y)).rgb;
                    color.rgb = mix(a, b, slice - low);
                }
                gl_FragColor = color;
            }
        """
    }
}
