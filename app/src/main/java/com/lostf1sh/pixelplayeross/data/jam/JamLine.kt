package com.lostf1sh.pixelplayeross.data.jam

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import org.json.JSONObject
import timber.log.Timber
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Mod: one Jam line, both ways, on threads of its own. Not [com.lostf1sh.pixelplayeross.data.remote.RemoteLink]: that one
 * reads a whole line before it checks the length, and this port is open to anyone on the Wi-Fi. Here a line is read as
 * bytes up to 64 KB and dropped whole when longer, before anything parses it ([JamLineSplitter]).
 */
class JamLine(private val socket: Socket) {
    val messages = Channel<JSONObject>(Channel.UNLIMITED)
    private val outbox = LinkedBlockingQueue<String>(OUTBOX_SIZE)
    private val closed = AtomicBoolean(false)

    val isOpen: Boolean get() = !closed.get()

    /** When the last bytes came in, by the uptime clock. */
    @Volatile
    var heardAt: Long = SystemClock.uptimeMillis()
        private set

    /** The other side's IP address, for answering an invite on its port. */
    val address: String = socket.inetAddress?.hostAddress.orEmpty()

    init {
        thread(isDaemon = true, name = "jam-out") {
            try {
                val writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)
                while (isOpen) {
                    val line = outbox.take()
                    if (!isOpen || line === LAST) break
                    writer.write(line)
                    writer.write("\n")
                    writer.flush()
                }
            } catch (_: Exception) {
            } finally {
                close()
            }
        }
        thread(isDaemon = true, name = "jam-in") {
            try {
                val input = socket.getInputStream().buffered(16 * 1024)
                val splitter = JamLineSplitter()
                while (isOpen) {
                    val b = input.read()
                    if (b < 0) break
                    if (b == '\n'.code) heardAt = SystemClock.uptimeMillis()
                    val before = splitter.dropped
                    val text = splitter.push(b)
                    if (splitter.dropped != before) Timber.tag(TAG).w("Dropped a line over 64 KB")
                    if (text != null) runCatching { JSONObject(text) }.getOrNull()?.let { messages.trySend(it) }
                }
            } catch (_: Exception) {
            } finally {
                close()
            }
        }
    }

    /** False once the line is closed, or so far behind that it is as good as gone. */
    fun send(message: JSONObject): Boolean {
        if (!isOpen) return false
        if (!outbox.offer(message.toString())) {
            close()
            return false
        }
        return true
    }

    /** Sends [message] as the last one and closes once it went out: a bye that arrives instead of a cut line. */
    fun finish(message: JSONObject) {
        if (!isOpen) return
        if (!outbox.offer(message.toString()) || !outbox.offer(LAST)) close()
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        outbox.offer("")
        messages.close()
        runCatching { socket.close() }
    }

    companion object {
        private const val TAG = "JamLine"
        private const val OUTBOX_SIZE = 512
        /** In the outbox: close once what came before it went out. */
        private val LAST = String(charArrayOf('\u0000'))

        /** Dials "host:port" (an IPv6 address in brackets). */
        suspend fun open(address: String, timeoutMs: Int = 5_000): JamLine = withContext(Dispatchers.IO) {
            val host = address.substringBeforeLast(':').removePrefix("[").removeSuffix("]")
            val port = address.substringAfterLast(':').toInt()
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                socket.tcpNoDelay = true
            } catch (e: Exception) {
                runCatching { socket.close() }
                throw e
            }
            JamLine(socket)
        }
    }
}
