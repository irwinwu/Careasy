package com.taksssss.carone

import java.util.Locale
import java.util.UUID

/**
 * Careasy 浏览器模式给车机端（JoviWinCE）用的 HTTP 兼容接口。
 *
 * 车机端 WinCE/WinINet 没有 WebSocket，所以这里只保留单连接 HTTP 轮询：
 * /careasy/claim -> /careasy/start -> /careasy/state -> /careasy/open -> /careasy/frame / touch。
 * 纯逻辑不依赖 Android 运行时，便于主机自测；所有网络 I/O 都在 [WebBridge] 的明文监听里完成。
 */
internal class CareasyCompat(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val onStart: () -> Unit = {},
    private val onImageModeChanged: () -> Unit = {},
    private val onTouch: (String, Float, Float) -> Boolean = { _, _, _ -> false }
) {

    class Response(
        @JvmField val status: Int,
        @JvmField val contentType: String,
        @JvmField val body: ByteArray
    )

    private val lock = Any()

    private var active = false
    private var clientId = ""
    private var viewId = ""
    private var token = ""
    private var started = false

    private var run = 0L
    private var epochCounter = 0L
    private var epoch = 0L
    private var tick = 0L
    private var imageOpen = false
    private var imageEdge = 960
    private var lastSeenAt = 0L

    private var sourceWidth = 0
    private var sourceHeight = 0
    private var frame: ByteArray? = null
    private var frameWidth = 0
    private var frameHeight = 0
    private var frameTick = 0L
    private var servedFrameTick = 0L
    private var pendingImageNotify = false
    private var pendingStart = false

    /** 当前是否有车机端在轮询这个会话（过期后自动失效）。 */
    fun isActive(): Boolean = synchronized(lock) { active }

    /** 当前要抓的 JPEG 长边档位（车机 open 请求下发，默认 960）。 */
    fun imageEdge(): Int = synchronized(lock) { imageEdge }

    /** 是否需要 ImagePump 持续产出 JPEG。 */
    fun wantsImages(): Boolean = synchronized(lock) { active && imageOpen }

    /** 只在会话结束或超时时清理状态；不触发额外回调（[WebBridge.stop] 收尾用）。 */
    fun reset() {
        synchronized(lock) {
            active = false
            clientId = ""
            viewId = ""
            token = ""
            started = false
            imageOpen = false
            frame = null
            frameWidth = 0
            frameHeight = 0
            frameTick = 0L
            servedFrameTick = 0L
            lastSeenAt = 0L
        }
    }

    /** 定时检查超时；状态真变了才回调一次 [onImageModeChanged]。 */
    fun expire() {
        val changed = synchronized(lock) { expireLocked(clock()) }
        if (changed) onImageModeChanged()
    }

    /** 把 ImagePump 产出的 JPEG 存入当前会话。只有车机已经 open 且尺寸匹配时才收。 */
    fun pushImage(jpeg: ByteArray, width: Int, height: Int): Boolean {
        if (jpeg.isEmpty() || width <= 0 || height <= 0) return false
        synchronized(lock) {
            if (!active || !imageOpen) return false
            val target = targetSizeLocked()
            if (target[0] > 0 && (width != target[0] || height != target[1])) return false
            frame = jpeg
            frameWidth = width
            frameHeight = height
            tick = if (tick == Long.MAX_VALUE) 1L else tick + 1L
            frameTick = tick
            return true
        }
    }

    /** 处理一条 /careasy/ HTTP 请求。 */
    fun handle(
        method: String,
        target: String,
        headers: Map<String, String>,
        body: ByteArray,
        source: CareasySourceSnapshot
    ): Response {
        val now = clock()
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "")
        val text = body.toString(Charsets.UTF_8)
        val verb = method.uppercase(Locale.ROOT)
        val result: Response
        val notifyImage: Boolean
        val startLink: Boolean

        synchronized(lock) {
            pendingImageNotify = false
            pendingStart = false
            if (expireLocked(now)) pendingImageNotify = true
            result = dispatchLocked(verb, path, query, headers, text, source, now)
            notifyImage = pendingImageNotify
            startLink = pendingStart
        }

        if (notifyImage) onImageModeChanged()
        if (startLink) onStart()
        return result
    }

    private fun dispatchLocked(
        verb: String,
        path: String,
        query: String,
        headers: Map<String, String>,
        text: String,
        source: CareasySourceSnapshot,
        now: Long
    ): Response {
        return when (path) {
            "/careasy/claim" -> {
                if (verb != "POST") return badMethod()
                val client = jsonString(text, "client")
                if (client.isNullOrEmpty() || client.length > 64 || !asciiPrintable(client)) {
                    return json(400, "{\"error\":\"invalid client\"}")
                }
                val wasActive = active
                if (wasActive && imageOpen) pendingImageNotify = true
                if (!wasActive) pendingImageNotify = true
                active = true
                clientId = client
                viewId = client
                token = UUID.randomUUID().toString().replace("-", "")
                started = false
                imageOpen = false
                frame = null
                frameWidth = 0
                frameHeight = 0
                frameTick = 0L
                servedFrameTick = 0L
                tick = 0L
                imageEdge = 960
                lastSeenAt = now
                sourceWidth = source.width
                sourceHeight = source.height
                run = source.run
                epochCounter++
                epoch = epochCounter
                json(200, "{\"token\":\"" + token + "\"}")
            }

            "/careasy/start" -> {
                if (!authorized(headers)) return unauthorized()
                if (verb != "POST") return badMethod()
                lastSeenAt = now
                started = true
                pendingStart = true
                json(200, "{}")
            }

            "/careasy/state" -> {
                if (!authorized(headers)) return unauthorized()
                if (verb != "POST") return badMethod()
                lastSeenAt = now
                jsonString(text, "view")?.let { if (it.isNotEmpty()) viewId = it }
                if (syncSourceLocked(source, now)) pendingImageNotify = true
                json(200, stateJsonLocked(source))
            }

            "/careasy/open" -> {
                if (!authorized(headers)) return unauthorized()
                if (verb != "POST") return badMethod()
                lastSeenAt = now
                val bodyEpoch = jsonLong(text, "epoch")
                if (bodyEpoch != null && bodyEpoch >= 0 && bodyEpoch != epoch) {
                    return json(409, "{\"error\":\"stale epoch\"}")
                }
                val requested = jsonInt(text, "edge") ?: imageEdge
                val nextEdge = requested.coerceIn(320, 1920)
                if (nextEdge != imageEdge) {
                    imageEdge = nextEdge
                    frame = null
                    frameWidth = 0
                    frameHeight = 0
                    frameTick = 0L
                    servedFrameTick = 0L
                    tick = 0L
                    pendingImageNotify = true
                }
                imageOpen = true
                servedFrameTick = 0L
                pendingImageNotify = true
                json(200, "{}")
            }

            "/careasy/frame" -> {
                if (!authorized(headers)) return unauthorized()
                if (verb != "GET") return badMethod()
                lastSeenAt = now
                val wantedEpoch = param(query, "epoch")?.toLongOrNull()
                val jpeg = frame
                if (!imageOpen || wantedEpoch == null || wantedEpoch != epoch ||
                    jpeg == null || frameTick == servedFrameTick
                ) {
                    return Response(204, "application/octet-stream", ByteArray(0))
                }
                servedFrameTick = frameTick
                Response(200, "image/jpeg", jpeg)
            }

            "/careasy/touch" -> {
                if (!authorized(headers)) return unauthorized()
                if (verb != "POST") return badMethod()
                lastSeenAt = now
                val bodyEpoch = jsonLong(text, "epoch")
                val action = jsonString(text, "action") ?:
                    return json(200, "{\"accepted\":false}")
                if (bodyEpoch == null || bodyEpoch != epoch || !imageOpen ||
                    action !in VALID_ACTIONS
                ) {
                    return json(200, "{\"accepted\":false}")
                }
                val x = jsonFloat(text, "x")
                val y = jsonFloat(text, "y")
                val accepted = if (action == "cancel") {
                    onTouch(action, 0f, 0f)
                } else if (x != null && y != null && !x.isNaN() && !y.isNaN()) {
                    onTouch(action, x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
                } else {
                    false
                }
                json(200, "{\"accepted\":" + (if (accepted) "true" else "false") + "}")
            }

            "/careasy/disconnect" -> {
                if (!authorized(headers)) return unauthorized()
                if (verb != "POST") return badMethod()
                val hadSession = active
                clearSessionLocked()
                if (hadSession) pendingImageNotify = true
                json(200, "{}")
            }

            else -> json(404, "{\"error\":\"not found\"}")
        }
    }

    private fun clearSessionLocked() {
        active = false
        clientId = ""
        viewId = ""
        token = ""
        started = false
        imageOpen = false
        frame = null
        frameWidth = 0
        frameHeight = 0
        frameTick = 0L
        servedFrameTick = 0L
        tick = 0L
        lastSeenAt = 0L
    }

    private fun expireLocked(now: Long): Boolean {
        if (!active || lastSeenAt == 0L || now - lastSeenAt <= CLIENT_TIMEOUT_MS) return false
        val hadSession = active
        clearSessionLocked()
        return hadSession
    }

    private fun authorized(headers: Map<String, String>): Boolean {
        val auth = headers["authorization"] ?: return false
        return token.isNotEmpty() && auth == "Bearer " + token
    }

    private fun syncSourceLocked(source: CareasySourceSnapshot, now: Long): Boolean {
        if (!active) return false
        var resetImage = false
        val width = source.width
        val height = source.height
        val sizeKnown = width > 0 && height > 0
        val sizeChanged = sizeKnown && (width != sourceWidth || height != sourceHeight)
        if (source.run != run || (sizeChanged && (imageOpen || frame != null))) {
            epochCounter++
            epoch = epochCounter
            if (imageOpen) resetImage = true
            imageOpen = false
            frame = null
            frameWidth = 0
            frameHeight = 0
            frameTick = 0L
            servedFrameTick = 0L
            tick = 0L
        }
        run = source.run
        if (sizeKnown) {
            sourceWidth = width
            sourceHeight = height
        }
        lastSeenAt = now
        return resetImage
    }

    private fun stateJsonLocked(source: CareasySourceSnapshot): String {
        val target = targetSizeLocked()
        val w = if (frame != null) frameWidth else target[0]
        val h = if (frame != null) frameHeight else target[1]
        val phase = source.phase
        val ready = phase == "ready" && source.fresh
        val imgReady = frame != null
        return "{\"run\":" + run +
                ",\"epoch\":" + epoch +
                ",\"phase\":\"" + jsonEscape(phase) + "\"" +
                ",\"sourceFresh\":" + boolJson(source.fresh) +
                ",\"imageOpen\":" + boolJson(imageOpen) +
                ",\"imageReady\":" + boolJson(imgReady) +
                ",\"width\":" + w +
                ",\"height\":" + h +
                ",\"tick\":" + (if (imgReady) frameTick else 0L) +
                (if (!ready && source.phase == "failed") ",\"imageError\":\"source unavailable\"" else "") +
                "}"
    }

    private fun targetSizeLocked(): IntArray {
        val w = sourceWidth
        val h = sourceHeight
        if (w <= 0 || h <= 0) return intArrayOf(0, 0)
        return EncodeSize.scaleToLongEdge(w, h, imageEdge)
    }

    private fun json(status: Int, text: String): Response =
        Response(status, "application/json; charset=utf-8", text.toByteArray(Charsets.UTF_8))

    private fun unauthorized(): Response =
        json(401, "{\"error\":\"unauthorized\"}")

    private fun badMethod(): Response =
        json(405, "{\"error\":\"method not allowed\"}")

    private fun boolJson(value: Boolean): String = if (value) "true" else "false"

    private fun asciiPrintable(text: String): Boolean {
        for (ch in text) {
            if (ch.code < 33 || ch.code > 126) return false
        }
        return true
    }

    private fun jsonEscape(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code >= 32) sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun param(query: String, name: String): String? {
        for (pair in query.split('&')) {
            val at = pair.indexOf('=')
            if (at > 0 && pair.substring(0, at) == name) return pair.substring(at + 1)
        }
        return null
    }

    private fun valueStart(text: String, key: String): Int? {
        val quoted = "\"" + key + "\""
        var at = text.indexOf(quoted)
        while (at >= 0) {
            var i = at + quoted.length
            while (i < text.length && text[i].isWhitespace()) i++
            if (i < text.length && text[i] == ':') {
                i++
                while (i < text.length && text[i].isWhitespace()) i++
                if (i < text.length) return i
            }
            at = text.indexOf(quoted, at + quoted.length)
        }
        return null
    }

    private fun jsonString(text: String, key: String): String? {
        val start = valueStart(text, key) ?: return null
        if (text[start] != '"') return null
        val sb = StringBuilder()
        var i = start + 1
        while (i < text.length) {
            val ch = text[i++]
            if (ch == '"') return sb.toString()
            if (ch == '\\') {
                if (i >= text.length) return null
                when (val esc = text[i++]) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        if (i + 4 > text.length) return null
                        val code = text.substring(i, i + 4).toIntOrNull(16) ?: return null
                        sb.append(code.toChar())
                        i += 4
                    }
                    else -> {
                        if (esc.code < 32) return null
                        sb.append(esc)
                    }
                }
            } else {
                sb.append(ch)
            }
        }
        return null
    }

    private fun jsonNumberToken(text: String, key: String): String? {
        val start = valueStart(text, key) ?: return null
        var end = start
        while (end < text.length && (text[end].isDigit() || text[end] == '-' || text[end] == '+' ||
                text[end] == '.' || text[end] == 'e' || text[end] == 'E')
        ) end++
        if (end == start) return null
        return text.substring(start, end)
    }

    private fun jsonLong(text: String, key: String): Long? =
        jsonNumberToken(text, key)?.toLongOrNull()

    private fun jsonInt(text: String, key: String): Int? =
        jsonNumberToken(text, key)?.toDoubleOrNull()?.toInt()

    private fun jsonFloat(text: String, key: String): Float? =
        jsonNumberToken(text, key)?.toFloatOrNull()

    companion object {
        const val CLIENT_TIMEOUT_MS = 10_000L
        private val VALID_ACTIONS = setOf("down", "move", "up", "cancel")
    }
}

/** 车联链路给 [CareasyCompat] 的状态快照。 */
data class CareasySourceSnapshot(
    @JvmField val run: Long,
    @JvmField val connected: Boolean,
    @JvmField val fresh: Boolean,
    @JvmField val width: Int,
    @JvmField val height: Int,
    @JvmField val phase: String
)
