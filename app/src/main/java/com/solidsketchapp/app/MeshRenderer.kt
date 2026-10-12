package com.solidsketchapp.app

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Draws one mesh (triangle soup from [SsNative.renderData]: position + normal per corner) with two lights.
 * Back faces are drawn red, so a hole or a flipped face in a result is visible at once.
 * Camera: orbit around the mesh centre, Z up. [yaw], [pitch], [zoom] are set from the UI thread.
 */
class MeshRenderer : GLSurfaceView.Renderer {
    @Volatile var yaw = -35f
    @Volatile var pitch = 25f
    @Volatile var zoom = 1f

    private var program = 0
    private var vbo = 0
    private var vertexCount = 0
    private var uMvp = 0
    private var uMv = 0
    private val center = FloatArray(3)
    private var radius = 1f
    private var aspect = 1f
    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val mvp = FloatArray(16)

    private var data: FloatArray? = null

    /** Call on the GL thread (GLSurfaceView.queueEvent). */
    fun setMesh(data: FloatArray) {
        this.data = data
        upload(data)
    }

    private fun upload(data: FloatArray) {
        vertexCount = data.size / 6
        if (vertexCount > 0) {
            val lo = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
            val hi = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            for (i in 0 until vertexCount) for (k in 0..2) {
                val v = data[i * 6 + k]
                if (v < lo[k]) lo[k] = v
                if (v > hi[k]) hi[k] = v
            }
            var r2 = 0f
            for (k in 0..2) {
                center[k] = (lo[k] + hi[k]) / 2
                r2 += (hi[k] - lo[k]) * (hi[k] - lo[k]) / 4
            }
            radius = max(sqrt(r2), 1e-6f)
        }
        val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(data).position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.953f, 0.961f, 0.973f, 1f)  // @color/bg
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        program = link(VERTEX_SHADER, FRAGMENT_SHADER)
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uMv = GLES30.glGetUniformLocation(program, "uMv")
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        vbo = ids[0]
        vertexCount = 0
        data?.let { upload(it) }  // a new GL context (after pause) starts empty
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        aspect = width.toFloat() / max(height, 1)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        if (vertexCount == 0) return
        val dist = radius * 2.8f * zoom
        Matrix.perspectiveM(proj, 0, 40f, aspect, dist / 100f, dist + radius * 4f)
        Matrix.setIdentityM(view, 0)
        Matrix.translateM(view, 0, 0f, 0f, -dist)
        Matrix.rotateM(view, 0, pitch, 1f, 0f, 0f)
        Matrix.rotateM(view, 0, -90f, 1f, 0f, 0f)  // world Z up on screen
        Matrix.rotateM(view, 0, yaw, 0f, 0f, 1f)
        Matrix.translateM(view, 0, -center[0], -center[1], -center[2])
        Matrix.multiplyMM(mvp, 0, proj, 0, view, 0)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES30.glUniformMatrix4fv(uMv, 1, false, view, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, 12)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
    }

    private fun link(vs: String, fs: String): Int {
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, compile(GLES30.GL_VERTEX_SHADER, vs))
        GLES30.glAttachShader(p, compile(GLES30.GL_FRAGMENT_SHADER, fs))
        GLES30.glLinkProgram(p)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "shader link failed: " + GLES30.glGetProgramInfoLog(p) }
        return p
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { "shader compile failed: " + GLES30.glGetShaderInfoLog(s) }
        return s
    }

    private companion object {
        const val VERTEX_SHADER = """#version 300 es
uniform mat4 uMvp;
uniform mat4 uMv;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNor;
out vec3 vNor;
void main() {
    vNor = mat3(uMv) * aNor;  // the view has no scaling, so this is the normal matrix
    gl_Position = uMvp * vec4(aPos, 1.0);
}"""

        const val FRAGMENT_SHADER = """#version 300 es
precision mediump float;
in vec3 vNor;
out vec4 color;
void main() {
    if (!gl_FrontFacing) { color = vec4(0.85, 0.2, 0.2, 1.0); return; }
    vec3 n = normalize(vNor);
    float d = 0.28 + 0.62 * max(dot(n, normalize(vec3(0.3, 0.5, 1.0))), 0.0)
                   + 0.18 * max(dot(n, normalize(vec3(-0.6, -0.2, 0.4))), 0.0);
    color = vec4(vec3(0.55, 0.68, 0.88) * d, 1.0);
}"""
    }
}
