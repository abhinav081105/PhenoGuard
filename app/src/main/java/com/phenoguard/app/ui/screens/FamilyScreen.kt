package com.phenoguard.app.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.phenoguard.app.ui.components.GlassTopBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.phenoguard.app.admin.DeviceAdminHelper
import com.phenoguard.app.admin.TamperGuard
import com.phenoguard.app.data.local.pairing.PairingManager
import com.phenoguard.app.data.local.pairing.PairingRole
import com.phenoguard.app.data.local.pairing.PairingSnapshot
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.entity.SharedReportEntity
import com.phenoguard.app.data.local.settings.FamilySettings
import com.phenoguard.app.data.transfer.UsageReportTransfer
import com.phenoguard.app.domain.model.RiskTier
import com.phenoguard.app.remote.cloud.CloudFamily
import org.json.JSONObject
import com.phenoguard.app.ui.theme.HighConcernRed
import com.phenoguard.app.ui.theme.HealthyGreen
import com.phenoguard.app.ui.theme.ProblematicAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class FamilyMember(val name: String, val risk: Int, val avgScreen: Int, val isSelf: Boolean)

data class CloudChildState(
    val online: Boolean = false,
    val usedMinutes: Int = 0,
    val limitMinutes: Int = 0,
    val sessionActive: Boolean = false,
    val sessionLeft: Int = 0,
    val hasUsage: Boolean = false,
    val lastSync: Long = 0L
)

data class FamilyUiState(
    val paired: Boolean = false,
    val pairingRole: String = "",
    val selfDeviceName: String = "",
    val reports: List<SharedReportEntity> = emptyList(),
    val members: List<FamilyMember> = emptyList(),
    val familyGoalMinutes: Int = 240,
    val tamperPending: Boolean = false,
    val message: String? = null,
    val cloud: CloudChildState = CloudChildState()
)

class FamilyViewModel(app: Application) : AndroidViewModel(app) {

    private val reportDao = AppDatabase.getInstance(app).sharedReportDao()
    private val selfContext = app

    private val _state = MutableStateFlow(
        FamilyUiState(
            paired = PairingManager.get(app).snapshot().paired,
            pairingRole = PairingManager.get(app).snapshot().role.name,
            selfDeviceName = android.os.Build.MODEL,
            familyGoalMinutes = FamilySettings.familyGoalMinutes(app),
            tamperPending = TamperGuard.hasPendingAlert(app)
        )
    )
    val state: StateFlow<FamilyUiState> = _state.asStateFlow()

    private var cloudKey: String? = null
    private var cloudStateJob: Job? = null
    private var cloudReportJob: Job? = null

    private val pairingObserver: (PairingSnapshot) -> Unit = { snap ->
        _state.update { it.copy(paired = snap.paired, pairingRole = snap.role.name) }
        syncCloud(snap)
    }

    init {
        viewModelScope.launch {
            reportDao.getAllFlow().collect { reports ->
                _state.update { it.copy(reports = reports) }
                refreshMembers()
            }
        }
        PairingManager.get(app).observe(pairingObserver)
    }

    override fun onCleared() {
        PairingManager.get(getApplication()).removeObserver(pairingObserver)
        super.onCleared()
    }

    /** (Re)subscribes to the child's state/report whenever the pairing changes. */
    private fun syncCloud(snap: PairingSnapshot) {
        val target = if (snap.paired && snap.role == PairingRole.PARENT) snap.familyKey else null
        if (target == cloudKey) return
        cloudKey = target
        cloudStateJob?.cancel()
        cloudReportJob?.cancel()
        if (target == null) return
        cloudStateJob = viewModelScope.launch {
            CloudFamily.listenChildState(selfContext).collect { raw ->
                runCatching {
                    val json = JSONObject(raw)
                    _state.update {
                        it.copy(
                            cloud = CloudChildState(
                                online = System.currentTimeMillis() - json.optLong("ts", 0L) < 90_000L,
                                usedMinutes = json.optInt("used", 0),
                                limitMinutes = json.optInt("limit", 0),
                                sessionActive = json.optBoolean("sessionActive", false),
                                sessionLeft = json.optInt("sessionLeft", 0),
                                hasUsage = json.optBoolean("hasUsage", false),
                                lastSync = json.optLong("ts", 0L)
                            )
                        )
                    }
                }
            }
        }
        cloudReportJob = viewModelScope.launch {
            CloudFamily.listenChildReport(selfContext).collect { raw ->
                val detail = UsageReportTransfer.parseReportJson(raw) ?: return@collect
                val existing = runCatching { reportDao.getAll() }.getOrDefault(emptyList())
                val duplicate = existing.any {
                    it.deviceId == detail.deviceId && it.generatedAt == detail.generatedAt
                }
                if (!duplicate) {
                    runCatching {
                        reportDao.insert(
                            SharedReportEntity(
                                deviceName = detail.deviceName,
                                generatedAt = detail.generatedAt,
                                jsonContent = raw,
                                deviceId = detail.deviceId,
                                familyCode = detail.familyCode
                            )
                        )
                    }
                }
            }
        }
    }

