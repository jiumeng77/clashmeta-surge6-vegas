import pathlib, sys
root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "cmfa")

# --- MainDesign.kt: mount Surge6 home ---
p = root / "design/src/main/java/com/github/kr328/clash/design/MainDesign.kt"
s = p.read_text()
s = s.replace(
"import com.github.kr328.clash.design.util.root",
"import com.github.kr328.clash.design.util.root\nimport com.github.kr328.clash.design.surge6.Surge6HomeController\nimport com.github.kr328.clash.design.surge6.SurgeOutboundMode")
s = s.replace("""        OpenHelp,
        OpenAbout,
    }""", """        OpenHelp,
        OpenAbout,
        SetMode,
    }

    var pendingMode: TunnelState.Mode = TunnelState.Mode.Rule
        private set""")
s = s.replace("""    override val root: View
        get() = binding.root""", """    val surge6 = Surge6HomeController(context)

    override val root: View
        get() = surge6.root""")
s = s.replace("binding.profileName = name", "binding.profileName = name\n            surge6.setProfileExternal(name)")
s = s.replace("binding.clashRunning = running", "binding.clashRunning = running\n            surge6.setRunningExternal(running)")
s = s.replace("""            binding.mode = when (mode) {""", """            surge6.setModeExternal(when (mode) {
                TunnelState.Mode.Direct -> SurgeOutboundMode.DIRECT
                TunnelState.Mode.Global -> SurgeOutboundMode.GLOBAL
                else -> SurgeOutboundMode.RULE
            })
            binding.mode = when (mode) {""")
s = s.replace("""    init {
        binding.self = this""", """    fun pushTraffic(uploadMBps: Float, downloadMBps: Float) {
        surge6.pushExternalTraffic(uploadMBps, downloadMBps)
    }

    fun setRealGroups(groups: List<Triple<String, String, Int>>) {
        surge6.setRealGroups(groups)
    }

    init {
        surge6.onToggle = { request(Request.ToggleStatus) }
        surge6.onOpenSettings = { request(Request.OpenSettings) }
        surge6.onOpenProfiles = { request(Request.OpenProfiles) }
        surge6.onOpenProxy = { request(Request.OpenProxy) }
        surge6.onOpenLogs = { request(Request.OpenLogs) }
        surge6.onModeSelected = { m ->
            pendingMode = when (m) {
                SurgeOutboundMode.DIRECT -> TunnelState.Mode.Direct
                SurgeOutboundMode.GLOBAL -> TunnelState.Mode.Global
                SurgeOutboundMode.RULE -> TunnelState.Mode.Rule
            }
            request(Request.SetMode)
        }
        surge6.start()
        binding.self = this""")
p.write_text(s)
assert "Surge6HomeController" in p.read_text()

# --- MainActivity.kt: SetMode + real groups + traffic rate ---
p = root / "app/src/main/java/com/github/kr328/clash/MainActivity.kt"
s = p.read_text()
s = s.replace("import com.github.kr328.clash.core.bridge.*",
"import com.github.kr328.clash.core.bridge.*\nimport com.github.kr328.clash.core.Clash\nimport com.github.kr328.clash.core.model.ProxySort")
s = s.replace("""                        MainDesign.Request.OpenAbout ->
                            design.showAbout(queryAppVersionName())""",
"""                        MainDesign.Request.OpenAbout ->
                            design.showAbout(queryAppVersionName())
                        MainDesign.Request.SetMode -> {
                            withClash {
                                val o = queryOverride(Clash.OverrideSlot.Session)
                                o.mode = design.pendingMode
                                patchOverride(Clash.OverrideSlot.Session, o)
                            }
                            design.fetch()
                        }""")
s = s.replace("""        setMode(state.mode)
        setHasProviders(providers.isNotEmpty())""",
"""        setMode(state.mode)
        setHasProviders(providers.isNotEmpty())

        if (clashRunning) {
            try {
                val groups = withClash {
                    queryProxyGroupNames(true).take(3).map { name ->
                        val g = queryProxyGroup(name, ProxySort.Default)
                        val delay = g.proxies.firstOrNull { it.name == g.now }?.delay ?: 0
                        Triple(name, g.now, delay)
                    }
                }
                setRealGroups(groups)
            } catch (e: Exception) {
                // keep placeholder groups until core is ready
            }
        }""")
