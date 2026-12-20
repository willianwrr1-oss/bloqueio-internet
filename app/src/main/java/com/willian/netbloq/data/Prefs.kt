package com.willian.netbloq.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Estado e configurações do app, guardados em SharedPreferences e expostos como fluxos. */
object Prefs {
    private lateinit var sp: SharedPreferences

    val rules = MutableStateFlow<Map<String, AppRule>>(emptyMap())
    val mode = MutableStateFlow(FirewallMode.BLOCK_SELECTED)
    val theme = MutableStateFlow(ThemeMode.SYSTEM)
    val dynamicColor = MutableStateFlow(false)
    val showSystem = MutableStateFlow(false)
    val blockSystemInAllow = MutableStateFlow(false)
    val startOnBoot = MutableStateFlow(true)
    val notifCounters = MutableStateFlow(true)

    /** O usuário deixou o bloqueio ligado (usado para religar após reiniciar o celular). */
    val wanted = MutableStateFlow(false)

    // Túnel criptografado (WireGuard)
    val tunnelEnabled = MutableStateFlow(false)
    val tunnelConfig = MutableStateFlow<String?>(null)
    val tunnelScope = MutableStateFlow(TunnelScope.ALL)
    val tunnelApps = MutableStateFlow<Set<String>>(emptySet())

    // Atualização pelo GitHub Releases
    val updateFreq = MutableStateFlow(UpdateFreq.OPEN)
    val updateHour = MutableStateFlow(9)
    val updateMinute = MutableStateFlow(0)
    val updateLastCheck = MutableStateFlow(0L)
    val updateIgnored = MutableStateFlow(0L)
    val updateInfoJson = MutableStateFlow<String?>(null)

    val totalBlocked = MutableStateFlow(0L)
    val perApp = MutableStateFlow<Map<String, Long>>(emptyMap())

    fun init(ctx: Context) {
        if (::sp.isInitialized) return
        sp = ctx.applicationContext.getSharedPreferences("netbloq", Context.MODE_PRIVATE)
        rules.value = decodeRules(sp.getString("rules", null))
        mode.value = enumOr(sp.getString("mode", null), FirewallMode.BLOCK_SELECTED)
        theme.value = enumOr(sp.getString("theme", null), ThemeMode.SYSTEM)
        dynamicColor.value = sp.getBoolean("dynamic", false)
        showSystem.value = sp.getBoolean("show_system", false)
        blockSystemInAllow.value = sp.getBoolean("block_system_allow", false)
        startOnBoot.value = sp.getBoolean("boot", true)
        notifCounters.value = sp.getBoolean("notif_counters", true)
        wanted.value = sp.getBoolean("wanted", false)
        tunnelScope.value = enumOr(sp.getString("tunnel_scope", null), TunnelScope.ALL)
        tunnelApps.value = decodeSet(sp.getString("tunnel_apps", null))
        val cfg = sp.getString("tunnel_cfg", null)?.let { SecretStore.decrypt(it) }
        tunnelConfig.value = cfg
        tunnelEnabled.value = cfg != null && sp.getBoolean("tunnel_on", false)
        updateFreq.value = enumOr(sp.getString("upd_freq", null), UpdateFreq.OPEN)
        updateHour.value = sp.getInt("upd_hour", 9)
        updateMinute.value = sp.getInt("upd_min", 0)
        updateLastCheck.value = sp.getLong("upd_last", 0L)
        updateIgnored.value = sp.getLong("upd_ignored", 0L)
        updateInfoJson.value = sp.getString("upd_info", null)
        totalBlocked.value = sp.getLong("stats_total", 0L)
        perApp.value = decodeCounts(sp.getString("stats_app", null))
    }

    // ---------- Regras ----------

    fun setRule(pkg: String, rule: AppRule) {
        val m = LinkedHashMap(rules.value)
        if (rule.any) m[pkg] = rule else m.remove(pkg)
        saveRules(m)
    }

    fun setMany(pkgs: Collection<String>, rule: AppRule) {
        val m = LinkedHashMap(rules.value)
        for (p in pkgs) if (rule.any) m[p] = rule else m.remove(p)
        saveRules(m)
    }

    fun clearRules() = saveRules(emptyMap())

    private fun saveRules(m: Map<String, AppRule>) {
        rules.value = m
        sp.edit().putString("rules", encodeRules(m)).apply()
    }

    // ---------- Ajustes simples ----------

    fun setMode(v: FirewallMode) { mode.value = v; sp.edit().putString("mode", v.name).apply() }
    fun setTheme(v: ThemeMode) { theme.value = v; sp.edit().putString("theme", v.name).apply() }
    fun setDynamicColor(v: Boolean) { dynamicColor.value = v; sp.edit().putBoolean("dynamic", v).apply() }
    fun setShowSystem(v: Boolean) { showSystem.value = v; sp.edit().putBoolean("show_system", v).apply() }
    fun setBlockSystemInAllow(v: Boolean) { blockSystemInAllow.value = v; sp.edit().putBoolean("block_system_allow", v).apply() }
    fun setStartOnBoot(v: Boolean) { startOnBoot.value = v; sp.edit().putBoolean("boot", v).apply() }
    fun setNotifCounters(v: Boolean) { notifCounters.value = v; sp.edit().putBoolean("notif_counters", v).apply() }
    fun setWanted(v: Boolean) { wanted.value = v; sp.edit().putBoolean("wanted", v).apply() }