    fun lockChildNow() = CloudFamily.sendCommand(selfContext, "LOCK_NOW")

    fun setChildDailyLimit(minutes: Int) {
        CloudFamily.sendCommand(selfContext, "SET_DAILY_LIMIT", JSONObject().put("minutes", minutes).toString())
        _state.update { it.copy(message = "Daily limit sent: ${formatMinutes(minutes)}") }
    }

    fun startChildSession(minutes: Int) {
        CloudFamily.sendCommand(selfContext, "START_SESSION", JSONObject().put("minutes", minutes).toString())
        _state.update { it.copy(message = "Session sent: $minutes minutes") }
    }

    fun endChildSession() {
        CloudFamily.sendCommand(selfContext, "END_SESSION")
        _state.update { it.copy(message = "Session end sent.") }
    }

    fun refreshFamily() {
        val snap = PairingManager.get(selfContext).snapshot()
        _state.update {
            it.copy(
                paired = snap.paired,
                pairingRole = snap.role.name,
                tamperPending = TamperGuard.hasPendingAlert(selfContext)
            )
        }
        refreshMembers()
    }

    fun acknowledgeTamper() {
        TamperGuard.acknowledge(selfContext)
        _state.update { it.copy(tamperPending = false) }
    }

    fun setFamilyGoal(minutes: Int) {
        FamilySettings.setFamilyGoalMinutes(selfContext, minutes)
        _state.update { it.copy(familyGoalMinutes = minutes) }
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }

    fun setBedtimeWindow(startMinutes: Int, endMinutes: Int) {
        CloudFamily.sendCommand(
            selfContext,
            "SET_BEDTIME",
            org.json.JSONObject().put("start", startMinutes).put("end", endMinutes).toString()
        )
        _state.update { it.copy(message = "Bedtime sent: ${startMinutes/60}:${(startMinutes%60).toString().padStart(2,'0')} - ${endMinutes/60}:${(endMinutes%60).toString().padStart(2,'0')}" ) }
    }

    fun setRestrictedApps(packages: List<String>) {
        CloudFamily.sendCommand(
            selfContext,
            "SET_RESTRICTED_APPS",
            org.json.JSONObject().put("packages", org.json.JSONArray(packages)).toString()
        )
        _state.update { it.copy(message = if (packages.isEmpty()) "Restricted apps cleared" else "Restricted apps sent (${packages.size})") }
    }

