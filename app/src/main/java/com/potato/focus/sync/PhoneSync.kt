package com.potato.focus.sync

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.potato.focus.PotatoApp
import com.potato.focus.data.Journal
import com.potato.focus.habits.HabitReminderScheduler
import com.potato.sync.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import java.net.Inet4Address
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class PhoneState(
    val host: String, val paired: Boolean, val enabled: Boolean,
    val status: String, val history: String, val busy: Boolean = false,
    val preview: String = "", val pin: String = "", val conflicts: List<Overlap> = emptyList(),
    val nearby: List<String> = emptyList(), val needsPreview: Boolean = false
)

class PhoneSync(private val app: PotatoApp) {
    private val prefs = app.getSharedPreferences("lan_sync",Context.MODE_PRIVATE)
    private val journal = Journal(app.database)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val paired get() = prefs.contains("secret")
    private val host get() = prefs.getString("host","").orEmpty()
    private val enabled get() = prefs.getBoolean("auto",false)
    private val history get() = prefs.getString("history","").orEmpty()
    private val needsPreview get() = paired && prefs.getBoolean("preview",true)
    val state = MutableStateFlow(PhoneState(host,paired,enabled,when {
        needsPreview -> "请先核对两端数据，再确认合并"
        paired -> prefs.getString("last","")?.takeIf { it.isNotBlank() }?.let { "上次同步  $it" } ?: "等待同步"
        else -> "未配对"
    },history,needsPreview = needsPreview))
    val revision = MutableStateFlow(0)
    init { scope.launch { val pending = journal.conflicts(); state.update { it.copy(conflicts = pending) } } }

