package com.phenoguard.app.ui.screens

import android.app.Application
import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.phenoguard.app.data.collector.UsageStatsHelper
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.entity.UsageRecordEntity
import com.phenoguard.app.data.local.settings.WellbeingSettings
import com.phenoguard.app.domain.evaluators.StreakCalculator
import com.phenoguard.app.domain.model.RiskTier
import com.phenoguard.app.ui.theme.HighConcernRed
import com.phenoguard.app.ui.theme.HealthyGreen
import com.phenoguard.app.ui.theme.ProblematicAmber
import com.phenoguard.app.workers.WorkScheduler
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class WellnessUiState(
    val records: List<UsageRecordEntity> = emptyList(),
    val goalMinutes: Int = 180,
    val focusMinutes: Int = 25,
    val bedtimeMinutes: Int = 22 * 60,
    val windDownEnabled: Boolean = false,
    val streakDays: Int = 0,
    val remainingSeconds: Int = 0,
    val totalSeconds: Int = 0,
    val running: Boolean = false,
    val message: String? = null
)

class WellnessViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = AppDatabase.getInstance(app).usageMetricsDao()
    private val statsHelper = UsageStatsHelper(app)
    private var timerJob: Job? = null
    private var sessionStart: Long? = null

    private val _state = MutableStateFlow(
        WellnessUiState(
            goalMinutes = WellbeingSettings.dailyGoalMinutes(app),
            focusMinutes = WellbeingSettings.focusDurationMinutes(app),
            bedtimeMinutes = WellbeingSettings.bedtimeMinutes(app),
            windDownEnabled = WellbeingSettings.windDownEnabled(app)
        )
    )
    val state: StateFlow<WellnessUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            dao.getPastWeekRecordsFlow().collect { records ->
                _state.update {
                    it.copy(
                        records = records,
                        streakDays = StreakCalculator.healthyStreakDays(records)
                    )
                }
            }
        }
    }

    fun setWindDownEnabled(enabled: Boolean) {
        WellbeingSettings.setWindDownEnabled(getApplication(), enabled)
        WorkScheduler.scheduleWindDownWork(getApplication())
        _state.update { it.copy(windDownEnabled = enabled) }
    }

    fun setGoal(minutes: Int) {
        WellbeingSettings.setDailyGoalMinutes(getApplication(), minutes)
        _state.update { it.copy(goalMinutes = minutes) }
    }

    fun setFocusDuration(minutes: Int) {
        WellbeingSettings.setFocusDurationMinutes(getApplication(), minutes)
        _state.update { it.copy(focusMinutes = minutes) }
        resetFocus()
    }

    fun setBedtime(minutes: Int) {
        WellbeingSettings.setBedtimeMinutes(getApplication(), minutes)
        WorkScheduler.scheduleWindDownWork(getApplication())
        _state.update { it.copy(bedtimeMinutes = minutes) }
    }

    fun startFocus() {
        sessionStart = System.currentTimeMillis()
        _state.update {
            it.copy(
                totalSeconds = it.focusMinutes * 60,
                remainingSeconds = it.focusMinutes * 60,
                running = true,
                message = null
            )
        }
        runTimer()
    }

    fun pauseFocus() {
        _state.update { it.copy(running = false) }
        timerJob?.cancel()
    }

    fun resumeFocus() {
        if (_state.value.remainingSeconds > 0) {
            _state.update { it.copy(running = true) }
            runTimer()
        }
    }

    fun resetFocus() {
        timerJob?.cancel()
        _state.update {
            it.copy(
                running = false,
                remainingSeconds = it.focusMinutes * 60,
                totalSeconds = it.focusMinutes * 60,
                message = null
            )
        }
        sessionStart = null
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun runTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (_state.value.running) {
                delay(1000)
                val remaining = _state.value.remainingSeconds - 1
                if (remaining <= 0) {
                    _state.update { it.copy(remainingSeconds = 0, running = false) }
                    finishSession()
                    break
                }
                _state.update { it.copy(remainingSeconds = remaining) }
            }
        }
    }

    private fun finishSession() {
        val start = sessionStart ?: return
        val launches = statsHelper.countLaunchesBetween(start, System.currentTimeMillis())
        _state.update {
            it.copy(
                message = "Focus session complete. You opened $launches app(s) during it."
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WellnessScreen(showTopBar: Boolean = true) {
    val viewModel: WellnessViewModel = viewModel()
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    val body: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit = { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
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
                        Text(
                            msg,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(onClick = { viewModel.dismissMessage() }) { Text("OK") }
                    }
                }
            }

            StreakCard(streakDays = state.streakDays)

            GoalCard(
                goalMinutes = state.goalMinutes,
                onGoalChange = { viewModel.setGoal(it) }
            )

            TrendCard(records = state.records, goalMinutes = state.goalMinutes)

            FocusTimerCard(
                remainingSeconds = state.remainingSeconds,
                totalSeconds = state.totalSeconds,
                running = state.running,
                focusMinutes = state.focusMinutes,
                onDurationChange = { viewModel.setFocusDuration(it) },
                onStart = { viewModel.startFocus() },
                onPause = { viewModel.pauseFocus() },
                onResume = { viewModel.resumeFocus() },
                onReset = { viewModel.resetFocus() }
            )

            SleepCard(
                bedtimeMinutes = state.bedtimeMinutes,
                records = state.records,
                onBedtimeChange = { viewModel.setBedtime(it) }
            )

            WindDownCard(
                enabled = state.windDownEnabled,
                bedtimeMinutes = state.bedtimeMinutes,
                onToggle = { wantOn ->
                    if (wantOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!granted) {
                            (context as? Activity)?.let { activity ->
                                ActivityCompat.requestPermissions(
                                    activity,
                                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                                    REQUEST_NOTIFICATIONS
                                )
                            }
                        }
                    }
                    viewModel.setWindDownEnabled(wantOn)
                }
            )

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showTopBar) {
        Scaffold(
            topBar = { GlassTopBar("Wellness", subtitle = "Wind-down nudges, bedtime & baseline") }
        ) { padding -> body(padding) }
    } else {
        body(androidx.compose.foundation.layout.PaddingValues(0.dp))
    }
}

