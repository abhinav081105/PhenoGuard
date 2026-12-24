package com.phenoguard.app.ui.screens

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.phenoguard.app.admin.DeviceAdminHelper
import com.phenoguard.app.admin.TamperGuard
import com.phenoguard.app.data.local.onboarding.OnboardingPrefs
import com.phenoguard.app.data.local.pairing.FamilyPolicy
import com.phenoguard.app.data.local.pairing.PairingManager
import com.phenoguard.app.data.local.pairing.PairingRole
import com.phenoguard.app.data.local.pairing.PairingSnapshot
import com.phenoguard.app.data.local.pairing.PolicyCodec
import com.phenoguard.app.data.local.schedule.BedtimeSchedule
import com.phenoguard.app.data.local.settings.GuardianSettings
import com.phenoguard.app.data.local.settings.RestrictedApps
import com.phenoguard.app.data.local.settings.WellbeingSettings
import com.phenoguard.app.remote.cloud.CloudFamily
import com.phenoguard.app.remote.cloud.ParentAlertService
import org.json.JSONArray
import org.json.JSONObject
import com.phenoguard.app.ui.components.InstrumentCard
import com.phenoguard.app.ui.theme.PhenoColors
import com.phenoguard.app.ui.theme.PhenoType
import com.phenoguard.app.ui.theme.ThemeMode
import com.phenoguard.app.ui.theme.ThemePreferences
import com.phenoguard.app.ui.theme.DashboardLayout
import com.phenoguard.app.ui.theme.InterfaceAccent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ── State ────────────────────────────────────────────────────────────────────

data class SettingsUiState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dashboardLayout: DashboardLayout = DashboardLayout.CLASSIC,
    val interfaceAccent: InterfaceAccent = InterfaceAccent.FOREST,
    val animationsEnabled: Boolean = true,
    val textScale: Float = 1f,
    val goalMinutes: Int = 180,
    val bedtimeEnabled: Boolean = false,
    val bedtimeStart: Int = 22 * 60,
    val bedtimeEnd: Int = 6 * 60,
    val appLockEnabled: Boolean = true,
    val isAdmin: Boolean = false,
    val tamperPending: Boolean = false,
    val pairing: PairingSnapshot = PairingSnapshot(),
    val policyToken: String = "",
    val restrictedPackages: Set<String> = emptySet(),
    val newApps: List<RestrictedApps.NewApp> = emptyList(),
    val message: String? = null
)

