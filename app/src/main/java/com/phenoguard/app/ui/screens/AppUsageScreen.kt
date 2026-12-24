package com.phenoguard.app.ui.screens

import android.app.Application
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.phenoguard.app.data.collector.UsageStatsHelper
import com.phenoguard.app.data.export.UsageCsvExporter
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.entity.SharedReportEntity
import com.phenoguard.app.data.local.pairing.PairingManager
import com.phenoguard.app.data.local.pairing.PairingRole
import com.phenoguard.app.data.local.settings.FamilySettings
import com.phenoguard.app.data.transfer.UsageReportTransfer
import com.phenoguard.app.remote.cloud.ChildSnapshotStore
import com.phenoguard.app.remote.cloud.CloudFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppUsageItem(
    val packageName: String,
    val label: String,
    val timeMinutes: Int,
    val launchCount: Int
)

data class AppUsageUiState(
    val days: Int = 1,
    val apps: List<AppUsageItem> = emptyList(),
    val isLoading: Boolean = false,
    val hasPermission: Boolean = false,
    val reports: List<SharedReportEntity> = emptyList(),
    val message: String? = null,
    val isChildUsage: Boolean = false,
    val screenTimeMinutes: Int = 0
)

class AppUsageViewModel(app: Application) : AndroidViewModel(app) {

    private val statsHelper = UsageStatsHelper(app)
    private val packageManager = app.packageManager
    private val sharedReportDao = AppDatabase.getInstance(app).sharedReportDao()

    private val _uiState = MutableStateFlow(AppUsageUiState())
    val uiState: StateFlow<AppUsageUiState> = _uiState.asStateFlow()

    init {
        val snap = PairingManager.get(app).snapshot()
        if (snap.paired && snap.role == PairingRole.PARENT) {
            _uiState.update { it.copy(isChildUsage = true, hasPermission = true) }
            loadChild()
        }
        viewModelScope.launch {
            sharedReportDao.getAllFlow().collect { reports ->
                _uiState.update { it.copy(reports = reports) }
            }
        }
    }

    private fun loadChild() {
        val app = getApplication<Application>()
        applyChildReport(ChildSnapshotStore.report(app))
        viewModelScope.launch {
            CloudFamily.listenChildReport(app).collect { raw ->
                ChildSnapshotStore.saveReport(app, raw)
                applyChildReport(raw)
            }
        }
    }

    private fun applyChildReport(raw: String?) {
        if (raw == null) return
        val detail = UsageReportTransfer.parseReportJson(raw) ?: return
        val items = detail.apps.sortedByDescending { it.timeMinutes }.map { app ->
            AppUsageItem(
                packageName = app.packageName,
                label = app.label,
                timeMinutes = app.timeMinutes,
                launchCount = app.launchCount
            )
        }
        _uiState.update {
            it.copy(
                apps = items,
                isLoading = false,
                isChildUsage = true,
                hasPermission = true,
                screenTimeMinutes = if (detail.screenTimeMinutes > 0) detail.screenTimeMinutes
                else items.sumOf { it.timeMinutes }
            )
        }
    }

    fun setDays(days: Int) {
        _uiState.update { it.copy(days = days) }
        loadUsage(days)
    }

    fun loadUsage(days: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!statsHelper.hasUsageStatsPermission()) {
                _uiState.update { it.copy(hasPermission = false, isLoading = false) }
                return@launch
            }
            _uiState.update { it.copy(hasPermission = true, isLoading = true) }

            val end = System.currentTimeMillis()
            val start = end - days * 24 * 60 * 60 * 1000L
            val aggregates = statsHelper.queryAppUsage(start, end)

            val items = aggregates.map { agg ->
                AppUsageItem(
                    packageName = agg.packageName,
                    label = statsHelper.appLabel(agg.packageName),
                    timeMinutes = (agg.totalTimeForegroundMillis / 60000L).toInt(),
                    launchCount = agg.launchCount
                )
            }

