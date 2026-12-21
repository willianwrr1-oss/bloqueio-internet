package com.willian.netbloq

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.willian.netbloq.data.Prefs
import com.willian.netbloq.data.ThemeMode
import com.willian.netbloq.ui.AppsScreen
import com.willian.netbloq.ui.HomeScreen
import com.willian.netbloq.ui.NetBloqTheme
import com.willian.netbloq.ui.SettingsScreen
import com.willian.netbloq.ui.TunnelScreen
import com.willian.netbloq.ui.UpdateBadge
import com.willian.netbloq.update.Updater
import com.willian.netbloq.vpn.Firewall
import com.willian.netbloq.vpn.Status

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Apaga o APK que sobrou de uma atualização anterior (instalada ou desistida).
        Updater.cleanup(this)
        setContent { NetBloqApp(this) }
    }

    override fun onResume() {
        super.onResume()
        // Busca programada: roda só quando o app está aberto ou volta ao primeiro plano.
        Updater.autoCheck()
    }
}

@Composable
private fun NetBloqApp(activity: ComponentActivity) {
    val themeMode by Prefs.theme.collectAsState()
    val dynamic by Prefs.dynamicColor.collectAsState()
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    // Barras do sistema acompanham o tema escolhido no app, não só o do sistema.
    DisposableEffect(dark) {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(
                Color.argb(0xE6, 0xFF, 0xFF, 0xFF),
                Color.argb(0x80, 0x1B, 0x1B, 0x1B)
            ) { dark }
        )
        onDispose { }
    }

    NetBloqTheme(dark = dark, dynamic = dynamic) {
        Root()
    }
}

@Composable
private fun Root() {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val updateBadge by Updater.showBadge.collectAsState(false)

    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val vpnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) Firewall.start(ctx)
    }

    val toggle: () -> Unit = {
        if (Status.running.value) {
            Firewall.stop(ctx)
        } else {
            val consent = VpnService.prepare(ctx)
            if (consent != null) vpnLauncher.launch(consent) else Firewall.start(ctx)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                val colors = NavigationBarItemDefaults.colors(
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                )
                NavigationBarItem(
                    selected = tab == 0, onClick = { tab = 0 }, colors = colors,
                    icon = { Icon(Icons.Filled.Security, contentDescription = null) },
                    label = { Text("Início") }
                )
                NavigationBarItem(
                    selected = tab == 1, onClick = { tab = 1 }, colors = colors,
                    icon = { Icon(Icons.Filled.Apps, contentDescription = null) },
                    label = { Text("Aplicativos") }
                )
                NavigationBarItem(
                    selected = tab == 2, onClick = { tab = 2 }, colors = colors,
                    icon = { Icon(Icons.Filled.VpnLock, contentDescription = null) },
                    label = { Text("Túnel") }
                )
                NavigationBarItem(
                    selected = tab == 3, onClick = { tab = 3 }, colors = colors,
                    icon = {
                        Box {
                            Icon(Icons.Filled.Settings, contentDescription = null)
                            if (updateBadge) {
                                UpdateBadge(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 10.dp, y = (-10).dp),
                                    size = 12.dp
                                )
                            }
                        }
                    },
                    label = { Text("Ajustes") }
                )
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad)) {
            when (tab) {
                0 -> HomeScreen(onToggle = toggle, onOpenApps = { tab = 1 })
                1 -> AppsScreen()
                2 -> TunnelScreen()
                else -> SettingsScreen()
            }
        }
    }
}
