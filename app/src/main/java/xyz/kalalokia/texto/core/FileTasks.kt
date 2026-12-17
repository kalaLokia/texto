package xyz.kalalokia.texto.core

import android.os.Handler
import android.os.Looper
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** FIFO across activities, including writes to the same URI during recreation. */
internal class FileTasks {
    companion object {
        private val executor = ThreadPoolExecutor(
            1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(32)
        ).apply { allowCoreThreadTimeOut(true) }
        private val main = Handler(Looper.getMainLooper())
    }

    @Volatile var closed = false
        private set
    var pending = 0
        private set

    fun close() { closed = true }

    fun <T> submit(
        durable: Boolean = false,
        discard: (T) -> Unit = {},
        work: () -> T,
        complete: (Result<T>) -> Unit
    ): Boolean {
        pending++
        try {
            executor.execute {
                if (closed && !durable) return@execute
                val result = try {
                    Result.success(work())
                } catch (error: Exception) {
                    Result.failure(error)
                }
                main.post {
                    pending--
                    if (closed) result.onSuccess(discard) else complete(result)
                }
            }
            return true
        } catch (busy: RejectedExecutionException) {
            pending--
            complete(Result.failure(busy))
            return false
        }
    }
}