    private fun key(): SecretKey {
        val alias = "potato-lan-v2"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias,null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance("AES","AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun seal(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()),Base64.NO_WRAP)
    }
    private fun token(): String {
        val bytes = Base64.decode(prefs.getString("secret",""),Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
        return String(cipher.doFinal(bytes.copyOfRange(12,bytes.size)))
    }
    private fun run(label: String, block: () -> Unit) {
        if (!mutex.tryLock()) return
        state.update { it.copy(busy = true,status = label) }
        scope.launch {
            try { block() } catch (e: Exception) {
                val message = when (e) {
                    is java.net.SocketTimeoutException -> "等待电脑响应超时，请检查电脑端同步服务后重试"
                    is java.net.ConnectException -> "无法建立连接，请核对电脑 IP 和同步服务是否开启"
                    is java.net.NoRouteToHostException -> "找不到电脑所在网络，请检查 USB 网络共享或 Wi-Fi"
                    is javax.net.ssl.SSLException -> "加密连接失败，请核对电脑指纹和两端系统时间"
                    is java.net.SocketException, is java.io.EOFException -> "连接中断，请检查网络并重试"
                    is java.io.IOException -> "电脑不可达，本机更改已保存。请检查地址和局域网"
                    else -> e.message?.take(90) ?: "同步失败，请全量核对"
                }
                state.update { it.copy(status = message) }
            } finally {
                state.update { it.copy(busy = false,paired = paired,enabled = enabled,history = history,needsPreview = needsPreview) }
                mutex.unlock()
            }
        }
    }

    fun probe(address: String) = run("正在核对电脑") {
        val client = LanClient(address)
        val pin = client.probe()
        state.update { it.copy(host = client.host,pin = pin,status = "请与电脑上的指纹逐组核对") }
    }
    fun pair(address: String, code: String) = run("正在配对") {
        val stateNow = state.value
        check(!paired && address == stateNow.host && stateNow.pin.isNotEmpty()) { "请先核对电脑指纹" }
        val response = LanClient(address).post(stateNow.pin,"pair",packet("code" to code,"name" to Build.MODEL))
        val secret = seal(response.getString("token"))
        Journal.reset(app.database.writableDatabase)
        check(prefs.edit().clear().putString("host",address).putString("pin",stateNow.pin)
            .putString("secret",secret).putBoolean("preview",true).putBoolean("auto",true).commit())
        state.update { it.copy(pin = "",status = "配对成功，请确认首次合并",
            preview = "手机  " + journal.summary() + "\n电脑  " + response.getString("summary")) }
    }
    fun address(value: String) = run("校验新地址") {
        val client = LanClient(value)
        check(paired && client.probe() == prefs.getString("pin","")) { "电脑指纹不匹配，已保留原地址" }
        prefs.edit().putString("host",client.host).apply()
        state.update { it.copy(host = client.host, status = "指纹已核对，地址已更新") }
    }
    fun automatic(value: Boolean) {
        prefs.edit().putBoolean("auto",value).apply()
        state.update { it.copy(enabled = value) }
    }
    fun pauseAfterRestore() {
        prefs.edit().putBoolean("preview",true).apply()
        automatic(false)
        state.update { it.copy(status = "已暂停自动同步，请重新核对",preview = "",needsPreview = needsPreview,conflicts = emptyList()) }
    }
    fun forget() = run("解除配对") {
        runCatching { LanClient(host).post(prefs.getString("pin","")!!,"revoke",packet(),token()) }
        prefs.edit().clear().commit()
        Journal.reset(app.database.writableDatabase)
        state.value = PhoneState("",false,false,"已解除本机配对","")
    }
    fun sync(full: Boolean = false, confirm: Boolean = false, auto: Boolean = false) {
        if (!paired || auto && (!enabled || prefs.getBoolean("preview",true))) return
        run("同步中…") {
            val client = LanClient(host)
            val pin = prefs.getString("pin","")!!
            val first = prefs.getBoolean("preview",true)
            val secret = token()
            if (first && !confirm) {
                val info = client.post(pin,"info",packet(),secret)
                val preview = "手机  " + journal.summary() + "\n电脑  " + info.getString("summary")
                state.update { it.copy(status = "确认后将合并双方记录与删除标记", preview = preview) }
            } else {
                val request = journal.prepare(first || full)
                val response = client.post(pin,"sync",request,secret)
                val result = journal.apply(request,response)
                if (result.applied > 0) refresh()
                val sent = response.getInt("applied")
                val line = SimpleDateFormat("MM-dd HH:mm",Locale.CHINA).format(Date()) +
                    "  电脑更新 $sent 条 · 手机更新 ${result.applied} 条"
                val lines = (listOf(line) + history.lines().filter { it.isNotBlank() }).take(10).joinToString("\n")
                prefs.edit().putBoolean("preview",false).putString("last",line).apply {
                    if (!auto || sent + result.applied > 0) putString("history",lines)
                }.apply()
                state.update { it.copy(status = "已同步  $line",preview = "",conflicts = result.conflicts) }
            }
        }
    }
    private fun refresh() {
        app.syncSettings.applyTo(app.settings)
        HabitReminderScheduler.scheduleAll(app)
        revision.update { it + 1 }
    }
    fun resolve(overlap: Overlap, choice: String) = run("正在处理") {
        val pending = journal.resolve(overlap,choice)
        refresh()
        state.update { it.copy(status = "处理结果将在下次同步时发送",conflicts = pending) }
    }

    @Suppress("DEPRECATION")
    fun discover(): () -> Unit {
        val manager = app.getSystemService(NsdManager::class.java) ?: return {}
        // Android 8–13 permits only one legacy resolve request at a time.
        val pending = java.util.ArrayDeque<NsdServiceInfo>()
        val visible = linkedMapOf<String,List<String>>()
        val lock = Any()
        var resolving = false
        var active = true
        fun publish() {
            if (active) state.update { it.copy(nearby = visible.values.flatten().distinct().take(6)) }
        }
        fun next() {
            if (!active || resolving || pending.isEmpty()) return
            val service = pending.removeFirst()
            resolving = true
            val listener = object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, error: Int) {
                    synchronized(lock) { resolving = false; next() }
                }
                override fun onServiceResolved(info: NsdServiceInfo) {
                    synchronized(lock) {
                        if (active && info.port == PORT && service.serviceName in visible) {
                            val hosts = if (Build.VERSION.SDK_INT >= 34) info.hostAddresses else listOfNotNull(info.host)
                            visible[service.serviceName] = hosts.filterIsInstance<Inet4Address>()
                                .filter { it.isSiteLocalAddress || it.isLinkLocalAddress }.mapNotNull { it.hostAddress }
                            publish()
                        }
                        resolving = false
                        next()
                    }
                }
            }
            runCatching { manager.resolveService(service,listener) }.onFailure { resolving = false; next() }
        }
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, error: Int) = Unit
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
            override fun onServiceLost(service: NsdServiceInfo) {
                synchronized(lock) {
                    visible.remove(service.serviceName)
                    pending.removeAll { it.serviceName == service.serviceName }
                    publish()
                }
            }
            override fun onServiceFound(service: NsdServiceInfo) {
                synchronized(lock) {
                    if (!active || visible.size >= 16 || service.serviceName in visible) return
                    visible[service.serviceName] = emptyList()
                    pending.add(service)
                    next()
                }
            }
        }
        runCatching { manager.discoverServices(SERVICE,NsdManager.PROTOCOL_DNS_SD,discovery) }
        return {
            synchronized(lock) {
                active = false
                pending.clear()
                state.update { it.copy(nearby = emptyList()) }
            }
            runCatching { manager.stopServiceDiscovery(discovery) }
            Unit
        }
    }
}