    // ---------- Atualização ----------

    fun setUpdateFreq(v: UpdateFreq) { updateFreq.value = v; sp.edit().putString("upd_freq", v.name).apply() }
    fun setUpdateTime(h: Int, m: Int) {
        updateHour.value = h
        updateMinute.value = m
        sp.edit().putInt("upd_hour", h).putInt("upd_min", m).apply()
    }
    fun setUpdateLastCheck(t: Long) { updateLastCheck.value = t; sp.edit().putLong("upd_last", t).apply() }
    fun setUpdateIgnored(code: Long) { updateIgnored.value = code; sp.edit().putLong("upd_ignored", code).apply() }
    fun setUpdateInfoJson(j: String?) {
        updateInfoJson.value = j
        sp.edit().putString("upd_info", j).apply()
    }

    // ---------- Túnel ----------

    fun setTunnelEnabled(v: Boolean) {
        val on = v && tunnelConfig.value != null
        tunnelEnabled.value = on
        sp.edit().putBoolean("tunnel_on", on).apply()
    }

    fun setTunnelScope(v: TunnelScope) {
        tunnelScope.value = v
        sp.edit().putString("tunnel_scope", v.name).apply()
    }

    fun toggleTunnelApp(pkg: String) {
        val s = HashSet(tunnelApps.value)
        if (!s.add(pkg)) s.remove(pkg)
        tunnelApps.value = s
        sp.edit().putString("tunnel_apps", encodeSet(s)).apply()
    }

    /** Guarda a configuração do túnel cifrada pelo Keystore do Android. Null apaga. */
    fun setTunnelConfig(text: String?) {
        tunnelConfig.value = text
        if (text == null) {
            tunnelEnabled.value = false
            sp.edit().remove("tunnel_cfg").putBoolean("tunnel_on", false).apply()
        } else {
            sp.edit().putString("tunnel_cfg", SecretStore.encrypt(text)).apply()
        }
    }

    // ---------- Estatísticas ----------

    fun addStats(total: Long, per: Map<String, Long>) {
        totalBlocked.value = totalBlocked.value + total
        val cur = HashMap(perApp.value)
        for ((k, v) in per) cur[k] = (cur[k] ?: 0L) + v
        perApp.value = cur
    }

    fun persistStats() {
        sp.edit()
            .putLong("stats_total", totalBlocked.value)
            .putString("stats_app", encodeCounts(perApp.value))
            .apply()
    }

    fun resetStats() {
        totalBlocked.value = 0L
        perApp.value = emptyMap()
        persistStats()
    }

    // ---------- Backup ----------

    fun exportJson(): String {
        val o = JSONObject()
        o.put("versao", 1)
        o.put("modo", mode.value.name)
        o.put("bloquearSistemaNaListaBranca", blockSystemInAllow.value)
        o.put("regras", JSONObject(encodeRules(rules.value)))
        return o.toString(2)
    }

    /** Devolve a quantidade de apps importados, ou -1 se o arquivo for inválido. */
    fun importJson(text: String): Int {
        return try {
            val o = JSONObject(text)
            val r = decodeRules(o.getJSONObject("regras").toString())
            setMode(enumOr(o.optString("modo"), FirewallMode.BLOCK_SELECTED))
            setBlockSystemInAllow(o.optBoolean("bloquearSistemaNaListaBranca", false))
            saveRules(r)
            r.size
        } catch (e: Exception) {
            -1
        }
    }

    // ---------- Codificação ----------

    private fun encodeRules(m: Map<String, AppRule>): String {
        val o = JSONObject()
        for ((k, v) in m) o.put(k, JSONArray().put(v.wifi).put(v.mobile))
        return o.toString()
    }

    private fun decodeRules(s: String?): Map<String, AppRule> {
        if (s.isNullOrBlank()) return emptyMap()
        return try {
            val o = JSONObject(s)
            val out = LinkedHashMap<String, AppRule>()
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                val a = o.getJSONArray(k)
                val r = AppRule(a.getBoolean(0), a.getBoolean(1))
                if (r.any) out[k] = r
            }
            out
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun encodeSet(s: Set<String>): String {
        val a = JSONArray()
        for (x in s) a.put(x)
        return a.toString()
    }

    private fun decodeSet(s: String?): Set<String> {
        if (s.isNullOrBlank()) return emptySet()
        return try {
            val a = JSONArray(s)
            val out = HashSet<String>()
            for (i in 0 until a.length()) out.add(a.getString(i))
            out
        } catch (e: Exception) {
            emptySet()
        }
    }

    private fun encodeCounts(m: Map<String, Long>): String {
        val o = JSONObject()
        for ((k, v) in m) o.put(k, v)
        return o.toString()
    }

    private fun decodeCounts(s: String?): Map<String, Long> {
        if (s.isNullOrBlank()) return emptyMap()
        return try {
            val o = JSONObject(s)
            val out = HashMap<String, Long>()
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                out[k] = o.getLong(k)
            }
            out
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        try {
            if (name.isNullOrBlank()) default else enumValueOf<T>(name)
        } catch (e: IllegalArgumentException) {
            default
        }
}
