package com.github.kr328.clash.design.surge6

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.github.kr328.clash.design.R
import java.util.Locale

/**
 * Drop-in controller wiring [design_surge6_main.xml] with [VegasKlineView],
 * [AuroraGlassBackgroundView], and [ClashMetaBridge].
 *
 * Attach inside `MainDesign.kt` (or a dedicated Activity/Fragment):
 * ```kotlin
 * val controller = Surge6HomeController(context, MockClashMetaBridge())
 * setContentView(controller.root)
 * controller.start()
 * ```
 */
class Surge6HomeController(
    private val context: Context,
    private val bridge: ClashMetaBridge = MockClashMetaBridge(),
    initialDark: Boolean = false
) {
    private val density = context.resources.displayMetrics.density
    private var isDark = initialDark
    private var testingAll = false
    private var activeConns = 38
    private var suppressSwitch = false
    private var externalRunning: Boolean? = null
    private var externalProfile: String? = null
    private var realGroups: List<Triple<String, String, Int>>? = null

    var onToggle: (() -> Unit)? = null
    var onOpenSettings: (() -> Unit)? = null
    var onOpenProfiles: (() -> Unit)? = null
    var onOpenProxy: (() -> Unit)? = null
    var onOpenLogs: (() -> Unit)? = null
    var onModeSelected: ((SurgeOutboundMode) -> Unit)? = null
    var onSelectNode: ((String, String) -> Unit)? = null
    var onTestGroup: ((String) -> Unit)? = null

    val root: View = LayoutInflater.from(context).inflate(R.layout.design_surge6_main, null, false)

    private val auroraBg: AuroraGlassBackgroundView = root.findViewById(R.id.auroraBg)
    private val profilePill: LinearLayout = root.findViewById(R.id.profilePill)
    private val tvProfileName: TextView = root.findViewById(R.id.tvProfileName)
    private val btnThemeToggle: ImageButton = root.findViewById(R.id.btnThemeToggle)
    private val btnSettings: ImageButton = root.findViewById(R.id.btnSettings)

    private val tvStatus: TextView = root.findViewById(R.id.tvStatus)
    private val tvUptime: TextView = root.findViewById(R.id.tvUptime)
    private val tvCurrentNode: TextView = root.findViewById(R.id.tvCurrentNode)
    private val switchVpn: Switch = root.findViewById(R.id.switchVpn)

    private val modeContainer: LinearLayout = root.findViewById(R.id.modeContainer)
    private val btnModeRule: TextView = root.findViewById(R.id.btnModeRule)
    private val btnModeGlobal: TextView = root.findViewById(R.id.btnModeGlobal)
    private val btnModeDirect: TextView = root.findViewById(R.id.btnModeDirect)

    private val pillEma12: TextView = root.findViewById(R.id.pillEma12)
    private val pillVegas: TextView = root.findViewById(R.id.pillVegas)
    private val tvActiveConns: TextView = root.findViewById(R.id.tvActiveConns)
    private val vegasKlineView: VegasKlineView = root.findViewById(R.id.vegasKlineView)
    private val tvLegend: TextView = root.findViewById(R.id.tvLegend)

    private val tvQuickTitle: TextView = root.findViewById(R.id.tvQuickTitle)
    private val btnSpeedTest: TextView = root.findViewById(R.id.btnSpeedTest)
    private val quickGroupsRow: LinearLayout = root.findViewById(R.id.quickGroupsRow)

    private val dividers = listOf<View>(
        root.findViewById(R.id.div1),
        root.findViewById(R.id.div2),
        root.findViewById(R.id.div3),
        root.findViewById(R.id.div4)
    )

    init {
        bindEvents()
        applyTheme()
        renderAll()

        bridge.setOnTrafficListener { sample ->
            activeConns = sample.activeConnections
            vegasKlineView.pushTrafficSample(
                sample.uploadMBps,
                sample.downloadMBps,
                sample.timestampMs
            )
            tvUptime.text = formatUptime(bridge.uptimeSeconds)
            tvActiveConns.text = if (bridge.isRunning) "活跃 $activeConns" else "活跃 0"
        }
    }

    fun start() {
        // Real traffic is pushed by MainDesign; mock ticker stays off in-app.
    }

    fun setRunningExternal(running: Boolean) {
        externalRunning = running
        suppressSwitch = true
        switchVpn.isChecked = running
        suppressSwitch = false
        vegasKlineView.setRunning(running)
        renderStatus()
    }

    fun setProfileExternal(name: String?) {
        externalProfile = name
        if (!name.isNullOrBlank()) tvProfileName.text = name
    }

    fun setModeExternal(mode: SurgeOutboundMode) {
        bridge.setMode(mode) { renderMode() }
    }

    fun pushExternalTraffic(uploadMBps: Float, downloadMBps: Float) {
        vegasKlineView.pushTrafficSample(uploadMBps, downloadMBps, System.currentTimeMillis())
    }

    fun setRealGroups(groups: List<Triple<String, String, Int>>) {
        if (groups.isEmpty()) return
        realGroups = groups
        renderStatus()
        renderQuickGroups()
    }

    fun stop() {
        bridge.stopTrafficUpdates()
    }

    fun destroy() {
        bridge.release()
    }

    private fun bindEvents() {
        profilePill.setOnClickListener { onOpenProfiles?.invoke() ?: showProfilePicker() }
        btnSettings.setOnClickListener { onOpenSettings?.invoke() ?: showSettingsDialog() }
        btnThemeToggle.setOnClickListener {
            isDark = !isDark
            applyTheme()
            renderAll()
        }
        tvCurrentNode.setOnClickListener {
            bridge.groups.firstOrNull()?.let { showNodePicker(it) }
        }
        switchVpn.setOnCheckedChangeListener { _, _ ->
            if (suppressSwitch) return@setOnCheckedChangeListener
            val cb = onToggle
            if (cb != null) cb() else bridge.toggleRunning { running ->
                vegasKlineView.setRunning(running)
                renderStatus()
            }
        }
        root.findViewById<View>(R.id.navProxy)?.setOnClickListener { onOpenProxy?.invoke() }
        root.findViewById<View>(R.id.navLogs)?.setOnClickListener { onOpenLogs?.invoke() }
        root.findViewById<View>(R.id.navProfiles)?.setOnClickListener { onOpenProfiles?.invoke() }
        btnModeRule.setOnClickListener { pickMode(SurgeOutboundMode.RULE) }
        btnModeGlobal.setOnClickListener { pickMode(SurgeOutboundMode.GLOBAL) }
        btnModeDirect.setOnClickListener { pickMode(SurgeOutboundMode.DIRECT) }
        btnSpeedTest.setOnClickListener { runSpeedTest() }
    }

    private fun pickMode(mode: SurgeOutboundMode) {
        onModeSelected?.invoke(mode)
        bridge.setMode(mode) {
            renderMode()
            Toast.makeText(context, "出站模式：${mode.labelZh}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun runSpeedTest() {
        if (testingAll) return
        testingAll = true
        btnSpeedTest.text = "测速中"
        renderQuickGroups()
        bridge.testAllLatencies {
            testingAll = false
            btnSpeedTest.text = "测速"
            renderStatus()
            renderQuickGroups()
            Toast.makeText(context, "测速完成", Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyTheme() {
        auroraBg.setThemeDark(isDark)
        vegasKlineView.setThemeDark(isDark)

        val textPrimary = if (isDark) Color.parseColor("#F5F7FA") else Color.parseColor("#111827")
        val textSecondary = if (isDark) Color.argb(170, 245, 247, 250) else Color.argb(170, 17, 24, 39)
        val divColor = if (isDark) Color.argb(24, 255, 255, 255) else Color.argb(20, 28, 28, 30)
        val pillBg = if (isDark) Color.argb(22, 255, 255, 255) else Color.argb(136, 255, 255, 255)
        val pillBorder = if (isDark) Color.argb(38, 255, 255, 255) else Color.argb(165, 255, 255, 255)

        tvProfileName.setTextColor(textPrimary)
        tvStatus.setTextColor(textPrimary)
        tvCurrentNode.setTextColor(textSecondary)
        tvActiveConns.setTextColor(textSecondary)
        tvQuickTitle.setTextColor(textSecondary)
        btnThemeToggle.setColorFilter(textPrimary)
        btnSettings.setColorFilter(textPrimary)

        profilePill.background = makePill(pillBg, pillBorder, 999f)
        btnThemeToggle.background = makePill(pillBg, pillBorder, 999f)
        btnSettings.background = makePill(pillBg, pillBorder, 999f)
        btnSpeedTest.background = makePill(pillBg, pillBorder, 999f)
        modeContainer.background = makePill(
            if (isDark) Color.argb(22, 255, 255, 255) else Color.argb(36, 118, 118, 128),
            divColor,
            13f
        )

        pillEma12.background = makePill(Color.argb(36, 234, 179, 8), Color.argb(72, 234, 179, 8), 999f)
        pillEma12.setTextColor(textPrimary)
        pillVegas.background = makePill(pillBg, pillBorder, 999f)
        pillVegas.setTextColor(textPrimary)

        // Color-coded legend dots matching red/green/yellow Vegas Tunnel
        val legendBuilder = SpannableStringBuilder("● 阳线  ● 阴线  ● EMA 12  ● 144  ● 169")
        fun tint(target: String, color: Int) {
            val idx = legendBuilder.indexOf(target)
            if (idx >= 0) {
                legendBuilder.setSpan(ForegroundColorSpan(color), idx, idx + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        tint("● 阳线", Color.parseColor("#22C55E"))
        tint("● 阴线", Color.parseColor("#EF4444"))
        tint("● EMA 12", Color.parseColor("#EAB308"))
        tint("● 144", Color.parseColor("#16A34A"))
        tint("● 169", Color.parseColor("#DC2626"))
        tvLegend.text = legendBuilder
        tvLegend.setTextColor(textSecondary)

        dividers.forEach { it.setBackgroundColor(divColor) }
    }

    private fun renderAll() {
        val prof = bridge.profiles.firstOrNull { it.id == bridge.activeProfileId } ?: bridge.profiles.first()
        tvProfileName.text = prof.name
        renderStatus()
        renderMode()
        renderQuickGroups()
    }

    private fun renderStatus() {
        val running = externalRunning ?: bridge.isRunning
        val upColor = if (isDark) Color.parseColor("#34D399") else Color.parseColor("#16A34A")
        val muted = if (isDark) Color.argb(150, 245, 247, 250) else Color.parseColor("#6B7280")
        tvStatus.text = if (running) "已连接" else "已断开"
        tvUptime.text = formatUptime(bridge.uptimeSeconds)
        tvUptime.setTextColor(if (running) upColor else muted)
        tvUptime.background = makePill(
            if (running) Color.argb(38, 34, 197, 94) else Color.argb(32, 118, 118, 128),
            Color.TRANSPARENT,
            999f
        )
        val real = realGroups?.firstOrNull()
        if (real != null) {
            tvCurrentNode.text = "当前节点：${real.second} · ${if (real.third > 0) "${real.third} ms" else "—"}"
        } else {
            val selGroup = bridge.groups.first()
            val node = nodeById(selGroup.selectedNodeId)
            tvCurrentNode.text = "当前节点：${selGroup.emoji} ${node.name} · ${if (testingAll) "测速中" else "${node.latencyMs} ms"}"
        }
        tvActiveConns.text = if (running) "活跃 $activeConns" else "活跃 0"
    }

    private fun renderMode() {
        val textPrimary = if (isDark) Color.parseColor("#F5F7FA") else Color.parseColor("#111827")
        val textSecondary = if (isDark) Color.argb(168, 245, 247, 250) else Color.argb(168, 17, 24, 39)
        val activeBg = if (isDark) Color.argb(54, 255, 255, 255) else Color.argb(226, 255, 255, 255)
        val mapping = listOf(
            btnModeRule to SurgeOutboundMode.RULE,
            btnModeGlobal to SurgeOutboundMode.GLOBAL,
            btnModeDirect to SurgeOutboundMode.DIRECT
        )
        mapping.forEach { (view, mode) ->
            val active = bridge.mode == mode
            view.setTextColor(if (active) textPrimary else textSecondary)
            view.background = if (active) makePill(activeBg, Color.TRANSPARENT, 10f) else null
        }
    }

    private fun renderQuickGroups() {
        quickGroupsRow.removeAllViews()
        val real = realGroups
        if (real != null) {
            val textPrimary = if (isDark) Color.parseColor("#F5F7FA") else Color.parseColor("#111827")
            val textSecondary = if (isDark) Color.argb(168, 245, 247, 250) else Color.argb(168, 17, 24, 39)
            val pillBg = if (isDark) Color.argb(22, 255, 255, 255) else Color.argb(136, 255, 255, 255)
            val pillBorder = if (isDark) Color.argb(38, 255, 255, 255) else Color.argb(165, 255, 255, 255)
            real.take(3).forEachIndexed { idx, g ->
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = makePill(pillBg, pillBorder, 13f)
                    setPadding((8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt())
                    setOnClickListener { onOpenProxy?.invoke() }
                }
                card.addView(TextView(context).apply { text = g.first; textSize = 10.5f; maxLines = 1; setTextColor(textSecondary) })
                val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, (4 * density).toInt(), 0, 0) }
                row.addView(TextView(context).apply { text = g.second; textSize = 12f; maxLines = 1; setTextColor(textPrimary); paint.isFakeBoldText = true },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(TextView(context).apply {
                    text = if (g.third > 0) "${g.third}ms" else "—"; textSize = 10.5f; paint.isFakeBoldText = true
                    setTextColor(if (g.third > 0) latencyColor(g.third) else textSecondary)
                })
                card.addView(row)
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                if (idx > 0) lp.marginStart = (7 * density).toInt()
                quickGroupsRow.addView(card, lp)
            }
            return
        }
        val textPrimary = if (isDark) Color.parseColor("#F5F7FA") else Color.parseColor("#111827")
        val textSecondary = if (isDark) Color.argb(168, 245, 247, 250) else Color.argb(168, 17, 24, 39)
        val pillBg = if (isDark) Color.argb(22, 255, 255, 255) else Color.argb(136, 255, 255, 255)
        val pillBorder = if (isDark) Color.argb(38, 255, 255, 255) else Color.argb(165, 255, 255, 255)

        val quick = bridge.groups.take(3)
        quick.forEachIndexed { idx, group ->
            val node = nodeById(group.selectedNodeId)
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = makePill(pillBg, pillBorder, 13f)
                setPadding((8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt())
                setOnClickListener { showNodePicker(group) }
            }
            val top = TextView(context).apply {
                text = "${group.emoji} ${group.name}"
                textSize = 10.5f
                maxLines = 1
                setTextColor(textSecondary)
            }
            val bottomRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (4 * density).toInt(), 0, 0)
            }
            val nodeTv = TextView(context).apply {
                text = node.name
                textSize = 12f
                maxLines = 1
                setTextColor(textPrimary)
                paint.isFakeBoldText = true
            }
            val msTv = TextView(context).apply {
                text = if (testingAll) "…" else "${node.latencyMs}ms"
                textSize = 10.5f
                paint.isFakeBoldText = true
                setTextColor(latencyColor(node.latencyMs))
            }
            bottomRow.addView(nodeTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            bottomRow.addView(msTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            card.addView(top)
            card.addView(bottomRow)

            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            if (idx > 0) lp.marginStart = (7 * density).toInt()
            quickGroupsRow.addView(card, lp)
        }
    }

    private fun showNodePicker(group: SurgeProxyGroup) {
        val items = group.optionNodeIds.map { id ->
            val n = nodeById(id)
            val mark = if (id == group.selectedNodeId) "✓ " else ""
            "$mark${n.name} (${n.protocol}) · ${n.latencyMs} ms"
        }.toTypedArray()

        AlertDialog.Builder(context)
            .setTitle("${group.emoji} ${group.name}")
            .setItems(items) { _, which ->
                val chosenId = group.optionNodeIds[which]
                bridge.selectNode(group.id, chosenId) {
                    renderStatus()
                    renderQuickGroups()
                }
            }
            .setNeutralButton("测速") { _, _ ->
                bridge.testGroupLatency(group.id) {
                    renderStatus()
                    renderQuickGroups()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showProfilePicker() {
        val names = bridge.profiles.map { p ->
            val mark = if (p.id == bridge.activeProfileId) "✓ " else ""
            "$mark${p.name} (${p.ruleCountLabel})"
        }.toTypedArray()

        AlertDialog.Builder(context)
            .setTitle("切换配置文件")
            .setItems(names) { _, which ->
                bridge.selectProfile(bridge.profiles[which].id) { renderAll() }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showSettingsDialog() {
        AlertDialog.Builder(context)
            .setTitle("Surge 6 首页设置")
            .setMessage("Vegas 隧道配色：\n• EMA 12：黄色\n• EMA 144：绿色\n• EMA 169：红色\n\n顶部已移除红绿速率数字。")
            .setPositiveButton("切换浅/深色") { _, _ ->
                isDark = !isDark
                applyTheme()
                renderAll()
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun nodeById(id: String): SurgeNode =
        bridge.nodes.firstOrNull { it.id == id } ?: bridge.nodes.first()

    private fun latencyColor(ms: Int): Int = when {
        ms < 100 -> if (isDark) Color.parseColor("#30D158") else Color.parseColor("#16A34A")
        ms < 250 -> if (isDark) Color.parseColor("#FF9F0A") else Color.parseColor("#D97706")
        else -> if (isDark) Color.parseColor("#FF453A") else Color.parseColor("#DC2626")
    }

    private fun formatUptime(sec: Long): String {
        val h = sec / 3600L
        val m = (sec % 3600L) / 60L
        val s = sec % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    private fun makePill(bg: Int, stroke: Int, radiusDp: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * density
            setColor(bg)
            if (stroke != Color.TRANSPARENT) {
                setStroke((1f * density).toInt().coerceAtLeast(1), stroke)
            }
        }
}
