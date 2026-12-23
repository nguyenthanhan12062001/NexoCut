package com.nexo.tool.core.mediaandroid

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Minimal EGL14 + GLES20 SurfaceTexture blitter to route decoded video frames directly
 * onto a MediaCodec encoder input Surface with GPU scaling (zero external dependencies).
 */
internal class EglVideoSurfaceBlitter(encoderInputSurface: Surface) : AutoCloseable {

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var textureId = 0
    private var aPositionLoc = 0
    private var aTexCoordLoc = 0
    private var uMvpLoc = 0
    private var uStMatrixLoc = 0
    private var uBrightnessLoc = 0
    private var bitmapProgram = 0
    private var bitmapPosLoc = 0
    private var bitmapTexCoordLoc = 0
    private var bitmapSamplerLoc = 0
    private var bitmapTextureId = 0

    private val stMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val frameSync = Any()
    private var frameAvailable = false
    private val callbackThread = HandlerThread("nexo-frame").apply { start() }

    val surfaceTexture: SurfaceTexture
    val decoderOutputSurface: Surface

    private val triangleVertices: FloatBuffer = ByteBuffer
        .allocateDirect(VERTICES.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(VERTICES)
            position(0)
        }

    private val bitmapQuadVertices: FloatBuffer = ByteBuffer
        .allocateDirect(BITMAP_VERTICES.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(BITMAP_VERTICES)
            position(0)
        }

    init {
        setupEgl(encoderInputSurface)
        setupGl()
        Matrix.setIdentityM(mvpMatrix, 0)
        surfaceTexture = SurfaceTexture(textureId).apply {
            setOnFrameAvailableListener(
                {
                    synchronized(frameSync) {
                        frameAvailable = true
                        @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
                        (frameSync as Object).notifyAll()
                    }
                },
                Handler(callbackThread.looper)
            )
        }
        decoderOutputSurface = Surface(surfaceTexture)
    }

    fun resetTransform() {
        Matrix.setIdentityM(mvpMatrix, 0)
    }

    /**
     * Fits source video frame cleanly inside target surface dimensions without aspect distortion.
     */
    fun setAspectFitTransform(
        srcWidth: Int,
        srcHeight: Int,
        relativeRotationDegrees: Int,
        dstWidth: Int,
        dstHeight: Int
    ) {
        val rot = ((relativeRotationDegrees % 360) + 360) % 360
        val orientedW = if (rot == 90 || rot == 270) srcHeight.coerceAtLeast(1) else srcWidth.coerceAtLeast(1)
        val orientedH = if (rot == 90 || rot == 270) srcWidth.coerceAtLeast(1) else srcHeight.coerceAtLeast(1)
        val srcAspect = orientedW.toFloat() / orientedH.toFloat()
        val dstAspect = dstWidth.coerceAtLeast(1).toFloat() / dstHeight.coerceAtLeast(1).toFloat()

        var scaleX = 1f
        var scaleY = 1f
        if (srcAspect > dstAspect) {
            scaleY = dstAspect / srcAspect
        } else if (dstAspect > srcAspect) {
            scaleX = srcAspect / dstAspect
        }
        Matrix.setIdentityM(mvpMatrix, 0)
        if (rot != 0) {
            Matrix.rotateM(mvpMatrix, 0, -rot.toFloat(), 0f, 0f, 1f)
        }
        Matrix.scaleM(mvpMatrix, 0, scaleX, scaleY, 1f)
    }

