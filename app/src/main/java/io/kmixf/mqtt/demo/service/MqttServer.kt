package io.kmixf.mqtt.demo.service

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * 单例入口：保存 Broker 地址和 ClientId，构造 MqttManager。
 * 对应文章第 10 篇「封装一个能用的客户端」。
 */
object MqttServer {

    /** 默认连公共测试 Broker，读者拿到工程可以直接跑；自己的 Broker 在界面里改，会存本地 */
    const val DEFAULT_BROKER = "tcp://broker.emqx.io:1883"
    const val TAG = "MqttServer"

    private const val PREFS = "mqtt_demo"
    private const val KEY_CLIENT_ID = "client_id"
    private const val KEY_BROKER = "broker_url"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null
    private var prefs: SharedPreferences? = null
    private var manager: MqttManager? = null

    private val _state = MutableStateFlow(ConnectionState.Idle)
    val state: StateFlow<ConnectionState> = _state

    private val _messages = MutableStateFlow<List<MqttMessageRecord>>(emptyList())
    val messages: StateFlow<List<MqttMessageRecord>> = _messages

    private val _subscriptions = MutableStateFlow<Map<String, Int>>(emptyMap())
    val subscriptions: StateFlow<Map<String, Int>> = _subscriptions

    var clientId: String = ""
        private set
    var brokerUrl: String = DEFAULT_BROKER
        private set

    val statusTopic: String
        get() = "demo/android/$clientId/status"
    val defaultTopic: String
        get() = "demo/android/$clientId/hello"

    fun init(context: Context) {
        if (manager != null) return

        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        clientId = p.getString(KEY_CLIENT_ID, null)
            ?: ("android-" + UUID.randomUUID().toString().take(8)).also {
                p.edit().putString(KEY_CLIENT_ID, it).apply()
            }
        brokerUrl = p.getString(KEY_BROKER, null) ?: DEFAULT_BROKER
        createManager()
    }

    fun setBrokerUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty() || trimmed == brokerUrl) return
        brokerUrl = trimmed
        prefs?.edit()?.putString(KEY_BROKER, trimmed)?.apply()
        collectJob?.cancel()
        manager?.disconnect()
        createManager()
    }

    private fun createManager() {
        val m = MqttManager(
            MqttConfig(
                brokerUrl = brokerUrl,
                clientId = clientId,
                // 服务端如果开了账号密码认证，把这两个填上
                username = "",
                password = "",
                willTopic = statusTopic,
                willPayload = """{"online":false}""",
            )
        )
        manager = m
        _state.value = ConnectionState.Idle
        _messages.value = emptyList()
        _subscriptions.value = emptyMap()
        collectJob?.cancel()
        collectJob = scope.launch {
            launch { m.state.collect { _state.value = it } }
            launch { m.messages.collect { _messages.value = it } }
            launch { m.subscriptions.collect { _subscriptions.value = it } }
        }
    }

    fun connect() = manager?.connect()

    fun disconnect() = manager?.disconnect()

    fun subscribe(topic: String, qos: Int = 1) = manager?.subscribe(topic, qos)

    fun unsubscribe(topic: String) = manager?.unsubscribe(topic)

    fun publish(topic: String, payload: String, qos: Int = 1, retained: Boolean = false) =
        manager?.publish(topic, payload, qos, retained)

    fun clearMessages() = manager?.clearMessages()
}
