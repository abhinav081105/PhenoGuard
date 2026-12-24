package com.phenoguard.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.core.app.ActivityCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.entity.SharedReportEntity
import com.phenoguard.app.data.local.onboarding.OnboardingPrefs
import com.phenoguard.app.data.local.onboarding.OnboardingState
import com.phenoguard.app.data.local.onboarding.UserRole
import com.phenoguard.app.data.transfer.UsageReportTransfer
import com.phenoguard.app.ui.child.ChildDashboardScreen
import com.phenoguard.app.ui.components.FloatingNavBar
import com.phenoguard.app.ui.components.NavTabData
import com.phenoguard.app.ui.onboarding.OnboardingSurveyScreen
import com.phenoguard.app.ui.screens.ActivityHubScreen
import com.phenoguard.app.ui.screens.AlertHistoryScreen
import com.phenoguard.app.ui.screens.ChildModeScreen
import com.phenoguard.app.ui.screens.DashboardScreen
import com.phenoguard.app.ui.screens.FamilyScreen
import com.phenoguard.app.ui.screens.GuardPhase
import com.phenoguard.app.ui.screens.GuardianViewModel
import com.phenoguard.app.ui.screens.PinLockScreen
import com.phenoguard.app.ui.screens.ProfileSetupScreen
import com.phenoguard.app.ui.screens.SettingsScreen
import com.phenoguard.app.ui.theme.PhenoColors
import com.phenoguard.app.ui.theme.PhenoGuardTheme
import com.phenoguard.app.ui.theme.SpaceBlack
import com.phenoguard.app.ui.theme.ThemeMode
import com.phenoguard.app.ui.theme.ThemePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.phenoguard.app.data.local.pairing.PairingManager
import com.phenoguard.app.data.local.pairing.PairingRole
import com.phenoguard.app.remote.cloud.CloudChildService

class MainActivity : ComponentActivity() {

    private val importScope = CoroutineScope(Dispatchers.IO)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShareIntent(intent)
        requestNotificationPermission()
        startCloud()
        setContent {
            val themeMode by ThemePreferences.get(this).mode.collectAsStateWithLifecycle()
            val accentChoice by ThemePreferences.get(this).accent.collectAsStateWithLifecycle()
            val textScale by ThemePreferences.get(this).textScale.collectAsStateWithLifecycle()
            val dark = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            PhenoGuardTheme(mode = themeMode, accentChoice = accentChoice, textScale = textScale) {
                SystemBars(dark = dark)
                PhenoGuardNavHost()
            }
        }
    }

    private fun startCloud() {
        Thread({
            runCatching {
                val snap = PairingManager.get(this).snapshot()
                if (snap.paired) {
                    when (snap.role) {
                        PairingRole.CHILD -> CloudChildService.start(this)
                        PairingRole.PARENT -> com.phenoguard.app.remote.cloud.ParentAlertService.start(this)
                        PairingRole.NONE -> Unit
                    }
                }
            }
        }, "pheno-start-cloud").apply { isDaemon = true }.start()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)?.trim() ?: return
        android.util.Log.d("PhenoShare", "received ${text.length} chars, report=${UsageReportTransfer.isReportJson(text)}")
        if (!UsageReportTransfer.isReportJson(text)) return
        val detail = UsageReportTransfer.parseReportJson(text)
        if (detail == null) {
            android.util.Log.w("PhenoShare", "report JSON could not be parsed")
            return
        }
        importScope.launch {
            AppDatabase.getInstance(this@MainActivity).sharedReportDao().insert(
                SharedReportEntity(
                    deviceName = detail.deviceName,
                    generatedAt = detail.generatedAt,
                    jsonContent = text,
                    deviceId = detail.deviceId,
                    familyCode = detail.familyCode
                )
            )
        }
        Toast.makeText(this, "Report imported from ${detail.deviceName}", Toast.LENGTH_LONG).show()
    }
}

private sealed interface Screen {
    object Dashboard : Screen
    object Activity : Screen
    object Alerts : Screen
    object Family : Screen
}

