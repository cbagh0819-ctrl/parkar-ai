package com.parkar.ai.ar

import android.content.Context
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.Session
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Native OpenGL ES 2.0 ARCore Camera Background + 3D Directional Arrow Renderer.
 * - When `getSession` returns an active ARCore `Session`, binds `GL_TEXTURE_EXTERNAL_OES`
 *   to render live camera frames directly and renders the 3D directional arrow above them.
 * - Never calls `setZOrderOnTop(true)`, ensuring Jetpack Compose HUD controls stay visible.
 */
class ArDirectionGlSurfaceView(
    context: Context,
    private val getBearingOffsetDeg: () -> Float,
    private val getSession: (() -> Session?)? = null,
    private val showArrow: () -> Boolean = { true },
    private val onFrameTracking: ((Frame?) -> Unit)? = null,
) : GLSurfaceView(context) {

    init {
        setEGLContextClientVersion(2)
        if (getSession == null) {
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
            setZOrderMediaOverlay(true)
        } else {
            setEGLConfigChooser(8, 8, 8, 0, 16, 0)
        }
        setRenderer(ArrowAndCameraRenderer())
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    private inner class ArrowAndCameraRenderer : Renderer {
        private var arrowProgram = 0
        private var camProgram = 0
        private var cameraTextureId = -1
        private var viewWidth = 1
        private var viewHeight = 1
        private var attachedSessionHash = 0

        private val projMatrix = FloatArray(16)
        private val viewMatrix = FloatArray(16)
        private val modelMatrix = FloatArray(16)
        private val mvpMatrix = FloatArray(16)
        private val tempMatrix = FloatArray(16)

        private val quadCoords = floatArrayOf(
            -1.0f, -1.0f,
            1.0f, -1.0f,
            -1.0f, 1.0f,
            1.0f, 1.0f,
        )
        private val quadTexDefault = floatArrayOf(
            0f, 1f,
            1f, 1f,
            0f, 0f,
            1f, 0f,
        )

        private val quadCoordBuf: FloatBuffer = ByteBuffer
            .allocateDirect(quadCoords.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(quadCoords); position(0) }

        private val quadTexBuf: FloatBuffer = ByteBuffer
            .allocateDirect(quadTexDefault.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(quadTexDefault); position(0) }

        private val arrowVertices = floatArrayOf(
            // Arrow head pointing forward (-Z)
            0.0f, 0.0f, -0.75f,
            -0.42f, 0.0f, 0.05f,
            0.42f, 0.0f, 0.05f,
            // Arrow shaft
            -0.14f, 0.0f, 0.05f,
            0.14f, 0.0f, 0.05f,
            0.14f, 0.0f, 0.65f,
            -0.14f, 0.0f, 0.05f,
            0.14f, 0.0f, 0.65f,
            -0.14f, 0.0f, 0.65f,
        )

        private val vertexBuffer: FloatBuffer = ByteBuffer
            .allocateDirect(arrowVertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(arrowVertices); position(0) }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0.027f, 0.075f, 0.129f, if (getSession == null) 0f else 1f)

            val arrowVs = compileShader(
                GLES20.GL_VERTEX_SHADER,
                "uniform mat4 uMVP; attribute vec4 aPos; void main() { gl_Position = uMVP * aPos; }",
            )
            val arrowFs = compileShader(
                GLES20.GL_FRAGMENT_SHADER,
                "precision mediump float; void main() { gl_FragColor = vec4(0.714, 1.0, 0.141, 0.96); }",
            )
            arrowProgram = GLES20.glCreateProgram().also {
                GLES20.glAttachShader(it, arrowVs)
                GLES20.glAttachShader(it, arrowFs)
                GLES20.glLinkProgram(it)
            }

            if (getSession != null) {
                val tex = IntArray(1)
                GLES20.glGenTextures(1, tex, 0)
                cameraTextureId = tex[0]
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
                GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)

                val camVs = compileShader(
                    GLES20.GL_VERTEX_SHADER,
                    "attribute vec2 aPos; attribute vec2 aTex; varying vec2 vTex; void main() { gl_Position = vec4(aPos, 0.0, 1.0); vTex = aTex; }",
                )
                val camFs = compileShader(
                    GLES20.GL_FRAGMENT_SHADER,
                    "#extension GL_OES_EGL_image_external : require\nprecision mediump float; uniform samplerExternalOES uCamTex; varying vec2 vTex; void main() { gl_FragColor = texture2D(uCamTex, vTex); }",
                )
                camProgram = GLES20.glCreateProgram().also {
                    GLES20.glAttachShader(it, camVs)
                    GLES20.glAttachShader(it, camFs)
                    GLES20.glLinkProgram(it)
                }
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            viewWidth = width.coerceAtLeast(1)
            viewHeight = height.coerceAtLeast(1)
            GLES20.glViewport(0, 0, viewWidth, viewHeight)
            val ratio = viewWidth.toFloat() / viewHeight.toFloat()
            Matrix.frustumM(projMatrix, 0, -ratio, ratio, -1f, 1f, 1.2f, 15f)
            Matrix.setLookAtM(viewMatrix, 0, 0f, 1.4f, 2.7f, 0f, 0f, -0.5f, 0f, 1f, 0f)
            attachedSessionHash = 0
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

            val session = getSession?.invoke()
            if (session != null && cameraTextureId != -1) {
                runCatching {
                    val hash = System.identityHashCode(session)
                    if (hash != attachedSessionHash) {
                        session.setCameraTextureName(cameraTextureId)
                        @Suppress("DEPRECATION")
                        val rotation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            context.display?.rotation ?: Surface.ROTATION_0
                        } else {
                            (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.rotation ?: Surface.ROTATION_0
                        }
                        session.setDisplayGeometry(rotation, viewWidth, viewHeight)
                        attachedSessionHash = hash
                    }

                    val frame = session.update()
                    onFrameTracking?.invoke(frame)
                    if (frame != null) {
                        if (frame.hasDisplayGeometryChanged()) {
                            quadCoordBuf.position(0)
                            quadTexBuf.position(0)
                            frame.transformCoordinates2d(
                                Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                                quadCoordBuf,
                                Coordinates2d.TEXTURE_NORMALIZED,
                                quadTexBuf,
                            )
                        }
                        drawCameraBackground()
                    }
                }
            }

            if (showArrow()) {
                drawDirectionArrow()
            }
        }

        private fun drawCameraBackground() {
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glUseProgram(camProgram)
            val posH = GLES20.glGetAttribLocation(camProgram, "aPos")
            val texH = GLES20.glGetAttribLocation(camProgram, "aTex")
            val samH = GLES20.glGetUniformLocation(camProgram, "uCamTex")

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
            GLES20.glUniform1i(samH, 0)

            quadCoordBuf.position(0)
            quadTexBuf.position(0)
            GLES20.glEnableVertexAttribArray(posH)
            GLES20.glEnableVertexAttribArray(texH)
            GLES20.glVertexAttribPointer(posH, 2, GLES20.GL_FLOAT, false, 0, quadCoordBuf)
            GLES20.glVertexAttribPointer(texH, 2, GLES20.GL_FLOAT, false, 0, quadTexBuf)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(posH)
            GLES20.glDisableVertexAttribArray(texH)
        }

        private fun drawDirectionArrow() {
            GLES20.glUseProgram(arrowProgram)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.rotateM(modelMatrix, 0, -getBearingOffsetDeg(), 0f, 1f, 0f)
            Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, modelMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, tempMatrix, 0)

            val posHandle = GLES20.glGetAttribLocation(arrowProgram, "aPos")
            val mvpHandle = GLES20.glGetUniformLocation(arrowProgram, "uMVP")
            vertexBuffer.position(0)
            GLES20.glEnableVertexAttribArray(posHandle)
            GLES20.glVertexAttribPointer(posHandle, 3, GLES20.GL_FLOAT, false, 12, vertexBuffer)
            GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 9)
            GLES20.glDisableVertexAttribArray(posHandle)
        }

        private fun compileShader(type: Int, code: String): Int {
            return GLES20.glCreateShader(type).also {
                GLES20.glShaderSource(it, code)
                GLES20.glCompileShader(it)
            }
        }
    }
}
