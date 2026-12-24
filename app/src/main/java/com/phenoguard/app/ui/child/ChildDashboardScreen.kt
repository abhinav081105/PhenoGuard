package com.phenoguard.app.ui.child

import android.Manifest
import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.phenoguard.app.admin.DeviceAdminHelper
import com.phenoguard.app.data.collector.UsageStatsHelper
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.entity.UsageRecordEntity
import com.phenoguard.app.data.local.pairing.PairingManager
import com.phenoguard.app.data.local.settings.GuardianSettings
import com.phenoguard.app.data.local.settings.LocationSharing
import com.phenoguard.app.data.local.settings.WellbeingSettings
import com.phenoguard.app.domain.report.DayPoint
import com.phenoguard.app.domain.report.WeeklyReport
import com.phenoguard.app.domain.rewards.RewardEngine
import com.phenoguard.app.domain.rewards.RewardState
import com.phenoguard.app.remote.cloud.CloudChildService
import com.phenoguard.app.ui.theme.PhenoType
import com.phenoguard.app.ui.theme.PodColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ── Model ────────────────────────────────────────────────────────────────────

data class ChildAppUsage(
    val label: String,
    val minutes: Int
)

data class ChildPodUiState(
    val sessionActive: Boolean = false,
    val sessionMinutesLeft: Int = 0,
    val sessionMinutesTotal: Int = 0,
    val dailyLimitMinutes: Int = 180,
    val usedMinutes: Int = 0,
    val hasUsageAccess: Boolean = false,
    val reward: RewardState = RewardState(),
    val topApps: List<ChildAppUsage> = emptyList(),
    val weekly: List<DayPoint> = emptyList(),
    val weekAverageMinutes: Int = 0,
    val bestDay: DayPoint? = null,
    val paired: Boolean = false,
    val joinVerifier: String? = null,
    val locationSharing: Boolean = false,
    val hasLocationPermission: Boolean = false,
    val hasCameraPermission: Boolean = false,
    val notice: String? = null,
    val message: String = ""
) {
    val heroMinutes: Int
        get() = if (sessionActive) sessionMinutesLeft
        else (dailyLimitMinutes - usedMinutes).coerceAtLeast(0)

    val heroTotal: Int
        get() = if (sessionActive) sessionMinutesTotal.coerceAtLeast(1)
        else dailyLimitMinutes.coerceAtLeast(1)
}

class ChildPodViewModel(app: Application) : AndroidViewModel(app) {

    private val _ui = MutableStateFlow(ChildPodUiState())
    val ui: StateFlow<ChildPodUiState> = _ui.asStateFlow()

    private val pairing = PairingManager.get(app)

    init {
        viewModelScope.launch {
            while (true) {
                refresh()
                delay(15_000)
            }
        }
    }

