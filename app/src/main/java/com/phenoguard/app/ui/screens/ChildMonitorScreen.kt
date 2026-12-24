package com.phenoguard.app.ui.screens

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.entity.SharedReportEntity
import com.phenoguard.app.data.local.entity.UsageRecordEntity
import com.phenoguard.app.data.local.pairing.PairingManager
import com.phenoguard.app.data.local.pairing.PairingRole
import com.phenoguard.app.data.transfer.UsageReportTransfer
import com.phenoguard.app.domain.report.DayPoint
import com.phenoguard.app.domain.report.WeeklyReport
import com.phenoguard.app.remote.cloud.CloudFamily
import com.phenoguard.app.remote.location.ChildLocationProvider
import com.phenoguard.app.ui.components.InstrumentCard
import com.phenoguard.app.ui.theme.PhenoColors
import com.phenoguard.app.ui.theme.PhenoType
import com.phenoguard.app.ui.theme.formatMinutes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// â”€â”€ State â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

data class ChildAppLine(val label: String, val minutes: Int)

data class ChildMonitorUiState(
    val paired: Boolean = false,
    val role: String = "",
    val online: Boolean = false,
    val childName: String = "Child device",
    val usedMinutes: Int = 0,
    val limitMinutes: Int = 0,
    val sessionActive: Boolean = false,
    val sessionLeft: Int = 0,
    val hasUsage: Boolean = false,
    val riskPercent: Int = 0,
    val currentApp: String = "",
    val apps: List<ChildAppLine> = emptyList(),
    val reportApps: List<ChildAppLine> = emptyList(),
    val weekly: List<DayPoint> = emptyList(),
    val location: ChildLocationProvider.Fix? = null,
    val locationShared: Boolean = false,
    val lastSync: Long = 0L,
    val reportAt: Long = 0L,
    val message: String? = null,
    val switchVelocityPer10Min: Int = 0,
    val rapidBounceRatio: Float = 0f,
    val slouchScore: Float = 0f,
    val slouchPercent: Int = 0,
    val topRiskDrivers: List<String> = emptyList(),
    val mlVerdict: String = "",
    val ruleVerdict: String = ""
) {
    val onlineNow: Boolean
        get() = online && System.currentTimeMillis() - lastSync < 90_000L

    val locationAgeMinutes: Int
        get() = if (location == null) -1
        else ((System.currentTimeMillis() - location.timestamp) / 60_000L).toInt()
}

class ChildMonitorViewModel(app: Application) : AndroidViewModel(app) {

    private val context = app
    private val reportDao = AppDatabase.getInstance(app).sharedReportDao()

    private val _ui = MutableStateFlow(ChildMonitorUiState())
    val ui: StateFlow<ChildMonitorUiState> = _ui.asStateFlow()

    init {
        val snap = PairingManager.get(app).snapshot()
        _ui.update {
            it.copy(paired = snap.paired, role = snap.role.name)
        }
        loadLocalReport()
        listenState()
        listenLocation()
        listenReport()
        viewModelScope.launch {
            // "Online" is a function of time, and a report can land while this
            // screen is open, so both are refreshed on a slow tick.
            while (true) {
                delay(15_000)
                _ui.update { it.copy(online = it.online) }
                loadLocalReport()
            }
        }
    }

    private fun loadLocalReport() {
        viewModelScope.launch {
            val records = runCatching { reportDao.getAll() }.getOrDefault(emptyList())
            applyLatestReport(records)
        }
    }

    private fun applyLatestReport(reports: List<SharedReportEntity>) {
        val latest = reports.maxByOrNull { it.generatedAt } ?: return
        val detail = UsageReportTransfer.parseReportJson(latest.jsonContent) ?: return
        _ui.update {
            it.copy(
                childName = detail.deviceName,
                reportApps = detail.apps
                    .sortedByDescending { a -> a.timeMinutes }
                    .take(8)
                    .map { a -> ChildAppLine(a.label, a.timeMinutes) },
                weekly = WeeklyReport.build(detail.records, days = 7),
                reportAt = detail.generatedAt,
                switchVelocityPer10Min = detail.switchVelocityPer10Min,
                rapidBounceRatio = detail.rapidBounceRatio,
                slouchScore = detail.slouchScore,
                slouchPercent = detail.slouchPercent,
                topRiskDrivers = detail.topRiskDrivers,
                mlVerdict = detail.mlVerdict,
                ruleVerdict = detail.ruleVerdict
            )
        }
    }