class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = ThemePreferences.get(app)
    private val pairing = PairingManager.get(app)

    private val _ui = MutableStateFlow(SettingsUiState())
    val ui: StateFlow<SettingsUiState> = _ui.asStateFlow()

    init {
        reload()
        viewModelScope.launch {
            prefs.mode.collect { mode -> _ui.update { it.copy(themeMode = mode) } }
        }
        viewModelScope.launch { prefs.dashboardLayout.collect { v -> _ui.update { it.copy(dashboardLayout = v) } } }
        viewModelScope.launch { prefs.accent.collect { v -> _ui.update { it.copy(interfaceAccent = v) } } }
        viewModelScope.launch { prefs.animationsEnabled.collect { v -> _ui.update { it.copy(animationsEnabled = v) } } }
        viewModelScope.launch { prefs.textScale.collect { v -> _ui.update { it.copy(textScale = v) } } }
    }

    fun reload() {
        val app = getApplication<Application>()
        _ui.update {
            it.copy(
                goalMinutes = WellbeingSettings.dailyGoalMinutes(app),
                bedtimeEnabled = WellbeingSettings.bedtimeEnabled(app),
                bedtimeStart = WellbeingSettings.bedtimeStartMinutes(app),
                bedtimeEnd = WellbeingSettings.bedtimeEndMinutes(app),
                appLockEnabled = GuardianSettings.appLockEnabled(app),
                isAdmin = DeviceAdminHelper.isAdminActive(app),
                tamperPending = TamperGuard.hasPendingAlert(app),
                pairing = pairing.snapshot(),
                restrictedPackages = RestrictedApps.all(app),
                newApps = RestrictedApps.newApps(app)
            )
        }
    }

    fun setTheme(mode: ThemeMode) = prefs.set(mode)
    fun setDashboardLayout(value: DashboardLayout) = prefs.setDashboardLayout(value)
    fun setAccent(value: InterfaceAccent) = prefs.setAccent(value)
    fun setAnimations(value: Boolean) = prefs.setAnimationsEnabled(value)
    fun setTextScale(value: Float) = prefs.setTextScale(value)
    fun resetInterface() = prefs.resetInterface()

    fun setGoal(minutes: Int) {
        val app = getApplication<Application>()
        WellbeingSettings.setDailyGoalMinutes(app, minutes)
        _ui.update { it.copy(goalMinutes = minutes) }
        // Module 5.1: push the new daily limit to the paired child device.
        CloudFamily.sendCommand(app, "SET_DAILY_LIMIT", JSONObject().put("minutes", minutes).toString())
    }

    fun setAppLock(enabled: Boolean) {
        GuardianSettings.setAppLockEnabled(getApplication(), enabled)
        _ui.update { it.copy(appLockEnabled = enabled) }
    }

    fun setBedtimeEnabled(enabled: Boolean) {
        val app = getApplication<Application>()
        WellbeingSettings.setBedtimeEnabled(app, enabled)
        _ui.update { it.copy(bedtimeEnabled = enabled) }
        sendBedtimeCommand(app)
    }

    fun shiftBedtimeStart(delta: Int) = updateBedtime(startDelta = delta)
    fun shiftBedtimeEnd(delta: Int) = updateBedtime(endDelta = delta)

    private fun updateBedtime(startDelta: Int = 0, endDelta: Int = 0) {
        val app = getApplication<Application>()
        val start = (WellbeingSettings.bedtimeStartMinutes(app) + startDelta).mod(24 * 60)
        val end = (WellbeingSettings.bedtimeEndMinutes(app) + endDelta).mod(24 * 60)
        WellbeingSettings.setBedtimeStartMinutes(app, start)
        WellbeingSettings.setBedtimeEndMinutes(app, end)
        _ui.update { it.copy(bedtimeStart = start, bedtimeEnd = end) }
        sendBedtimeCommand(app)
    }

    /** Module 5.3: mirror the no-usage window to the child for night detection. */
    private fun sendBedtimeCommand(app: Application) {
        val payload = JSONObject()
            .put("enabled", WellbeingSettings.bedtimeEnabled(app))
            .put("start", WellbeingSettings.bedtimeStartMinutes(app))
            .put("end", WellbeingSettings.bedtimeEndMinutes(app))
        CloudFamily.sendCommand(app, "SET_BEDTIME", payload.toString())
    }

    // ── Restricted apps (module 5.2) ─────────────────────────────────────────

    fun addRestricted(packageName: String) {
        val app = getApplication<Application>()
        RestrictedApps.add(app, packageName)
        pushRestricted(app)
    }

    fun removeRestricted(packageName: String) {
        val app = getApplication<Application>()
        RestrictedApps.remove(app, packageName)
        pushRestricted(app)
    }

    /** Add the given app if it is an installed package (used for detected new apps). */
    fun restrictDetectedApp(packageName: String) = addRestricted(packageName)

    private fun pushRestricted(app: Application) {
        val packages = RestrictedApps.all(app)
        _ui.update { it.copy(restrictedPackages = packages) }
        val payload = JSONObject().put("packages", JSONArray(packages.toList()))
        CloudFamily.sendCommand(app, "SET_RESTRICTED_APPS", payload.toString())
    }

    fun dismissMessage() = _ui.update { it.copy(message = null) }

    fun acknowledgeTamper() {
        TamperGuard.acknowledge(getApplication())
        reload()
    }

    // ── Pairing ─────────────────────────────────────────────────────────────

    fun startHosting() {
        val code = pairing.startHosting()
        reload()
        _ui.update {
            it.copy(message = "Share code $code with the child device. It expires in 10 minutes.")
        }
    }

    fun cancelHosting() {
        pairing.cancelHosting()
        reload()
    }

    fun confirmVerifier(typed: String) {
        val ok = pairing.confirmVerifier(typed)
        if (ok) {
            runCatching { com.phenoguard.app.remote.cloud.CloudFamily.ensureAuth {} }
            runCatching { ParentAlertService.start(getApplication()) }
        }
        reload()
        _ui.update {
            it.copy(message = if (ok) "Paired. Family key stored on this device." else "That code did not match.")
        }
    }

    fun joinWithCode(code: String): Boolean {
        val verifier = pairing.joinWithCode(code)
        reload()
        if (verifier == null) {
            _ui.update { it.copy(message = "Codes are 8 characters, like K7QM-3XPD.") }
            return false
        }
        _ui.update { it.copy(message = "Verifier: $verifier — read it back to the parent.") }
        return true
    }

    fun completeJoining() {
        val ok = pairing.completeJoining()
        if (ok) {
            runCatching {
                com.phenoguard.app.remote.cloud.CloudChildService.start(getApplication())
            }
            runCatching { ParentAlertService.start(getApplication()) }
        }
        reload()
        _ui.update {
            it.copy(
                message = if (ok) "This device is now paired as the child device."
                else "Ask your parent to confirm the verifier first."
            )
        }
    }

    fun cancelJoining() {
        pairing.cancelJoining()
        reload()
    }

    fun unpair() {
        pairing.unpair()
        _ui.update { it.copy(policyToken = "", message = "Unpaired.") }
        reload()
    }

    /** Parent: build a signed policy code from the current limits. */
    fun buildPolicyCode(): String? {
        val familyKey = pairing.snapshot().familyKey ?: return null
        val app = getApplication<Application>()
        val token = PolicyCodec.encode(
            FamilyPolicy(
                dailyLimitMinutes = WellbeingSettings.dailyGoalMinutes(app),
                bedtimeEnabled = WellbeingSettings.bedtimeEnabled(app),
                bedtimeStartMinutes = WellbeingSettings.bedtimeStartMinutes(app),
                bedtimeEndMinutes = WellbeingSettings.bedtimeEndMinutes(app),
                restrictedPackages = RestrictedApps.all(app)
            ),
            familyKey
        )
        _ui.update { it.copy(policyToken = token) }
        return token
    }

    /** Child: verify and apply a policy code from the parent. */
    fun applyPolicyCode(token: String) {
        val familyKey = pairing.snapshot().familyKey
        if (familyKey == null) {
            _ui.update { it.copy(message = "Pair this device before applying a policy code.") }
            return
        }
        val policy = PolicyCodec.decode(token, familyKey)
        if (policy == null) {
            _ui.update { it.copy(message = "That policy code is not valid for this family.") }
            return
        }
        val app = getApplication<Application>()
        WellbeingSettings.setDailyGoalMinutes(app, policy.dailyLimitMinutes)
        WellbeingSettings.setBedtimeEnabled(app, policy.bedtimeEnabled)
        WellbeingSettings.setBedtimeStartMinutes(app, policy.bedtimeStartMinutes)
        WellbeingSettings.setBedtimeEndMinutes(app, policy.bedtimeEndMinutes)
        if (policy.restrictedPackages.isNotEmpty()) {
            RestrictedApps.replace(app, policy.restrictedPackages)
        }
        reload()
        _ui.update {
            it.copy(
                message = "Limits updated from the parent device: " +
                    "${policy.dailyLimitMinutes} min/day."
            )
        }
    }

    // ── Reset ───────────────────────────────────────────────────────────────

    fun resetSetup() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            GuardianSettings.wipeProfile(app)
            WellbeingSettings.resetAll(app)
            TamperGuard.clear(app)
            pairing.unpair()
            OnboardingPrefs.get(app).reset()
            _ui.update { it.copy(message = "Setup reset. Restarting onboarding.") }
        }
    }
}