    private suspend fun refresh() {
        val app = getApplication<Application>()
        val limit = WellbeingSettings.dailyGoalMinutes(app).coerceAtLeast(1)
        val sessionActive = GuardianSettings.childModeActive(app)
        val sessionLeftMin = if (sessionActive) {
            (GuardianSettings.childRemainingMillis(app) / 60_000L).toInt().coerceAtLeast(0)
        } else 0
        val sessionTotal = GuardianSettings.childDurationMinutes(app)

        val stats = UsageStatsHelper(app)
        val hasAccess = runCatching { stats.hasUsageStatsPermission() }.getOrDefault(false)
        val start = stats.startOfToday()
        val now = System.currentTimeMillis()

        val used = if (hasAccess) {
            runCatching { stats.queryTotalScreenTimeMinutes(start, now) }.getOrDefault(0)
        } else 0

        val topApps = if (hasAccess) {
            runCatching {
                stats.topApps(start, now, 6).map { agg ->
                    ChildAppUsage(
                        label = stats.appLabel(agg.packageName),
                        minutes = (agg.totalTimeForegroundMillis / 60_000L).toInt()
                    )
                }.filter { it.minutes > 0 }
            }.getOrDefault(emptyList())
        } else emptyList()

        val records: List<UsageRecordEntity> = runCatching {
            AppDatabase.getInstance(app).usageMetricsDao().getRecentRecords()
        }.getOrDefault(emptyList())

        val weekly = WeeklyReport.build(records, days = 7)
        val reward = RewardEngine.compute(records, limit)

        _ui.update {
            it.copy(
                sessionActive = sessionActive,
                sessionMinutesLeft = sessionLeftMin,
                sessionMinutesTotal = sessionTotal,
                dailyLimitMinutes = limit,
                usedMinutes = used,
                hasUsageAccess = hasAccess,
                reward = reward,
                topApps = topApps,
                weekly = weekly,
                weekAverageMinutes = if (weekly.isEmpty()) 0
                else weekly.sumOf { p -> p.minutes } / weekly.size,
                bestDay = weekly.filter { p -> p.hasRecord }.maxByOrNull { p -> p.minutes },
                paired = pairing.snapshot().paired,
                joinVerifier = pairing.snapshot().joinVerifier,
                locationSharing = LocationSharing.enabled(app),
                hasLocationPermission = LocationSharing.hasPermission(app),
                hasCameraPermission = androidx.core.content.ContextCompat.checkSelfPermission(
                    app, android.Manifest.permission.CAMERA
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED,
                message = RewardEngine.timeMessage(
                    if (sessionActive) sessionLeftMin else (limit - used)
                )
            )
        }
    }

    /**
     * Child tapped "I'm done for now".
     *
     * Never edits a limit, never ends a parent's session and never unlocks
     * anything — the only privileged option offered is the stricter one.
     */
    fun markDone() {
        _ui.update { it.copy(notice = "Nice work. You can put the phone down whenever you like.") }
    }

    fun lockEarly(): Boolean {
        val locked = DeviceAdminHelper.lockNow(getApplication())
        _ui.update {
            it.copy(
                notice = if (locked) {
                    "Phone locked. Ask a parent to unlock it."
                } else {
                    "Ask a parent to lock the phone — device admin is not set up yet."
                }
            )
        }
        return locked
    }

    /** Called after the OS permission result (or immediately if already granted). */
    fun setLocationSharing(enabled: Boolean) {
        val app = getApplication<Application>()
        LocationSharing.setEnabled(app, enabled)
        runCatching { CloudChildService.start(app) }
        if (!enabled) {
            runCatching {
                com.phenoguard.app.remote.cloud.CloudFamily.clearChildLocation(app)
            }
        }
        _ui.update {
            it.copy(
                locationSharing = enabled,
                hasLocationPermission = LocationSharing.hasPermission(app),
                notice = if (enabled) {
                    "Location sharing is on. You can switch it off any time."
                } else {
                    "Location sharing is off. Your parent can no longer see where you are."
                }
            )
        }
    }

    fun onCameraPermissionResult(granted: Boolean) {
        _ui.update {
            it.copy(
                hasCameraPermission = granted,
                notice = if (granted) {
                    "Posture check enabled. PhenoGuard may sample one front-camera frame in memory (no photo saved) during eligible screen use."
                } else {
                    "Camera permission not granted. Posture check stays off."
                }
            )
        }
    }

    // ── Pairing (kept on the child screen: it is the only way to connect) ────

    fun joinWithCode(code: String): Boolean {
        val verifier = pairing.joinWithCode(code)
        if (verifier == null) {
            _ui.update { it.copy(notice = "Codes are 8 characters, like K7QM-3XPD.") }
            return false
        }
        _ui.update { it.copy(notice = "Verifier: $verifier — read it back to your parent.") }
        return true
    }

    fun completeJoining() {
        val ok = pairing.completeJoining()
        if (ok) runCatching { CloudChildService.start(getApplication()) }
        _ui.update {
            it.copy(
                paired = ok,
                joinVerifier = if (ok) null else it.joinVerifier,
                notice = if (ok) "Connected to your parent." else "Ask your parent to confirm the verifier first."
            )
        }
    }

    fun cancelJoining() {
        pairing.cancelJoining()
        _ui.update { it.copy(notice = null) }
    }
}

// ── Screen ───────────────────────────────────────────────────────────────────

private enum class PodTab(val label: String) { Today("Today"), Insights("Insights") }

@Composable
fun ChildDashboardScreen(vm: ChildPodViewModel = viewModel()) {
    val state by vm.ui.collectAsStateWithLifecycle()
    val today by com.phenoguard.app.data.local.time.DayChangeMonitor.today
        .collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf(PodTab.Today) }
    var showDone by remember { mutableStateOf(false) }
    var showJoin by remember { mutableStateOf(false) }

