package com.lumora.pro.effects

import android.opengl.GLES11Ext
import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Renders the camera frame into a tiny grayscale image and reads it back for motion
 * analysis. The image is in the upright space of the SurfaceTexture transform, with
 * row 0 at the bottom. GL thread only.
 */
class MotionSampler {
    private val program = buildProgram()
    private val corners: FloatBuffer = floats(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
    private val pixels = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4).order(ByteOrder.nativeOrder())
    private val luma = IntArray(WIDTH * HEIGHT)
    private val ids = IntArray(2) // texture, framebuffer

    init {
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, WIDTH, HEIGHT, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
        )
        GLES20.glGenFramebuffers(1, ids, 1)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, ids[1])
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, ids[0], 0,
        )
        val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        check(status == GLES20.GL_FRAMEBUFFER_COMPLETE) { "Framebuffer analisis tidak didukung" }
    }

    /** @return brightness values, reused by the next call. */
    fun read(textureId: Int, stMatrix: FloatArray): IntArray {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, ids[1])
        GLES20.glViewport(0, 0, WIDTH, HEIGHT)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTexture"), 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uSt"), 1, false, stMatrix, 0)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "uStep"), 0.25f / WIDTH, 0.25f / HEIGHT)

        val corner = GLES20.glGetAttribLocation(program, "aCorner")
        GLES20.glEnableVertexAttribArray(corner)
        GLES20.glVertexAttribPointer(corner, 2, GLES20.GL_FLOAT, false, 0, corners)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(corner)

        pixels.position(0)
        GLES20.glReadPixels(0, 0, WIDTH, HEIGHT, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        for (i in luma.indices) luma[i] = pixels.get(i * 4).toInt() and 0xFF
        return luma
    }

    fun release() {
        GLES20.glDeleteFramebuffers(1, ids, 1)
        GLES20.glDeleteTextures(1, ids, 0)
        GLES20.glDeleteProgram(program)
    }

    private fun floats(values: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
            .asFloatBuffer().apply {
                put(values)
                position(0)
            }

    private fun buildProgram(): Int {
        val id = GLES20.glCreateProgram()
        listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT).forEach { (type, source) ->
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val status = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
            check(status[0] == GLES20.GL_TRUE) { "Compile shader gagal: ${GLES20.glGetShaderInfoLog(shader)}" }
            GLES20.glAttachShader(id, shader)
            GLES20.glDeleteShader(shader)
        }
        GLES20.glLinkProgram(id)
        val status = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "Link shader gagal: ${GLES20.glGetProgramInfoLog(id)}" }
        return id
    }

    companion object {
        const val WIDTH = 128
        const val HEIGHT = 224

        private const val VERTEX = """
            attribute vec2 aCorner;
            varying vec2 vPoint;
            void main() {
                gl_Position = vec4(aCorner * 2.0 - 1.0, 0.0, 1.0);
                vPoint = aCorner;
            }
        """

        // Four samples per output pixel reduce the noise of shrinking a large frame.
        private const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTexture;
            uniform mat4 uSt;
            uniform vec2 uStep;
            varying vec2 vPoint;
            float luma(vec2 offset) {
                vec2 coord = (uSt * vec4(vPoint + offset, 0.0, 1.0)).xy;
                return dot(texture2D(uTexture, coord).rgb, vec3(0.299, 0.587, 0.114));
            }
            void main() {
                float value = 0.25 * (luma(vec2(-uStep.x, -uStep.y)) + luma(vec2(uStep.x, -uStep.y))
                    + luma(vec2(-uStep.x, uStep.y)) + luma(vec2(uStep.x, uStep.y)));
                gl_FragColor = vec4(vec3(value), 1.0);
            }
        """
    }
}
