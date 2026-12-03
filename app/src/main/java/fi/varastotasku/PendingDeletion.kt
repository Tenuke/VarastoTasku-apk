package fi.varastotasku

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** Poistoa odotetaan muistissa: prosessin kuoleminen ennen transaktiota peruu sen. */
class PendingDeletion(
    private val app: VarastoApp,
    private val store: InventoryStore = app.store,
    private val photos: LocalPhotos = app.localPhotos
) {
    data class Target(val box: String, val item: String?, val label: String, val items: List<String> = emptyList()) {
        val isBoxDeletion get() = item == null && items.isEmpty()
    }
    data class Result(val target: Target, val error: String?)
    private val main = Handler(Looper.getMainLooper())
    private val listeners = linkedSetOf<() -> Unit>()
    private var deadline = 0L
    private var result: Result? = null
    var target: Target? = null; private set
    var committing = false; private set
    val busy get() = target != null
    val secondsLeft get() = ((deadline - SystemClock.elapsedRealtime() + 999) / 1000).coerceAtLeast(0).toInt()
    fun observe(listener: () -> Unit) { listeners.add(listener); listener() }
    fun remove(listener: () -> Unit) { listeners.remove(listener) }
    fun takeResult(): Result? = result.also { result = null }
    private fun notifyListeners() { listeners.toList().forEach { it() } }
    private val tick = object : Runnable {
        override fun run() {
            val pending = target ?: return
            if (committing) return
            if (secondsLeft > 0) {
                notifyListeners()
                main.postDelayed(this, 200)
            } else {
                committing = true
                notifyListeners()
                app.io.execute {
                    val outcome = runCatching {
                        if (pending.isBoxDeletion) store.deleteBox(pending.box)
                        else store.detachItems(pending.box,if (pending.items.isNotEmpty()) pending.items else listOfNotNull(pending.item))
                    }
                    // Poistovirhe ei muuta transaktion suojaamaa varastoa.
                    runCatching { photos.cleanPending() }
                    main.post {
                        target = null; committing = false
                        result = Result(pending, outcome.exceptionOrNull()?.message)
                        notifyListeners()
                    }
                }
            }
        }
    }
    fun start(value: Target) {
        check(!busy && !app.imports.busy && !app.backups.busy)
        target = value; deadline = SystemClock.elapsedRealtime() + 10_000
        notifyListeners()
        main.postDelayed(tick, 200)
    }
    fun cancel(): Boolean {
        if (!busy || committing || secondsLeft == 0) return false
        main.removeCallbacks(tick)
        target = null
        notifyListeners()
        return true
    }
    fun commitNow(): Boolean {
        if (!busy || committing) return false
        main.removeCallbacks(tick)
        deadline = SystemClock.elapsedRealtime()
        tick.run()
        return true
    }
}