    var showLocationDisclosure by remember { mutableStateOf(false) }
    var showCameraDisclosure by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) vm.setLocationSharing(true)
        else vm.setLocationSharing(false)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        vm.onCameraPermissionResult(granted)
    }

    // A child device has no navigation surface: back does nothing at all.
    BackHandler { }

    Column(
        Modifier
            .fillMaxSize()
            .background(PodColors.canvas)
    ) {
        // Header
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 20.dp, top = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Pod", style = PhenoType.Title, color = PodColors.textPrimary)
                Text(
                    java.time.format.DateTimeFormatter
                        .ofPattern("EEEE d MMMM", Locale.getDefault())
                        .format(today),
                    style = PhenoType.Caption,
                    color = PodColors.textTertiary
                )
            }
            ConnectionChip(paired = state.paired, onClick = { if (!state.paired) showJoin = true })
        }

        Spacer(Modifier.height(16.dp))

        PodTabSwitch(selected = tab, onSelect = { tab = it })

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(18.dp))
            when (tab) {
                PodTab.Today -> TodayTab(
                    state = state,
                    onDone = { showDone = true },
                    onToggleLocation = { wanted ->
                        if (wanted && !state.hasLocationPermission) {
                            showLocationDisclosure = true
                        } else {
                            vm.setLocationSharing(wanted)
                        }
                    },
                    onConnect = { showJoin = true },
                    onConfirmJoin = { vm.completeJoining() },
                    onEnablePosture = { showCameraDisclosure = true }
                )

                PodTab.Insights -> InsightsTab(state = state)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showDone) {
        AlertDialog(
            onDismissRequest = { showDone = false },
            title = { Text("Finish up?") },
            text = {
                Text(
                    "Putting the phone down doesn't unlock more time — it just helps you stop. " +
                        "You can also lock the phone now and ask a parent when you need it again."
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.markDone(); showDone = false }) { Text("I'll put it down") }
            },
            dismissButton = {
                TextButton(onClick = { vm.lockEarly(); showDone = false }) { Text("Lock phone") }
            }
        )
    }

    if (showJoin) {
        JoinDialog(
            onDismiss = { showJoin = false },
            onJoin = { code -> if (vm.joinWithCode(code)) showJoin = false }
        )
    }

    if (showLocationDisclosure) {
        AlertDialog(
            onDismissRequest = { showLocationDisclosure = false },
            title = { Text("Location sharing disclosure") },
            text = {
                Text(
                    "If you turn this on, PhenoGuard will share this device's location with your paired parent/guardian for safety check-ins. " +
                    "Location is shared only while sharing is enabled and you can turn it off any time in Pod. " +
                    "PhenoGuard does not sell location data."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLocationDisclosure = false
                    permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { showLocationDisclosure = false }) { Text("Not now") }
            }
        )
    }

    if (showCameraDisclosure) {
        AlertDialog(
            onDismissRequest = { showCameraDisclosure = false },
            title = { Text("Camera posture check disclosure") },
            text = {
                Text(
                    "PhenoGuard can use the front camera for an optional on-device posture check while the screen is on and a selected app is in use. " +
                    "A single frame is analyzed in memory to estimate posture/face distance only. No photos or videos are saved, stored, or uploaded."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showCameraDisclosure = false
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { showCameraDisclosure = false }) { Text("Not now") }
            }
        )
    }
}