    private fun refreshMembers() {
        viewModelScope.launch(Dispatchers.IO) {
            val familyKey = PairingManager.get(selfContext).snapshot().familyKey
            val allReports = reportDao.getAll()
            // Reports carry the family key that was valid on the sending device.
            val family = if (familyKey == null) allReports
            else allReports.filter { it.familyCode == familyKey }

            val peerMembers = family.map { report ->
                val detail = UsageReportTransfer.parseReportJson(report.jsonContent)
                val latestRecord = detail?.records?.maxByOrNull { it.timestamp }
                FamilyMember(
                    name = detail?.deviceName ?: report.deviceName,
                    risk = latestRecord?.riskProbabilityPercent ?: 0,
                    avgScreen = detail?.records?.map { it.totalScreenTimeMinutes }?.average()?.roundToInt() ?: 0,
                    isSelf = false
                )
            }

            val selfRecords = AppDatabase.getInstance(selfContext).usageMetricsDao().getRecentRecords()
            val selfAvg = if (selfRecords.isEmpty()) 0 else selfRecords.map { it.totalScreenTimeMinutes }.average().roundToInt()
            val selfRisk = selfRecords.firstOrNull()?.riskProbabilityPercent ?: 0
            val selfMember = FamilyMember(android.os.Build.MODEL, selfRisk, selfAvg, isSelf = true)

            withContext(Dispatchers.Main) {
                _state.update { it.copy(members = listOf(selfMember) + peerMembers) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FamilyScreen(onOpenSettings: () -> Unit = {}) {
    val viewModel: FamilyViewModel = viewModel()
    val state by viewModel.state.collectAsState()

    val guardian: GuardianViewModel = viewModel()
    val guard by guardian.ui.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        guardian.refreshAdmin()
        viewModel.refreshFamily()
    }

    Scaffold(
        topBar = {
            GlassTopBar("Family", subtitle = "Guardian watch & shared reports")
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            state.message?.let { msg ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(msg, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { viewModel.dismissMessage() }) { Text("OK") }
                    }
                }
            }

            if (!guard.isAdmin) {
            AdminBanner(onRequestAdmin = {
                runCatching { context.startActivity(DeviceAdminHelper.activationIntent(context)) }
            })
            }

            if (state.tamperPending) {
                TamperCard(onAcknowledge = { viewModel.acknowledgeTamper() })
            }

            PairingStatusCard(
                paired = state.paired,
                role = state.pairingRole,
                onOpenSettings = onOpenSettings
            )

            if (state.paired && state.pairingRole == "PARENT") {
                RemoteControlCard(
                    cloud = state.cloud,
                    onLock = { viewModel.lockChildNow() },
                    onLimit = { viewModel.setChildDailyLimit(it) },
                    onStartSession = { viewModel.startChildSession(it) },
                    onEndSession = { viewModel.endChildSession() }
                )
                SafetyControlsCard(
                    onSetBedtime = { start, end -> viewModel.setBedtimeWindow(start, end) },
                    onSetRestrictedApps = { pkgs -> viewModel.setRestrictedApps(pkgs) }
                )
            }

            ChildModeCard(
                appLockEnabled = guard.appLockEnabled,
                isAdmin = guard.isAdmin,
                onVerifyPin = { pin -> guardian.verifyPin(pin) },
                onEnable = { minutes -> guardian.startChildMode(minutes) },
                onAppLockEnabled = { enabled -> guardian.setAppLockAuthorized(enabled) },
                onRequestAdmin = {
                    runCatching { context.startActivity(DeviceAdminHelper.activationIntent(context)) }
                }
            )

            FamilyGoalCard(
                goalMinutes = state.familyGoalMinutes,
                onGoalChange = { viewModel.setFamilyGoal(it) },
                members = state.members
            )

            LeaderboardCard(members = state.members)
        }
    }
}

private enum class PinPurpose { StartChild, DisableLock }

/** Prominent one-tap re-activation for the Device Admin (reset by reinstalls/reboots). */
@Composable
private fun AdminBanner(onRequestAdmin: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = ProblematicAmber.copy(alpha = 0.12f)
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                "Child-safe lock is off",
                fontWeight = FontWeight.SemiBold,
                color = ProblematicAmber,
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Device Admin is inactive, so Child Mode can't force-lock the phone. Re-enable it — it's a one-tap system prompt. (Note: Android Safe Mode disables admins by design.)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            )
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onRequestAdmin,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Enable now") }
        }
    }
}

