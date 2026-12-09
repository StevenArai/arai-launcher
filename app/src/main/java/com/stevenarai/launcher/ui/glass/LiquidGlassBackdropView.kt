package com.stevenarai.launcher.ui.glass

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.TextureView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.stevenarai.launcher.ui.intro.IntroRevealController

/**
 * Hardware-composited [TextureView] host for [LiquidGlassRenderer] using EGL14.
 *
 * Using [TextureView] instead of [android.opengl.GLSurfaceView] avoids Android 14–16
 * `SurfaceView` `SurfaceSyncGroup` 1000ms transaction deadlocks during window transitions,
 * permission prompts, and Compose overlay animations while keeping 60/120fps vsync GLES2 rendering.
 */
@SuppressLint("ViewConstructor")
private class LiquidDesktopTextureView(
    context: Context,
    private val scene: DesktopGlScene,
    private val renderer: LiquidGlassRenderer
) : TextureView(context), TextureView.SurfaceTextureListener {

    private var renderThread: GlRenderThread? = null
    private var isPaused = false

    init {
        isOpaque = true
        isFocusable = true
        isFocusableInTouchMode = true
        surfaceTextureListener = this
    }

    fun onHostResume() {
        isPaused = false
        renderThread?.setPaused(false)
    }

    fun onHostPause() {
        isPaused = true
        renderThread?.setPaused(true)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        renderThread?.requestStopAndWait()
        val thread = GlRenderThread(surface, width, height, renderer).apply {
            setPaused(isPaused)
            start()
        }
        renderThread = thread
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        renderThread?.onResize(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        renderThread?.requestStopAndWait()
        renderThread = null
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val isLongPress = event.repeatCount > 3 || event.isLongPress
        if (scene.handleKeyDown(keyCode, isLongPress)) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (scene.snapshot.isSettingsOpen) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> scene.handleTouchDown(event.x, event.y)
            MotionEvent.ACTION_MOVE -> scene.handleTouchMove(event.x, event.y)
            MotionEvent.ACTION_UP -> scene.handleTouchUp(event.x, event.y)
        }
        return true
    }

    private class GlRenderThread(
        private val surfaceTexture: SurfaceTexture,
        initialWidth: Int,
        initialHeight: Int,
        private val renderer: LiquidGlassRenderer
    ) : Thread("LiquidGlassGlThread") {

        private val lock = Object()
        private var pendingWidth = initialWidth.coerceAtLeast(1)
        private var pendingHeight = initialHeight.coerceAtLeast(1)
        private var sizeChanged = true
        private var paused = false
        private var shouldExit = false
        private var exited = false

        fun setPaused(pause: Boolean) {
            synchronized(lock) {
                paused = pause
                lock.notifyAll()
            }
        }

        fun onResize(width: Int, height: Int) {
            synchronized(lock) {
                pendingWidth = width.coerceAtLeast(1)
                pendingHeight = height.coerceAtLeast(1)
                sizeChanged = true
                lock.notifyAll()
            }
        }

        fun requestStopAndWait() {
            val deadline = android.os.SystemClock.uptimeMillis() + 1_500L
            synchronized(lock) {
                shouldExit = true
                lock.notifyAll()
                while (!exited) {
                    val remaining = deadline - android.os.SystemClock.uptimeMillis()
                    if (remaining <= 0L) break
                    runCatching { lock.wait(remaining.coerceAtMost(100L)) }
                }
            }
        }

        override fun run() {
            var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
            var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
            var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
            var surfaceCreated = false

            try {
                eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                if (eglDisplay == EGL14.EGL_NO_DISPLAY) return

                val version = IntArray(2)
                if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return

                val config = chooseConfig(eglDisplay) ?: return
                val ctxAttribs = intArrayOf(
                    EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                    EGL14.EGL_NONE
                )
                eglContext = EGL14.eglCreateContext(
                    eglDisplay,
                    config,
                    EGL14.EGL_NO_CONTEXT,
                    ctxAttribs,
                    0
                )
                if (eglContext == EGL14.EGL_NO_CONTEXT) return

                val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
                eglSurface = EGL14.eglCreateWindowSurface(
                    eglDisplay,
                    config,
                    surfaceTexture,
                    surfaceAttribs,
                    0
                )
                if (eglSurface == EGL14.EGL_NO_SURFACE) return

                if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return
                EGL14.eglSwapInterval(eglDisplay, 1)

                renderer.onSurfaceCreated(null, null)
                surfaceCreated = true

                while (true) {
                    var w = 0
                    var h = 0
                    var doResize = false
                    synchronized(lock) {
                        while (paused && !shouldExit) {
                            lock.wait()
                        }
                        if (shouldExit) return
                        if (sizeChanged) {
                            w = pendingWidth
                            h = pendingHeight
                            sizeChanged = false
                            doResize = true
                        }
                    }

                    if (doResize) {
                        renderer.onSurfaceChanged(null, w, h)
                    }
                    renderer.onDrawFrame(null)
                    if (!EGL14.eglSwapBuffers(eglDisplay, eglSurface)) {
                        val err = EGL14.eglGetError()
                        if (err == EGL14.EGL_BAD_SURFACE || err == EGL14.EGL_BAD_NATIVE_WINDOW) {
                            break
                        }
                    }
                }
            } catch (_: InterruptedException) {
                // Clean exit
            } catch (t: Throwable) {
                Log.e(TAG, "GL render loop error", t)
            } finally {
                if (surfaceCreated && eglDisplay != EGL14.EGL_NO_DISPLAY && eglSurface != EGL14.EGL_NO_SURFACE && eglContext != EGL14.EGL_NO_CONTEXT) {
                    runCatching {
                        EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
                        renderer.onSurfaceDestroyed()
                    }
                }
                if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(
                        eglDisplay,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT
                    )
                    if (eglSurface != EGL14.EGL_NO_SURFACE) {
                        EGL14.eglDestroySurface(eglDisplay, eglSurface)
                    }
                    if (eglContext != EGL14.EGL_NO_CONTEXT) {
                        EGL14.eglDestroyContext(eglDisplay, eglContext)
                    }
                    EGL14.eglTerminate(eglDisplay)
                }
                synchronized(lock) {
                    exited = true
                    lock.notifyAll()
                }
            }
        }

        private fun chooseConfig(display: EGLDisplay): EGLConfig? {
            val attribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfig = IntArray(1)
            if (EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, numConfig, 0) &&
                numConfig[0] > 0
            ) {
                return configs[0]
            }
            val fallbackAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE
            )
            if (EGL14.eglChooseConfig(display, fallbackAttribs, 0, configs, 0, 1, numConfig, 0) &&
                numConfig[0] > 0
            ) {
                return configs[0]
            }
            return null
        }

        private companion object {
            const val TAG = "LiquidGlassGlThread"
        }
    }
}