// ── Today ────────────────────────────────────────────────────────────────────

@Composable
private fun TodayTab(
    state: ChildPodUiState,
    onDone: () -> Unit,
    onToggleLocation: (Boolean) -> Unit,
    onConnect: () -> Unit,
    onConfirmJoin: () -> Unit,
    onEnablePosture: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        TimeHero(
            remainingMin = state.heroMinutes,
            totalMin = state.heroTotal,
            isSession = state.sessionActive
        )

        Spacer(Modifier.height(18.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.weight(1f)) {
                PodStatCard(
                    label = "TODAY",
                    value = if (state.hasUsageAccess) "${state.usedMinutes}m" else "—",
                    detail = if (state.hasUsageAccess) "of ${state.dailyLimitMinutes}m" else "no access",
                    accent = PodColors.accent,
                    progress = RewardEngine.goalFraction(state.usedMinutes, state.dailyLimitMinutes)
                )
            }
            Box(Modifier.weight(1f)) {
                PodStatCard(
                    label = "STREAK",
                    value = if (state.reward.streakDays == 1) "1 day" else "${state.reward.streakDays} days",
                    detail = "level ${state.reward.level}",
                    accent = PodColors.sand,
                    progress = state.reward.levelProgress
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        PodPanel {
            Text("TODAY'S APPS", style = PhenoType.SectionLabel, color = PodColors.textTertiary)
            Spacer(Modifier.height(10.dp))
            if (state.topApps.isEmpty()) {
                Text(
                    if (state.hasUsageAccess) "Nothing recorded yet today."
                    else "Allow usage access to see your app time.",
                    style = PhenoType.Caption,
                    color = PodColors.textSecondary
                )
            } else {
                state.topApps.take(3).forEach { app ->
                    AppRow(app = app, maxMinutes = state.topApps.first().minutes)
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    "See all in Insights",
                    style = PhenoType.Caption.copy(fontSize = 11.sp),
                    color = PodColors.textTertiary
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        LocationCard(
            enabled = state.locationSharing,
            hasPermission = state.hasLocationPermission,
            paired = state.paired,
            onToggle = onToggleLocation
        )

        Spacer(Modifier.height(14.dp))

        PostureCard(
            hasPermission = state.hasCameraPermission,
            onEnable = onEnablePosture
        )

        if (!state.paired && state.joinVerifier != null) {
            Spacer(Modifier.height(14.dp))
            PodPanel {
                Text(
                    "Waiting for your parent",
                    style = PhenoType.Body.copy(fontWeight = FontWeight.Medium),
                    color = PodColors.textPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Read this verifier to your parent:",
                    style = PhenoType.Caption,
                    color = PodColors.textSecondary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    state.joinVerifier,
                    style = PhenoType.Title.copy(letterSpacing = 6.sp),
                    color = PodColors.accent
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Parent: Settings > Pair a device > Confirm verifier. " +
                        "When they are done, tap the button.",
                    style = PhenoType.Caption.copy(fontSize = 11.sp),
                    color = PodColors.textTertiary
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onConfirmJoin) {
                    Text("Parent confirmed it", style = PhenoType.Caption, color = PodColors.accent)
                }
            }
        }

        if (!state.paired) {
            Spacer(Modifier.height(14.dp))
            PodPanel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Not connected to a parent yet",
                            style = PhenoType.Body.copy(fontWeight = FontWeight.Medium),
                            color = PodColors.textPrimary
                        )
                        Text(
                            "Ask your parent for the 8-character code.",
                            style = PhenoType.Caption,
                            color = PodColors.textSecondary
                        )
                    }
                    TextButton(onClick = onConnect) {
                        Text("Enter code", style = PhenoType.Caption, color = PodColors.accent)
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Text(
            state.notice ?: state.message,
            style = PhenoType.Body,
            color = PodColors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(16.dp))

        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(PodColors.surface)
                .border(1.dp, PodColors.border, RoundedCornerShape(14.dp))
                .clickable { onDone() }
                .padding(vertical = 15.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "I'm done for now",
                style = PhenoType.Body.copy(fontWeight = FontWeight.Medium),
                color = PodColors.textPrimary
            )
        }

        Spacer(Modifier.height(10.dp))
        Text(
            "Limits are set by your parent and can't be changed here.",
            style = PhenoType.Caption.copy(fontSize = 11.sp),
            color = PodColors.textTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// ── Insights ─────────────────────────────────────────────────────────────────

@Composable
private fun InsightsTab(state: ChildPodUiState) {
    Column {
        PodPanel {
            Text("LAST 7 DAYS", style = PhenoType.SectionLabel, color = PodColors.textTertiary)
            Spacer(Modifier.height(4.dp))
            Text(
                if (state.weekAverageMinutes > 0) {
                    "About ${state.weekAverageMinutes} minutes a day"
                } else {
                    "No daily records yet — the app saves them automatically."
                },
                style = PhenoType.Caption,
                color = PodColors.textSecondary
            )
            Spacer(Modifier.height(14.dp))
            MiniWeekChart(
                points = state.weekly,
                goalMinutes = state.dailyLimitMinutes
            )
        }

        Spacer(Modifier.height(14.dp))

        PodPanel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("APP TIME TODAY", style = PhenoType.SectionLabel, color = PodColors.textTertiary)
                Spacer(Modifier.weight(1f))
                Text(
                    if (state.hasUsageAccess) "${state.usedMinutes}m total" else "no access",
                    style = PhenoType.Caption,
                    color = PodColors.textSecondary
                )
            }
            Spacer(Modifier.height(10.dp))
            if (state.topApps.isEmpty()) {
                Text(
                    "Nothing recorded yet today.",
                    style = PhenoType.Caption,
                    color = PodColors.textSecondary
                )
            } else {
                val max = state.topApps.maxOf { it.minutes }.coerceAtLeast(1)
                state.topApps.forEach { app ->
                    AppRow(app = app, maxMinutes = max)
                    Spacer(Modifier.height(9.dp))
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        PodPanel {
            Text("PROGRESS", style = PhenoType.SectionLabel, color = PodColors.textTertiary)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Level ${state.reward.level}",
                        style = PhenoType.Body.copy(fontWeight = FontWeight.SemiBold),
                        color = PodColors.textPrimary
                    )
                    Text(
                        "${state.reward.points} points · ${state.reward.pointsToNextLevel} to next level",
                        style = PhenoType.Caption,
                        color = PodColors.textSecondary
                    )
                }
                Text(
                    "${state.reward.streakDays}d streak",
                    style = PhenoType.Caption,
                    color = PodColors.sand
                )
            }
            Spacer(Modifier.height(10.dp))
            ProgressTrack(
                fraction = state.reward.levelProgress,
                color = PodColors.sand
            )
            Spacer(Modifier.height(14.dp))
            state.bestDay?.takeIf { best -> best.minutes > 0 }?.let { best ->
                Text(
                    "Best day this week: ${best.dayLabel} · ${best.minutes}m",
                    style = PhenoType.Caption,
                    color = PodColors.textSecondary
                )
            }
        }
    }
}

// ── Building blocks ──────────────────────────────────────────────────────────

@Composable
private fun PodTabSwitch(selected: PodTab, onSelect: (PodTab) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(PodColors.surfaceAlt)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        PodTab.entries.forEach { entry ->
            val active = entry == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (active) PodColors.surface else Color.Transparent)
                    .clickable { onSelect(entry) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    entry.label,
                    style = PhenoType.Caption.copy(
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (active) PodColors.textPrimary else PodColors.textSecondary
                )
            }
        }
    }
}

@Composable
private fun ConnectionChip(paired: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (paired) PodColors.accentSoft else PodColors.surfaceAlt)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            if (paired) "Connected" else "Connect",
            style = PhenoType.Caption.copy(fontSize = 11.sp),
            color = if (paired) PodColors.accent else PodColors.textSecondary
        )
    }
}

