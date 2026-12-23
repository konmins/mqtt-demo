# MQTT 大白话 · Demo

配合博客系列「MQTT 大白话」的 Android 示例工程。文章里出现的连接、订阅、发布、QoS、Retained、Will、消息模型、客户端封装，都在这个 App 里能点出来、看到结果。

## 怎么跑

1. 用 Android Studio 打开工程，等 Gradle 同步完
2. 直接 Run 到模拟器或真机
3. 点「连接」——默认连公共测试 Broker `tcp://broker.emqx.io:1883`，不需要账号
4. 订阅卡片里点「订阅」，发布卡片里点「发布」，下面的消息列表就能看到

想连自己的 Broker，把界面上的 Broker 地址改掉再点「连接」，地址会存在本地。连本地 Mosquitto 的话注意真机要用电脑的局域网 IP（`tcp://192.168.x.x:1883`），或者先 `adb reverse tcp:1883 tcp:1883` 然后连 `tcp://127.0.0.1:1883`。

## 文章和功能对照

| 文章 | 在这个 Demo 里 |
|---|---|
| 3 / 10 · 第一个 Demo、封装客户端 | `MqttManager` 连接、订阅、发布，3 秒自动重连，重连后自动重订阅 |
| 6 · QoS 怎么选 | 订阅和发布都能选 QoS 0 / 1 / 2 |
| 7 · Retained 和 Will | 连接时设置 Will 为 `demo/android/{clientId}/status` 的离线消息（retained），连上后自动发上线状态 |
| 8 · 消息体 | 消息体自由输入，默认 `hello mqtt`，可以发任意 JSON |
| 9 · 上下行消息模型 | 自己订阅 `device/1/telemetry`、发 `device/1/command` 体验 |

## 目录

```
app/src/main/java/io/kmixf/mqtt/demo/
├── MainActivity.kt          # Compose 单页：连接 / 订阅 / 发布 / 消息列表
└── service/
    ├── MqttManager.kt       # Paho 封装：状态流、消息列表、重连、Will
    └── MqttServer.kt        # 单例入口：Broker 地址、ClientId 持久化
```

## 注意

- 公共 Broker 谁都能订阅，别发真实数据
- QoS 1 可能收到重复消息，业务侧要按 msgId 去重
- 这个 Demo 只演示客户端，没有做后台保活、本地持久化，那部分在系列后面的文章里