            _uiState.update { it.copy(apps = items, isLoading = false) }
        }
    }

    fun buildCsv(onResult: (String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val dao = AppDatabase.getInstance(app).usageMetricsDao()
            val records = dao.getAllRecords()
            val csv = UsageCsvExporter.buildCsv(records)
            withContext(Dispatchers.Main) { onResult(csv) }
        }
    }

    fun buildReportJson(onResult: (String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val dao = AppDatabase.getInstance(app).usageMetricsDao()
            val records = dao.getRecentRecords()
            val rows = _uiState.value.apps.map {
                UsageReportTransfer.ReportApp(
                    packageName = it.packageName,
                    label = it.label,
                    timeMinutes = it.timeMinutes,
                    launchCount = it.launchCount
                )
            }
            val pairingKey = com.phenoguard.app.data.local.pairing.PairingManager.get(app)
                .snapshot().familyKey
            val json = UsageReportTransfer.buildReportJson(
                deviceName = Build.MODEL,
                apps = rows,
                records = records,
                deviceId = FamilySettings.deviceId(app),
                familyCode = pairingKey ?: FamilySettings.familyCode(app)
            )
            withContext(Dispatchers.Main) { onResult(json) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppUsageScreen(showTopBar: Boolean = true) {
    val viewModel: AppUsageViewModel = viewModel()
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        val app = context.applicationContext
        val snap = PairingManager.get(app).snapshot()
        if (!(snap.paired && snap.role == PairingRole.PARENT)) {
            viewModel.loadUsage(state.days            )
        }
    }
    if (state.isChildUsage) {
        LaunchedEffect(Unit) { /* child data driven by cloud */ }
    }

    val body: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit = { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to "Today", 7 to "7 Days").forEach { (days, label) ->
                        FilterChip(
                            selected = state.days == days,
                            onClick = { viewModel.setDays(days) },
                            label = { Text(label) }
                        )
                    }
                }
            }

            if (!state.hasPermission) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            "Usage access not granted. Enable it in the dashboard to see per-app usage.",
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            if (state.isLoading) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            items(state.apps, key = { it.packageName }) { app ->
                val fraction = if (state.apps.isNotEmpty()) {
                    app.timeMinutes.toFloat() / (state.apps.first().timeMinutes.coerceAtLeast(1)).toFloat()
                } else 0f
                AppUsageRow(app = app, fraction = fraction)
            }

            item {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Reports from other devices (imported)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (state.reports.isEmpty()) {
                item {
                    Text(
                        "No reports imported yet. Export a report from a child's device and share it here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                    )
                }
            }

            items(state.reports, key = { it.id }) { report ->
                ImportedReportCard(report = report)
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showTopBar) {
        Scaffold(
            topBar = {
                GlassTopBar(
                    title = if (state.isChildUsage) "Child App Usage" else "App Usage",
                    subtitle = if (state.isChildUsage) "From child's device - ${state.apps.size} apps" else "Per-app screen time - ${state.apps.size} apps"
                )
            }
        ) { padding -> body(padding) }
    } else {
        body(androidx.compose.foundation.layout.PaddingValues(0.dp))
    }
}

@Composable
private fun AppUsageRow(app: AppUsageItem, fraction: Float) {
    val avatarPalette = listOf(
        Color(0xFFEF5350), Color(0xFF42A5F5), Color(0xFF66BB6A), Color(0xFFFFA726),
        Color(0xFFAB47BC), Color(0xFF26C6DA), Color(0xFFEC407A), Color(0xFF5C6BC0)
    )
    val avatarColor = remember(app.packageName) {
        avatarPalette[(app.packageName.hashCode() and Int.MAX_VALUE) % avatarPalette.size]
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(avatarColor),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        app.label.take(1).uppercase(),
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(app.label, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (app.launchCount > 0) "${app.launchCount} launches" else "Not opened",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                    )
                }
                Text(
                    formatMinutes(app.timeMinutes),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
            )
        }
    }
}

@Composable
private fun ImportedReportCard(report: SharedReportEntity) {
    val summary = remember(report) {
        UsageReportTransfer.parseReportJson(report.jsonContent)?.let { detail ->
            UsageReportTransfer.summarize(detail)
        } ?: "Unreadable report"
    }
    val detail = remember(report) {
        UsageReportTransfer.parseReportJson(report.jsonContent)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Text(
                report.deviceName,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(4.dp))
            Text(summary, style = MaterialTheme.typography.bodySmall)
            detail?.apps?.take(3)?.forEach { app ->
                Spacer(Modifier.height(2.dp))
                Text(
                    "  \u2022 ${app.label}: ${formatMinutes(app.timeMinutes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
            }
        }
    }
}

private fun formatMinutes(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}