@Composable
private fun PodPanel(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(PodColors.surface)
            .border(1.dp, PodColors.border, RoundedCornerShape(16.dp))
            .padding(15.dp)
    ) {
        content()
    }
}

@Composable
private fun LocationCard(
    enabled: Boolean,
    hasPermission: Boolean,
    paired: Boolean,
    onToggle: (Boolean) -> Unit
) {
    PodPanel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Share my location",
                    style = PhenoType.Body.copy(fontWeight = FontWeight.Medium),
                    color = PodColors.textPrimary
                )
                Text(
                    when {
                        !paired -> "Connect to a parent first."
                        enabled && hasPermission -> "On — your parent can see where you are."
                        else -> "Off — your parent cannot see your location."
                    },
                    style = PhenoType.Caption,
                    color = PodColors.textSecondary
                )
            }
            Spacer(Modifier.width(10.dp))
            SwitchChip(
                checked = enabled && hasPermission,
                enabled = paired,
                onCheckedChange = onToggle
            )
        }
        if (enabled && hasPermission) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Sharing stops the moment you switch it off.",
                style = PhenoType.Caption.copy(fontSize = 11.sp),
                color = PodColors.textTertiary
            )
        }
    }
}

@Composable
private fun SwitchChip(checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled -> PodColors.surfaceAlt
            checked -> PodColors.accent
            else -> PodColors.surfaceAlt
        },
        animationSpec = tween(180),
        label = "switchTrack"
    )
    Box(
        Modifier
            .size(width = 46.dp, height = 26.dp)
            .clip(CircleShape)
            .background(trackColor)
            .clickable(enabled = enabled) { onCheckedChange(!checked) },
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(
            Modifier
                .padding(horizontal = 3.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(if (enabled) PodColors.canvas else PodColors.textTertiary)
        )
    }
}

