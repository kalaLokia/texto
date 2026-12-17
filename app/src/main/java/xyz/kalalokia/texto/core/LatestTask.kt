package xyz.kalalokia.texto.core

import java.io.Closeable
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Submit, cancel and close on the UI thread. One running task and at most one
 * pending request. Native work may finish after cancellation, but cannot publish.
 */
internal class LatestTask(private val ui: Executor) : Closeable {
    private val worker = ThreadPoolExecutor(
        1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(1)
    ).apply { allowCoreThreadTimeOut(true) }

    @Volatile private var generation = 0L

    fun cancel() {
        generation++
        worker.queue.clear()
    }

    fun <T> submit(compute: () -> T, publish: (Result<T>) -> Unit) {
        cancel()
        val request = generation
        worker.execute {
            if (request != generation) return@execute
            val result = try {
                Result.success(compute())
            } catch (error: Exception) {
                Result.failure(error)
            }
            if (request == generation) {
                ui.execute {
                    if (request == generation) publish(result)
                }
            }
        }
    }

    override fun close() {
        cancel()
        worker.shutdown()
    }
}