@Composable
private fun ChildModeCard(
    appLockEnabled: Boolean,
    isAdmin: Boolean,
    onVerifyPin: (pin: String) -> Boolean,
    onEnable: (minutes: Int) -> Unit,
    onAppLockEnabled: (enabled: Boolean) -> Unit,
    onRequestAdmin: () -> Unit
) {
    var minutes by remember { mutableStateOf(30) }
    var pinPurpose by remember { mutableStateOf<PinPurpose?>(null) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Child Mode", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Hand the phone to your child with a fixed time limit. When the timer ends, PhenoGuard locks the phone and requires the parent PIN.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "$minutes minutes",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Slider(
                value = minutes.toFloat(),
                onValueChange = { minutes = it.toInt().coerceIn(5, 60) },
                valueRange = 5f..60f,
                steps = 10
            )
            OutlinedButton(
                onClick = { pinPurpose = PinPurpose.StartChild },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Enable child mode") }

            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Lock app on launch", fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Require the PIN when the app opens.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                    )
                }
                Switch(
                    checked = appLockEnabled,
                    onCheckedChange = { checked ->
                        if (checked) onAppLockEnabled(true)
                        else pinPurpose = PinPurpose.DisableLock
                    }
                )
            }

            if (!isAdmin) {
                Spacer(Modifier.height(14.dp))
                Text(
                    "Enable Device Admin so the phone can lock itself when the timer runs out.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onRequestAdmin,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Enable device admin") }
            }
        }
    }

    pinPurpose?.let { purpose ->
        PinPromptDialog(
            title = when (purpose) {
                PinPurpose.StartChild -> "Enable child mode"
                PinPurpose.DisableLock -> "Turn off app lock"
            },
            visible = true,
            onDismiss = { pinPurpose = null },
            onVerify = { pin ->
                if (!onVerifyPin(pin)) {
                    false
                } else {
                    when (purpose) {
                        PinPurpose.StartChild -> onEnable(minutes)
                        PinPurpose.DisableLock -> onAppLockEnabled(false)
                    }
                    true
                }
            }
        )
    }
}

@Composable
private fun PairingStatusCard(
    paired: Boolean,
    role: String,
    onOpenSettings: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                "Device pairing",
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (paired) {
                    "Paired as the ${role.lowercase()} device. The family key never leaves " +
                        "this pair of phones."
                } else {
                    "Not paired yet. Pairing is a two-way code check done in person — " +
                        "no account, no server."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                Text(if (paired) "Manage pairing" else "Pair a device")
            }
        }
    }
}

