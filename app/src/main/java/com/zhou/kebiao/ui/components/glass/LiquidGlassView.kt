package com.zhou.kebiao.ui.components.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.View
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * 液态玻璃 View（真折射，GLES 3.0）。
 *
 * ## 相对参考实现的关键改动：**按需刷新**
 *
 * 参考实现用 `Choreographer` 每帧回调 `requestRender()`，等于玻璃元素永远 60fps 重绘，
 * 而且每帧都要把整个背景 View 重新 `draw(Canvas)` 到软 Bitmap —— 中低端机会持续掉帧、发热。
 *
 * 现在改为 [RENDERMODE_WHEN_DIRTY] + 显式 [invalidateGlass]：
 *  - 玻璃静止时**完全不重绘**，只显示上一帧结果（画面完全一样，因为背景没变）
 *  - 内容变化时（切页、滚动、动画）由调用方触发一次重绘
 *  - 可选 [autoFollowScroll]：挂到背景 View 的滚动/布局变化上自动重绘
 *
 * ## 用法
 * ```
 * // Compose 里用 AndroidView 包一层：
 * AndroidView(factory = { ctx ->
 *     LiquidGlassView(ctx).apply {
 *         backdropView = contentRoot
 *         params = GlassParams.capsule(dark)
 *         start()
 *     }
 * })
 * ```
 *
 * 注意：`backdropView` 必须是玻璃**背后**的那层内容，且两者在同一窗口里。
 */
class LiquidGlassView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : GLSurfaceView(context, attrs) {

    /** 背后那块内容 View（玻璃要折射的东西） */
    var backdropView: View? = null
        set(value) {
            field = value
            value?.let { hookAutoInvalidate(it) }
        }

    /** 光学参数 */
    var params: GlassParams = GlassParams.capsule(
        dark = com.zhou.kebiao.ui.theme.ActivePalette.isDark,
    )
        set(value) {
            field = value
            invalidateGlass()
        }

    /** 背景变化时是否自动重绘（挂滚动/布局监听）。默认开启。 */
    var autoFollowScroll: Boolean = true
        set(value) {
            field = value
            backdropView?.let { if (value) hookAutoInvalidate(it) }
        }

    private val glassRenderer = RendererImpl()
    private var running = false
    private var lastBackdrop: Bitmap? = null

    /** 增量重绘节流：同一帧内多次请求只渲染一次 */
    @Volatile
    private var dirty = false
    private var hookedView: View? = null

    init {
        setEGLContextClientVersion(3)
        // RGBA8888 + 透明，玻璃上叠加的图标/文字由 Compose 画在更上层
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setRenderer(glassRenderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun start() {
        running = true
        invalidateGlass()
    }

    fun stop() {
        running = false
        lastBackdrop?.recycle()
        lastBackdrop = null
    }

    /** 请求重绘一次。无参数节流：多处调用会合并成下一帧一次渲染。 */
    fun invalidateGlass() {
        if (!running) return
        if (dirty) return
        dirty = true
        post {
            dirty = false
            requestRender()
        }
    }

    private fun hookAutoInvalidate(v: View) {
        if (!autoFollowScroll) return
        if (hookedView === v) return
        hookedView = v
        v.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            invalidateGlass()
        }
        if (v is android.view.ViewGroup) {
            // 滚动容器（RecyclerView / ScrollView）的滚动事件
            v.setOnScrollChangeListener { _, _, _, _, _ -> invalidateGlass() }
        }
    }

    /**
     * 抓取「玻璃背后那块区域」的像素。
     *
     * 纯 CPU 方案：把 backdropView 软绘制到 Bitmap，不依赖 PixelCopy，
     * 对滚动/动画内容也成立（每次请求时重新抓）。
     *
     * 尺寸严格等于本 View 的设备像素尺寸 —— 着色器里 uRes 与形状坐标都基于它。
     */
    private fun captureBackdrop(): Bitmap? {
        val root = backdropView ?: return null
        val wPx = width.coerceAtLeast(1)
        val hPx = height.coerceAtLeast(1)
        if (wPx <= 1 || hPx <= 1) return null

        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        // 把 root 平移，使「本玻璃左上角」落在 bitmap 原点（全部为设备像素）
        val selfLoc = IntArray(2)
        val rootLoc = IntArray(2)
        getLocationInWindow(selfLoc)
        root.getLocationInWindow(rootLoc)
        canvas.translate(
            (rootLoc[0] - selfLoc[0]).toFloat(),
            (rootLoc[1] - selfLoc[1]).toFloat(),
        )
        root.draw(canvas)
        return bmp
    }

    private fun shape(): GlassShape {
        val density = resources.displayMetrics.density
        val rPx = params.radius * density
        return GlassShape(
            cx = width / 2f,
            cy = height / 2f,
            halfW = width / 2f,
            halfH = height / 2f,
            r = rPx.coerceAtMost(minOf(width, height) / 2f),
        )
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        running = false
        lastBackdrop?.recycle()
        lastBackdrop = null
    }

    inner class RendererImpl : Renderer {
        /** GL 上下文内的渲染器（必须在 GL 线程创建/使用） */
        private val engine = LiquidGlassRenderer()

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES30.glClearColor(0f, 0f, 0f, 0f)
        }

        override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
            GLES30.glViewport(0, 0, w, h)
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            if (!running) return

            val bmp = captureBackdrop() ?: return
            val density = this@LiquidGlassView.resources.displayMetrics.density
            val shapeList = arrayListOf(shape())
            try {
                engine.drawFrame(bmp, shapeList, params, density)
            } catch (t: Throwable) {
                android.util.Log.w("LiquidGlass", "drawFrame failed: ${t.message}")
            } finally {
                bmp.recycle()
            }
        }
    }
}