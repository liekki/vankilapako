package net.muhku.vankilapako.scene

import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

enum class Ease(val apply: (Float) -> Float) {
    LINEAR({ it }),
    SMOOTH({ it * it * (3 - 2 * it) }),
    DECELERATE({ 1 - (1 - it) * (1 - it) }),
    OVERSHOOT({ 1 + 2.7f * (it - 1) * (it - 1) * (it - 1) + 1.7f * (it - 1) * (it - 1) }),
}

/** Runs animations from the scene's frame updates. Starting one with a key that is in use ends the old one. */
class Animator {
    private class Job(val duration: Float, val ease: Ease, val done: () -> Unit, val body: (Float) -> Unit) {
        var elapsed = 0f
    }

    private val jobs = LinkedHashMap<String, Job>()

    fun start(key: String, duration: Float, ease: Ease = Ease.SMOOTH, done: () -> Unit = {}, body: (Float) -> Unit) {
        cancel(key)
        jobs[key] = Job(duration, ease, done, body)
    }

    suspend fun run(key: String, duration: Float, ease: Ease = Ease.SMOOTH, body: (Float) -> Unit) =
        suspendCancellableCoroutine { continuation ->
            start(key, duration, ease, { if (continuation.isActive) continuation.resume(Unit) }, body)
        }

    suspend fun wait(key: String, duration: Float) = run(key, duration) {}

    fun cancel(key: String) { jobs.remove(key)?.done() }

    fun cancelAll() = jobs.keys.toList().forEach(::cancel)

    /** Jumps to the end. */
    fun finish(key: String) {
        val job = jobs.remove(key) ?: return
        job.body(1f)
        job.done()
    }

    fun tick(delta: Float) {
        for (key in jobs.keys.toList()) {
            val job = jobs[key] ?: continue
            job.elapsed += delta
            if (job.elapsed >= job.duration) finish(key) else job.body(job.ease.apply(job.elapsed / job.duration))
        }
    }
}