@Composable
private fun RemoteControlCard(
    cloud: CloudChildState,
    onLock: () -> Unit,
    onLimit: (Int) -> Unit,
    onStartSession: (Int) -> Unit,
    onEndSession: () -> Unit
) {
    var showLimit by remember { mutableStateOf(false) }
    var limitText by remember { mutableStateOf("") }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Remote control",
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    if (cloud.online) "Online" else "Offline",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (cloud.online) HealthyGreen else ProblematicAmber
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (cloud.online) {
                    val syncAgo = ((System.currentTimeMillis() - cloud.lastSync) / 1000L).coerceAtLeast(0)
                    "Child device is reachable · synced ${syncAgo}s ago. " +
                        if (cloud.hasUsage) "Used ${formatMinutes(cloud.usedMinutes)} of ${formatMinutes(cloud.limitMinutes)} today."
                        else "The child still needs Usage Access permission."
                } else if (cloud.lastSync > 0L) {
                    "Child device is offline. Last synced ${((System.currentTimeMillis() - cloud.lastSync) / 60000L).coerceAtLeast(0)} min ago."
                } else {
                    "Waiting for the child device to come online. Both phones need internet."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )

            if (cloud.sessionActive) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Child session running · ${cloud.sessionLeft} min left",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onLock,
                modifier = Modifier.fillMaxWidth(),
                enabled = cloud.online
            ) { Text("Lock child device now") }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        limitText = if (cloud.limitMinutes > 0) cloud.limitMinutes.toString() else "120"
                        showLimit = true
                    },
                    modifier = Modifier.weight(1f),
                    enabled = cloud.online
                ) { Text("Set daily limit") }
                OutlinedButton(
                    onClick = { onStartSession(30) },
                    modifier = Modifier.weight(1f),
                    enabled = cloud.online
                ) { Text("30 min session") }
            }

            if (cloud.sessionActive) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onEndSession,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = cloud.online
                ) { Text("End child session") }
            }
        }
    }

    if (showLimit) {
        AlertDialog(
            onDismissRequest = { showLimit = false },
            title = { Text("Daily screen-time limit") },
            text = {
                OutlinedTextField(
                    value = limitText,
                    onValueChange = { limitText = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text("Minutes (e.g. 120)") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    limitText.toIntOrNull()?.let { if (it > 0) onLimit(it) }
                    showLimit = false
                }) { Text("Send") }
            },
            dismissButton = {
                TextButton(onClick = { showLimit = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun TamperCard(onAcknowledge: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = ProblematicAmber.copy(alpha = 0.12f)
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                "Protection was switched off",
                fontWeight = FontWeight.SemiBold,
                color = ProblematicAmber,
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Device Admin was disabled on this phone, so Child Mode cannot lock it. " +
                    "Enable Device Admin again above.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onAcknowledge) { Text("Acknowledge") }
        }
    }
}

@Composable
private fun FamilyGoalCard(
    goalMinutes: Int,
    onGoalChange: (Int) -> Unit,
    members: List<FamilyMember>
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Family Weekly Goal", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "All family members work toward the same daily screen-time target.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                formatMinutes(goalMinutes),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Slider(
                value = goalMinutes.toFloat(),
                onValueChange = { onGoalChange(it.toInt().coerceIn(30, 480)) },
                valueRange = 30f..480f,
                steps = 14
            )

            if (members.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                val selfAvg = members.firstOrNull { it.isSelf }?.avgScreen ?: 0
                val familyAvg = if (members.isEmpty()) 0 else members.map { it.avgScreen }.average().roundToInt()
                val selfPercent = (selfAvg.toFloat() / goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
                val familyPercent = (familyAvg.toFloat() / goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
                Text("Self progress", style = MaterialTheme.typography.labelSmall)
                LinearProgressIndicator(
                    progress = { selfPercent },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(6.dp),
                    color = if (selfPercent > 1f) HighConcernRed else HealthyGreen
                )
                Text("Family average", style = MaterialTheme.typography.labelSmall)
                LinearProgressIndicator(
                    progress = { familyPercent },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(6.dp),
                    color = if (familyPercent > 1f) ProblematicAmber else HealthyGreen
                )
            }
        }
    }
}

@Composable
private fun LeaderboardCard(members: List<FamilyMember>) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Leaderboard", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "Members ranked by latest risk score (lower is better).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
            )
            Spacer(Modifier.height(10.dp))

            if (members.isEmpty()) {
                Text(
                    "No family members yet. Pair a second device and share reports.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                members.sortedBy { it.risk }.forEachIndexed { index, member ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${index + 1}.",
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(24.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(member.name, fontWeight = FontWeight.Medium)
                            Text(
                                "Avg ${formatMinutes(member.avgScreen)} screen time",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                            )
                        }
                        val tierColor = when {
                            member.risk >= 70 -> HighConcernRed
                            member.risk >= 40 -> ProblematicAmber
                            else -> HealthyGreen
                        }
                        Text(
                            "${member.risk}%",
                            fontWeight = FontWeight.Bold,
                            color = tierColor
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun SafetyControlsCard(
    onSetBedtime: (Int, Int) -> Unit,
    onSetRestrictedApps: (List<String>) -> Unit
) {
    var bedtimeStart by remember { mutableStateOf("22:00") }
    var bedtimeEnd by remember { mutableStateOf("06:00") }
    var restrictedText by remember { mutableStateOf("") }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Safety controls", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
            Text("Set bedtime window and restricted apps for the paired child device.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))

            Text("Bedtime window (HH:mm)", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = bedtimeStart, onValueChange = { bedtimeStart = it.take(5) }, label = { Text("Start") }, modifier = Modifier.weight(1f), singleLine = true)
                OutlinedTextField(value = bedtimeEnd, onValueChange = { bedtimeEnd = it.take(5) }, label = { Text("End") }, modifier = Modifier.weight(1f), singleLine = true)
            }
            OutlinedButton(onClick = {
                val s = parseHm(bedtimeStart); val e = parseHm(bedtimeEnd)
                if (s != null && e != null) onSetBedtime(s, e)
            }, modifier = Modifier.fillMaxWidth()) { Text("Set bedtime") }

            Text("Restricted apps (package names, comma separated)", style = MaterialTheme.typography.labelMedium)
            OutlinedTextField(value = restrictedText, onValueChange = { restrictedText = it }, label = { Text("com.example.app, ...") }, modifier = Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
            OutlinedButton(onClick = {
                val pkgs = restrictedText.split(',', '\n').map { it.trim() }.filter { it.contains('.') }
                onSetRestrictedApps(pkgs)
            }, modifier = Modifier.fillMaxWidth()) { Text("Set restricted apps") }
        }
    }
}

private fun parseHm(value: String): Int? {
    val parts = value.trim().split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    return h * 60 + m
}
private fun formatMinutes(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}