@Composable
private fun SystemBars(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val barColor = PhenoColors.canvas
    val window = (view.context as? Activity)?.window ?: return

    SideEffect {
        @Suppress("DEPRECATION")
        window.statusBarColor = barColor.toArgb()
        @Suppress("DEPRECATION")
        window.navigationBarColor = barColor.toArgb()
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

@Composable
private fun PhenoGuardNavHost() {
    val app = LocalContext.current.applicationContext
    val prefs = remember { OnboardingPrefs.get(app) }
    val onboarding by prefs.onboardingState.collectAsStateWithLifecycle(initialValue = null)

    when (val state = onboarding) {
        null -> Box(
            Modifier
                .fillMaxSize()
                .background(PhenoColors.Void)
        )
        is OnboardingState.NotDone -> OnboardingSurveyScreen()
        is OnboardingState.Done -> when (state.role) {
            UserRole.CHILD -> ChildDashboardScreen()
            UserRole.PARENT_PAIRED, UserRole.PARENT_SINGLE_DEVICE -> GuardianGate()
        }
    }
}

@Composable
private fun GuardianGate() {
    val guardian: GuardianViewModel = viewModel()
    val g by guardian.ui.collectAsState()

    when (g.phase) {
        GuardPhase.Onboarding -> ProfileSetupScreen(onSubmit = guardian::onboard)
        GuardPhase.Locked -> PinLockScreen(
            name = g.name,
            expired = false,
            onSubmit = guardian::unlock,
            onLockRemaining = guardian::pinLockRemaining
        )
        GuardPhase.Expired -> PinLockScreen(
            name = g.name,
            expired = true,
            onSubmit = guardian::unlockAfterExpiry,
            onLockRemaining = guardian::pinLockRemaining
        )
        GuardPhase.Child -> ChildModeScreen(
            name = g.name,
            onExpired = guardian::onChildExpired
        )
        GuardPhase.Ready -> MainScaffold()
    }
}

@Composable
private fun MainScaffold() {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val animationsEnabled by ThemePreferences.get(appContext).animationsEnabled.collectAsStateWithLifecycle()
    val alerts by remember {
        AppDatabase.getInstance(appContext).alertDao().all()
    }.collectAsState(initial = emptyList())
    val urgentAlertCount = remember(alerts) {
        alerts.count { it.severity.uppercase() in setOf("URGENT", "CRITICAL", "NEEDS_ACTION", "WARNING", "RISKY", "HIGH") }
    }

    val tabs = listOf(
        NavTabData("Home", Icons.Filled.Home),
        NavTabData("Activity", Icons.Filled.Insights),
        NavTabData("Alerts", Icons.Filled.Notifications, badgeCount = urgentAlertCount),
        NavTabData("Family", Icons.Filled.Group)
    )
    val screens = listOf<Screen>(Screen.Dashboard, Screen.Activity, Screen.Alerts, Screen.Family)
    val activity = context as? Activity
    val openAlerts = remember { activity?.intent?.getBooleanExtra("open_alerts", false) == true }
    var selectedIndex by remember { mutableIntStateOf(if (openAlerts) 2 else 0) }
    var showSettings by remember { mutableStateOf(false) }
    val currentScreen = screens[selectedIndex]
    val haptic = LocalHapticFeedback.current

    if (showSettings) {
        BackHandler(enabled = true) { showSettings = false }
        SettingsScreen(onClose = { showSettings = false })
        return
    }

    Scaffold(
        containerColor = SpaceBlack,
        bottomBar = {
            FloatingNavBar(
                tabs = tabs,
                selectedIndex = selectedIndex,
                onSelected = {
                    if (it != selectedIndex) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    selectedIndex = it
                }
            )
        }
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SpaceBlack)
        ) {
            AnimatedContent(
                targetState = currentScreen,
                transitionSpec = {
                    if (animationsEnabled) {
                        (fadeIn(tween(240)) + slideInHorizontally(tween(300)) { it / 4 })
                            .togetherWith(fadeOut(tween(180)) + slideOutHorizontally(tween(300)) { -it / 4 })
                    } else fadeIn(tween(0)).togetherWith(fadeOut(tween(0)))
                },
                label = "navScreen"
            ) { screen ->
                when (screen) {
                    Screen.Dashboard -> DashboardScreen(
                        onOpenSettings = { showSettings = true },
                        onOpenFamily = { selectedIndex = 3 }
                    )
                    Screen.Activity -> ActivityHubScreen()
                    Screen.Alerts -> AlertHistoryScreen(onBack = { selectedIndex = 0 })
                    Screen.Family -> FamilyScreen(onOpenSettings = { showSettings = true })
                }
            }
        }
    }
}