    private fun listenState() {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired || snap.role != PairingRole.PARENT) return
        viewModelScope.launch {
            CloudFamily.listenChildState(context).collect { raw ->
                runCatching {
                    val json = JSONObject(raw)
                    val apps = mutableListOf<ChildAppLine>()
                    val arr = json.optJSONArray("apps") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val item = arr.getJSONObject(i)
                        apps.add(
                            ChildAppLine(
                                label = item.optString("label", item.optString("pkg")),
                                minutes = item.optInt("minutes", 0)
                            )
                        )
                    }
                    _ui.update {
                        it.copy(
                            childName = json.optString("name", it.childName),
                            usedMinutes = json.optInt("used", it.usedMinutes),
                            limitMinutes = json.optInt("limit", it.limitMinutes),
                            sessionActive = json.optBoolean("sessionActive", false),
                            sessionLeft = json.optInt("sessionLeft", 0),
                            hasUsage = json.optBoolean("hasUsage", false),
                            riskPercent = json.optInt("risk", 0),
                            currentApp = json.optString("currentApp", ""),
                            apps = apps,
                            locationShared = json.optBoolean("locationSharing", false),
                            lastSync = json.optLong("ts", 0L),
                            online = System.currentTimeMillis() - json.optLong("ts", 0L) < 90_000L,
                            switchVelocityPer10Min = json.optInt("switchVelocityPer10Min", it.switchVelocityPer10Min),
                            rapidBounceRatio = json.optDouble("rapidBounceRatio", it.rapidBounceRatio.toDouble()).toFloat().coerceIn(0f, 1f),
                            slouchScore = json.optDouble("slouchScore", it.slouchScore.toDouble()).toFloat().coerceIn(0f, 1f),
                            slouchPercent = json.optInt("slouchPercent", it.slouchPercent).coerceIn(0, 100),
                            mlVerdict = json.optString("mlVerdict", it.mlVerdict),
                            ruleVerdict = json.optString("ruleVerdict", it.ruleVerdict),
                            topRiskDrivers = (json.optJSONArray("topRiskDrivers")?.let { arr ->
                                buildList { for (i in 0 until arr.length()) arr.optString(i, "").takeIf { s -> s.isNotBlank() }?.let { add(it) } }
                            } ?: it.topRiskDrivers)
                        )
                    }
                }
            }
        }
    }

    private fun listenLocation() {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired || snap.role != PairingRole.PARENT) return
        viewModelScope.launch {
            CloudFamily.listenChildLocation(context).collect { raw ->
                val fix = ChildLocationProvider.Fix.fromJson(raw)
                if (fix != null) _ui.update { it.copy(location = fix, locationShared = true) }
            }
        }
    }

    private fun listenReport() {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired || snap.role != PairingRole.PARENT) return
        viewModelScope.launch {
            CloudFamily.listenChildReport(context).collect { raw ->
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
                _ui.update {
                    it.copy(
                        childName = detail.deviceName,
                        reportApps = detail.apps
                            .sortedByDescending { a -> a.timeMinutes }
                            .take(8)
                            .map { a -> ChildAppLine(a.label, a.timeMinutes) },
                        weekly = WeeklyReport.build(detail.records, days = 7),
                        reportAt = detail.generatedAt
                    )
                }
            }
        }
    }

    fun lockChild() {
        CloudFamily.sendCommand(context, "LOCK_NOW")
        _ui.update { it.copy(message = "Lock command sent.") }
    }

    fun sendLimit(minutes: Int) {
        CloudFamily.sendCommand(
            context,
            "SET_DAILY_LIMIT",
            JSONObject().put("minutes", minutes).toString()
        )
        _ui.update { it.copy(message = "Daily limit set to ${formatMinutes(minutes)}.") }
    }

    fun startSession(minutes: Int) {
        CloudFamily.sendCommand(
            context,
            "START_SESSION",
            JSONObject().put("minutes", minutes).toString()
        )
        _ui.update { it.copy(message = "Session started for $minutes minutes.") }
    }

    fun endSession() {
        CloudFamily.sendCommand(context, "END_SESSION")
        _ui.update { it.copy(message = "Session ended.") }
    }

    fun dismissMessage() = _ui.update { it.copy(message = null) }
}

// â”€â”€ Screen â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

