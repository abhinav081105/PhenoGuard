package com.phenoguard.app.ui.screens

import android.app.Application
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.phenoguard.app.data.collector.UsageStatsHelper
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.entity.MoodEntryEntity
import com.phenoguard.app.data.local.entity.UsageRecordEntity
import com.phenoguard.app.data.local.onboarding.OnboardingPrefs
import com.phenoguard.app.data.local.settings.GuardianSettings
import com.phenoguard.app.data.local.settings.WellbeingSettings
import com.phenoguard.app.demo.SyntheticDataGenerator
import com.phenoguard.app.data.local.pairing.PairingManager
import com.phenoguard.app.data.local.pairing.PairingRole
import com.phenoguard.app.data.transfer.UsageReportTransfer
import com.phenoguard.app.domain.classify.UsageStatus
import com.phenoguard.app.domain.evaluators.AdaptiveBaselineEvaluator
import com.phenoguard.app.domain.evaluators.BaselineEvaluator
import com.phenoguard.app.domain.evaluators.InsightCard
import com.phenoguard.app.domain.evaluators.InsightGenerator
import com.phenoguard.app.domain.evaluators.MoodCorrelation
import com.phenoguard.app.domain.evaluators.MoodCorrelator
import com.phenoguard.app.domain.evaluators.NudgeRecommender
import com.phenoguard.app.domain.evaluators.PersonalBaselineResult
import com.phenoguard.app.domain.evaluators.StreakCalculator
import com.phenoguard.app.domain.extractor.BehavioralFeatureExtractor
import com.phenoguard.app.domain.model.Nudge
import com.phenoguard.app.domain.model.RiskTier
import com.phenoguard.app.domain.predictive.ForecastResult
import com.phenoguard.app.domain.predictive.TrendTier
import com.phenoguard.app.domain.predictive.WellbeingForecaster
import com.phenoguard.app.domain.report.DayPoint
import com.phenoguard.app.domain.report.WeeklyReport
import com.phenoguard.app.ml.TFLiteRiskClassifier
import com.phenoguard.app.ml.XAIEngine
import com.phenoguard.app.remote.cloud.ChildFeed
import com.phenoguard.app.remote.cloud.ChildStateSnapshot
import com.phenoguard.app.remote.cloud.ChildSnapshotStore
import com.phenoguard.app.remote.cloud.CloudFamily
import com.phenoguard.app.ui.components.AccentDiamond
import com.phenoguard.app.ui.components.InstrumentCard
import com.phenoguard.app.ui.components.MoodCheckInCard
import com.phenoguard.app.ui.components.MoodOption
import com.phenoguard.app.ui.components.PrivacyCounts
import com.phenoguard.app.ui.components.PrivacyScreen
import com.phenoguard.app.ui.components.RiskRing
import com.phenoguard.app.ui.components.SectionRule
import com.phenoguard.app.ui.theme.PhenoColors
import com.phenoguard.app.ui.theme.PhenoType
import com.phenoguard.app.ui.theme.formatMinutes
import com.phenoguard.app.widget.PhenoGuardWidget
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// â”€â”€ UI state â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

data class DashboardUiState(
    val record: UsageRecordEntity? = null,
    val isLoading: Boolean = false,
    val hasUsagePermission: Boolean = false,
    val message: String? = null,
    val goalMinutes: Int = 180,
    val streakDays: Int = 0,
    val weekly: List<DayPoint> = emptyList(),
    val forecast: ForecastResult? = null,
    val currentMoodKey: String? = null,
    val moodCorrelation: MoodCorrelation? = null,
    val insights: List<InsightCard> = emptyList(),
    val personalBaseline: PersonalBaselineResult? = null,
    val showPrivacy: Boolean = false,
    val privacyCounts: PrivacyCounts = PrivacyCounts(),
    val childModeActive: Boolean = false,
    val childModeMinutesLeft: Int = 0,
    val isParentMode: Boolean = false,
    val childScreenMinutes: Int = 0,
    val childGoalMinutes: Int = 0,
    val childOnline: Boolean = false,
    val childApps: List<com.phenoguard.app.domain.risk.AppRisk> = emptyList(),
    val childAlerts: List<com.phenoguard.app.domain.risk.AppRisk> = emptyList(),
    val childStatus: String = "HEALTHY",
    val childStatusReasons: List<String> = emptyList(),
    val childNightMinutes: Int = 0,
    val childMidnightMinutes: Int = 0,
    val childRiskyDays: Int = 0,
    val childNewApps: List<String> = emptyList(),
    val childRestrictedCount: Int = 0,
    val childDayStart: Long = 0L,
    val childSwitchVelocityPer10Min: Int = 0,
    val childRapidBounceRatio: Float = 0f,
    val childSlouchScore: Float = 0f,
    val childSlouchPercent: Int = 0,
    val childTopRiskDrivers: List<String> = emptyList()
)

// â”€â”€ ViewModel â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

class DashboardViewModel(app: Application) : AndroidViewModel(app) {

    private val statsHelper = UsageStatsHelper(app)
    private val dao = AppDatabase.getInstance(app).usageMetricsDao()
    private val moodDao = AppDatabase.getInstance(app).moodDao()
    private val reportDao = AppDatabase.getInstance(app).sharedReportDao()

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    init {
        checkPermission()
        refreshGoal()
        refreshStreak()
        refreshChildMode()
        collectDerivedData()
        loadChildFeed()
        viewModelScope.launch {
            // Keeps the session banner honest while the app is open.
            while (true) {
                refreshChildMode()
                delay(20_000)
            }
        }
    }