// ── Screen ───────────────────────────────────────────────────────────────────

@Composable
fun SettingsScreen(
    onClose: () -> Unit,
    vm: SettingsViewModel = viewModel()
) {
    val state by vm.ui.collectAsState()
    val context = LocalContext.current

    var showJoinDialog by remember { mutableStateOf(false) }
    var showVerifierDialog by remember { mutableStateOf(false) }
    var showPolicyDialog by remember { mutableStateOf(false) }
    var showResetPin by remember { mutableStateOf(false) }
    var restrictedInput by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { vm.reload() }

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
            // Header
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Settings", style = PhenoType.Title, color = PhenoColors.textPrimary)
                    Text(
                        "Parent only · changes apply instantly",
                        style = PhenoType.Caption,
                        color = PhenoColors.textTertiary
                    )
                }
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, PhenoColors.border, RoundedCornerShape(12.dp))
                        .clickable { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Close settings",
                        tint = PhenoColors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Column(
                Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                state.message?.let { msg ->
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
                            Modifier.weight(1f),
                            style = PhenoType.Caption,
                            color = PhenoColors.textSecondary
                        )
                        TextButton(onClick = { vm.dismissMessage() }) {
                            Text("OK", style = PhenoType.Caption, color = PhenoColors.accent)
                        }
                    }
                }

                // ── Appearance ──────────────────────────────────────────────
                SettingsCard(title = "APPEARANCE", subtitle = "Light, dark or follow the phone") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            val selected = state.themeMode == mode
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selected) PhenoColors.accentSoft
                                        else PhenoColors.surfaceAlt
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) PhenoColors.accent else PhenoColors.border,
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable { vm.setTheme(mode) }
                                    .padding(vertical = 11.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    mode.label,
                                    style = PhenoType.Caption.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (selected) PhenoColors.accent else PhenoColors.textSecondary
                                )
                            }
                        }
                    }
                }

                SettingsCard(title = "CUSTOMIZE YOUR INTERFACE", subtitle = "Personalize colors, motion, text and your dashboard") {
                    Text("Accent color", style = PhenoType.Body.copy(fontWeight = FontWeight.Medium), color = PhenoColors.textPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InterfaceAccent.entries.forEach { accent ->
                            val selected = state.interfaceAccent == accent
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { vm.setAccent(accent) }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(28.dp).clip(RoundedCornerShape(14.dp)).background(accent.color).border(if (selected) 3.dp else 0.dp, PhenoColors.textPrimary, RoundedCornerShape(14.dp)))
                                Text(accent.label, style = PhenoType.Caption, color = PhenoColors.textSecondary)
                            }
                        }
                    }
                    Divider()
                    Text("Dashboard layout · choose one of five", style = PhenoType.Body.copy(fontWeight = FontWeight.Medium), color = PhenoColors.textPrimary)
                    DashboardLayout.entries.forEach { layout ->
                        val selected = state.dashboardLayout == layout
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (selected) PhenoColors.accentSoft else PhenoColors.surfaceAlt).clickable { vm.setDashboardLayout(layout) }.padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(layout.label, style = PhenoType.Body.copy(fontWeight = FontWeight.SemiBold), color = if (selected) PhenoColors.accent else PhenoColors.textPrimary)
                                Text(layout.description, style = PhenoType.Caption, color = PhenoColors.textSecondary)
                            }
                            if (selected) Text("Selected", style = PhenoType.Caption, color = PhenoColors.accent)
                        }
                    }
                    Divider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Interface animations", style = PhenoType.Body.copy(fontWeight = FontWeight.Medium), color = PhenoColors.textPrimary)
                            Text("Turn off movement for reduced motion", style = PhenoType.Caption, color = PhenoColors.textSecondary)
                        }
                        Switch(checked = state.animationsEnabled, onCheckedChange = vm::setAnimations)
                    }
                    Text("Text size · ${((state.textScale * 100).toInt())}%", style = PhenoType.Body.copy(fontWeight = FontWeight.Medium), color = PhenoColors.textPrimary)
                    Slider(value = state.textScale, onValueChange = vm::setTextScale, valueRange = .85f..1.25f, steps = 7)
                    TextButton(onClick = vm::resetInterface) { Text("Reset interface defaults") }
                }

                // ── Limits ──────────────────────────────────────────────────
                SettingsCard(title = "LIMITS", subtitle = "What the child device is allowed") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${state.goalMinutes} min per day",
                            style = PhenoType.Body.copy(fontWeight = FontWeight.Medium),
                            color = PhenoColors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "goal",
                            style = PhenoType.Caption,
                            color = PhenoColors.textTertiary
                        )
                    }
                    Slider(
                        value = state.goalMinutes.toFloat(),
                        onValueChange = { vm.setGoal(it.toInt()) },
                        valueRange = 30f..300f,
                        steps = 17
                    )

                    Divider()

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Bedtime lock",
                                style = PhenoType.Body.copy(fontWeight = FontWeight.Medium),
                                color = PhenoColors.textPrimary
                            )
                            Text(
                                BedtimeSchedule.describe(state.bedtimeStart, state.bedtimeEnd),
                                style = PhenoType.Caption,
                                color = PhenoColors.textSecondary
                            )
                        }
                        Switch(
                            checked = state.bedtimeEnabled,
                            onCheckedChange = { vm.setBedtimeEnabled(it) }
                        )
                    }
                    if (state.bedtimeEnabled) {
                        Spacer(Modifier.height(10.dp))
                        TimeStepper(
                            label = "Starts",
                            minutes = state.bedtimeStart,
                            onShift = { vm.shiftBedtimeStart(it) }
                        )
                        Spacer(Modifier.height(8.dp))
                        TimeStepper(
                            label = "Ends",
                            minutes = state.bedtimeEnd,
                            onShift = { vm.shiftBedtimeEnd(it) }
                        )
                    }
                }

                // ── Restricted apps ───────────────────────────────────────────
                SettingsCard(
                    title = "RESTRICTED APPS",
                    subtitle = "Opening any of these sends an instant parent alert"
                ) {
                    OutlinedTextField(
                        value = restrictedInput,
                        onValueChange = { restrictedInput = it.trim() },
                        label = { Text("Package name, e.g. com.youtube") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    PrimaryAction("Add to restricted list") {
                        if (restrictedInput.isNotBlank()) {
                            vm.addRestricted(restrictedInput)
                            restrictedInput = ""
                        }
                    }

                    if (state.restrictedPackages.isNotEmpty()) {
                        Divider()
                        state.restrictedPackages.toList().sorted().forEach { pkg ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    pkg,
                                    style = PhenoType.Caption,
                                    color = PhenoColors.textPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Remove $pkg",
                                    tint = PhenoColors.danger,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { vm.removeRestricted(pkg) }
                                )
                            }
                        }
                    }

                    if (state.newApps.isNotEmpty()) {
                        Divider()
                        Text(
                            "Recently installed on the child device",
                            style = PhenoType.SectionLabel,
                            color = PhenoColors.textTertiary
                        )
                        Spacer(Modifier.height(6.dp))
                        state.newApps.take(8).forEach { app ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(app.label, style = PhenoType.Caption, color = PhenoColors.textPrimary)
                                    Text(app.packageName, style = PhenoType.Caption.copy(fontSize = 10.sp), color = PhenoColors.textTertiary)
                                }
                                if (app.packageName !in state.restrictedPackages) {
                                    TextButton(onClick = { vm.restrictDetectedApp(app.packageName) }) {
                                        Text("Restrict", style = PhenoType.Caption, color = PhenoColors.accent)
                                    }
                                }
                            }
                        }
                    }
                }

                // ── Protection ──────────────────────────────────────────────
                SettingsCard(title = "PROTECTION", subtitle = "Locking and tamper detection") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (state.isAdmin) "Device Admin is active" else "Device Admin is off",
                                style = PhenoType.Body.copy(fontWeight = FontWeight.Medium),
                                color = if (state.isAdmin) PhenoColors.textPrimary else PhenoColors.warning
                            )
                            Text(
                                "Required to lock the phone when time runs out.",
                                style = PhenoType.Caption,
                                color = PhenoColors.textSecondary
                            )
                        }
                        TextButton(
                            onClick = {
                                context.startActivity(DeviceAdminHelper.activationIntent(context))
                            }
                        ) {
                            Text(
                                if (state.isAdmin) "Manage" else "Enable",
                                style = PhenoType.Caption,
                                color = PhenoColors.accent
                            )
                        }
                    }

                    Divider()

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Require PIN when the app opens",
                                style = PhenoType.Body.copy(fontWeight = FontWeight.Medium),
                                color = PhenoColors.textPrimary
                            )
                            Text(
                                "Keeps children out of the parent side.",
                                style = PhenoType.Caption,
                                color = PhenoColors.textSecondary
                            )
                        }
                        Switch(
                            checked = state.appLockEnabled,
                            onCheckedChange = { vm.setAppLock(it) }
                        )
                    }

                    if (state.tamperPending) {
                        Divider()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Protection was switched off",
                                    style = PhenoType.Body.copy(fontWeight = FontWeight.Medium),
                                    color = PhenoColors.danger
                                )
                                Text(
                                    "Device Admin was disabled on this device.",
                                    style = PhenoType.Caption,
                                    color = PhenoColors.textSecondary
                                )
                            }
                            TextButton(onClick = { vm.acknowledgeTamper() }) {
                                Text("OK", style = PhenoType.Caption, color = PhenoColors.accent)
                            }
                        }
                    }
                }

                // ── Pairing ─────────────────────────────────────────────────
                SettingsCard(
                    title = "PAIRING",
                    subtitle = if (state.pairing.paired) {
                        "Paired as ${state.pairing.role.name.lowercase()} device"
                    } else {
                        "Two-way, offline, no account"
                    }
                ) {
                    if (state.pairing.paired) {
                        Text(
                            "This device holds a family key. Limits can be sent with a policy code.",
                            style = PhenoType.Caption,
                            color = PhenoColors.textSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlineAction(
                                "Send limits",
                                Modifier.weight(1f)
                            ) {
                                vm.buildPolicyCode()
                                showPolicyDialog = true
                            }
                            if (state.pairing.role == PairingRole.CHILD) {
                                OutlineAction("Apply code", Modifier.weight(1f)) {
                                    showPolicyDialog = true
                                }
                            }
                            OutlineAction("Unpair", Modifier.weight(1f)) { vm.unpair() }
                        }
                    } else {
                        Text(
                            "Parent: generate a code and read it out. Child: type that code, " +
                                "then read the 4-letter verifier back to the parent.",
                            style = PhenoType.Caption,
                            color = PhenoColors.textSecondary
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryAction("Generate code", Modifier.weight(1f)) {
                                vm.startHosting()
                            }
                            OutlineAction("Enter code", Modifier.weight(1f)) {
                                showJoinDialog = true
                            }
                        }

                        state.pairing.hostCode?.let { code ->
                            Spacer(Modifier.height(12.dp))
                            CodeDisplay(code)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PrimaryAction("Confirm verifier", Modifier.weight(1f)) {
                                    showVerifierDialog = true
                                }
                                OutlineAction("Cancel", Modifier.weight(1f)) {
                                    vm.cancelHosting()
                                }
                            }
                        }

                        state.pairing.joinVerifier?.let { verifier ->
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Verifier to read to the parent",
                                style = PhenoType.Caption,
                                color = PhenoColors.textTertiary
                            )
                            CodeDisplay(verifier)
                            Spacer(Modifier.height(8.dp))
                            PrimaryAction(
                                "Parent confirmed it",
                                onClick = { vm.completeJoining() }
                            )
                        }
                    }
                }

                // ── Data ────────────────────────────────────────────────────
                SettingsCard(title = "DATA", subtitle = "Everything lives on this phone") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Reset setup",
                                style = PhenoType.Body.copy(fontWeight = FontWeight.Medium),
                                color = PhenoColors.danger
                            )
                            Text(
                                "Deletes the parent profile, PIN and pairing, then restarts onboarding.",
                                style = PhenoType.Caption,
                                color = PhenoColors.textSecondary
                            )
                        }
                        TextButton(onClick = { showResetPin = true }) {
                            Text("Reset", style = PhenoType.Caption, color = PhenoColors.danger)
                        }
                    }
                }

                Text(
                    "PhenoGuard 1.0 · analysis runs on-device · the family channel " +
                        "is used only for the paired device link",
                    style = PhenoType.Caption.copy(fontSize = 11.sp),
                    color = PhenoColors.textTertiary,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp)
                )
            }
        }
    }

    if (showJoinDialog) {
        JoinCodeDialog(
            onDismiss = { showJoinDialog = false },
            onSubmit = { code ->
                if (vm.joinWithCode(code)) showJoinDialog = false
            }
        )
    }

    if (showVerifierDialog) {
        JoinCodeDialog(
            title = "Verifier from the child device",
            label = "4 characters",
            maxLength = 8,
            onDismiss = { showVerifierDialog = false },
            onSubmit = { value ->
                vm.confirmVerifier(value)
                showVerifierDialog = false
            }
        )
    }

    if (showPolicyDialog) {
        PolicyDialog(
            isChild = state.pairing.role == PairingRole.CHILD,
            token = state.policyToken,
            onApply = { vm.applyPolicyCode(it) },
            onDismiss = { showPolicyDialog = false }
        )
    }

    if (showResetPin) {
        PinPromptDialog(
            title = "Confirm with your PIN",
            visible = true,
            onDismiss = { showResetPin = false },
            onVerify = { pin ->
                val ok = GuardianSettings.verifyPin(context, pin)
                if (ok) {
                    showResetPin = false
                    vm.resetSetup()
                    onClose()
                }
                ok
            }
        )
    }
}