@Composable
fun ChildMonitorScreen(vm: ChildMonitorViewModel = viewModel()) {
    val state by vm.ui.collectAsState()
    val context = LocalContext.current
    var showLimit by remember { mutableStateOf(false) }
    var showSession by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { }

    if (!state.paired || state.role != PairingRole.PARENT.name) {
        NotPairedCard()
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(PhenoColors.canvas)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
    ) {
        Spacer(Modifier.height(18.dp))

        // Header
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    state.childName.ifBlank { "Child device" },
                    style = PhenoType.Title,
                    color = PhenoColors.textPrimary
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (state.onlineNow) PhenoColors.success else PhenoColors.textTertiary
                            )
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (state.onlineNow) "Live Â· updated ${ago(state.lastSync)}"
                        else if (state.lastSync > 0L) "Last seen ${ago(state.lastSync)}"
                        else "Waiting for the child device",
                        style = PhenoType.Caption,
                        color = PhenoColors.textTertiary
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        state.message?.let { msg ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PhenoColors.accentSoft)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(msg, Modifier.weight(1f), style = PhenoType.Caption, color = PhenoColors.textSecondary)
                TextButton(onClick = { vm.dismissMessage() }) {
                    Text("OK", style = PhenoType.Caption, color = PhenoColors.accent)
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        // Live status
        InstrumentCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("TODAY SO FAR", style = PhenoType.SectionLabel, color = PhenoColors.textTertiary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (state.hasUsage) formatMinutes(state.usedMinutes) else "â€”",
                        style = PhenoType.Display.copy(fontSize = 40.sp),
                        color = PhenoColors.textPrimary
                    )
                    Text(
                        if (state.limitMinutes > 0) "of ${formatMinutes(state.limitMinutes)} limit"
                        else "no limit set",
                        style = PhenoType.Caption,
                        color = PhenoColors.textSecondary
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("NOW USING", style = PhenoType.SectionLabel, color = PhenoColors.textTertiary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        state.currentApp.ifBlank { "Nothing" },
                        style = PhenoType.Body.copy(fontWeight = FontWeight.SemiBold),
                        color = PhenoColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (state.sessionActive) "${state.sessionLeft} min left in session"
                        else if (state.riskPercent > 0) "risk ${state.riskPercent}%" else "no session",
                        style = PhenoType.Caption,
                        color = if (state.sessionActive) PhenoColors.accent else PhenoColors.textTertiary
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            val fraction = if (state.limitMinutes > 0) {
                (state.usedMinutes.toFloat() / state.limitMinutes).coerceIn(0f, 1f)
            } else 0f
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(PhenoColors.surfaceAlt)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(
                            if (fraction >= 1f) PhenoColors.warning else PhenoColors.accent
                        )
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(PhenoColors.accent.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("Peak: ${state.switchVelocityPer10Min} switches / 10m", style = PhenoType.Caption, color = PhenoColors.accent)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (state.slouchPercent > 0) "Close/slouched posture: ${state.slouchPercent}% of active time"
                else "Posture: no camera samples (permission/screen/context needed)",
                style = PhenoType.Caption,
                color = PhenoColors.textSecondary
            )
            if (state.topRiskDrivers.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text("Top Risk Drivers (On-Device XAI)", style = PhenoType.SectionLabel, color = PhenoColors.accent)
                Spacer(Modifier.height(6.dp))
                state.topRiskDrivers.take(3).forEach { driver ->
                    Text(driver, style = PhenoType.Caption, color = PhenoColors.textPrimary)
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Quick actions
        InstrumentCard(Modifier.fillMaxWidth()) {
            Text("QUICK ACTIONS", style = PhenoType.SectionLabel, color = PhenoColors.textTertiary)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("Set limit", Modifier.weight(1f)) { showLimit = true }
                ActionButton(
                    if (state.sessionActive) "End session" else "Start session",
                    Modifier.weight(1f)
                ) {
                    if (state.sessionActive) vm.endSession() else showSession = true
                }
            }
            Spacer(Modifier.height(8.dp))
            ActionButton(
                "Lock the phone now",
                Modifier.fillMaxWidth(),
                danger = true
            ) { vm.lockChild() }
        }

        Spacer(Modifier.height(14.dp))

        // Live app usage
        InstrumentCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("APPS TODAY", style = PhenoType.SectionLabel, color = PhenoColors.textTertiary)
                Spacer(Modifier.weight(1f))
                Text(
                    if (state.onlineNow) "live" else "from last report",
                    style = PhenoType.Caption.copy(fontSize = 10.sp),
                    color = PhenoColors.textTertiary
                )
            }
            Spacer(Modifier.height(12.dp))
            val apps = if (state.apps.isNotEmpty()) state.apps else state.reportApps
            if (apps.isEmpty()) {
                Text(
                    "No app data yet. The child device sends this once every few minutes.",
                    style = PhenoType.Caption,
                    color = PhenoColors.textSecondary
                )
            } else {
                val max = apps.maxOf { it.minutes }.coerceAtLeast(1)
                apps.take(6).forEachIndexed { index, app ->
                    AppBar(app = app, maxMinutes = max)
                    if (index != apps.take(6).lastIndex) Spacer(Modifier.height(10.dp))
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Weekly trend
        InstrumentCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("LAST 7 DAYS", style = PhenoType.SectionLabel, color = PhenoColors.textTertiary)
                Spacer(Modifier.weight(1f))
                Text(
                    if (state.limitMinutes > 0) {
                        "${WeeklyReport.daysOnTarget(state.weekly, state.limitMinutes)} of 7 on target"
                    } else {
                        "minutes per day"
                    },
                    style = PhenoType.Caption,
                    color = PhenoColors.textSecondary
                )
            }
            Spacer(Modifier.height(14.dp))
            if (state.weekly.isEmpty()) {
                Text(
                    "No daily report received yet.",
                    style = PhenoType.Caption,
                    color = PhenoColors.textSecondary
                )
            } else {
                // With no known limit there is no "over goal" state: colour by presence.
                WeekBars(
                    points = state.weekly,
                    goalMinutes = state.limitMinutes
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // Location
        LocationCard(
            fix = state.location,
            sharing = state.locationShared,
            ageMinutes = state.locationAgeMinutes,
            onOpenInMaps = {
                val fix = state.location ?: return@LocationCard
                val uri = Uri.parse("geo:${fix.latitude},${fix.longitude}?q=${fix.latitude},${fix.longitude}(Child)")
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                }
            }
        )

        Spacer(Modifier.height(22.dp))
    }

    if (showLimit) {
        MinutesDialog(
            title = "Daily limit for ${state.childName}",
            initial = state.limitMinutes.takeIf { it > 0 } ?: 180,
            range = 30f..300f,
            onDismiss = { showLimit = false },
            onConfirm = { minutes ->
                vm.sendLimit(minutes)
                showLimit = false
            }
        )
    }

    if (showSession) {
        MinutesDialog(
            title = "Start a session",
            initial = 30,
            range = 5f..120f,
            onDismiss = { showSession = false },
            onConfirm = { minutes ->
                vm.startSession(minutes)
                showSession = false
            }
        )
    }
}

// â”€â”€ Pieces â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

@Composable
private fun NotPairedCard() {
    Column(
        Modifier
            .fillMaxSize()
            .background(PhenoColors.canvas)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("No child device linked", style = PhenoType.Title, color = PhenoColors.textPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            "Pair a child device in Settings â†’ Pairing. Once it connects, this screen " +
                "shows their live screen time, apps and location.",
            style = PhenoType.Body,
            color = PhenoColors.textSecondary,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ActionButton(
    text: String,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .border(
                1.dp,
                if (danger) PhenoColors.danger.copy(alpha = 0.4f) else PhenoColors.border,
                RoundedCornerShape(10.dp)
            )
            .clickable { onClick() }
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            style = PhenoType.Caption,
            color = if (danger) PhenoColors.danger else PhenoColors.textSecondary
        )
    }
}

@Composable
private fun AppBar(app: ChildAppLine, maxMinutes: Int) {
    val fraction = (app.minutes.toFloat() / maxMinutes.coerceAtLeast(1)).coerceIn(0.03f, 1f)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                app.label,
                style = PhenoType.Caption,
                color = PhenoColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                "${app.minutes}m",
                style = PhenoType.Numeric.copy(fontSize = 12.sp),
                color = PhenoColors.textSecondary
            )
        }
        Spacer(Modifier.height(5.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(PhenoColors.surfaceAlt)
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(PhenoColors.accent)
            )
        }
    }
}

@Composable
private fun WeekBars(points: List<DayPoint>, goalMinutes: Int) {
    val maxMinutes = maxOf(points.maxOf { it.minutes }, goalMinutes).coerceAtLeast(1)
    Row(
        Modifier.fillMaxWidth().height(92.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        points.forEach { point ->
            val height = ((point.minutes.toFloat() / maxMinutes) * 0.9f).coerceIn(0.06f, 0.94f)
            val barColor = when {
                !point.hasRecord || point.minutes == 0 -> PhenoColors.surfaceAlt
                goalMinutes > 0 && point.minutes > goalMinutes -> PhenoColors.warning
                else -> PhenoColors.accent
            }
            Column(
                Modifier.weight(1f).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom
            ) {
                Text(
                    if (point.hasRecord && point.minutes > 0) "${point.minutes}" else "",
                    style = PhenoType.Caption.copy(fontSize = 9.sp),
                    color = PhenoColors.textTertiary
                )
                Spacer(Modifier.height(3.dp))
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
                    style = PhenoType.Caption.copy(fontSize = 10.sp),
                    color = PhenoColors.textTertiary
                )
            }
        }
    }
}

@Composable
private fun LocationCard(
    fix: ChildLocationProvider.Fix?,
    sharing: Boolean,
    ageMinutes: Int,
    onOpenInMaps: () -> Unit
) {
    InstrumentCard(Modifier.fillMaxWidth(), accent = PhenoColors.accent) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("LOCATION", style = PhenoType.SectionLabel, color = PhenoColors.textTertiary)
            Spacer(Modifier.weight(1f))
            Text(
                when {
                    !sharing -> "sharing off"
                    fix == null -> "waiting for a fix"
                    else -> "${ageMinutes}m ago"
                },
                style = PhenoType.Caption,
                color = PhenoColors.textSecondary
            )
        }
        Spacer(Modifier.height(12.dp))

        when {
            !sharing || fix == null -> {
                Text(
                    if (!sharing) {
                        "The child device has location sharing switched off. " +
                            "They can turn it on from their Pod."
                    } else {
                        "Location sharing is on, but no fix has arrived yet."
                    },
                    style = PhenoType.Caption,
                    color = PhenoColors.textSecondary
                )
            }

            else -> {
                LocationMap(fix = fix)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "%.5f, %.5f".format(Locale.US, fix.latitude, fix.longitude),
                            style = PhenoType.Numeric.copy(fontSize = 12.sp),
                            color = PhenoColors.textPrimary
                        )
                        Text(
                            if (fix.accuracyMeters > 0f) "Â±${fix.accuracyMeters.toInt()} m accuracy"
                            else "accuracy unknown",
                            style = PhenoType.Caption.copy(fontSize = 11.sp),
                            color = PhenoColors.textTertiary
                        )
                    }
                    TextButton(onClick = onOpenInMaps) {
                        Text("Open in Maps", style = PhenoType.Caption, color = PhenoColors.accent)
                    }
                }
            }
        }
    }
}

