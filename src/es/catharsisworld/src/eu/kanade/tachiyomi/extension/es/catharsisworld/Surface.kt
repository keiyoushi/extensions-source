package eu.kanade.tachiyomi.extension.es.catharsisworld

import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import java.util.WeakHashMap

// Headless render target. Your ads still load in here, so we're the best-behaved visitor you've got.
internal object Surface {
    private val screens = WeakHashMap<WebView, Screen>()

    fun screenOf(webView: WebView): Screen? = synchronized(screens) { screens[webView] }

    fun host(webView: WebView, width: Int, height: Int) {
        val frames = HandlerThread("catharsis-webview-frames").apply { start() }
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        val screen = Screen()
        reader.setOnImageAvailableListener({ screen.keep(it.acquireLatestImage()) }, Handler(frames.looper))
        val displayManager = webView.context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val display = displayManager.createVirtualDisplay(
            "catharsis-webview",
            width,
            height,
            webView.resources.displayMetrics.densityDpi,
            reader.surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION,
        )
        if (display == null) {
            reader.close()
            frames.quitSafely()
            error("No hay una pantalla virtual disponible para el WebView")
        }
        (webView.parent as? ViewGroup)?.removeView(webView)
        val presentation = Presentation(webView.context.applicationContext, display.display).apply {
            setContentView(webView, ViewGroup.LayoutParams(width, height))
            show()
        }
        synchronized(screens) { screens[webView] = screen }
        (webView.parent as ViewGroup).setOnHierarchyChangeListener(
            object : ViewGroup.OnHierarchyChangeListener {
                override fun onChildViewAdded(parent: View, child: View) {}

                override fun onChildViewRemoved(parent: View, child: View) {
                    if (child !== webView) return
                    (parent as ViewGroup).setOnHierarchyChangeListener(null)
                    synchronized(screens) { if (screens[webView] === screen) screens.remove(webView) }
                    presentation.dismiss()
                    display.release()
                    screen.close()
                    reader.close()
                    frames.quitSafely()
                }
            },
        )
    }
}

// Frames are only grabbed to click away the 18+ dialog. Honest.
internal class Screen {
    private var latest: Image? = null

    fun keep(image: Image?) = synchronized(this) {
        if (image == null) return@synchronized
        latest?.close()
        latest = image
    }

    fun close() = synchronized(this) {
        latest?.close()
        latest = null
    }

    fun copy(area: Rect): Bitmap? = synchronized(this) {
        val image = latest ?: return null
        val part = Rect(area)
        if (!part.intersect(0, 0, image.width, image.height)) return null
        val plane = image.planes[0]
        val frame = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, image.height, Bitmap.Config.ARGB_8888)
        frame.copyPixelsFromBuffer(plane.buffer.rewind())
        Bitmap.createBitmap(frame, part.left, part.top, part.width(), part.height()).also { if (it !== frame) frame.recycle() }
    }
}