    fun awaitNewImage(timeoutMs: Long = 2_500L): Boolean {
        synchronized(frameSync) {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (!frameAvailable) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0L) return false
                @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
                (frameSync as Object).wait(remaining)
            }
            frameAvailable = false
        }
        surfaceTexture.updateTexImage()
        return true
    }

    fun drawAndSwap(presentationTimeUs: Long, brightness: Float = 1f) {
        surfaceTexture.getTransformMatrix(stMatrix)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)

        triangleVertices.position(0)
        GLES20.glVertexAttribPointer(aPositionLoc, 3, GLES20.GL_FLOAT, false, 20, triangleVertices)
        GLES20.glEnableVertexAttribArray(aPositionLoc)

        triangleVertices.position(3)
        GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 20, triangleVertices)
        GLES20.glEnableVertexAttribArray(aTexCoordLoc)

        GLES20.glUniformMatrix4fv(uMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(uStMatrixLoc, 1, false, stMatrix, 0)
        GLES20.glUniform1f(uBrightnessLoc, brightness.coerceIn(0f, 1f))
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, presentationTimeUs * 1_000L)
        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    /**
     * Uploads [bitmap] (pre-fitted and pre-rotated to encoder dimensions) and renders it as a frame.
     */
    fun drawBitmapFrame(bitmap: Bitmap, presentationTimeUs: Long, uploadTexture: Boolean = true) {
        val createdTexture = bitmapTextureId == 0
        if (createdTexture) {
            val textures = IntArray(1)
            GLES20.glGenTextures(1, textures, 0)
            bitmapTextureId = textures[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bitmapTextureId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        } else {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bitmapTextureId)
        }
        if (createdTexture || uploadTexture) {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        }

        if (bitmap.width > 0 && bitmap.height > 0) {
            GLES20.glViewport(0, 0, bitmap.width, bitmap.height)
        }
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(bitmapProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bitmapTextureId)
        GLES20.glUniform1i(bitmapSamplerLoc, 0)

        bitmapQuadVertices.position(0)
        GLES20.glVertexAttribPointer(bitmapPosLoc, 3, GLES20.GL_FLOAT, false, 20, bitmapQuadVertices)
        GLES20.glEnableVertexAttribArray(bitmapPosLoc)

        bitmapQuadVertices.position(3)
        GLES20.glVertexAttribPointer(bitmapTexCoordLoc, 2, GLES20.GL_FLOAT, false, 20, bitmapQuadVertices)
        GLES20.glEnableVertexAttribArray(bitmapTexCoordLoc)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, presentationTimeUs * 1_000L)
        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    private fun setupEgl(surface: Surface) {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        require(eglDisplay != EGL14.EGL_NO_DISPLAY) { "Unable to acquire EGL14 display" }
        val version = IntArray(2)
        require(EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) { "Unable to initialize EGL14" }

        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        require(EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0) {
            "No compatible EGL14 config found"
        }
        val config = configs[0]!!
        eglContext = EGL14.eglCreateContext(
            eglDisplay,
            config,
            EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
            0
        )
        eglSurface = EGL14.eglCreateWindowSurface(
            eglDisplay,
            config,
            surface,
            intArrayOf(EGL14.EGL_NONE),
            0
        )
        require(EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            "Failed to make EGL14 context current"
        }
    }

    private fun setupGl() {
        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        program = GLES20.glCreateProgram().also { prog ->
            GLES20.glAttachShader(prog, vShader)
            GLES20.glAttachShader(prog, fShader)
            GLES20.glBindAttribLocation(prog, 0, "aPosition")
            GLES20.glBindAttribLocation(prog, 1, "aTextureCoord")
            GLES20.glLinkProgram(prog)
            val linked = IntArray(1)
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linked, 0)
            require(linked[0] == GLES20.GL_TRUE) { "GL link error: ${GLES20.glGetProgramInfoLog(prog)}" }
        }
        aPositionLoc = GLES20.glGetAttribLocation(program, "aPosition")
        aTexCoordLoc = GLES20.glGetAttribLocation(program, "aTextureCoord")
        uMvpLoc = GLES20.glGetUniformLocation(program, "uMVPMatrix")
        uStMatrixLoc = GLES20.glGetUniformLocation(program, "uSTMatrix")
        uBrightnessLoc = GLES20.glGetUniformLocation(program, "uBrightness")

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        textureId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR.toFloat())
        GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR.toFloat())
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val bVShader = compileShader(GLES20.GL_VERTEX_SHADER, BITMAP_VERTEX_SHADER)
        val bFShader = compileShader(GLES20.GL_FRAGMENT_SHADER, BITMAP_FRAGMENT_SHADER)
        bitmapProgram = GLES20.glCreateProgram().also { prog ->
            GLES20.glAttachShader(prog, bVShader)
            GLES20.glAttachShader(prog, bFShader)
            GLES20.glBindAttribLocation(prog, 0, "aPosition")
            GLES20.glBindAttribLocation(prog, 1, "aTextureCoord")
            GLES20.glLinkProgram(prog)
            val linked = IntArray(1)
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linked, 0)
            require(linked[0] == GLES20.GL_TRUE) { "Bitmap GL link error: ${GLES20.glGetProgramInfoLog(prog)}" }
        }
        bitmapPosLoc = GLES20.glGetAttribLocation(bitmapProgram, "aPosition")
        bitmapTexCoordLoc = GLES20.glGetAttribLocation(bitmapProgram, "aTextureCoord")
        bitmapSamplerLoc = GLES20.glGetUniformLocation(bitmapProgram, "sTexture")
    }

    private fun compileShader(type: Int, source: String): Int =
        GLES20.glCreateShader(type).also { shader ->
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val compiled = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
            require(compiled[0] == GLES20.GL_TRUE) { "Shader error: ${GLES20.glGetShaderInfoLog(shader)}" }
        }

    override fun close() {
        runCatching { decoderOutputSurface.release() }
        runCatching { surfaceTexture.release() }
        runCatching { callbackThread.quitSafely() }
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            runCatching {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            }
            if (eglSurface != EGL14.EGL_NO_SURFACE) runCatching { EGL14.eglDestroySurface(eglDisplay, eglSurface) }
            if (eglContext != EGL14.EGL_NO_CONTEXT) runCatching { EGL14.eglDestroyContext(eglDisplay, eglContext) }
            runCatching { EGL14.eglReleaseThread() }
            runCatching { EGL14.eglTerminate(eglDisplay) }
        }
        eglDisplay = EGL14.EGL_NO_DISPLAY
        eglContext = EGL14.EGL_NO_CONTEXT
        eglSurface = EGL14.EGL_NO_SURFACE
    }

    private companion object {
        const val EGL_RECORDABLE_ANDROID = 0x3142
        val VERTICES = floatArrayOf(
            -1f, -1f, 0f, 0f, 0f,
            1f, -1f, 0f, 1f, 0f,
            -1f, 1f, 0f, 0f, 1f,
            1f, 1f, 0f, 1f, 1f
        )
        // Android Bitmap row 0 maps to OpenGL V=0, so top vertex samples V=0 and bottom samples V=1
        val BITMAP_VERTICES = floatArrayOf(
            -1f, -1f, 0f, 0f, 1f,
            1f, -1f, 0f, 1f, 1f,
            -1f, 1f, 0f, 0f, 0f,
            1f, 1f, 0f, 1f, 0f
        )
        const val VERTEX_SHADER = """
            uniform mat4 uMVPMatrix;
            uniform mat4 uSTMatrix;
            attribute vec4 aPosition;
            attribute vec4 aTextureCoord;
            varying vec2 vTextureCoord;
            void main() {
                gl_Position = uMVPMatrix * aPosition;
                vTextureCoord = (uSTMatrix * aTextureCoord).xy;
            }
        """
        const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTextureCoord;
            uniform samplerExternalOES sTexture;
            uniform float uBrightness;
            void main() {
                vec4 color = texture2D(sTexture, vTextureCoord);
                gl_FragColor = vec4(color.rgb * uBrightness, color.a);
            }
        """
        const val BITMAP_VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec2 aTextureCoord;
            varying vec2 vTextureCoord;
            void main() {
                gl_Position = aPosition;
                vTextureCoord = aTextureCoord;
            }
        """
        const val BITMAP_FRAGMENT_SHADER = """
            precision mediump float;
            varying vec2 vTextureCoord;
            uniform sampler2D sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, vTextureCoord);
            }
        """
    }
}
