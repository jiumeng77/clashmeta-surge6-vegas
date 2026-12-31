package com.github.kr328.clash.design.surge6

import android.os.Handler
import android.os.Looper
import kotlin.math.min
import kotlin.random.Random

/**
 * Outbound routing mode aligned with Clash.Meta (mihomo) TunnelState.Mode.
 */
enum class SurgeOutboundMode(val labelZh: String) {
    RULE("规则"),
    GLOBAL("全局"),
    DIRECT("直连")
}

data class TrafficSample(
    val uploadMBps: Float,
    val downloadMBps: Float,
    val activeConnections: Int,
    val timestampMs: Long
)

data class SurgeProfile(
    val id: String,
    val name: String,
    val description: String,
    val ruleCountLabel: String
)

data class SurgeNode(
    val id: String,
    val name: String,
    val protocol: String,
    var latencyMs: Int
)

data class SurgeProxyGroup(
    val id: String,
    val emoji: String,
    val name: String,
    var selectedNodeId: String,
    val optionNodeIds: List<String>
)

/**
 * Thin Kotlin adapter decoupling the Surge 6 Vegas Tunnel home UI from specific
 * MetaCubeX/ClashMetaForAndroid (v2.11.39+) `core` / `service` / `design` internals.
 *
 * Verified hook points in MetaCubeX/ClashMetaForAndroid:
 *  - `design/src/main/java/com/github/kr328/clash/design/MainDesign.kt`
 *  - `design/src/main/res/layout/design_main.xml`
 *  - `app/src/main/java/com/github/kr328/clash/ExternalControlActivity.kt`
 *    (Actions: `com.github.metacubex.clash.meta.action.START_CLASH`,
 *     `STOP_CLASH`, `TOGGLE_CLASH`)
 *  - Live core service calls in `app` module via `withClash { ... }` / `Remote.service.clash`
 *    (e.g., `queryTrafficNow()`, `queryTunnelState()`, `queryProxyGroups()`, `healthCheck()`).
 */
interface ClashMetaBridge {
    val isRunning: Boolean
    val uptimeSeconds: Long
    val mode: SurgeOutboundMode
    val activeProfileId: String
    val profiles: List<SurgeProfile>
    val groups: List<SurgeProxyGroup>
    val nodes: List<SurgeNode>

    fun setOnTrafficListener(listener: ((TrafficSample) -> Unit)?)
    fun startTrafficUpdates()
    fun stopTrafficUpdates()

    fun toggleRunning(onComplete: (Boolean) -> Unit)
    fun setMode(mode: SurgeOutboundMode, onComplete: () -> Unit)
    fun selectProfile(profileId: String, onComplete: () -> Unit)
    fun selectNode(groupId: String, nodeId: String, onComplete: () -> Unit)
    fun testAllLatencies(onComplete: () -> Unit)
    fun testGroupLatency(groupId: String, onComplete: () -> Unit)
    fun release()
}

/**
 * Standalone mock bridge using generic placeholder nodes only.
 * Compiles and animates out-of-the-box with zero real server IPs or subscriptions.
 */
class MockClashMetaBridge : ClashMetaBridge {
    private val handler = Handler(Looper.getMainLooper())
    private val rng = Random(System.currentTimeMillis())
    private var listener: ((TrafficSample) -> Unit)? = null
    private var ticking = false

    override var isRunning: Boolean = true
        private set
    override var uptimeSeconds: Long = 5048L // 01:24:08
        private set
    override var mode: SurgeOutboundMode = SurgeOutboundMode.RULE
        private set
    override var activeProfileId: String = "main"
        private set
    private var activeConns = 38

    override val profiles: List<SurgeProfile> = listOf(
        SurgeProfile("main", "主力配置 · Clash.yaml", "全场景分流 · 规则完整", "2,418 条"),
        SurgeProfile("media", "流媒体优化 · Media.yaml", "优先低延迟影音节点", "1,860 条"),
        SurgeProfile("office", "办公直连 · Office.yaml", "国内及内网域名直连", "1,124 条")
    )