private const val REQUEST_NOTIFICATIONS = 1001

@Composable
private fun StreakCard(streakDays: Int) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Healthy streak", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("$streakDays day(s)", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = HealthyGreen)
            Text("Days under your healthy-use threshold.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
        }
    }
}

@Composable
private fun GoalCard(goalMinutes: Int, onGoalChange: (Int) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Daily goal", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(formatMinutes(goalMinutes), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Slider(value = goalMinutes.toFloat(), onValueChange = { onGoalChange(it.toInt()) }, valueRange = 30f..480f, steps = 17)
            Text("Target daily screen time.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
        }
    }
}

@Composable
private fun TrendCard(records: List<UsageRecordEntity>, goalMinutes: Int) {
    val points = records.takeLast(7)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("7-day trend", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            if (points.isEmpty()) {
                Text("No data yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
            } else {
                val max = (points.maxOfOrNull { it.totalScreenTimeMinutes } ?: 0).coerceAtLeast(goalMinutes).coerceAtLeast(1)
                Row(modifier = Modifier.fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                    points.forEach { r ->
                        val h = (r.totalScreenTimeMinutes.toFloat() / max.toFloat()).coerceIn(0.05f, 1f)
                        val color = if (r.totalScreenTimeMinutes > goalMinutes) ProblematicAmber else HealthyGreen
                        Box(modifier = Modifier.weight(1f).height((90 * h).dp).clip(RoundedCornerShape(4.dp)).background(color))
                    }
                }
            }
        }
    }
}

@Composable
private fun FocusTimerCard(
    remainingSeconds: Int,
    totalSeconds: Int,
    running: Boolean,
    focusMinutes: Int,
    onDurationChange: (Int) -> Unit,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onReset: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Focus timer", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            val shown = if (remainingSeconds > 0 || running) remainingSeconds else focusMinutes * 60
            Text(formatMmSs(shown), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Slider(value = focusMinutes.toFloat(), onValueChange = { onDurationChange(it.toInt()) }, valueRange = 5f..120f, steps = 22)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!running && remainingSeconds == 0) {
                    TextButton(onClick = onStart) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Start") }
                } else if (running) {
                    TextButton(onClick = onPause) { Icon(Icons.Default.Pause, null); Spacer(Modifier.width(4.dp)); Text("Pause") }
                } else {
                    TextButton(onClick = onResume) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Resume") }
                }
                TextButton(onClick = onReset) { Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(4.dp)); Text("Reset") }
            }
        }
    }
}

@Composable
private fun SleepCard(bedtimeMinutes: Int, records: List<UsageRecordEntity>, onBedtimeChange: (Int) -> Unit) {
    val late = ((records.lastOrNull()?.lateNightRatio ?: 0f) * (records.lastOrNull()?.totalScreenTimeMinutes ?: 0)).toInt()
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Bedtime", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(minutesToClock(bedtimeMinutes), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Slider(value = bedtimeMinutes.toFloat(), onValueChange = { onBedtimeChange(it.toInt()) }, valueRange = (20*60).toFloat()..(23*60+30).toFloat())
            Text("Late-night use (last record): ${late} min", style = MaterialTheme.typography.bodySmall, color = if (late > 0) ProblematicAmber else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
        }
    }
}

@Composable
private fun WindDownCard(enabled: Boolean, bedtimeMinutes: Int, onToggle: (Boolean) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Wind-down nudges", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                    Text("A quiet local reminder at your bedtime to put the phone down. Never sent to a server.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.padding(top = 2.dp))
                }
                Switch(checked = enabled, onCheckedChange = onToggle)
            }
            Spacer(Modifier.height(10.dp))
            Text(if (enabled) "Next nudge scheduled for ${minutesToClock(bedtimeMinutes)}." else "Enable to get notified at ${minutesToClock(bedtimeMinutes)}.", style = MaterialTheme.typography.labelMedium, color = if (enabled) HealthyGreen else ProblematicAmber)
        }
    }
}

private fun formatMinutes(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}

private fun formatMmSs(totalSeconds: Int): String {
    val m = totalSeconds / 60
    val s = totalSeconds % 60
    return "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
}

private fun minutesToClock(minutes: Int): String {
    if (minutes < 0) return "off"
    val h24 = minutes / 60
    val h12 = (h24 % 12).let { if (it == 0) 12 else it }
    val min = minutes % 60
    val ampm = if (h24 < 12) "AM" else "PM"
    return "$h12:${min.toString().padStart(2, '0')} $ampm"
}