package com.phenoguard.app.ui.screens

import android.app.Application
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import com.phenoguard.app.ui.components.GlassTopBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.phenoguard.app.data.collector.UsageStatsHelper
import com.phenoguard.app.data.local.pairing.PairingManager
import com.phenoguard.app.data.local.pairing.PairingRole
import com.phenoguard.app.data.transfer.UsageReportTransfer
import com.phenoguard.app.domain.timeline.TimelineFlag
import com.phenoguard.app.domain.timeline.TimelineSlot
import com.phenoguard.app.domain.timeline.UsageTimelineAnalyzer
import com.phenoguard.app.remote.cloud.ChildFeed
import com.phenoguard.app.remote.cloud.ChildSnapshotStore
import com.phenoguard.app.remote.cloud.CloudFamily
import com.phenoguard.app.ui.theme.HighConcernRed
import com.phenoguard.app.ui.theme.ProblematicAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class TimelineUiState(
    val slots: List<TimelineSlot> = emptyList(),
    val isLoading: Boolean = false,
    val flaggedCount: Int = 0,
    val totalActiveMinutes: Int = 0,
    val hasPermission: Boolean = false,
    val message: String? = null,
    val isChildTimeline: Boolean = false
)

class TimelineViewModel(app: Application) : AndroidViewModel(app) {

    private val statsHelper = UsageStatsHelper(app)

    private val _state = MutableStateFlow(TimelineUiState())
    val state: StateFlow<TimelineUiState> = _state.asStateFlow()

    init {
        val app = getApplication<Application>()
        val snap = PairingManager.get(app).snapshot()
        if (snap.paired && snap.role == PairingRole.PARENT) {
            _state.update { it.copy(isChildTimeline = true, hasPermission = true) }
            loadChild()
        }
    }

    private fun loadChild() {
        val app = getApplication<Application>()
        ChildSnapshotStore.report(app)?.let { raw ->
            val detail = UsageReportTransfer.parseReportJson(raw)
            if (detail != null) applyDetail(detail)
        }
        viewModelScope.launch {
            CloudFamily.listenChildReport(app).collect { raw ->
                ChildSnapshotStore.saveReport(app, raw)
                val detail = UsageReportTransfer.parseReportJson(raw) ?: return@collect
                applyDetail(detail)
            }
        }
    }

    private fun applyDetail(detail: UsageReportTransfer.ReportDetail) {
        val slots = detail.timeline
        _state.update {
            it.copy(
                slots = slots,
                isLoading = false,
                flaggedCount = slots.count { s -> s.flags.isNotEmpty() },
                totalActiveMinutes = slots.sumOf { it.activeMinutes },
                hasPermission = true,
                isChildTimeline = true
            )
        }
    }

    fun load() {
        val app = getApplication<Application>()
        val snap = PairingManager.get(app).snapshot()
        if (snap.paired && snap.role == PairingRole.PARENT) {
            _state.update { it.copy(isChildTimeline = true, hasPermission = true) }
            loadChild()
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (!statsHelper.hasUsageStatsPermission()) {
                _state.update { it.copy(hasPermission = false, isLoading = false) }
                return@launch
            }
            _state.update { it.copy(hasPermission = true, isLoading = true) }

            val now = System.currentTimeMillis()
            val start = now - 24 * 60 * 60 * 1000L
            val events = statsHelper.queryRawEvents(start, now)
            val slots = UsageTimelineAnalyzer.build(slotsCount = 96, now = now, events = events, labeler = statsHelper::appLabel)

            _state.update {
                it.copy(
                    slots = slots,
                    isLoading = false,
                    flaggedCount = slots.count { s -> s.flags.isNotEmpty() },
                    totalActiveMinutes = slots.sumOf { it.activeMinutes },
                    isChildTimeline = false
                )
            }
        }
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineScreen(showTopBar: Boolean = true) {
    val viewModel: TimelineViewModel = viewModel()
    val state by viewModel.state.collectAsState()

    LaunchedEffect(Unit) { viewModel.load() }

    val body: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit = { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!state.hasPermission) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            "Usage access not granted. Enable it in the dashboard to build the timeline.",
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Last 24 hours",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                            )
                            Text(
                                "${formatMinutes(state.totalActiveMinutes)} active",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Text(
                                "Flagged moments",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                            )
                            Text(
                                "${state.flaggedCount}",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (state.flaggedCount > 0) ProblematicAmber else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            if (state.slots.isEmpty() && !state.isLoading) {
                item {
                    Text(
                        "No usage detected in the last 24 hours.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                }
            }

            items(state.slots, key = { it.slotStart }) { slot ->
                TimelineSlotCard(slot = slot)
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showTopBar) {
        Scaffold(
            topBar = {
                GlassTopBar(
                    title = if (state.isChildTimeline) "Child Anomaly Timeline" else "Anomaly Timeline",
                    subtitle = if (state.isChildTimeline) "From child's device - session logs & anomaly markers" else "Session logs & anomaly markers"
                ) {
                    IconButton(onClick = { viewModel.load() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                }
            }
        ) { padding -> body(padding) }
    } else {
        body(androidx.compose.foundation.layout.PaddingValues(0.dp))
    }
}

@Composable
private fun TimelineSlotCard(slot: TimelineSlot) {
    val isFlagged = slot.flags.isNotEmpty()
    val flagColor = if (slot.flags.contains(TimelineFlag.SPIKE)) HighConcernRed else ProblematicAmber

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isFlagged) flagColor.copy(alpha = 0.10f)
            else MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (isFlagged) flagColor else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f))
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    formatTime(slot.slotStart),
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "${slot.activeMinutes} min active - ${slot.distinctPackages} apps",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
                slot.flags.forEach { flag ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${flag.label}: ${slot.activeMinutes} min",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = flagColor
                    )
                }
            }
        }
    }
}

private fun formatTime(timestamp: Long): String =
    SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(timestamp))

private fun formatMinutes(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}