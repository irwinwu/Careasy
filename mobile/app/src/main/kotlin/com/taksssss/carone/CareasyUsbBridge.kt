package com.taksssss.carone

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

/** USB ADB 的回环 TCP 入口，以及 ZCarlink CEBridge 视频帧协议。 */
internal class CareasyUsbBridge(private val listener: Listener) {

    interface Listener {
        fun onNegotiated(videoWidth: Int, videoHeight: Int, maxFps: Int, maxFrameBytes: Int, mode: Int)
        fun onDisconnected(reason: String)
        fun onTouch(action: Int, x: Int, y: Int, viewWidth: Int, viewHeight: Int)
        fun onKey(code: Int)
        fun onStatus(message: String)
    }

    @Volatile private var running = false
    @Volatile private var preferredMode = MODE_AUTO
    @Volatile private var activeMode = MODE_AUTO
    @Volatile private var peerWidth = FALLBACK_WIDTH
    @Volatile private var peerHeight = FALLBACK_HEIGHT
    @Volatile private var peerFps = 30
    @Volatile private var frameLimit = DEFAULT_FRAME_LIMIT
    @Volatile private var peerCaps = 0
    @Volatile private var peerSocket: Socket? = null
    private var server: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val writeLock = Any()

    fun start() {
        if (running) return
        running = true
        val thread = Thread({ acceptLoop() }, "careasy-usb-cebridge")
        thread.isDaemon = true
        acceptThread = thread
        thread.start()
    }

    fun stop() {
        running = false
        try { peerSocket?.close() } catch (_: Throwable) {}
        try { server?.close() } catch (_: Throwable) {}
        acceptThread?.interrupt()
        acceptThread = null
        peerSocket = null
    }

    fun setPreferredMode(mode: Int) {
        preferredMode = mode.coerceIn(MODE_AUTO, MODE_MJPEG)
        if (peerSocket != null && peerCaps != 0) {
            activeMode = resolveMode(peerCaps)
            listener.onNegotiated(peerWidth, peerHeight, peerFps, frameLimit, activeMode)
        }
    }

    fun selectedMode(): Int = activeMode

    fun isConnected(): Boolean = peerSocket?.isConnected == true && peerCaps != 0

    fun peerSize(): IntArray = intArrayOf(peerWidth, peerHeight)

    fun sendH264(accessUnit: ByteArray): Boolean = sendVideo(MSG_VIDEO_H264, accessUnit)

    fun sendMjpeg(jpeg: ByteArray): Boolean = sendVideo(MSG_VIDEO_MJPEG, jpeg)

    private fun sendVideo(message: Int, bytes: ByteArray): Boolean {
        if (!isConnected()) return false
        if (bytes.isEmpty() || bytes.size > frameLimit) {
            listener.onStatus("视频帧超过车机缓冲上限（" + bytes.size + "/" + frameLimit + " 字节），已跳过")
            return false
        }
        return writePacket(message, FLAG_COMMIT_FRAME, bytes)
    }