// ── Small builders ───────────────────────────────────────────────────────────

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    InstrumentCard(Modifier.fillMaxWidth()) {
        Text(title, style = PhenoType.SectionLabel, color = PhenoColors.textTertiary)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, style = PhenoType.Caption, color = PhenoColors.textSecondary)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun Divider() {
    Spacer(Modifier.height(12.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(PhenoColors.divider))
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun TimeStepper(label: String, minutes: Int, onShift: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = PhenoType.Caption,
            color = PhenoColors.textSecondary,
            modifier = Modifier.weight(1f)
        )
        StepButton("−30") { onShift(-30) }
        Text(
            BedtimeSchedule.formatClock(minutes),
            style = PhenoType.Numeric,
            color = PhenoColors.textPrimary,
            modifier = Modifier.padding(horizontal = 10.dp)
        )
        StepButton("+30") { onShift(30) }
    }
}

@Composable
private fun StepButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, PhenoColors.border, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(text, style = PhenoType.Caption, color = PhenoColors.textSecondary)
    }
}

@Composable
private fun PrimaryAction(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(PhenoColors.accent)
            .clickable { onClick() }
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            style = PhenoType.Caption.copy(fontWeight = FontWeight.Medium),
            color = PhenoColors.onAccent
        )
    }
}