    private fun loadChildFeed() {
        val app = getApplication<Application>()
        val snap = PairingManager.get(app).snapshot()
        val isParent = snap.paired && snap.role == PairingRole.PARENT
        _uiState.update { it.copy(isParentMode = isParent) }
        if (!isParent) return
        // Show last cached state immediately so the parent never sees blank data
        ChildSnapshotStore.state(app)?.let { raw ->
            ChildFeed.parseState(raw)?.let(::applyChild)
        }
        ChildSnapshotStore.report(app)?.let { raw ->
            applyChildReport(raw)
        }
        viewModelScope.launch {
            CloudFamily.listenChildState(app).collect { raw ->
                ChildSnapshotStore.saveState(app, raw)
                ChildFeed.parseState(raw)?.let(::applyChild)
            }
        }
        viewModelScope.launch {
            CloudFamily.listenChildReport(app).collect { raw ->
                ChildSnapshotStore.saveReport(app, raw)
                applyChildReport(raw)
            }
        }
    }

    private fun applyChild(child: ChildStateSnapshot) {
        _uiState.update {
            it.copy(
                childScreenMinutes = child.usedMinutes,
                childGoalMinutes = child.limitMinutes,
                childOnline = child.online,
                childApps = child.apps,
                childAlerts = child.alerts,
                childStatus = child.status,
                childStatusReasons = child.statusReasons,
                childNightMinutes = child.nightMinutes,
                childMidnightMinutes = child.midnightMinutes,
                childRiskyDays = child.riskyDays,
                childNewApps = child.newApps,
                childRestrictedCount = child.restrictedCount,
                childDayStart = child.dayStart,
                childSwitchVelocityPer10Min = child.switchVelocityPer10Min,
                childRapidBounceRatio = child.rapidBounceRatio,
                childSlouchScore = child.slouchScore,
                childSlouchPercent = child.slouchPercent,
                childTopRiskDrivers = child.topRiskDrivers
            )
        }
    }

    /** Parent screens show the child's 7-day trend, never the parent's own data. */
    private fun applyChildReport(raw: String) {
        val detail = UsageReportTransfer.parseReportJson(raw) ?: return
        val todayMinutes = detail.records.maxByOrNull { it.timestamp }?.totalScreenTimeMinutes ?: 0
        val points = WeeklyReport.build(detail.records, days = 7).let { pts ->
            val todayKey = java.time.LocalDate.now().toString()
            pts.map { p -> if (p.date == todayKey && !p.hasRecord && todayMinutes > 0) p.copy(minutes = todayMinutes, hasRecord = true) else p }
        }
        if (points.isNotEmpty()) _uiState.update { it.copy(weekly = points) }
    }

    private fun collectDerivedData() {
        viewModelScope.launch {
            dao.getLatestRecordFlow().collect { record ->
                _uiState.update { it.copy(record = record) }
            }
        }
        viewModelScope.launch {
            dao.getPastWeekRecordsFlow().collect { records ->
                val sorted = records.sortedBy { it.timestamp }
                val forecast = WellbeingForecaster.forecast(sorted)
                val topAppName = runCatching {
                    statsHelper.queryAppUsage(
                        System.currentTimeMillis() - 7 * 24 * 60 * 60 * 1000L,
                        System.currentTimeMillis()
                    ).maxByOrNull { it.totalTimeForegroundMillis }?.packageName
                }.getOrNull()

                val insights = InsightGenerator.generate(sorted, topAppName)
                val moods = moodDao.getAllNow()
                val correlation = MoodCorrelator.correlate(sorted, moods)
                val personalBaseline = AdaptiveBaselineEvaluator.evaluate(sorted)
                val goal = WellbeingSettings.dailyGoalMinutes(getApplication())

                _uiState.update {
                    it.copy(
                        forecast = forecast,
                        insights = insights,
                        moodCorrelation = correlation,
                        personalBaseline = personalBaseline,
                        weekly = WeeklyReport.build(dao.getRecentRecords(), days = 7).let { pts ->
                            val todayKey = java.time.LocalDate.now().toString()
                            val todayMinutes = records.maxByOrNull { it.timestamp }?.totalScreenTimeMinutes ?: 0
                            pts.map { p -> if (p.date == todayKey && !p.hasRecord && todayMinutes > 0) p.copy(minutes = todayMinutes, hasRecord = true) else p }
                        },
                        goalMinutes = goal
                    )
                }
            }
        }
        viewModelScope.launch {
            moodDao.getLatestFlow().collect { mood ->
                _uiState.update {
                    it.copy(currentMoodKey = mood?.let { m -> levelToKey(m.moodLevel) })
                }
            }
        }
    }

    private fun levelToKey(level: Int): String = when (level) {
        1 -> "stressed"
        2 -> "low"
        3 -> "neutral"
        4 -> "good"
        else -> "great"
    }

    private fun keyToLevel(key: String): Int = when (key) {
        "stressed" -> 1
        "low" -> 2
        "neutral" -> 3
        "good" -> 4
        else -> 5
    }

    private fun keyToEmoji(key: String): String = when (key) {
        "stressed" -> "ðŸ˜ž"
        "low" -> "ðŸ™"
        "neutral" -> "ðŸ˜"
        "good" -> "ðŸ™‚"
        else -> "ðŸ˜„"
    }

    fun logMood(mood: MoodOption) {
        viewModelScope.launch(Dispatchers.IO) {
            moodDao.insert(
                MoodEntryEntity(
                    dateString = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                        .format(Date(System.currentTimeMillis())),
                    timestamp = System.currentTimeMillis(),
                    moodLevel = keyToLevel(mood.moodKey),
                    emoji = keyToEmoji(mood.moodKey)
                )
            )
            val records = dao.getRecentRecords()
            val correlation = MoodCorrelator.correlate(records, moodDao.getAllNow())
            _uiState.update { it.copy(moodCorrelation = correlation) }
        }
    }