s = s.replace("""    private suspend fun MainDesign.fetchTraffic() {
        withClash {
            setForwarded(queryTrafficTotal())
        }
    }""",
"""    private var lastTraffic: Long = -1L

    private suspend fun MainDesign.fetchTraffic() {
        val total = withClash { queryTrafficTotal() }
        setForwarded(total)
        if (lastTraffic >= 0L) {
            val up = ((total ushr 32) - (lastTraffic ushr 32)).coerceAtLeast(0L)
            val down = ((total and 0xFFFFFFFFL) - (lastTraffic and 0xFFFFFFFFL)).coerceAtLeast(0L)
            pushTraffic(up / 1048576f, down / 1048576f)
        }
        lastTraffic = total
    }""")
p.write_text(s)
assert "SetMode" in p.read_text() and "pushTraffic" in p.read_text()
print("patch applied to", root)

# --- gradlew wrapper: surface build errors as GitHub annotations ---
import os, shutil, stat
gw = root / "gradlew"
real = root / "gradlew.real"
if gw.exists() and not real.exists():
    shutil.copy(gw, real)
    gw.write_text(
        "#!/bin/sh\n"
        "set +e\n"
        "./gradlew.real \"$@\" > /tmp/gradle-build.log 2>&1\n"
        "code=$?\n"
        "cat /tmp/gradle-build.log\n"
        "if [ $code -ne 0 ]; then\n"
        "  python3 -c \"import pathlib; lines=pathlib.Path('/tmp/gradle-build.log').read_text(errors='ignore').splitlines(); hits=[l for l in lines if any(k in l for k in ('CMake Error','error:','FAILED','What went wrong','Caused by','e: '))]; tail=lines[-50:]; msg=' | '.join(hits[-15:]+['TAIL:']+tail); print('::error::'+msg.replace('%','%25')[:6000])\"\n"
        "fi\n"
        "exit $code\n"
    )
    gw.chmod(gw.stat().st_mode | stat.S_IEXEC)
    real.chmod(real.stat().st_mode | stat.S_IEXEC)
print("gradlew wrapper installed")

# --- CMakeLists: tolerate missing git submodule info in CI checkout ---
cm = root / "core/src/main/cpp/CMakeLists.txt"
cs = cm.read_text()
cs = cs.replace(
    'list(GET COMMIT_HASH 1 COMMIT_HASH)',
    'list(LENGTH COMMIT_HASH _ch_len)\nif(_ch_len GREATER 1)\n  list(GET COMMIT_HASH 1 COMMIT_HASH)\nelse()\n  set(COMMIT_HASH "0000000")\nendif()'
)
cs = cs.replace(
    'list(GET CURRENT_BRANCH 1 CURRENT_BRANCH)',
    'list(LENGTH CURRENT_BRANCH _cb_len)\nif(_cb_len GREATER 1)\n  list(GET CURRENT_BRANCH 1 CURRENT_BRANCH)\nelse()\n  set(CURRENT_BRANCH "ci")\nendif()'
)
cm.write_text(cs)
print("CMakeLists git-info guard applied")

# --- CMakeLists: replace fragile git-info block with fixed CI values ---
import re as _re
cm2 = root / "core/src/main/cpp/CMakeLists.txt"
cs2 = cm2.read_text()
cs2 = _re.sub(
    r"# 获取git hash.*?# 获取生成时间",
    'set(COMMIT_HASH "0000000")\nset(CURRENT_BRANCH "ci")\n\n# 获取生成时间',
    cs2, flags=_re.S,
)
cm2.write_text(cs2)
assert 'git submodule foreach' not in cm2.read_text()
print("CMakeLists git-info block replaced")

# --- core/build.gradle.kts: configureCMake also depends on Go build (Gemini diagnosis) ---
cg = root / "core/build.gradle.kts"
gs = cg.read_text()
gs = gs.replace(
    'if (name.startsWith("buildCMake$cmakeName[$abi]"))',
    'if (name.startsWith("buildCMake$cmakeName[$abi]") || name.startsWith("configureCMake$cmakeName[$abi]"))'
)
cg.write_text(gs)
assert "configureCMake$cmakeName" in cg.read_text()
print("configureCMake Go dependency added")
