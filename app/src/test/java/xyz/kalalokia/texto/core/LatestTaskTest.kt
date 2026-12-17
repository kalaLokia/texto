package xyz.kalalokia.texto.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class LatestTaskTest {
    @Test
    fun supersededWorkCannotPublishOrAccumulate() {
        val ui = LinkedBlockingQueue<Runnable>()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val computed = mutableListOf<Int>()
        val published = mutableListOf<Int>()
        LatestTask(ui::add).use { worker ->
            worker.submit({
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
                0
            }) { published.add(it.getOrThrow()) }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            for (i in 1..100) {
                worker.submit({ computed.add(i); i }) { published.add(it.getOrThrow()) }
            }
            release.countDown()
            ui.poll(5, TimeUnit.SECONDS)!!.run()
            assertEquals(listOf(100), computed)
            assertEquals(listOf(100), published)
        }
    }

    @Test
    fun queuedCallbacksAreRevokedOnCancelAndClose() {
        val ui = LinkedBlockingQueue<Runnable>()
        val worker = LatestTask(ui::add)
        worker.use {
            worker.submit({ 1 }) { error("published after cancel") }
            val first = ui.poll(5, TimeUnit.SECONDS)!!
            worker.cancel()
            first.run()
            worker.submit({ 2 }) { error("published after close") }
            val last = ui.poll(5, TimeUnit.SECONDS)!!
            worker.close()
            last.run()
        }
    }
}