    fun togglePrivacy() {
        viewModelScope.launch(Dispatchers.IO) {
            val counts = PrivacyCounts(
                usageRecords = dao.countAll(),
                moodEntries = moodDao.count(),
                pairedReports = reportDao.count()
            )
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(showPrivacy = !it.showPrivacy, privacyCounts = counts) }
            }
        }
    }

    fun closePrivacy() {
        _uiState.update { it.copy(showPrivacy = false) }
    }

    fun deleteAllData() {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            dao.clearAll()
            moodDao.clearAll()
            reportDao.clearAll()
            WellbeingSettings.resetAll(app)
            OnboardingPrefs.get(app).reset()
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        showPrivacy = false,
                        record = null,
                        forecast = null,
                        insights = emptyList(),
                        moodCorrelation = null,
                        personalBaseline = null,
                        currentMoodKey = null,
                        streakDays = 0,
                        weekly = emptyList(),
                        message = "All local data deleted"
                    )
                }
            }
            PhenoGuardWidget.updateAll(app)
        }
    }

    fun generatePrivacyReceipt() {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val receipt = buildString {
                appendLine("PhenoGuard privacy receipt")
                appendLine("Generated: ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())}")
                appendLine("Device: ${android.os.Build.MODEL}")
                appendLine()
                appendLine("Usage records: ${dao.countAll()}")
                appendLine("Mood entries: ${moodDao.count()}")
                appendLine("Imported family reports: ${reportDao.count()}")
                appendLine()
                appendLine("All of the above is stored only on this device.")
                appendLine("Only the paired-device channel may leave the phone, and only")
                appendLine("after the child shares it from their own screen.")
            }
            withContext(Dispatchers.Main) {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "PhenoGuard privacy receipt")
                    putExtra(Intent.EXTRA_TEXT, receipt)
                }
                app.startActivity(
                    Intent.createChooser(send, "Export privacy receipt")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun checkPermission() {
        _uiState.update { it.copy(hasUsagePermission = statsHelper.hasUsageStatsPermission()) }
    }

    fun refreshGoal() {
        _uiState.update {
            it.copy(goalMinutes = WellbeingSettings.dailyGoalMinutes(getApplication()))
        }
    }

    fun refreshChildMode() {
        val app = getApplication<Application>()
        val active = GuardianSettings.childModeActive(app)
        _uiState.update {
            it.copy(
                childModeActive = active,
                childModeMinutesLeft = if (active) {
                    (GuardianSettings.childRemainingMillis(app) / 60_000L).toInt()
                } else 0
            )
        }
    }

    fun endChildMode() {
        val app = getApplication<Application>()
        GuardianSettings.endChildMode(app)
        com.phenoguard.app.admin.ChildModeAlarm.cancel(app)
        com.phenoguard.app.service.ChildModeService.stop(app)
        refreshChildMode()
        _uiState.update { it.copy(message = "Child mode ended") }
    }

    private fun refreshStreak() {
        viewModelScope.launch {
            val streak = StreakCalculator.healthyStreakDays(dao.getRecentRecords())
            _uiState.update { it.copy(streakDays = streak) }
        }
    }

    fun refreshNow() {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoading = true, message = null) }
            try {
                if (!statsHelper.hasUsageStatsPermission()) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            hasUsagePermission = false,
                            message = "Usage access not granted"
                        )
                    }
                    return@launch
                }
                val now = System.currentTimeMillis()
                val start = now - 24 * 60 * 60 * 1000L

                val rawEvents = statsHelper.queryRawEvents(start, now)
                val screenTimeMinutes = statsHelper.queryTotalScreenTimeMinutes(start, now)
                val features = BehavioralFeatureExtractor.extractFeatures(
                    events = rawEvents,
                    totalScreenTimeMinutes = screenTimeMinutes,
                    targetDateTimestamp = now
                )

                val classifier = TFLiteRiskClassifier(app)
                val mlResult = classifier.classify(features)
                val xai = XAIEngine.explain(features, mlResult)
                val primaryDriver = xai.attributions.firstOrNull { it.isPrimaryDriver }?.featureName
                    ?: "Balanced"
                val baselineFlagged = BaselineEvaluator.evaluate(features)

                val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(now))
                dao.insertOrUpdateRecord(
                    UsageRecordEntity(
                        dateString = dateStr,
                        timestamp = now,
                        lateNightRatio = features.lateNightRatio,
                        appSwitchVelocity = features.appSwitchVelocity,
                        sessionRestartFrequency = features.sessionRestartFrequency,
                        totalScreenTimeMinutes = features.totalScreenTimeMinutes,
                        totalInteractionCount = features.totalInteractionCount,
                        predictedRiskTier = mlResult.predictedTier.tierIndex,
                        riskProbabilityPercent = mlResult.riskProbabilityPercent,
                        primaryDriverFeature = primaryDriver,
                        isBaselineFlagged = baselineFlagged,
                        isDemoRecord = false
                    )
                )
                classifier.close()
                refreshStreak()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        hasUsagePermission = true,
                        message = "Live analysis complete"
                    )
                }
                PhenoGuardWidget.updateAll(app)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, message = "Analysis failed: ${e.message}")
                }
            }
        }
    }

    fun loadDemoData(preset: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, message = null) }
            SyntheticDataGenerator.generate(getApplication(), preset)
            delay(300)
            checkPermission()
            refreshStreak()
            PhenoGuardWidget.updateAll(getApplication())
            _uiState.update { it.copy(isLoading = false, message = "Loaded demo data: $preset") }
        }
    }

    fun dismissMessage() {
        _uiState.update { it.copy(message = null) }
    }

    fun lockChildNow() {
        com.phenoguard.app.remote.cloud.CloudFamily.sendCommand(getApplication(), "LOCK_NOW")
        _uiState.update { it.copy(message = "Lock command sent to child device") }
    }
}

// â”€â”€ Screen â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

