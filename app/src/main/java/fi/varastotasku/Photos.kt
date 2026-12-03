package fi.varastotasku

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Rajattu kuvakoko ja työjono; puuttuva kuva ei muuta varaston tietoja. */
class Photos(private val resolver: ContentResolver) {
    private val workers = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private val pending = mutableMapOf<ImageView, Future<*>>()
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private var closed = false
    private val watches = mutableMapOf<ImageView, android.view.ViewTreeObserver.OnPreDrawListener>()
    fun bind(view: ImageView, uri: String, large: Boolean = false, result: (Boolean) -> Unit) {
        watches.remove(view)?.let { view.viewTreeObserver.removeOnPreDrawListener(it) }
        var visible = false
        val listener = android.view.ViewTreeObserver.OnPreDrawListener {
            val now = view.isShown && view.getGlobalVisibleRect(android.graphics.Rect())
            if (now && !visible) { visible = true; load(view,uri,large,result) }
            else if (!now && visible) {
                visible = false; view.tag = null
                pending.remove(view)?.cancel(true); view.setImageDrawable(null)
            }
            true
        }
        watches[view] = listener
        view.viewTreeObserver.addOnPreDrawListener(listener)
    }
    private fun load(view: ImageView, uri: String, large: Boolean, result: (Boolean) -> Unit) {
        val token = "${if (large) 2048 else 480}:$uri"
        view.tag = token
        cache.get(token)?.let { view.setImageBitmap(it); result(true); return }
        pending.remove(view)?.cancel(true)
        pending[view] = workers.submit {
            val bitmap = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, Uri.parse(uri))) { decoder, info, _ ->
                    val ratio = minOf(1f, (if (large) 2048f else 480f) / maxOf(info.size.width, info.size.height))
                    decoder.setTargetSize(maxOf(1, (info.size.width * ratio).toInt()), maxOf(1, (info.size.height * ratio).toInt()))
                }
            }.getOrNull()
            if (!Thread.currentThread().isInterrupted) main.post {
                if (!closed && view.tag == token) {
                    pending.remove(view)
                    bitmap?.let { cache.put(token, it); view.setImageBitmap(it) }
                    result(bitmap != null)
                }
            }
        }
    }
    fun clear() {
        watches.forEach { (view,listener) ->
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnPreDrawListener(listener)
            view.tag = null; view.setImageDrawable(null)
        }
        watches.clear()
        pending.forEach { (view, task) -> view.tag = null; task.cancel(true) }; pending.clear() }
    fun close() { closed = true; clear(); cache.evictAll(); workers.shutdownNow() }
}
