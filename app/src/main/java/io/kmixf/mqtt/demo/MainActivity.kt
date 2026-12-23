package io.kmixf.mqtt.demo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.kmixf.mqtt.demo.service.ConnectionState
import io.kmixf.mqtt.demo.service.MqttMessageRecord
import io.kmixf.mqtt.demo.service.MqttServer
import io.kmixf.mqtt.demo.ui.theme.MqttDemoTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MqttServer.init(applicationContext)
        setContent {
            MqttDemoTheme {
                MqttDemoScreen()
            }
        }
    }
}

@Composable
private fun MqttDemoScreen() {
    val state by MqttServer.state.collectAsState()
    val messages by MqttServer.messages.collectAsState()
    val subscriptions by MqttServer.subscriptions.collectAsState()

    var brokerInput by remember { mutableStateOf(MqttServer.brokerUrl) }
    var subTopic by remember { mutableStateOf(MqttServer.defaultTopic) }
    var subQos by remember { mutableIntStateOf(1) }
    var pubTopic by remember { mutableStateOf(MqttServer.defaultTopic) }
    var pubPayload by remember { mutableStateOf("hello mqtt") }
    var pubQos by remember { mutableIntStateOf(1) }
    var pubRetain by remember { mutableStateOf(false) }

    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text("MQTT 大白话 Demo", style = MaterialTheme.typography.titleLarge)
            }
            item {
                ConnectionCard(
                    state = state,
                    brokerInput = brokerInput,
                    onBrokerChange = { brokerInput = it },
                )
            }
            item {
                SubscribeCard(
                    topic = subTopic,
                    onTopicChange = { subTopic = it },
                    qos = subQos,
                    onQosChange = { subQos = it },
                    subscriptions = subscriptions,
                )
            }
            item {
                PublishCard(
                    topic = pubTopic,
                    onTopicChange = { pubTopic = it },
                    payload = pubPayload,
                    onPayloadChange = { pubPayload = it },
                    qos = pubQos,
                    onQosChange = { pubQos = it },
                    retained = pubRetain,
                    onRetainedChange = { pubRetain = it },
                )
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("收到的消息 (${messages.size})", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { MqttServer.clearMessages() }) { Text("清空") }
                }
            }
            if (messages.isEmpty()) {
                item {
                    Text(
                        "还没有收到消息。连上之后订阅一个主题，再发一条试试。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(messages.asReversed()) { record -> MessageRow(record) }
        }
    }
}

@Composable
private fun ConnectionCard(
    state: ConnectionState,
    brokerInput: String,
    onBrokerChange: (String) -> Unit,
) {
    val editable = state == ConnectionState.Idle || state == ConnectionState.Disconnected
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("连接", style = MaterialTheme.typography.titleMedium)
                Text(stateLabel(state), color = stateColor(state))
            }
            OutlinedTextField(
                value = brokerInput,
                onValueChange = onBrokerChange,
                label = { Text("Broker 地址") },
                singleLine = true,
                enabled = editable,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("ClientId：${MqttServer.clientId}", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        MqttServer.setBrokerUrl(brokerInput)
                        MqttServer.connect()
                    },
                    enabled = editable,
                ) { Text("连接") }
                OutlinedButton(
                    onClick = { MqttServer.disconnect() },
                    enabled = !editable,
                ) { Text("断开") }
            }
            Text(
                "默认连公共测试 Broker，可以改成自己的（比如 tcp://192.168.1.23:1883）。" +
                    "连上后会自动发一条 retained 的上线状态；异常掉线由 Broker 代发 Will 的离线消息。" +
                    "订阅 ${MqttServer.statusTopic} 能看到。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SubscribeCard(
    topic: String,
    onTopicChange: (String) -> Unit,
    qos: Int,
    onQosChange: (Int) -> Unit,
    subscriptions: Map<String, Int>,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("订阅", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = topic,
                onValueChange = onTopicChange,
                label = { Text("主题") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            QosSelector(qos, onQosChange)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { MqttServer.subscribe(topic.trim(), qos) },
                    enabled = topic.isNotBlank(),
                ) { Text("订阅") }
                OutlinedButton(
                    onClick = { MqttServer.unsubscribe(topic.trim()) },
                    enabled = topic.isNotBlank(),
                ) { Text("取消订阅") }
            }
            if (subscriptions.isNotEmpty()) {
                Text(
                    "已订阅：" + subscriptions.entries.joinToString("，") { "${it.key} (QoS ${it.value})" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PublishCard(
    topic: String,
    onTopicChange: (String) -> Unit,
    payload: String,
    onPayloadChange: (String) -> Unit,
    qos: Int,
    onQosChange: (Int) -> Unit,
    retained: Boolean,
    onRetainedChange: (Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("发布", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = topic,
                onValueChange = onTopicChange,
                label = { Text("主题") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = payload,
                onValueChange = onPayloadChange,
                label = { Text("消息体") },
                modifier = Modifier.fillMaxWidth(),
            )
            QosSelector(qos, onQosChange)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = retained, onCheckedChange = onRetainedChange)
                Text("Retain（保留消息）", modifier = Modifier.padding(start = 8.dp))
            }
            Button(
                onClick = { MqttServer.publish(topic.trim(), payload, qos, retained) },
                enabled = topic.isNotBlank(),
            ) { Text("发布") }
        }
    }
}

@Composable
private fun QosSelector(qos: Int, onQosChange: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in 0..2) {
            FilterChip(
                selected = qos == i,
                onClick = { onQosChange(i) },
                label = { Text("QoS $i") },
            )
        }
    }
}

@Composable
private fun MessageRow(record: MqttMessageRecord) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    record.topic,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    formatTime(record.time),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(record.payload, style = MaterialTheme.typography.bodySmall)
            Text(
                "QoS ${record.qos}" + if (record.retained) " · retained" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun stateLabel(state: ConnectionState): String = when (state) {
    ConnectionState.Idle -> "未连接"
    ConnectionState.Connecting -> "连接中…"
    ConnectionState.Connected -> "已连接"
    ConnectionState.Reconnecting -> "重连中…"
    ConnectionState.Disconnected -> "已断开"
}

@Composable
private fun stateColor(state: ConnectionState) = when (state) {
    ConnectionState.Connected -> MaterialTheme.colorScheme.primary
    ConnectionState.Connecting, ConnectionState.Reconnecting -> MaterialTheme.colorScheme.tertiary
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

private fun formatTime(time: Long): String = timeFormat.format(Date(time))