@Composable
fun DashboardScreen(
    onOpenSettings: () -> Unit = {},
    onOpenFamily: () -> Unit = {}
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val dashboardLayout by com.phenoguard.app.ui.theme.ThemePreferences.get(appContext)
        .dashboardLayout
        .collectAsStateWithLifecycle(initialValue = com.phenoguard.app.ui.theme.DashboardLayout.CLASSIC)
    val viewModel: DashboardViewModel = viewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val today by com.phenoguard.app.data.local.time.DayChangeMonitor.today.collectAsStateWithLifecycle()
    var aiExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.checkPermission()
        viewModel.refreshGoal()
        viewModel.refreshChildMode()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(PhenoColors.canvas)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            DashboardHeader(
                today = today,
                onPrivacy = { viewModel.togglePrivacy() },
                onSettings = onOpenSettings
            )

            Column(
                verticalArrangement = Arrangement.spacedBy(when (dashboardLayout) {
                    com.phenoguard.app.ui.theme.DashboardLayout.COMPACT -> 8.dp
                    com.phenoguard.app.ui.theme.DashboardLayout.SPACIOUS -> 22.dp
                    com.phenoguard.app.ui.theme.DashboardLayout.FOCUS -> 18.dp
                    else -> 14.dp
                }),
                modifier = Modifier.padding(horizontal = when (dashboardLayout) {
                    com.phenoguard.app.ui.theme.DashboardLayout.COMPACT -> 12.dp
                    com.phenoguard.app.ui.theme.DashboardLayout.SPACIOUS -> 24.dp
                    else -> 18.dp
                })
            ) {
                if (!state.hasUsagePermission) {
                    var showUsageDisclosure by remember { mutableStateOf(false) }
                    if (showUsageDisclosure) {
                        AlertDialog(
                            onDismissRequest = { showUsageDisclosure = false },
                            title = { Text("Usage access disclosure") },
                            text = {
                                Text(
                                    "PhenoGuard uses Android Usage Access to read app usage totals (screen time, app launches, and foreground app categories) so it can show reports and safety alerts. " +
                                    "PhenoGuard does not read messages, calls, photos, contacts, or screen content. Usage data is processed for digital wellbeing features and is not sold."
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    showUsageDisclosure = false
                                    context.startActivity(UsageStatsHelper(context).createSettingsIntent())
                                }) { Text("Continue") }
                            },
                            dismissButton = {
                                TextButton(onClick = { showUsageDisclosure = false }) { Text("Not now") }
                            }
                        )
                    }
                    PermissionCard(
                        onGrant = { showUsageDisclosure = true }
                    )
                }

                state.message?.let { msg ->
                    MessageRow(msg = msg, onDismiss = { viewModel.dismissMessage() })
                }

                if (state.childModeActive) {
                    ChildModeBanner(
                        minutesLeft = state.childModeMinutesLeft,
                        onEnd = { viewModel.endChildMode() }
                    )
                }

                if (dashboardLayout == com.phenoguard.app.ui.theme.DashboardLayout.ANALYTICS && state.weekly.isNotEmpty()) {
                    val weeklyWithToday = run {
                        val todayKey = java.time.LocalDate.now().toString()
                        val todayMinutes = if (state.isParentMode) state.childScreenMinutes else (state.record?.totalScreenTimeMinutes ?: 0)
                        val base = state.weekly
                        if (todayMinutes <= 0) base else base.map { p -> if (p.date == todayKey && p.minutes <= 0) p.copy(minutes = todayMinutes, hasRecord = true) else p }
                    }
                    WeeklyCard(points = weeklyWithToday, goalMinutes = if (state.isParentMode && state.childGoalMinutes > 0) state.childGoalMinutes else state.goalMinutes)
                }

                if (state.isParentMode) {
                    ParentChildCard(
                        usedMinutes = state.childScreenMinutes,
                        goalMinutes = if (state.childGoalMinutes > 0) state.childGoalMinutes else 180,
                        online = state.childOnline,
                        alerts = state.childAlerts,
                        status = state.childStatus,
                        reasons = state.childStatusReasons,
                        nightMinutes = state.childNightMinutes,
                        midnightMinutes = state.childMidnightMinutes,
                        riskyDays = state.childRiskyDays,
                        newApps = state.childNewApps,
                        restrictedCount = state.childRestrictedCount,
                        stale = state.childDayStart in 1 until today.atStartOfDay(java.time.ZoneId.systemDefault())
                            .toInstant().toEpochMilli(),
                        onLockNow = { viewModel.lockChildNow() },
                        onSetDailyLimit = { onOpenFamily() },
                        onSetBedtime = { onOpenFamily() }
                    )
                    MultimodalXaiCard(
                        switchVelocityPer10Min = state.childSwitchVelocityPer10Min,
                        slouchPercent = state.childSlouchPercent,
                        topRiskDrivers = state.childTopRiskDrivers
                    )
                } else {
                    state.record?.let { record ->
                        TodayCard(
                            record = record,
                            goalMinutes = state.goalMinutes,
                            streakDays = state.streakDays
                        )
                    }
                }

                if (state.weekly.isNotEmpty() && dashboardLayout != com.phenoguard.app.ui.theme.DashboardLayout.ANALYTICS) {
                    WeeklyCard(
                        points = state.weekly,
                        goalMinutes = if (state.isParentMode && state.childGoalMinutes > 0) {
                            state.childGoalMinutes
                        } else state.goalMinutes
                    )
                }


                // Parent mode is the child's dashboard only â€” no local mood,
                // Note: parent mode shows the live child dashboard only ? no local mood,
                // forecast or analytics from the parent's own phone.
                if (!state.isParentMode && state.record == null && !state.isLoading) {
                    EmptyCard()
                }

                if (!state.isParentMode) state.record?.let { record ->
                    SectionRule("Patterns")
                    InsightCardView(
                        insights = state.insights,
                        record = record,
                        expanded = aiExpanded,
                        onToggle = { aiExpanded = !aiExpanded }
                    )

                    SectionRule("Tomorrow")
                    ForecastTile(
                        forecast = state.forecast,
                        nudge = NudgeRecommender.generateNudge(
                            record.toBehavioralFeatures(),
                            record.getRiskTier(),
                            record.primaryDriverFeature
                        )
                    )
                }

                if (!state.isParentMode) {
                    SectionRule("Wellbeing")
                    MoodCheckInCard(
                        currentMoodKey = state.currentMoodKey,
                        correlation = state.moodCorrelation,
                        onMoodSelected = { mood -> viewModel.logMood(mood) }
                    )

                    AnalyticsCard(
                        loading = state.isLoading,
                        onRun = { viewModel.refreshNow() },
                        onLoad = { preset -> viewModel.loadDemoData(preset) }
                    )
                }

                Spacer(Modifier.height(20.dp))
            }
        }

        AnimatedVisibility(
            visible = state.showPrivacy,
            enter = fadeIn(tween(200)) + slideInVertically(tween(240)) { it / 2 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { it / 2 },
            modifier = Modifier.fillMaxSize()
        ) {
            PrivacyScreen(
                counts = state.privacyCounts,
                onDeleteAll = { viewModel.deleteAllData() },
                onClose = { viewModel.closePrivacy() },
                onGenerateReceipt = { viewModel.generatePrivacyReceipt() }
            )
        }
    }
}

