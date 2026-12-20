package com.willian.netbloq.data

/** Como a lista de apps é interpretada. */
enum class FirewallMode {
    /** Apps marcados ficam sem internet; o resto segue normal. */
    BLOCK_SELECTED,

    /** Só os apps marcados têm internet; todo o resto fica bloqueado. */
    ALLOW_SELECTED
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class NetType { WIFI, MOBILE, NONE }

/** Quando o app procura versão nova no GitHub. */
enum class UpdateFreq { MANUAL, OPEN, DAILY, WEEKLY }

/** Quais apps passam pelo túnel criptografado. */
enum class TunnelScope { ALL, SELECTED }

/**
 * Marcação de um app, separada por tipo de rede.
 * No modo "bloquear marcados", true = bloqueado nessa rede.
 * No modo "liberar só marcados", true = liberado nessa rede.
 */
data class AppRule(val wifi: Boolean, val mobile: Boolean) {
    val any: Boolean get() = wifi || mobile
}

data class AppEntry(val pkg: String, val label: String, val isSystem: Boolean)
