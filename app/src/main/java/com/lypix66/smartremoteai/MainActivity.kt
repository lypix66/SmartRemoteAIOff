package com.lypix66.smartremoteai

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lypix66.smartremoteai.transport.Protocol
import com.lypix66.smartremoteai.ui.MainViewModel
import com.lypix66.smartremoteai.ui.screens.BluetoothScreen
import com.lypix66.smartremoteai.ui.screens.CompatibilityScreen
import com.lypix66.smartremoteai.ui.screens.DevicesScreen
import com.lypix66.smartremoteai.ui.screens.DiagnosticsScreen
import com.lypix66.smartremoteai.ui.screens.DiscoveryScreen
import com.lypix66.smartremoteai.ui.screens.OnboardingScreen
import com.lypix66.smartremoteai.ui.screens.PairingScreen
import com.lypix66.smartremoteai.ui.screens.RemoteScreen
import com.lypix66.smartremoteai.ui.screens.SettingsScreen
import com.lypix66.smartremoteai.ui.screens.SplashScreen
import com.lypix66.smartremoteai.ui.theme.LocalHaptics
import com.lypix66.smartremoteai.ui.theme.SmartRemoteTheme

class MainActivity : ComponentActivity() {
    private val main: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by main.settings.collectAsState()
            SmartRemoteTheme {
                CompositionLocalProvider(LocalHaptics provides settings.haptics) {
                    AppNavigation(main)
                }
            }
        }
    }

    // The TV drops idle sockets anyway: release the link in background, reconnect on return.
    override fun onStart() { super.onStart(); main.onForeground() }
    override fun onStop() { main.onBackground(); super.onStop() }
}

private object Routes {
    const val SPLASH = "splash"; const val ONBOARDING = "onboarding"; const val DISCOVERY = "discovery"
    const val PAIRING = "pairing?host={host}&name={name}&proto={proto}"; const val REMOTE = "remote"; const val DEVICES = "devices"
    const val SETTINGS = "settings"; const val DIAGNOSTICS = "diagnostics"; const val COMPAT = "compat"; const val BLUETOOTH = "bluetooth"
    fun pairing(host: String, name: String, proto: Protocol) = "pairing?host=${Uri.encode(host)}&name=${Uri.encode(name)}&proto=${proto.name}"
}

@androidx.compose.runtime.Composable
private fun AppNavigation(main: MainViewModel) {
    val nav = rememberNavController()
    val pair: (String, String, Protocol) -> Unit = { h, n, p -> nav.navigate(Routes.pairing(h, n, p)) }
    NavHost(nav, startDestination = Routes.SPLASH, enterTransition = { fadeIn() }, exitTransition = { fadeOut() }) {
        composable(Routes.SPLASH) {
            SplashScreen {
                val next = when {
                    !main.settings.value.onboardingDone -> Routes.ONBOARDING
                    main.hasDevices -> Routes.REMOTE
                    else -> Routes.DISCOVERY
                }
                nav.navigate(next) { popUpTo(Routes.SPLASH) { inclusive = true } }
            }
        }
        composable(Routes.ONBOARDING) {
            OnboardingScreen {
                main.completeOnboarding()
                nav.navigate(if (main.hasDevices) Routes.REMOTE else Routes.DISCOVERY) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
            }
        }
        composable(Routes.DISCOVERY) {
            DiscoveryScreen(
                onBack = if (nav.previousBackStackEntry != null) ({ nav.popBackStack() }) else null,
                onPair = pair,
                onOpenRemote = { nav.goToRemote() },
                onDiagnostics = { nav.navigate(Routes.DIAGNOSTICS) },
                onBluetooth = { nav.navigate(Routes.BLUETOOTH) },
            )
        }
        composable(Routes.BLUETOOTH) { BluetoothScreen(onBack = { nav.popBackStack() }, onConnected = { nav.goToRemote() }) }
        composable(
            Routes.PAIRING,
            arguments = listOf(navArgument("host") { type = NavType.StringType }, navArgument("name") { type = NavType.StringType; defaultValue = "" }, navArgument("proto") { type = NavType.StringType; defaultValue = "ANDROID_TV" }),
        ) {
            PairingScreen(onBack = { nav.popBackStack() }, onPaired = { nav.goToRemote() }, onDiagnostics = { nav.navigate(Routes.DIAGNOSTICS) })
        }
        composable(Routes.REMOTE) {
            RemoteScreen(
                onDevices = { nav.navigate(Routes.DEVICES) },
                onSettings = { nav.navigate(Routes.SETTINGS) },
                onDiagnostics = { nav.navigate(Routes.DIAGNOSTICS) },
                onRepair = pair,
            )
        }
        composable(Routes.DEVICES) {
            DevicesScreen(onBack = { nav.popBackStack() }, onAdd = { nav.navigate(Routes.DISCOVERY) }, onOpenRemote = { nav.goToRemote() }, onRepair = pair)
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { nav.popBackStack() }, onDiagnostics = { nav.navigate(Routes.DIAGNOSTICS) }, onCompatibility = { nav.navigate(Routes.COMPAT) })
        }
        composable(Routes.DIAGNOSTICS) { DiagnosticsScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.COMPAT) { CompatibilityScreen(onBack = { nav.popBackStack() }) }
    }
}

private fun NavHostController.goToRemote() = navigate(Routes.REMOTE) {
    popUpTo(graph.id) { inclusive = true }
    launchSingleTop = true
}