@Composable
private fun AppRow(app: ChildAppUsage, maxMinutes: Int) {
    val fraction = (app.minutes.toFloat() / maxMinutes.coerceAtLeast(1)).coerceIn(0.03f, 1f)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                app.label,
                style = PhenoType.Caption,
                color = PodColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                "${app.minutes}m",
                style = PhenoType.Numeric.copy(fontSize = 12.sp),
                color = PodColors.textSecondary
            )
        }
        Spacer(Modifier.height(5.dp))
        ProgressTrack(fraction = fraction, color = PodColors.accent)
    }
}

@Composable
private fun ProgressTrack(fraction: Float, color: Color) {
    val shown by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = tween(500),
        label = "track"
    )
    Box(
        Modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(CircleShape)
            .background(PodColors.surfaceAlt)
    ) {
        Box(
            Modifier
                .fillMaxWidth(shown)
                .height(3.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}

@Composable
private fun MiniWeekChart(points: List<DayPoint>, goalMinutes: Int) {
    if (points.isEmpty()) return
    val maxMinutes = maxOf(points.maxOf { it.minutes }, goalMinutes).coerceAtLeast(1)
    Row(
        Modifier.fillMaxWidth().height(88.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        points.forEach { point ->
            val height = ((point.minutes.toFloat() / maxMinutes) * 0.9f).coerceIn(0.06f, 0.94f)
            val barColor = when {
                !point.hasRecord || point.minutes == 0 -> PodColors.surfaceAlt
                point.minutes > goalMinutes -> PodColors.calm
                else -> PodColors.accent
            }
            Column(
                Modifier.weight(1f).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(height)
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                        .background(barColor)
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    point.dayLabel,
                    style = PhenoType.Caption.copy(fontSize = 9.sp),
                    color = PodColors.textTertiary
                )
            }
        }
    }
}



@Composable
private fun PostureCard(
    hasPermission: Boolean,
    onEnable: () -> Unit
) {
    PodPanel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Posture check (optional)", style = PhenoType.Body.copy(fontWeight = FontWeight.Medium), color = PodColors.textPrimary)
                Text(
                    if (hasPermission)
                        "Camera permission granted. PhenoGuard may sample one front-camera frame in memory during eligible use to estimate posture. No photo is saved."
                    else
                        "Off. If enabled, PhenoGuard uses one front-camera frame in memory to estimate posture only. No photos/videos are saved or uploaded.",
                    style = PhenoType.Caption.copy(fontSize = 11.sp),
                    color = PodColors.textSecondary
                )
            }
            if (!hasPermission) {
                TextButton(onClick = onEnable) {
                    Text("Enable", style = PhenoType.Caption, color = PodColors.accent)
                }
            } else {
                Text("On", style = PhenoType.Caption, color = PodColors.accent)
            }
        }
    }
}
@Composable
private fun JoinDialog(onDismiss: () -> Unit, onJoin: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Connect to your parent") },
        text = {
            Column {
                Text(
                    "Type the 8-character code your parent shows you.",
                    style = PhenoType.Caption,
                    color = PodColors.textSecondary
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { if (it.length <= 9) code = it.uppercase() },
                    label = { Text("Pairing code") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = { TextButton(onClick = { onJoin(code) }) { Text("Connect") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ── Hero ring ────────────────────────────────────────────────────────────────

@Composable
fun TimeHero(
    remainingMin: Int,
    totalMin: Int,
    isSession: Boolean,
    modifier: Modifier = Modifier
) {
    val fraction = (remainingMin.toFloat() / totalMin.coerceAtLeast(1)).coerceIn(0f, 1f)
    val lowTime = remainingMin in 1..15
    val ringColor by animateColorAsState(
        targetValue = if (lowTime) PodColors.calm else PodColors.accent,
        animationSpec = tween(600),
        label = "ring"
    )
    val shownFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(700),
        label = "ringFraction"
    )
    // Theme reads must happen outside the draw scope.
    val trackColor = PodColors.surfaceAlt

    Box(modifier.size(212.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 11.dp.toPx()
            val inset = stroke / 2f + 2.dp.toPx()
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val offset = Offset(inset, inset)

            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = offset,
                size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
            if (shownFraction > 0f) {
                drawArc(
                    color = ringColor,
                    startAngle = -90f,
                    sweepAngle = 360f * shownFraction,
                    useCenter = false,
                    topLeft = offset,
                    size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
            }
            val tip = (-90f + 360f * shownFraction) * (Math.PI / 180f)
            val radius = size.width / 2f - inset
            drawCircle(
                color = ringColor,
                radius = stroke / 2.4f,
                center = Offset(
                    size.width / 2f + radius * cos(tip).toFloat(),
                    size.height / 2f + radius * sin(tip).toFloat()
                )
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val h = remainingMin / 60
            val m = remainingMin % 60
            Text(
                if (h > 0) String.format(Locale.US, "%d:%02d", h, m) else "$m",
                style = PhenoType.Display.copy(fontSize = 52.sp),
                color = PodColors.textPrimary
            )
            Text("minutes left", style = PhenoType.SectionLabel, color = PodColors.textTertiary)
            Spacer(Modifier.height(5.dp))
            Text(
                if (isSession) "this session" else "today",
                style = PhenoType.Caption,
                color = PodColors.textTertiary
            )
        }
    }
}

@Composable
fun PodStatCard(
    label: String,
    value: String,
    detail: String,
    accent: Color,
    progress: Float?
) {
    val shown by animateFloatAsState(
        targetValue = progress ?: 0f,
        animationSpec = tween(800),
        label = "podProgress"
    )
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(PodColors.surface)
            .border(1.dp, PodColors.border, RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Text(label, style = PhenoType.SectionLabel, color = PodColors.textTertiary)
        Spacer(Modifier.height(8.dp))
        Text(
            value,
            style = PhenoType.Body.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
            color = PodColors.textPrimary
        )
        Text(detail, style = PhenoType.Caption, color = PodColors.textTertiary)
        progress?.let {
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(PodColors.surfaceAlt)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(shown)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
            }
        }
    }
}