// â”€â”€ Header â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

@Composable
private fun DashboardHeader(
    today: java.time.LocalDate,
    onPrivacy: () -> Unit,
    onSettings: () -> Unit
) {
    // Day is collected once in DashboardScreen and passed down, so greeting/date
    // refresh at midnight without duplicate collectors.
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greeting = when {
        hour < 12 -> "Good morning"
        hour < 17 -> "Good afternoon"
        else -> "Good evening"
    }
    Column(Modifier.padding(start = 20.dp, end = 16.dp, top = 20.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "PHENOGUARD",
                    style = PhenoType.SectionLabel,
                    color = PhenoColors.accent
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    greeting,
                    style = PhenoType.Title,
                    color = PhenoColors.textPrimary
                )
                Text(
                    java.time.format.DateTimeFormatter
                        .ofPattern("EEEE, d MMMM", Locale.getDefault())
                        .format(today),
                    style = PhenoType.Caption,
                    color = PhenoColors.textTertiary
                )
            }
            IconCircle(
                icon = Icons.Filled.Lock,
                contentDescription = "Privacy receipt",
                onClick = onPrivacy
            )
            Spacer(Modifier.width(8.dp))
            IconCircle(
                icon = Icons.Filled.Settings,
                contentDescription = "Settings",
                onClick = onSettings
            )
        }
    }
}

@Composable
private fun IconCircle(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(PhenoColors.surface)
            .border(1.dp, PhenoColors.border, CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = PhenoColors.textSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

// â”€â”€ Cards â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

@Composable
private fun PermissionCard(onGrant: () -> Unit) {
    InstrumentCard(modifier = Modifier.fillMaxWidth(), accent = PhenoColors.warning) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Warning,
                contentDescription = null,
                tint = PhenoColors.warning,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Usage access needed",
                    style = PhenoType.Body.copy(fontWeight = FontWeight.SemiBold),
                    color = PhenoColors.textPrimary
                )
                Text(
                    "Without it PhenoGuard cannot read screen time.",
                    style = PhenoType.Caption,
                    color = PhenoColors.textSecondary
                )
            }
            TextButton(onClick = onGrant) {
                Text("Grant", color = PhenoColors.accent)
            }
        }
    }
}

@Composable
private fun MessageRow(msg: String, onDismiss: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PhenoColors.accentSoft)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            msg,
            modifier = Modifier.weight(1f),
            style = PhenoType.Caption,
            color = PhenoColors.textSecondary
        )
        TextButton(onClick = onDismiss) {
            Text("Dismiss", style = PhenoType.Caption, color = PhenoColors.accent)
        }
    }
}

@Composable
private fun ChildModeBanner(minutesLeft: Int, onEnd: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PhenoColors.surface)
            .border(1.dp, PhenoColors.border, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(PhenoColors.accent))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "Child mode is running",
                style = PhenoType.Body.copy(fontWeight = FontWeight.Medium),
                color = PhenoColors.textPrimary
            )
            Text(
                if (minutesLeft > 0) "$minutesLeft min left in this session" else "Session ending",
                style = PhenoType.Caption,
                color = PhenoColors.textSecondary
            )
        }
        TextButton(onClick = onEnd) {
            Text("End", style = PhenoType.Caption, color = PhenoColors.danger)
        }
    }
}

