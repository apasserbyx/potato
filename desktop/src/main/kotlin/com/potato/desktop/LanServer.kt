package com.potato.desktop

import com.potato.sync.*
import com.sun.jna.platform.win32.Crypt32Util
import com.sun.net.httpserver.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.*
import java.security.*
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.*
import java.util.concurrent.Executors
import javax.jmdns.JmDNS
import javax.jmdns.ServiceInfo
import javax.net.ssl.*
import javax.security.auth.x500.X500Principal
import kotlin.concurrent.thread

internal enum class NetworkKind(val label: String) {
    USB("USB 网络共享"), WIFI("Wi-Fi"), LAN("局域网"), VIRTUAL("虚拟网卡")
}

internal fun networkKind(name: String): NetworkKind {
    val n = name.lowercase(Locale.ROOT)
    return when {
        listOf("remote ndis","rndis","usb tether","usb ncm","usb 网络共享","internet sharing device").any(n::contains) -> NetworkKind.USB
        listOf("virtual","vmware","hyper-v","vethernet","tap-","vpn","wintun","sing-tun","tunnel","wireguard",
            "tailscale","zerotier","tun2socks","虚拟").any(n::contains) -> NetworkKind.VIRTUAL
        listOf("wi-fi","wifi","wireless","wlan","802.11","无线").any(n::contains) -> NetworkKind.WIFI
        else -> NetworkKind.LAN
    }
}

internal data class SyncNetwork(val ip: String, val name: String, val kind: NetworkKind = networkKind(name))
internal fun syncNetworks() = NetworkInterface.getNetworkInterfaces().toList()
    .filter { it.isUp && !it.isLoopback }
    .flatMap { network ->
        network.inetAddresses.toList().filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress || it.isLinkLocalAddress }
            .map { SyncNetwork(it.hostAddress,network.displayName ?: network.name) }
    }.distinctBy { it.ip }.sortedBy { it.kind }

private class Identity(store: Store) {
    val ssl: SSLContext
    val pin: String
    init {
        val ks = KeyStore.getInstance("PKCS12")
        val saved = store.value("identity")
        val password = CharArray(0)
        if (saved.isBlank()) {
            val pair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
            val name = X500Principal("CN=Potato Desktop")
            val now = System.currentTimeMillis()
            val holder = JcaX509v3CertificateBuilder(name,BigInteger(128,SecureRandom()),
                Date(now - 86400000),Date(now + 3650L * 86400000),name,pair.public)
                .build(JcaContentSignerBuilder("SHA256withECDSA").build(pair.private))
            val cert = JcaX509CertificateConverter().getCertificate(holder)
            ks.load(null,password)
            ks.setKeyEntry("potato",pair.private,password,arrayOf(cert))
            val encoded = ByteArrayOutputStream().also { ks.store(it,password) }.toByteArray()
            store.set("identity",Base64.getEncoder().encodeToString(Crypt32Util.cryptProtectData(encoded)))
        } else {
            ks.load(Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(saved)).inputStream(),password)
        }
        pin = digest(ks.getCertificate("potato").encoded)
        val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        km.init(ks,password)
        ssl = SSLContext.getInstance("TLS").apply { init(km.keyManagers,null,null) }
    }
}
data class LanState(val ip: String = "", val pin: String = "", val peer: String = "", val code: String = "",
    val expires: Long = 0, val status: String = "同步未开启", val history: String = "")

class LanServer(private val store: Store) : AutoCloseable {
    private val random = SecureRandom()
    private var attempts = 0
    private var http: HttpsServer? = null
    private val workers = Executors.newFixedThreadPool(3) { Thread(it,"Potato sync").apply { isDaemon = true } }
    @Volatile private var mdns: JmDNS? = null
    val state = MutableStateFlow(LanState(peer = store.value("peer"),history = store.value("history")))