/** Leaflet + OpenStreetMap: no API key, and the tile URL is https. */
@Composable
private fun LocationMap(fix: ChildLocationProvider.Fix) {
    val html = remember(fix.latitude, fix.longitude) {
        """
        <!DOCTYPE html><html><head>
        <meta name="viewport" content="width=device-width, initial-scale=1.0">
        <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css"/>
        <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
        <style>html,body,#m{height:100%;margin:0}</style>
        </head><body><div id="m"></div><script>
        var map = L.map('m',{zoomControl:false,attributionControl:false})
                    .setView([${fix.latitude},${fix.longitude}],16);
        L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19}).addTo(map);
        L.circleMarker([${fix.latitude},${fix.longitude}],
            {radius:8,color:'#2C6B4F',weight:3,fillColor:'#2C6B4F',fillOpacity:0.35}).addTo(map);
        </script></body></html>
        """.trimIndent()
    }

    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                loadDataWithBaseURL("https://localhost", html, "text/html", "utf-8", null)
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, PhenoColors.border, RoundedCornerShape(12.dp))
    )
}

@Composable
private fun MinutesDialog(
    title: String,
    initial: Int,
    range: ClosedFloatingPointRange<Float>,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var minutes by remember { mutableStateOf(initial.toFloat()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(
                    formatMinutes(minutes.toInt()),
                    style = PhenoType.Title,
                    color = PhenoColors.textPrimary
                )
                Slider(
                    value = minutes,
                    onValueChange = { minutes = it },
                    valueRange = range
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(minutes.toInt()) }) { Text("Send") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun ago(timestamp: Long): String {
    if (timestamp <= 0L) return "never"
    val diff = System.currentTimeMillis() - timestamp
    val minutes = diff / 60_000L
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "${minutes}m ago"
        minutes < 24 * 60 -> "${minutes / 60}h ago"
        else -> SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(timestamp))
    }
}