    private fun acceptLoop() {
        var localServer: ServerSocket? = null
        try {
            localServer = ServerSocket()
            localServer.reuseAddress = true
            localServer.soTimeout = 1000
            localServer.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 1)
            server = localServer
            listener.onStatus("USB ADB 接收已就绪（127.0.0.1:" + PORT + "）")
            while (running) {
                val socket = try {
                    localServer.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                }
                socket.tcpNoDelay = true
                socket.keepAlive = true
                socket.soTimeout = 1000
                peerSocket = socket
                peerCaps = 0
                listener.onStatus("USB ADB 隧道已接入，正在握手…")
                try {
                    runSession(socket)
                } catch (e: Throwable) {
                    if (running) listener.onStatus("CEBridge 会话结束：" + (e.message ?: e.javaClass.simpleName))
                } finally {
                    if (peerSocket === socket) peerSocket = null
                    peerCaps = 0
                    try { socket.close() } catch (_: Throwable) {}
                    activeMode = MODE_AUTO
                    listener.onDisconnected("车机 USB 隧道已断开")
                }
            }
        } catch (e: Throwable) {
            if (running) listener.onStatus("USB ADB 监听失败：" + (e.message ?: e.javaClass.simpleName))
            running = false
        } finally {
            if (server === localServer) server = null
            try { localServer?.close() } catch (_: Throwable) {}
        }
    }

    private fun runSession(socket: Socket) {
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        writePacket(MSG_HELLO, 0, ByteArray(0), output)
        val heartbeat = Thread({
            while (running && peerSocket === socket) {
                try {
                    Thread.sleep(1000)
                } catch (_: InterruptedException) {
                    return@Thread
                }
                if (running && peerSocket === socket) {
                    writePacket(MSG_HEARTBEAT, 0, ByteArray(0), output)
                }
            }
        }, "careasy-usb-heartbeat")
        heartbeat.isDaemon = true
        heartbeat.start()
        try {
            while (running && peerSocket === socket) {
                val packet = readPacket(input) ?: break
                when (packet.type) {
                    MSG_HELLO_ACK -> handleHelloAck(packet.payload)
                    MSG_TOUCH -> handleTouch(packet.payload)
                    MSG_KEY -> if (packet.payload.size >= 4) listener.onKey(readU32(packet.payload, 0))
                    MSG_HEARTBEAT -> {
                        if ((packet.flags and FLAG_HB_ACK) == 0) {
                            writePacket(MSG_HEARTBEAT, FLAG_HB_ACK, ByteArray(8), output)
                        }
                    }
                }
            }
        } finally {
            heartbeat.interrupt()
        }
    }

    private fun handleHelloAck(payload: ByteArray) {
        if (payload.size < 12) {
            listener.onStatus("车机握手数据格式错误")
            return
        }
        peerWidth = readU16(payload, 2).coerceIn(320, MAX_EDGE)
        peerHeight = readU16(payload, 4).coerceIn(240, MAX_EDGE)
        peerFps = readU16(payload, 6).coerceIn(10, 60)
        peerCaps = readU32(payload, 8)
        val advertised = if (payload.size >= 16) readU32(payload, 12) else DEFAULT_FRAME_LIMIT
        frameLimit = if (advertised in 64 * 1024..MAX_FRAME_LIMIT) advertised else DEFAULT_FRAME_LIMIT
        activeMode = resolveMode(peerCaps)
        listener.onNegotiated(peerWidth, peerHeight, peerFps, frameLimit, activeMode)
        listener.onStatus(
            "车机已握手 " + peerWidth + "×" + peerHeight + "，帧上限 " + frameLimit / 1024 + "KB，" +
                (if ((peerCaps and CAP_H264) != 0) "支持 H.264" else "使用手机转 MJPEG")
        )
    }

    private fun resolveMode(caps: Int): Int = when (preferredMode) {
        MODE_H264 -> if ((caps and CAP_H264) != 0) MODE_H264 else MODE_MJPEG
        MODE_MJPEG -> MODE_MJPEG
        else -> if ((caps and CAP_H264) != 0) MODE_H264 else MODE_MJPEG
    }

    private fun handleTouch(payload: ByteArray) {
        if (payload.size < 6) return
        val action = readU16(payload, 0)
        if (action !in ACTION_DOWN..ACTION_UP) return
        listener.onTouch(
            action,
            readU16(payload, 2),
            readU16(payload, 4),
            peerWidth,
            peerHeight
        )
    }

    private fun writePacket(type: Int, flags: Int, payload: ByteArray, target: OutputStream? = null): Boolean {
        val output = target ?: try { peerSocket?.getOutputStream() } catch (_: Throwable) { null } ?: return false
        return try {
            synchronized(writeLock) {
                writeU32(output, MAGIC)
                writeU16(output, type)
                writeU16(output, flags)
                writeU32(output, payload.size)
                if (payload.isNotEmpty()) output.write(payload)
                output.flush()
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun readPacket(input: InputStream): Packet? {
        val header = ByteArray(HEADER_SIZE)
        if (!readFully(input, header)) return null
        if (readU32(header, 0) != MAGIC) throw IOException("invalid CEBridge magic")
        val type = readU16(header, 4)
        val flags = readU16(header, 6)
        val length = readU32(header, 8)
        if (length < 0 || length > MAX_PACKET_BYTES) throw IOException("CEBridge payload too large: " + length)
        val payload = ByteArray(length)
        if (length > 0 && !readFully(input, payload)) throw EOFException("truncated CEBridge payload")
        return Packet(type, flags, payload)
    }

    private fun readFully(input: InputStream, bytes: ByteArray): Boolean {
        var offset = 0
        while (offset < bytes.size && running) {
            try {
                val count = input.read(bytes, offset, bytes.size - offset)
                if (count < 0) return false
                if (count > 0) offset += count
            } catch (_: SocketTimeoutException) {
                continue
            }
        }
        return offset == bytes.size
    }

    private fun writeU16(output: OutputStream, value: Int) {
        output.write(value and 0xff)
        output.write((value ushr 8) and 0xff)
    }

    private fun writeU32(output: OutputStream, value: Int) {
        output.write(value and 0xff)
        output.write((value ushr 8) and 0xff)
        output.write((value ushr 16) and 0xff)
        output.write((value ushr 24) and 0xff)
    }

    private fun readU16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)

    private fun readU32(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)

    private data class Packet(val type: Int, val flags: Int, val payload: ByteArray)

    companion object {
        const val MODE_AUTO = 0
        const val MODE_H264 = 1
        const val MODE_MJPEG = 2

        private const val PORT = 52888
        private const val MAGIC = 0x4C434543
        private const val HEADER_SIZE = 12
        private const val DEFAULT_FRAME_LIMIT = 512 * 1024
        private const val MAX_FRAME_LIMIT = 4 * 1024 * 1024
        private const val MAX_PACKET_BYTES = 4 * 1024 * 1024
        private const val MAX_EDGE = 2048
        private const val CAP_H264 = 0x80
        private const val MSG_HELLO = 0x0001
        private const val MSG_HELLO_ACK = 0x0002
        private const val MSG_VIDEO_MJPEG = 0x0012
        private const val MSG_VIDEO_H264 = 0x0013
        private const val MSG_TOUCH = 0x0030
        private const val MSG_KEY = 0x0031
        private const val MSG_HEARTBEAT = 0x0040
        private const val FLAG_COMMIT_FRAME = 0x0001
        private const val FLAG_HB_ACK = 0x0002
        private const val ACTION_DOWN = 0
        private const val ACTION_UP = 2
        private const val FALLBACK_WIDTH = 1280
        private const val FALLBACK_HEIGHT = 720
    }
}
