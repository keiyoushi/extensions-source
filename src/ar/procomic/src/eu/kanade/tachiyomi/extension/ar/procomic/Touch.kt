package eu.kanade.tachiyomi.extension.ar.procomic

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import keiyoushi.utils.NativeWebViewApi
import keiyoushi.utils.WebViewScope
import kotlinx.coroutines.delay
import kotlin.random.Random

@OptIn(NativeWebViewApi::class)
internal suspend fun WebViewScope<*>.touch() {
    val finger = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_FINGER }
    val atX = Random.nextDouble(0.4, 0.7).toFloat()
    val atY = Random.nextDouble(0.5, 0.7).toFloat()
    val downTime = SystemClock.uptimeMillis()
    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL)) {
        withNativeWebView { view ->
            val contact = MotionEvent.PointerCoords().apply {
                x = view.width * atX
                y = view.height * atY
                pressure = 0.4f
                size = 0.04f
                touchMajor = view.width * 0.08f
                touchMinor = view.width * 0.07f
            }
            val event = MotionEvent.obtain(
                downTime, SystemClock.uptimeMillis(), action, 1, arrayOf(finger), arrayOf(contact),
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            view.dispatchTouchEvent(event)
            event.recycle()
        }
        delay(Random.nextLong(60, 120))
    }
}
