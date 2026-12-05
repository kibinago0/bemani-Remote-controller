package jp.bemani.remote

import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

internal class UsbKeyClient(
    private val onConnectionChanged: (Boolean) -> Unit
) {
    private val running = AtomicBoolean(true)
    private val messages = ArrayBlockingQueue<String>(256)
    @Volatile private var socket: Socket? = null
    private val worker = Thread({ runConnectionLoop() }, "bemani-usb-link").apply {
        isDaemon = true
        start()
    }

    fun send(action: String, key: String) {
        val message = "$action $key"
        if (!messages.offer(message)) {
            messages.clear()
            messages.offer("all")
            messages.offer(message)
        }
    }

    fun close() {
        if (!running.compareAndSet(true, false)) return
        messages.clear()
        messages.offer("all")
        socket?.close()
        worker.interrupt()
    }

    private fun runConnectionLoop() {
        while (running.get()) {
            try {
                val connection = Socket()
                connection.tcpNoDelay = true
                connection.connect(InetSocketAddress("127.0.0.1", PORT), 1_000)
                socket = connection
                onConnectionChanged(true)

                connection.use { connectedSocket ->
                    val writer = BufferedWriter(OutputStreamWriter(connectedSocket.getOutputStream(), Charsets.UTF_8))
                    while (running.get() && !connectedSocket.isClosed) {
                        val message = messages.take()
                        writer.write(message)
                        writer.newLine()
                        writer.flush()
                    }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            } catch (_: Exception) {
                if (running.get()) {
                    try {
                        Thread.sleep(RETRY_DELAY_MS)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                }
            } finally {
                socket = null
                onConnectionChanged(false)
                messages.clear()
            }
        }
        onConnectionChanged(false)
    }

    private companion object {
        const val PORT = 27272
        const val RETRY_DELAY_MS = 1_000L
    }
}