    @Synchronized fun start(ip: String, port: Int = PORT, advertise: Boolean = true) {
        if (http != null) return
        val addr = InetAddress.getByName(ip)
        require(addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isLoopbackAddress)
        val identity = Identity(store)
        val server = HttpsServer.create(InetSocketAddress(addr,port),8)
        server.httpsConfigurator = HttpsConfigurator(identity.ssl)
        server.executor = workers
        server.createContext("/v2/") { x ->
            x.use {
                try {
                    if (x.requestMethod != "POST" || with(x.remoteAddress.address) {
                            !isSiteLocalAddress && !isLinkLocalAddress && !isLoopbackAddress
                        }) return@use x.sendResponseHeaders(403,-1)
                    val reply = dispatch(x.requestURI.path,x.requestHeaders.getFirst("Authorization").orEmpty(),
                        unpack(x.requestBody))
                    val bytes = pack(reply)
                    x.responseHeaders.set("Content-Type","application/gzip")
                    x.sendResponseHeaders(200,bytes.size.toLong())
                    x.responseBody.use { out -> out.write(bytes) }
                } catch (e: Exception) {
                    val code = when (e) {
                        is Denied -> e.status
                        is IllegalStateException -> 409
                        else -> 400
                    }
                    runCatching { x.sendResponseHeaders(code,-1) }
                }
            }
        }
        server.start()
        http = server
        store.set("listen",ip)
        state.value = state.value.copy(ip = ip,pin = identity.pin,status = "等待手机连接")
        if (advertise) thread(isDaemon = true) {
            runCatching {
                val dns = JmDNS.create(addr,"Potato-" + identity.pin.take(6))
                dns.registerService(ServiceInfo.create(SERVICE + "local.","Potato " + identity.pin.take(6),port,"v=$PROTOCOL"))
                synchronized(this) {
                    if (http == server) mdns = dns else dns.close()
                }
            }
        }
    }

    @Synchronized fun openPairing() {
        check(http != null && state.value.peer.isEmpty())
        attempts = 0
        state.value = state.value.copy(code = random.nextInt(1_000_000).toString().padStart(6,'0'),
            expires = System.currentTimeMillis() + 300_000,status = "请在手机上核对指纹并输入配对码")
    }
    @Synchronized fun revoke() {
        store.edit {
            store.set("peer",""); store.set("hash",""); store.set("peerEpoch","")
        }
        state.value = state.value.copy(peer = "",code = "",status = "已解除配对")
    }
    private class Denied(val status: Int) : Exception()
    @Synchronized private fun dispatch(path: String, auth: String, payload: JSONObject): JSONObject {
        val s = state.value
        if (http == null) throw Denied(403)
        if (path == "/v2/pair") {
            if (s.code.isEmpty() || s.expires < System.currentTimeMillis() || payload.str("code") != s.code) {
                if (++attempts >= 5) state.value = s.copy(code = "",status = "请重新生成配对码")
                throw Denied(401)
            }
            val token = Base64.getEncoder().encodeToString(ByteArray(32).also(random::nextBytes))
            val name = payload.str("name").trim().take(40).ifEmpty { "Android" }
            store.edit {
                store.set("hash",digest(token.toByteArray()))
                store.set("peer",name)
            }
            state.value = s.copy(peer = name, code = "",status = "配对成功，等待手机确认合并")
            return packet("token" to token,"summary" to store.state.value.summary())
        }
        if (s.peer.isEmpty() || !auth.startsWith("Bearer ") ||
            !MessageDigest.isEqual(store.value("hash").toByteArray(),digest(auth.drop(7).toByteArray()).toByteArray()))
            throw Denied(403)
        return when (path) {
            "/v2/revoke" -> { revoke(); packet() }
            "/v2/info" -> packet("summary" to store.state.value.summary())
            "/v2/sync" -> {
                val out = store.exchange(payload)
                val label = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm")) +
                    "   接收 ${out.getInt("applied")} 项 · 返回 ${out.getJSONArray("pages").let { p ->
                        (0 until p.length()).sumOf { p.getJSONArray(it).length() } }} 项"
                val lines = (listOf(label) + s.history.lines()).distinct().take(10).joinToString("\n").trim()
                store.set("history",lines)
                state.value = s.copy(status = "已交换数据  $label",history = lines)
                out
            }
            else -> throw Denied(404)
        }
    }
    val port get() = http!!.address.port
    @Synchronized fun stop() {
        store.set("listen","")
        shutdown()
    }
    private fun shutdown() {
        http?.stop(0)
        http = null
        val dns = mdns
        mdns = null
        thread(isDaemon = true) { dns?.close() }
        state.value = state.value.copy(ip = "",pin = "",code = "",status = "同步未开启")
    }
    @Synchronized override fun close() {
        shutdown()
        workers.shutdownNow()
    }
}