@Composable
private fun OutlineAction(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, PhenoColors.border, RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = PhenoType.Caption, color = PhenoColors.textSecondary)
    }
}

@Composable
private fun CodeDisplay(text: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PhenoColors.surfaceAlt)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            style = PhenoType.DataValue.copy(fontSize = 22.sp, letterSpacing = 4.sp),
            color = PhenoColors.textPrimary
        )
    }
}

@Composable
fun JoinCodeDialog(
    title: String = "Enter the pairing code",
    label: String = "Code",
    maxLength: Int = 9,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { if (it.length <= maxLength) value = it.uppercase() },
                    label = { Text(label) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "No internet is used: the code is typed or read out in person.",
                    style = PhenoType.Caption,
                    color = PhenoColors.textTertiary
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(value) }) { Text("Confirm") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun PolicyDialog(
    isChild: Boolean,
    token: String,
    onApply: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf(if (isChild) "" else token) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isChild) "Apply a policy code" else "Send limits to the child") },
        text = {
            Column {
                if (isChild) {
                    Text(
                        "Paste the policy code the parent sent you.",
                        style = PhenoType.Caption,
                        color = PhenoColors.textSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it.trim() },
                        label = { Text("Policy code") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = false,
                        minLines = 3
                    )
                } else {
                    Text(
                        "Signed with your family key. Only this family's devices accept it.",
                        style = PhenoType.Caption,
                        color = PhenoColors.textSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    val shown = token
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(PhenoColors.surfaceAlt)
                            .padding(10.dp)
                    ) {
                        Text(
                            shown.ifEmpty { "Pair first to create a policy code." },
                            style = PhenoType.Numeric.copy(fontSize = 11.sp),
                            color = PhenoColors.textSecondary
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (isChild) {
                TextButton(onClick = { onApply(input) ; onDismiss() }) { Text("Apply") }
            } else {
                TextButton(onClick = onDismiss) { Text("Done") }
            }
        },
        dismissButton = {
            if (!isChild) TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
