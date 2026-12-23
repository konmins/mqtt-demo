package io.kmixf.mqtt.demo.service

import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.eclipse.paho.client.mqttv3.IMqttActionListener
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.IMqttToken
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence

enum class ConnectionState { Idle, Connecting, Connected, Reconnecting, Disconnected }

data class MqttConfig(
    val brokerUrl: String,
    val clientId: String,
    val keepAlive: Int = 30,
    val cleanSession: Boolean = true,
    val username: String = "",
    val password: String = "",
    val willTopic: String = "",
    val willPayload: String = "",
    val willQos: Int = 1,
    val willRetained: Boolean = true,
)

data class MqttMessageRecord(
    val topic: String,
    val payload: String,
    val qos: Int,
    val retained: Boolean,
    val time: Long,
)

/**
 * 对应文章第 10 篇的客户端封装：
 * 连接、3 秒固定重连、重连后自动重订阅、按主题分发、发布。
 */
class MqttManager(private val config: MqttConfig) {

    private val tag = "MqttManager"
    private val handler = Handler(Looper.getMainLooper())
    private var reconnectPending = false

    private val client = MqttAsyncClient(
        config.brokerUrl,
        config.clientId,
        MemoryPersistence()
    )

    private val _state = MutableStateFlow(ConnectionState.Idle)
    val state: StateFlow<ConnectionState> = _state

    private val _messages = MutableStateFlow<List<MqttMessageRecord>>(emptyList())
    val messages: StateFlow<List<MqttMessageRecord>> = _messages

    private val _subscriptions = MutableStateFlow<Map<String, Int>>(emptyMap())
    val subscriptions: StateFlow<Map<String, Int>> = _subscriptions

    private val reconnectTask = Runnable {
        reconnectPending = false
        connectInternal()
    }

    init {
        client.setCallback(object : MqttCallbackExtended {
            override fun connectComplete(reconnect: Boolean, serverURI: String?) {
                Log.d(tag, "connectComplete reconnect=$reconnect")
                _state.value = ConnectionState.Connected
                resubscribeAll()
                publishOnlineStatus()
            }

            override fun connectionLost(cause: Throwable?) {
                Log.w(tag, "connectionLost", cause)
                _state.value = ConnectionState.Reconnecting
                scheduleReconnect()
            }

            override fun messageArrived(topic: String?, message: MqttMessage?) {
                if (topic == null || message == null) return
                val record = MqttMessageRecord(
                    topic = topic,
                    payload = String(message.payload, Charsets.UTF_8),
                    qos = message.qos,
                    retained = message.isRetained,
                    time = System.currentTimeMillis(),
                )
                _messages.update { (it + record).takeLast(MAX_MESSAGES) }
            }

            override fun deliveryComplete(token: IMqttDeliveryToken?) {}
        })
    }

    fun connect() {
        if (_state.value == ConnectionState.Connected || _state.value == ConnectionState.Connecting) return
        _state.value = ConnectionState.Connecting
        connectInternal()
    }

    private fun connectInternal() {
        val options = MqttConnectOptions().apply {
            isCleanSession = config.cleanSession
            keepAliveInterval = config.keepAlive
            if (config.username.isNotEmpty()) userName = config.username
            if (config.password.isNotEmpty()) password = config.password.toCharArray()
            if (config.willTopic.isNotEmpty()) {
                setWill(
                    config.willTopic,
                    config.willPayload.toByteArray(),
                    config.willQos,
                    config.willRetained,
                )
            }
        }
        try {
            client.connect(options, null, object : IMqttActionListener {
                override fun onSuccess(asyncActionToken: IMqttToken?) {
                    Log.d(tag, "connect success")
                }

                override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                    Log.w(tag, "connect failed", exception)
                    _state.value = ConnectionState.Disconnected
                }
            })
        } catch (e: Exception) {
            Log.w(tag, "connect threw", e)
            _state.value = ConnectionState.Disconnected
        }
    }

    private fun scheduleReconnect() {
        if (reconnectPending) return
        reconnectPending = true
        handler.postDelayed(reconnectTask, RECONNECT_DELAY_MS)
    }

    fun disconnect() {
        handler.removeCallbacks(reconnectTask)
        reconnectPending = false

        if (_state.value != ConnectionState.Connected) {
            try {
                client.disconnectForcibly()
            } catch (e: Exception) {
                Log.w(tag, "disconnectForcibly", e)
            }
            _state.value = ConnectionState.Disconnected
            return
        }

        try {
            // 主动下线：先发一条 retained 的 offline，再正常断开（正常断开不会触发 Will）
            if (config.willTopic.isNotEmpty()) {
                val offline = MqttMessage(config.willPayload.toByteArray()).apply {
                    qos = 1
                    isRetained = true
                }
                client.publish(config.willTopic, offline).waitForCompletion(1000)
            }
            client.disconnect()
        } catch (e: Exception) {
            Log.w(tag, "disconnect error", e)
        } finally {
            _state.value = ConnectionState.Disconnected
        }
    }

    fun subscribe(topic: String, qos: Int = 1) {
        _subscriptions.update { it + (topic to qos) }
        if (_state.value == ConnectionState.Connected) {
            try {
                client.subscribe(topic, qos)
            } catch (e: Exception) {
                Log.w(tag, "subscribe failed", e)
            }
        }
    }

    fun unsubscribe(topic: String) {
        _subscriptions.update { it - topic }
        if (_state.value == ConnectionState.Connected) {
            try {
                client.unsubscribe(topic)
            } catch (e: Exception) {
                Log.w(tag, "unsubscribe failed", e)
            }
        }
    }

    fun publish(topic: String, payload: String, qos: Int = 1, retained: Boolean = false) {
        if (_state.value != ConnectionState.Connected) {
            Log.w(tag, "not connected, skip publish")
            return
        }
        try {
            val msg = MqttMessage(payload.toByteArray()).apply {
                this.qos = qos
                isRetained = retained
            }
            client.publish(topic, msg)
        } catch (e: Exception) {
            Log.w(tag, "publish failed", e)
        }
    }

    fun clearMessages() {
        _messages.value = emptyList()
    }

    private fun resubscribeAll() {
        _subscriptions.value.forEach { (topic, qos) ->
            try {
                client.subscribe(topic, qos)
            } catch (e: Exception) {
                Log.w(tag, "resubscribe failed", e)
            }
        }
    }

    private fun publishOnlineStatus() {
        if (config.willTopic.isEmpty()) return
        try {
            val online = MqttMessage("""{"online":true}""".toByteArray()).apply {
                qos = 1
                isRetained = true
            }
            client.publish(config.willTopic, online)
        } catch (e: Exception) {
            Log.w(tag, "publish online failed", e)
        }
    }

    companion object {
        private const val RECONNECT_DELAY_MS = 3000L
        private const val MAX_MESSAGES = 200
    }
}
