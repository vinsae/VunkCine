package com.vunk.cine.gl

import android.opengl.GLES11Ext
import android.opengl.GLES20
import com.vunk.cine.core.Stabilizer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer

/** Draws the external camera texture through the stabilizer mesh. GL thread only. */
class WarpRenderer {
    val textureId: Int
    private val program: Int
    private val positions: FloatBuffer
    private val texCoords: FloatBuffer
    private val indices: ShortBuffer

    init {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        textureId = ids[0]
        val target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES
        GLES20.glBindTexture(target, textureId)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        program = buildProgram()
        positions = floatBuffer(gridPositions())
        texCoords = floatBuffer(FloatArray((Stabilizer.COLUMNS + 1) * (Stabilizer.ROWS + 1) * 2))
        indices = gridIndices()
    }

    fun setMesh(mesh: FloatArray) {
        texCoords.position(0)
        texCoords.put(mesh)
        texCoords.position(0)
    }

    fun draw(
        width: Int,
        height: Int,
        stMatrix: FloatArray,
        peaking: Boolean,
        zebra: Boolean,
    ) {
        GLES20.glViewport(0, 0, width, height)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)

        GLES20.glUniformMatrix4fv(uniform("uSt"), 1, false, stMatrix, 0)
        // The fragment shader samples in camera buffer space, which has the output's dimensions.
        GLES20.glUniform2f(uniform("uTexel"), 1f / width, 1f / height)
        GLES20.glUniform1f(uniform("uPeaking"), if (peaking) 1f else 0f)
        GLES20.glUniform1f(uniform("uZebra"), if (zebra) 1f else 0f)

        val position = GLES20.glGetAttribLocation(program, "aPosition")
        val texCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, positions)
        GLES20.glEnableVertexAttribArray(texCoord)
        GLES20.glVertexAttribPointer(texCoord, 2, GLES20.GL_FLOAT, false, 0, texCoords)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indices.capacity(), GLES20.GL_UNSIGNED_SHORT, indices)
    }

    fun release() {
        GLES20.glDeleteProgram(program)
        GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
    }

    private fun uniform(name: String) = GLES20.glGetUniformLocation(program, name)

    /** Clip-space grid; row 0 is the top of the output. */
    private fun gridPositions(): FloatArray {
        val out = FloatArray((Stabilizer.COLUMNS + 1) * (Stabilizer.ROWS + 1) * 2)
        var i = 0
        for (row in 0..Stabilizer.ROWS) {
            for (column in 0..Stabilizer.COLUMNS) {
                out[i++] = 2f * column / Stabilizer.COLUMNS - 1f
                out[i++] = 1f - 2f * row / Stabilizer.ROWS
            }
        }
        return out
    }

    private fun gridIndices(): ShortBuffer {
        val buffer = ByteBuffer.allocateDirect(Stabilizer.COLUMNS * Stabilizer.ROWS * 6 * Short.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
        val stride = Stabilizer.COLUMNS + 1
        for (row in 0 until Stabilizer.ROWS) {
            for (column in 0 until Stabilizer.COLUMNS) {
                val a = row * stride + column
                val b = a + stride
                intArrayOf(a, b, a + 1, a + 1, b, b + 1).forEach { buffer.put(it.toShort()) }
            }
        }
        buffer.position(0)
        return buffer
    }

    private fun floatBuffer(data: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(data.size * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }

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

    private companion object {
        const val VERTEX_SHADER = """
            uniform mat4 uSt;
            attribute vec2 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
                vTexCoord = (uSt * vec4(aTexCoord, 0.0, 1.0)).xy;
            }
        """

        const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTexture;
            uniform vec2 uTexel;
            uniform float uPeaking;
            uniform float uZebra;
            varying vec2 vTexCoord;

            float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }

            void main() {
                vec3 color = texture2D(uTexture, vTexCoord).rgb;
                float y = luma(color);
                if (uPeaking > 0.5) {
                    float dx = luma(texture2D(uTexture, vTexCoord + vec2(uTexel.x, 0.0)).rgb) - y;
                    float dy = luma(texture2D(uTexture, vTexCoord + vec2(0.0, uTexel.y)).rgb) - y;
                    if (abs(dx) + abs(dy) > 0.12) color = vec3(1.0, 0.1, 0.1);
                }
                if (uZebra > 0.5 && y > 0.95 && mod(gl_FragCoord.x + gl_FragCoord.y, 16.0) < 8.0) {
                    color = vec3(0.0);
                }
                gl_FragColor = vec4(color, 1.0);
            }
        """
    }
}