/** The one card a parent reads first: today's time, goal and risk together. */
@Composable
private fun TodayCard(
    record: UsageRecordEntity,
    goalMinutes: Int,
    streakDays: Int
) {
    val tier = record.getRiskTier()
    val tierColor = when (tier) {
        RiskTier.HEALTHY -> PhenoColors.success
        RiskTier.PROBLEMATIC -> PhenoColors.warning
        RiskTier.HIGH_CONCERN -> PhenoColors.danger
    }
    val fraction = (record.totalScreenTimeMinutes.toFloat() / goalMinutes.coerceAtLeast(1))
        .coerceIn(0f, 1f)
    val overGoal = record.totalScreenTimeMinutes > goalMinutes

    InstrumentCard(Modifier.fillMaxWidth(), accent = tierColor) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "SCREEN TIME TODAY",
                    style = PhenoType.SectionLabel,
                    color = PhenoColors.textTertiary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    formatMinutes(record.totalScreenTimeMinutes),
                    style = PhenoType.Display,
                    color = PhenoColors.textPrimary
                )
                Text(
                    if (overGoal) {
                        "${formatMinutes(record.totalScreenTimeMinutes - goalMinutes)} over the " +
                            "${formatMinutes(goalMinutes)} goal"
                    } else {
                        "${formatMinutes(goalMinutes - record.totalScreenTimeMinutes)} left of " +
                            "${formatMinutes(goalMinutes)} goal"
                    },
                    style = PhenoType.Caption,
                    color = if (overGoal) PhenoColors.warning else PhenoColors.textSecondary
                )
            }
            Spacer(Modifier.width(14.dp))
            Box(contentAlignment = Alignment.Center) {
                RiskRing(fraction, tierColor, Modifier.size(76.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "${record.riskProbabilityPercent}%",
                        style = PhenoType.DataValue.copy(fontSize = 18.sp),
                        color = PhenoColors.textPrimary
                    )
                    Text(
                        "risk",
                        style = PhenoType.Caption.copy(fontSize = 10.sp),
                        color = PhenoColors.textTertiary
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tier.displayName, style = PhenoType.Caption, color = tierColor)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(3.dp).clip(CircleShape).background(PhenoColors.textTertiary))
            Spacer(Modifier.width(8.dp))
            Text(
                "$streakDays-day healthy streak",
                style = PhenoType.Caption,
                color = PhenoColors.textSecondary
            )
            Spacer(Modifier.weight(1f))
            Text(
                record.primaryDriverFeature,
                style = PhenoType.Caption,
                color = PhenoColors.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WeeklyCard(points: List<DayPoint>, goalMinutes: Int) {
    val maxMinutes = maxOf(points.maxOf { it.minutes }, goalMinutes).coerceAtLeast(1)
    val onTarget = WeeklyReport.daysOnTarget(points, goalMinutes)

    InstrumentCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "LAST 7 DAYS",
                style = PhenoType.SectionLabel,
                color = PhenoColors.textTertiary,
                modifier = Modifier.weight(1f)
            )
            Text(
                "$onTarget of 7 on target",
                style = PhenoType.Caption,
                color = PhenoColors.textSecondary
            )
        }
        Spacer(Modifier.height(14.dp))

        val hasData = points.any { it.minutes > 0 }
        if (!hasData) {
            Text(
                "No screen time recorded this week yet. Run an analysis to fill the chart.",
                style = PhenoType.Caption,
                color = PhenoColors.textTertiary
            )
            Spacer(Modifier.height(10.dp))
        }

        Row(
            Modifier.fillMaxWidth().height(96.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            points.forEach { point ->
                val height = ((point.minutes.toFloat() / maxMinutes) * 0.9f).coerceIn(0.06f, 0.94f)
                val barColor = when {
                    !point.hasRecord -> PhenoColors.surfaceAlt
                    point.minutes > goalMinutes -> PhenoColors.warning
                    point.minutes == 0 -> PhenoColors.surfaceAlt
                    else -> PhenoColors.accent
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Text(
                        if (point.hasRecord && point.minutes > 0) formatMinutes(point.minutes) else "",
                        style = PhenoType.Caption.copy(fontSize = 9.sp),
                        color = PhenoColors.textTertiary,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(height)
                            .clip(
                                RoundedCornerShape(
                                    topStart = 4.dp,
                                    topEnd = 4.dp,
                                    bottomStart = 2.dp,
                                    bottomEnd = 2.dp
                                )
                            )
                            .background(barColor)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        point.dayLabel,
                        style = PhenoType.Caption.copy(fontSize = 10.sp),
                        color = if (point.hasRecord) PhenoColors.textSecondary else PhenoColors.textTertiary
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyCard() {
    InstrumentCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "No analysis yet",
                style = PhenoType.Body.copy(fontWeight = FontWeight.SemiBold),
                color = PhenoColors.textPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Grant usage access and run a live analysis, or load demo data below.",
                textAlign = TextAlign.Center,
                style = PhenoType.Caption,
                color = PhenoColors.textSecondary
            )
        }
    }
}

@Composable
private fun InsightCardView(
    insights: List<InsightCard>,
    record: UsageRecordEntity,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val features = record.toBehavioralFeatures()
    val tier = record.getRiskTier()
    val fakeResult = TFLiteRiskClassifier.ClassificationResult(
        predictedTier = tier,
        riskProbabilityPercent = record.riskProbabilityPercent,
        probabilities = FloatArray(3)
    )
    val explanation = remember(record) { XAIEngine.explain(features, fakeResult) }
    val headline = insights.firstOrNull()?.title ?: "Not enough history for a pattern yet"
    val teaser = insights.firstOrNull()?.body ?: explanation.primarySummary

    InstrumentCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().clickable { onToggle() }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AccentDiamond(color = PhenoColors.ai, size = 6)
                Spacer(Modifier.width(8.dp))
                Text(
                    "WHAT DRIVES THIS",
                    style = PhenoType.SectionLabel,
                    color = PhenoColors.textTertiary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (expanded) "Hide" else "Details",
                    style = PhenoType.Caption,
                    color = PhenoColors.accent
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                headline,
                style = PhenoType.Body.copy(fontWeight = FontWeight.SemiBold),
                color = PhenoColors.textPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                teaser,
                style = PhenoType.Caption,
                color = PhenoColors.textSecondary,
                maxLines = if (expanded) 8 else 2,
                overflow = TextOverflow.Ellipsis
            )

            if (expanded) {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(PhenoColors.divider))
                Spacer(Modifier.height(12.dp))

                insights.forEach { ins ->
                    Text(
                        ins.title,
                        style = PhenoType.Caption.copy(fontWeight = FontWeight.SemiBold),
                        color = PhenoColors.textPrimary
                    )
                    Text(
                        ins.body,
                        style = PhenoType.Caption,
                        color = PhenoColors.textSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                }

                Text(
                    "HOW THE SCORE BREAKS DOWN",
                    style = PhenoType.SectionLabel,
                    color = PhenoColors.textTertiary
                )
                Spacer(Modifier.height(10.dp))
                explanation.attributions.forEach { attr ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1.2f)) {
                            Text(
                                attr.featureName,
                                style = PhenoType.Caption.copy(fontWeight = FontWeight.Medium),
                                color = PhenoColors.textPrimary
                            )
                            Text(
                                attr.rawValueDescription,
                                style = PhenoType.Caption.copy(fontSize = 10.sp),
                                color = PhenoColors.textTertiary
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        ContributionBar(
                            percent = attr.contributionPercent,
                            highlight = attr.isPrimaryDriver,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${attr.contributionPercent}%",
                            style = PhenoType.Numeric.copy(fontSize = 12.sp),
                            color = if (attr.isPrimaryDriver) PhenoColors.accent else PhenoColors.textTertiary
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    explanation.primarySummary,
                    style = PhenoType.Caption,
                    color = PhenoColors.textSecondary
                )
            }
        }
    }
}

@Composable
private fun ContributionBar(percent: Int, highlight: Boolean, modifier: Modifier = Modifier) {
    val fraction = (percent / 100f).coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(PhenoColors.surfaceAlt)
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(if (highlight) PhenoColors.ai else PhenoColors.textTertiary)
        )
    }
}