@Composable
fun LiquidGlassBackdropView(
    regionRegistry: GlassRegionRegistry,
    scene: DesktopGlScene,
    sceneSnapshot: DesktopSceneSnapshot,
    wallpaperId: String?,
    wallpaperBitmap: Bitmap?,
    renderParams: GlassRenderParams,
    isIntroActive: Boolean = false,
    revealController: IntroRevealController? = null,
    onDesktopReady: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }

    val renderer = remember(regionRegistry, scene, density, revealController) {
        LiquidGlassRenderer(context, regionRegistry, scene, density, revealController)
    }

    LaunchedEffect(renderer, onDesktopReady) {
        renderer.onFirstDesktopFrameRendered = {
            mainHandler.post { onDesktopReady() }
        }
    }

    LaunchedEffect(sceneSnapshot) {
        scene.snapshot = sceneSnapshot
    }

    LaunchedEffect(renderParams) {
        renderer.renderParams = renderParams
    }

    LaunchedEffect(wallpaperId, wallpaperBitmap) {
        if (wallpaperId != null && wallpaperBitmap != null && !wallpaperBitmap.isRecycled) {
            renderer.submitWallpaper(wallpaperId, wallpaperBitmap)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var textureViewRef: LiquidDesktopTextureView? = remember { null }

    LaunchedEffect(sceneSnapshot.isSettingsOpen, isIntroActive) {
        if (!sceneSnapshot.isSettingsOpen && !isIntroActive) {
            textureViewRef?.isFocusable = true
            textureViewRef?.isFocusableInTouchMode = true
            textureViewRef?.requestFocus()
        } else {
            textureViewRef?.isFocusable = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> textureViewRef?.onHostResume()
                Lifecycle.Event.ON_PAUSE -> textureViewRef?.onHostPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            regionRegistry.onInvalidate = null
        }
    }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { ctx ->
            LiquidDesktopTextureView(ctx, scene, renderer).also {
                textureViewRef = it
                it.requestFocus()
            }
        },
        update = { view ->
            textureViewRef = view
        }
    )
}
