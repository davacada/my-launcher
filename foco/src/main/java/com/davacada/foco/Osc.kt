package com.davacada.foco

import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Open Sound Control, the way the Congo family speaks it (Congo 6.3 and up):
 * UDP packets of "address, type tags, arguments", floats 0.0–1.0 for faders and parameters.
 */
object OscCodec {
    private fun pad(out: ByteArrayOutputStream, n: Int) { repeat((4 - n % 4) % 4) { out.write(0) } }
    private fun str(out: ByteArrayOutputStream, s: String) {
        val b = s.toByteArray(Charsets.UTF_8); out.write(b); out.write(0); pad(out, b.size + 1)
    }

    fun encode(addr: String, args: List<Any>): ByteArray {
        val out = ByteArrayOutputStream()
        str(out, addr)
        str(out, "," + args.joinToString("") { when (it) { is Float, is Double -> "f"; is Int -> "i"; else -> "s" } })
        for (a in args) when (a) {
            is Float -> out.write(ByteBuffer.allocate(4).putFloat(a).array())
            is Double -> out.write(ByteBuffer.allocate(4).putFloat(a.toFloat()).array())
            is Int -> out.write(ByteBuffer.allocate(4).putInt(a).array())
            else -> str(out, a.toString())
        }
        return out.toByteArray()
    }

    /** All messages in a packet (a bundle can hold several). */
    fun decode(b: ByteArray, off: Int, len: Int, into: MutableList<Pair<String, List<Any>>>) {
        val bb = ByteBuffer.wrap(b, off, len)
        fun readStr(): String {
            val start = bb.position(); var end = start
            while (end < off + len && b[end] != 0.toByte()) end++
            val s = String(b, start, end - start, Charsets.UTF_8)
            var next = end + 1; next += (4 - (next - off) % 4) % 4
            bb.position(minOf(next, off + len)); return s
        }
        try {
            val addr = readStr()
            if (addr == "#bundle") {
                bb.position(bb.position() + 8)   // time tag
                while (bb.remaining() >= 4) {
                    val size = bb.int
                    if (size <= 0 || size > bb.remaining()) break
                    val p = bb.position(); decode(b, p, size, into); bb.position(p + size)
                }
                return
            }
            if (!addr.startsWith("/")) return
            val tags = if (bb.remaining() > 0) readStr() else ","
            val args = ArrayList<Any>()
            for (t in tags.drop(1)) when (t) {
                'f' -> args.add(bb.float)
                'i' -> args.add(bb.int)
                's' -> args.add(readStr())
                'd' -> args.add(bb.double.toFloat())
                'h' -> args.add(bb.long.toInt())
                'T' -> args.add(1); 'F' -> args.add(0)
                else -> {}
            }
            into.add(addr to args)
        } catch (e: Exception) { /* a broken packet; ignore it */ }
    }
}

/**
 * The link to the console. Buttons go out at once, in order; fader and colour drags are
 * coalesced (only the newest value per address is sent, every 25 ms) so the desk is never flooded.
 */
class OscLink(private val onMessage: (String, List<Any>) -> Unit, private val onState: () -> Unit) {
    @Volatile var host = ""
    @Volatile var sendPort = 7000
    @Volatile var listenPort = 8000
    @Volatile var lastReply = 0L
    @Volatile var lastError: String? = null
    @Volatile var sent = 0
    /** Every message, for the activity log (newest last). */
    val log = ArrayDeque<String>()

    private val io = Executors.newSingleThreadScheduledExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var out: DatagramSocket? = null
    private var inSock: DatagramSocket? = null
    private var listener: Thread? = null
    private val pending = LinkedHashMap<String, List<Any>>()

    init {
        io.scheduleAtFixedRate({ flush() }, 25, 25, TimeUnit.MILLISECONDS)
    }

    val replying get() = System.currentTimeMillis() - lastReply < 15_000

    fun configure(h: String, sp: Int, lp: Int) {
        host = h.trim(); sendPort = sp
        if (lp != listenPort || inSock == null) { listenPort = lp; io.execute { listen() } }
    }

    fun send(addr: String, vararg args: Any) {
        val a = args.toList()
        io.execute { write(addr, a) }
    }

    /** For drags: only the latest value per address goes out. */
    fun sendLatest(addr: String, vararg args: Any) {
        synchronized(pending) { pending[addr] = args.toList() }
    }

    private fun flush() {
        val batch: List<Pair<String, List<Any>>>
        synchronized(pending) { if (pending.isEmpty()) return; batch = pending.map { it.key to it.value }; pending.clear() }
        for ((a, v) in batch) write(a, v)
    }

    private fun write(addr: String, args: List<Any>) {
        if (host.isEmpty()) { note("· $addr ${args.joinToString(" ")}  (no console IP)"); return }
        try {
            val s = out ?: DatagramSocket().also { it.broadcast = true; out = it }
            val data = OscCodec.encode(addr, args)
            s.send(DatagramPacket(data, data.size, InetAddress.getByName(host), sendPort))
            sent++; lastError = null
            note("→ $addr ${args.joinToString(" ") { if (it is Float) "%.3f".format(it) else it.toString() }}")
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            note("✕ $addr: $lastError")
        }
        main.post(onState)
    }

    private fun note(s: String) = synchronized(log) { log.addLast(s); while (log.size > 200) log.removeFirst() }

    private fun listen() {
        try { inSock?.close() } catch (_: Exception) {}
        listener?.interrupt()
        val sock = try {
            DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(listenPort)); soTimeout = 1000 }
        } catch (e: Exception) { lastError = "Can't listen on port $listenPort"; main.post(onState); return }
        inSock = sock
        listener = Thread {
            val buf = ByteArray(8192)
            val msgs = ArrayList<Pair<String, List<Any>>>()
            while (!sock.isClosed && !Thread.currentThread().isInterrupted) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    sock.receive(p)
                    msgs.clear(); OscCodec.decode(p.data, p.offset, p.length, msgs)
                    if (msgs.isEmpty()) continue
                    lastReply = System.currentTimeMillis()
                    val copy = msgs.toList()
                    for ((a, v) in copy) note("← $a ${v.joinToString(" ")}")
                    main.post { for ((a, v) in copy) onMessage(a, v); onState() }
                } catch (_: java.net.SocketTimeoutException) {
                } catch (e: Exception) { if (!sock.isClosed) Thread.sleep(200) }
            }
        }.apply { isDaemon = true; name = "osc-in"; start() }
    }

    fun close() {
        try { inSock?.close() } catch (_: Exception) {}
        try { out?.close() } catch (_: Exception) {}
        io.shutdownNow()
    }

    companion object {
        /** This phone's address on the Wi-Fi, to type into the console's OSC output settings. */
        fun phoneIp(): String = try {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress ?: "—"
        } catch (e: Exception) { "—" }
    }
}