@Composable
private fun ForecastTile(forecast: ForecastResult?, nudge: Nudge) {
    val trendColor = when (forecast?.trendTier) {
        TrendTier.RISING -> PhenoColors.warning
        TrendTier.IMPROVING -> PhenoColors.success
        TrendTier.STABLE, null -> PhenoColors.textSecondary
    }

    InstrumentCard(Modifier.fillMaxWidth(), accent = trendColor) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "PREDICTED TOMORROW",
                    style = PhenoType.SectionLabel,
                    color = PhenoColors.textTertiary
                )
                Spacer(Modifier.height(6.dp))
                if (forecast == null) {
                    Text(
                        "Not enough history",
                        style = PhenoType.Body,
                        color = PhenoColors.textSecondary
                    )
                    Text(
                        "Three days of records unlock the forecast.",
                        style = PhenoType.Caption,
                        color = PhenoColors.textTertiary
                    )
                } else {
                    Text(
                        forecast.trendTier.displayName,
                        style = PhenoType.Body.copy(fontWeight = FontWeight.SemiBold),
                        color = trendColor
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        WellbeingForecaster.summary(forecast),
                        style = PhenoType.Caption,
                        color = PhenoColors.textSecondary
                    )
                }
            }
            forecast?.let {
                Spacer(Modifier.width(12.dp))
                Text(
                    "${it.predictedTomorrowRisk}%",
                    style = PhenoType.DataValue.copy(fontSize = 28.sp),
                    color = trendColor
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(PhenoColors.divider))
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(PhenoColors.ai))
            Spacer(Modifier.width(8.dp))
            Text(nudge.recommendation, style = PhenoType.Caption, color = PhenoColors.textSecondary)
        }
    }
}

