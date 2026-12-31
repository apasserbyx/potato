package com.potato.sync

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

const val PORT = 38761
private const val CONNECT_MS = 10000
private const val HANDSHAKE_MS = 20000
const val PROTOCOL = 2
const val SERVICE = "_potato._tcp."
fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    .joinToString("") { "%02x".format(it) }
fun fingerprint(pin: String) = pin.take(16).uppercase().chunked(4).joinToString(" ")
fun packet(vararg fields: Pair<String,Any?>) = obj("protocol" to PROTOCOL, *fields)

fun Book.batch(after: Long): JSONObject {
    require(after in 0..cursor) { "同步位置异常，请全量核对" }
    val pages = JSONArray()
    delta(after).chunked(500).forEach { page ->
        pages.put(JSONArray().also { a -> page.forEach { a.put(it.encode()) } })
    }
    return packet("cursor" to cursor, "pages" to pages)
}
fun Book.receive(batch: JSONObject): Int {
    require(batch.getInt("protocol") == PROTOCOL && batch.getLong("cursor") >= 0)
    val before = cursor
    val pages = batch.getJSONArray("pages")
    for (i in 0 until pages.length()) {
        val page = pages.getJSONArray(i)
        require(page.length() <= 500)
        page.objects().forEach { merge(Row.read(it)) }
    }
    checkLinks()
    return (cursor - before).toInt()
}
private const val LIMIT = 32 * 1024 * 1024
fun pack(value: JSONObject): ByteArray {
    val bytes = value.toString().toByteArray()
    require(bytes.size <= LIMIT) { "同步数据超过 32 MB" }
    val out = ByteArrayOutputStream()
    GZIPOutputStream(out).use { it.write(bytes) }
    return out.toByteArray()
}
fun unpack(input: InputStream): JSONObject {
    val bytes = ByteArrayOutputStream()
    GZIPInputStream(input).use {
        val buf = ByteArray(8192)
        while (true) {
            val n = it.read(buf)
            if (n < 0) break
            require(bytes.size() + n <= LIMIT)
            bytes.write(buf, 0, n)
        }
    }
    return JSONObject(bytes.toString("UTF-8")).also {
        require(it.getInt("protocol") == PROTOCOL) { "两端协议版本不同" }
    }
}

private val localInput = Regex("""(?:https://)?([0-9]{1,3}(?:\.[0-9]{1,3}){3})(?::$PORT)?/?""", RegexOption.IGNORE_CASE)

/** Parse pasted addresses without resolving a user-supplied domain or accepting arbitrary ports. */
fun localHost(input: String): String {
    val ip = localInput.matchEntire(input.trim())?.groupValues?.get(1)
        ?: throw IllegalArgumentException("请输入电脑的局域网 IPv4 地址，端口固定为 $PORT")
    val parts = ip.split('.').map { it.toInt() }
    require(parts.all { it in 0..255 }) { "IP 地址每段应在 0 到 255 之间" }
    val addr = InetAddress.getByAddress(ByteArray(4) { parts[it].toByte() })
    require(addr is Inet4Address && (addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isLoopbackAddress)) {
        "仅允许局域网地址"
    }
    return parts.joinToString(".")
}

/** Probe never sends an application message. Pair and sync require the exact confirmed certificate. */
class LanClient(input: String, private val port: Int = PORT) {
    val host = localHost(input)
    private fun context(verify: (String) -> Unit) = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(object : X509TrustManager {
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
            override fun checkClientTrusted(c: Array<X509Certificate>, a: String) = throw CertificateException()
            override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {
                c.first().checkValidity()
                verify(digest(c.first().encoded))
            }
        }), null)
    }

    fun probe(): String {
        var result = ""
        Socket().use { tcp ->
            try {
                tcp.connect(java.net.InetSocketAddress(host, port), CONNECT_MS)
            } catch (e: SocketTimeoutException) {
                throw IllegalStateException("连接电脑超时，请核对电脑当前的同步地址和网络共享状态", e)
            }
            val factory = context { result = it }.socketFactory
            (factory.createSocket(tcp, host, port, true) as SSLSocket).use {
                it.soTimeout = HANDSHAKE_MS
                try {
                    it.startHandshake()
                } catch (e: java.io.IOException) {
                    if (generateSequence<Throwable>(e) { t -> t.cause }.any { t -> t is SocketTimeoutException })
                        throw IllegalStateException("已连接电脑，但加密握手超时，请重启电脑端同步服务后重试", e)
                    throw e
                }
                return digest(it.session.peerCertificates.first().encoded).also { pin -> check(pin == result) }
            }
        }
    }

    fun post(pin: String, route: String, request: JSONObject, token: String = ""): JSONObject {
        require(pin.length == 64)
        val c = URL("https://$host:$port/v2/$route").openConnection(Proxy.NO_PROXY) as HttpsURLConnection
        try {
            c.sslSocketFactory = context {
                if (it != pin) throw CertificateException("电脑证书已变更，请重新配对")
            }.socketFactory
            c.setHostnameVerifier { name, session ->
                name == host && digest(session.peerCertificates.first().encoded) == pin
            }
            // Android may apply the connect timeout to the TLS handshake too.
            c.connectTimeout = HANDSHAKE_MS
            c.readTimeout = 20000
            c.instanceFollowRedirects = false
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type","application/gzip")
            if (token.isNotBlank()) c.setRequestProperty("Authorization", "Bearer $token")
            val bytes = pack(request)
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            when (c.responseCode) {
                401 -> error("配对码无效或已过期，请在电脑重新生成")
                403 -> error("此设备已解除配对，请重新配对")
                409 -> error("请使用全量核对")
                200 -> return c.inputStream.use { unpack(it) }
                else -> error("电脑未完成同步，请检查两端版本")
            }
        } finally { c.disconnect() }
    }
}