    override val nodes: List<SurgeNode> = listOf(
        SurgeNode("auto", "自动选择", "URL-Test", 42),
        SurgeNode("hk01", "香港 01", "Hysteria2", 42),
        SurgeNode("hk02", "香港 02", "Trojan", 51),
        SurgeNode("sg01", "新加坡 01", "Hysteria2", 68),
        SurgeNode("sg02", "新加坡 02", "VMess", 84),
        SurgeNode("jp01", "日本 01", "Trojan", 74),
        SurgeNode("jp02", "日本 02", "SS", 79),
        SurgeNode("tw01", "台湾 01", "Trojan", 61),
        SurgeNode("us01", "美国 01", "VMess", 168),
        SurgeNode("us02", "美国 02", "SS", 189),
        SurgeNode("direct", "DIRECT", "直连", 12)
    )

    override val groups: List<SurgeProxyGroup> = listOf(
        SurgeProxyGroup("select", "🚀", "节点选择", "hk01", listOf("auto", "hk01", "hk02", "sg01", "jp01", "jp02", "tw01", "us01", "us02", "direct")),
        SurgeProxyGroup("media", "📺", "流媒体", "sg01", listOf("sg01", "sg02", "hk01", "hk02", "jp01", "tw01", "us01")),
        SurgeProxyGroup("ai", "🤖", "AI 专用", "us01", listOf("us01", "us02", "sg01", "jp01", "jp02", "tw01"))
    )

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!ticking) return
            if (isRunning) {
                uptimeSeconds += 1L
                if (rng.nextFloat() > 0.55f) {
                    activeConns = (activeConns + if (rng.nextBoolean()) 1 else -1).coerceIn(14, 68)
                }
                val up = 1.1f + rng.nextFloat() * 4.1f
                val down = 5.8f + rng.nextFloat() * 14.8f
                listener?.invoke(TrafficSample(up, down, activeConns, System.currentTimeMillis()))
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun setOnTrafficListener(listener: ((TrafficSample) -> Unit)?) {
        this.listener = listener
    }

    override fun startTrafficUpdates() {
        if (ticking) return
        ticking = true
        handler.postDelayed(tickRunnable, 1000L)
    }

    override fun stopTrafficUpdates() {
        ticking = false
        handler.removeCallbacks(tickRunnable)
    }

    override fun toggleRunning(onComplete: (Boolean) -> Unit) {
        isRunning = !isRunning
        onComplete(isRunning)
    }

    override fun setMode(mode: SurgeOutboundMode, onComplete: () -> Unit) {
        this.mode = mode
        onComplete()
    }

    override fun selectProfile(profileId: String, onComplete: () -> Unit) {
        activeProfileId = profileId
        onComplete()
    }

    override fun selectNode(groupId: String, nodeId: String, onComplete: () -> Unit) {
        groups.firstOrNull { it.id == groupId }?.selectedNodeId = nodeId
        onComplete()
    }

    override fun testAllLatencies(onComplete: () -> Unit) {
        handler.postDelayed({
            nodes.forEach { it.latencyMs = jitterLatency(it.id) }
            val hk1 = nodes.firstOrNull { it.id == "hk01" }?.latencyMs ?: 42
            val hk2 = nodes.firstOrNull { it.id == "hk02" }?.latencyMs ?: 51
            nodes.firstOrNull { it.id == "auto" }?.latencyMs = min(hk1, hk2)
            onComplete()
        }, 680L)
    }

    override fun testGroupLatency(groupId: String, onComplete: () -> Unit) {
        handler.postDelayed({
            val grp = groups.firstOrNull { it.id == groupId }
            grp?.optionNodeIds?.forEach { id ->
                if (id != "direct") {
                    nodes.firstOrNull { it.id == id }?.latencyMs = jitterLatency(id)
                }
            }
            onComplete()
        }, 480L)
    }

    private fun jitterLatency(id: String): Int = when {
        id == "direct" -> 10 + rng.nextInt(8)
        id.startsWith("hk") || id == "auto" -> 28 + rng.nextInt(34)
        id.startsWith("tw") -> 52 + rng.nextInt(32)
        id.startsWith("sg") || id.startsWith("jp") -> 60 + rng.nextInt(48)
        id.startsWith("us") -> 138 + rng.nextInt(84)
        else -> 75 + rng.nextInt(60)
    }

    override fun release() {
        stopTrafficUpdates()
        listener = null
    }
}