@Composable
private fun AnalyticsCard(
    loading: Boolean,
    onRun: () -> Unit,
    onLoad: (String) -> Unit
) {
    InstrumentCard(Modifier.fillMaxWidth()) {
        Text(
            "ANALYSIS",
            style = PhenoType.SectionLabel,
            color = PhenoColors.textTertiary
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Scan this device now, or load a synthetic pattern for a demo.",
            style = PhenoType.Caption,
            color = PhenoColors.textSecondary
        )
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "healthy" to "Healthy",
                "late_night" to "Late night",
                "switching" to "Switching",
                "high_concern" to "High"
            ).forEach { (key, label) ->
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, PhenoColors.border, RoundedCornerShape(10.dp))
                        .clickable { onLoad(key) }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        style = PhenoType.Caption.copy(fontSize = 11.sp),
                        color = PhenoColors.textSecondary
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(PhenoColors.accent)
                .clickable(enabled = !loading) { onRun() },
            contentAlignment = Alignment.Center
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = PhenoColors.onAccent
                )
            } else {
                Text(
                    "Run live analysis",
                    style = PhenoType.Body.copy(fontWeight = FontWeight.Medium),
                    color = PhenoColors.onAccent
                )
            }
        }
    }
}
@Composable
private fun ParentChildCard(
    usedMinutes: Int,
    goalMinutes: Int,
    online: Boolean,
    alerts: List<com.phenoguard.app.domain.risk.AppRisk>,
    status: String,
    reasons: List<String>,
    nightMinutes: Int,
    midnightMinutes: Int,
    riskyDays: Int,
    newApps: List<String>,
    restrictedCount: Int,
    stale: Boolean = false,
    onLockNow: () -> Unit = {},
    onSetDailyLimit: () -> Unit = {},
    onSetBedtime: () -> Unit = {}
) {
    val fraction = (usedMinutes.toFloat() / goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
    val overGoal = usedMinutes > goalMinutes
    val verdict = UsageStatus.fromName(status)
    val statusColor = when (verdict) {
        UsageStatus.HEALTHY -> PhenoColors.success
        UsageStatus.GOOD -> PhenoColors.warning
        UsageStatus.RISKY -> androidx.compose.ui.graphics.Color(0xFFFF9100)
        UsageStatus.NEEDS_ACTION -> PhenoColors.danger
    }
    val cleanNewApps = newApps.map { pkg ->
        pkg.substringAfterLast('.').replace('_', ' ').replaceFirstChar { c -> if (c.isLowerCase()) c.titlecase(java.util.Locale.getDefault()) else c.toString() }
    }

    androidx.compose.material3.Card(
        modifier = Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = PhenoColors.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, PhenoColors.border)
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("CHILD SCREEN TIME TODAY", style = PhenoType.SectionLabel, color = PhenoColors.textTertiary)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(formatMinutes(usedMinutes), style = PhenoType.Display, color = if (overGoal) PhenoColors.danger else PhenoColors.textPrimary)
                        Text("vs ${formatMinutes(goalMinutes)} goal", style = PhenoType.Body, color = PhenoColors.textSecondary, modifier = Modifier.padding(bottom = 6.dp))
                    }
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp)).background(statusColor.copy(alpha = 0.14f))
                            .border(1.dp, statusColor.copy(alpha = 0.5f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(verdict.label, style = PhenoType.Caption.copy(fontWeight = FontWeight.SemiBold), color = statusColor)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(if (stale) PhenoColors.warning else if (online) PhenoColors.success else PhenoColors.textTertiary))
                        Spacer(Modifier.width(6.dp))
                        Text(if (stale) "Waiting for today's update" else if (online) "Online" else "Offline", style = PhenoType.Caption, color = PhenoColors.textSecondary)
                    }
                }
            }

            androidx.compose.material3.LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp)),
                color = if (overGoal) PhenoColors.danger else PhenoColors.accent,
                trackColor = PhenoColors.border
            )

            if (reasons.isNotEmpty()) {
                Text(reasons.take(2).joinToString(" ? "), style = PhenoType.Caption, color = PhenoColors.textSecondary)
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (nightMinutes > 0) PhenoColors.danger else PhenoColors.success))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (nightMinutes > 0) "Night use: $nightMinutes min (22:00?06:00)" + if (midnightMinutes > 0) " ? $midnightMinutes min after midnight" else ""
                    else "No night usage (22:00?06:00)",
                    style = PhenoType.Caption,
                    color = if (nightMinutes > 0) PhenoColors.danger else PhenoColors.textSecondary
                )
            }

            if (riskyDays > 0 || restrictedCount > 0 || cleanNewApps.isNotEmpty()) {
                Text(
                    buildString {
                        if (riskyDays > 0) append("$riskyDays risky day(s) in a row. ")
                        if (restrictedCount > 0) append("$restrictedCount restricted app(s). ")
                        if (cleanNewApps.isNotEmpty()) append("New apps: ${cleanNewApps.take(2).joinToString(", ")}.")
                    }.trim(),
                    style = PhenoType.Caption,
                    color = PhenoColors.textTertiary
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickActionChip("Lock Now", PhenoColors.danger, Modifier.weight(1f), onLockNow)
                QuickActionChip("Daily Limit", PhenoColors.accent, Modifier.weight(1f), onSetDailyLimit)
                QuickActionChip("Bedtime", PhenoColors.warning, Modifier.weight(1f), onSetBedtime)
            }

            if (alerts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("SAFETY ALERTS", style = PhenoType.SectionLabel, color = PhenoColors.danger)
                    alerts.take(2).forEach { alert ->
                        Text("${alert.label}: ${alert.reason} (${alert.minutes} min)", style = PhenoType.Caption, color = PhenoColors.textPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionChip(label: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = PhenoType.Caption.copy(fontWeight = FontWeight.SemiBold), color = color)
    }
}

@Composable
private fun MultimodalXaiCard(
    switchVelocityPer10Min: Int,
    slouchPercent: Int,
    topRiskDrivers: List<String>
) {
    InstrumentCard(Modifier.fillMaxWidth()) {
        Text("MULTIMODAL SIGNALS", style = PhenoType.SectionLabel, color = PhenoColors.textTertiary)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricPill(
                modifier = Modifier.weight(1f),
                label = "Switching Velocity",
                value = "Peak: $switchVelocityPer10Min / 10m",
                tint = if (switchVelocityPer10Min >= 15) PhenoColors.warning else PhenoColors.accent
            )
            MetricPill(
                modifier = Modifier.weight(1f),
                label = "Viewing Posture",
                value = if (slouchPercent > 0) "Slouch/Close: $slouchPercent%" else "No samples yet",
                tint = if (slouchPercent >= 35) PhenoColors.warning else PhenoColors.success
            )
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(PhenoColors.divider))
        Spacer(Modifier.height(12.dp))
        Text("Top Risk Drivers (On-Device XAI)", style = PhenoType.SectionLabel, color = PhenoColors.accent)
        Spacer(Modifier.height(10.dp))
        if (topRiskDrivers.isEmpty()) {
            Text("No dominant risk drivers detected yet.", style = PhenoType.Caption, color = PhenoColors.textSecondary)
        } else {
            topRiskDrivers.take(3).forEach { driver ->
                val parts = driver.split(":", limit = 2)
                val name = parts.getOrNull(0)?.trim() ?: driver
                val pct = parts.getOrNull(1)?.filter { it.isDigit() }?.toIntOrNull() ?: 0
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, style = PhenoType.Caption.copy(fontWeight = FontWeight.Medium), color = PhenoColors.textPrimary, modifier = Modifier.weight(1f))
                        Text(if (pct > 0) "$pct%" else parts.getOrNull(1)?.trim().orEmpty(), style = PhenoType.Numeric.copy(fontSize = 12.sp), color = PhenoColors.accent)
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(PhenoColors.surfaceAlt)) {
                        Box(Modifier.fillMaxWidth((pct / 100f).coerceIn(0.05f, 1f)).height(5.dp).clip(RoundedCornerShape(3.dp)).background(PhenoColors.accent))
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricPill(modifier: Modifier = Modifier, label: String, value: String, tint: androidx.compose.ui.graphics.Color) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = 0.08f))
            .border(1.dp, tint.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Text(label, style = PhenoType.Caption, color = PhenoColors.textSecondary)
        Spacer(Modifier.height(4.dp))
        Text(value, style = PhenoType.Body.copy(fontWeight = FontWeight.SemiBold), color = tint)
    }
}
