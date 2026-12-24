package com.phenoguard.app.ui.screens

import android.app.Application
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.phenoguard.app.admin.ChildModeAlarm
import com.phenoguard.app.admin.DeviceAdminHelper
import com.phenoguard.app.data.local.settings.GuardianSettings
import com.phenoguard.app.service.ChildModeService
import com.phenoguard.app.ui.theme.PhenoColors
import com.phenoguard.app.ui.theme.PhenoType
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// ── App gate phases ───────────────────────────────────────────────────────────

enum class GuardPhase { Onboarding, Locked, Expired, Child, Ready }

data class GuardUiState(
    val phase: GuardPhase,
    val name: String = "Guardian",
    val appLockEnabled: Boolean = false,
    val childEndAt: Long = 0L,
    val childMinutes: Int = 30,
    val isAdmin: Boolean = false
)

class GuardianViewModel(app: Application) : AndroidViewModel(app) {

    private val context: Context get() = getApplication()

    private var unlockedThisSession = false

    private val _ui = MutableStateFlow(GuardUiState(phase = GuardPhase.Onboarding))
    val ui: StateFlow<GuardUiState> = _ui.asStateFlow()

    init {
        refresh()
        refreshAdmin()
    }

    fun refresh() {
        if (!GuardianSettings.hasProfile(context)) {
            _ui.value = _ui.value.copy(phase = GuardPhase.Onboarding)
            return
        }
        val phase = when {
            GuardianSettings.childModeActive(context) -> GuardPhase.Child
            GuardianSettings.appLockEnabled(context) && !unlockedThisSession -> GuardPhase.Locked
            else -> GuardPhase.Ready
        }
        _ui.value = _ui.value.copy(
            phase = phase,
            name = GuardianSettings.name(context),
            appLockEnabled = GuardianSettings.appLockEnabled(context),
            childEndAt = GuardianSettings.childEndAt(context),
            childMinutes = GuardianSettings.childDurationMinutes(context)
        )
    }

    fun refreshAdmin() {
        _ui.value = _ui.value.copy(isAdmin = DeviceAdminHelper.isAdminActive(context))
    }

    fun onboard(name: String, pin: String) {
        GuardianSettings.setProfile(context, name, pin)
        unlockedThisSession = true
        refresh()
    }

    fun unlock(pin: String): Boolean {
        if (!GuardianSettings.verifyPin(context, pin)) return false
        unlockedThisSession = true
        refresh()
        return true
    }

    fun verifyPin(pin: String): Boolean = GuardianSettings.verifyPin(context, pin)

    fun relock() {
        unlockedThisSession = false
    }

    fun setAppLockAuthorized(enabled: Boolean) {
        GuardianSettings.setAppLockEnabled(context, enabled)
        refresh()
    }

    fun startChildMode(minutes: Int) {
        GuardianSettings.startChildMode(context, minutes)
        ChildModeAlarm.schedule(context)
        ChildModeService.start(context)
        unlockedThisSession = true
        refresh()
    }

    fun endChildModeNow() {
        GuardianSettings.endChildMode(context)
        ChildModeAlarm.cancel(context)
        ChildModeService.stop(context)
        refresh()
    }

    /** Called by the countdown UI when time expires while the app is in the foreground. */
    fun onChildExpired() {
        GuardianSettings.endChildMode(context)
        ChildModeAlarm.cancel(context)
        ChildModeService.stop(context)
        DeviceAdminHelper.lockNow(context)
        unlockedThisSession = false
        _ui.value = _ui.value.copy(phase = GuardPhase.Expired, childEndAt = 0L)
    }

    /** Monotonic, tamper-resistant milliseconds remaining in the current child session. */
    fun childRemaining(): Long = GuardianSettings.childRemainingMillis(context)

    fun pinLockRemaining(): Long = GuardianSettings.pinLockRemainingMs(context)

    fun unlockAfterExpiry(pin: String): Boolean {
        if (!GuardianSettings.verifyPin(context, pin)) return false
        unlockedThisSession = true
        refresh()
        return true
    }
}

// ── Onboarding / Profile setup ────────────────────────────────────────────────

@Composable
fun ProfileSetupScreen(onSubmit: (name: String, pin: String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    GateFrame {
        Text("Guardian profile", style = PhenoType.SectionLabel, color = PhenoColors.textTertiary)
        Spacer(Modifier.height(8.dp))
        Text("Set up this phone", style = PhenoType.Title, color = PhenoColors.textPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            "Your name and a 4-digit PIN keep the parent side private.",
            style = PhenoType.Body,
            color = PhenoColors.textSecondary
        )
        Spacer(Modifier.height(20.dp))

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Your name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = pin,
            onValueChange = { if (it.length <= 4) pin = it.filter { c -> c.isDigit() } },
            label = { Text("4-digit PIN") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = confirm,
            onValueChange = { if (it.length <= 4) confirm = it.filter { c -> c.isDigit() } },
            label = { Text("Confirm PIN") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = PhenoColors.danger, style = PhenoType.Caption)
        }

        Spacer(Modifier.height(18.dp))
        PrimaryButton("Create profile") {
            when {
                name.trim().isEmpty() -> error = "Please enter your name."
                pin.length != 4 -> error = "The PIN must be 4 digits."
                pin != confirm -> error = "The PINs do not match."
                else -> onSubmit(name.trim(), pin)
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            "The PIN only guards this app. Everything stays on this phone.",
            style = PhenoType.Caption,
            color = PhenoColors.textTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// ── Locked / expired PIN gate ─────────────────────────────────────────────────

@Composable
fun PinLockScreen(
    name: String,
    expired: Boolean,
    onSubmit: (pin: String) -> Boolean,
    onLockRemaining: () -> Long = { 0L }
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var lockoutMs by remember { mutableStateOf(onLockRemaining()) }
    val locked = lockoutMs > 0L

    LaunchedEffect(locked) {
        while (lockoutMs > 0L) {
            delay(1000)
            val remaining = onLockRemaining()
            lockoutMs = remaining
            if (remaining <= 0L) break
        }
    }

    fun submit(): Boolean {
        val ok = onSubmit(pin)
        pin = ""
        error = !ok
        lockoutMs = onLockRemaining()
        return ok
    }

    GateFrame {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (expired) PhenoColors.surfaceAlt else PhenoColors.accentSoft),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = null,
                tint = if (expired) PhenoColors.warning else PhenoColors.accent,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            if (expired) "Screen time finished" else "Welcome back, $name",
            style = PhenoType.Title,
            color = PhenoColors.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (expired) "Ask a parent to unlock this phone with the PIN." else "Enter your PIN to continue.",
            style = PhenoType.Body,
            color = PhenoColors.textSecondary,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(18.dp))
        OutlinedTextField(
            value = pin,
            onValueChange = {
                pin = it.filter { c -> c.isDigit() }
                error = false
                // Validate on the fourth digit instead of waiting for a button.
                if (pin.length == 4) submit()
            },
            label = { Text("4-digit PIN") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            singleLine = true,
            isError = error,
            enabled = !locked,
            modifier = Modifier.fillMaxWidth()
        )

        if (locked) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Too many attempts. Try again in %02d:%02d".format(
                    lockoutMs / 60000L,
                    (lockoutMs % 60000L) / 1000L
                ),
                color = PhenoColors.danger,
                style = PhenoType.Caption
            )
        } else if (error) {
            Spacer(Modifier.height(8.dp))
            Text("Incorrect PIN", color = PhenoColors.danger, style = PhenoType.Caption)
        }

        Spacer(Modifier.height(16.dp))
        PrimaryButton("Unlock", enabled = !locked) { submit() }
    }
}

// ── Child Mode countdown screen ───────────────────────────────────────────────

@Composable
fun ChildModeScreen(
    name: String,
    onExpired: () -> Unit
) {
    val guardian: GuardianViewModel = viewModel()
    var remaining by remember { mutableStateOf(guardian.childRemaining()) }
    var showPin by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            remaining = guardian.childRemaining()
            if (remaining <= 0L) {
                onExpired()
                break
            }
            delay(500)
        }
    }

    val seconds = (remaining / 1000L).coerceAtLeast(0L)
    val minutesPart = seconds / 60
    val secondsPart = seconds % 60
    val lowTime = remaining in 1..15 * 60_000L

    PinPromptDialog(
        title = "Parent access",
        visible = showPin,
        onDismiss = { showPin = false },
        onVerify = { pin ->
            if (guardian.unlock(pin)) {
                guardian.endChildModeNow()
                true
            } else false
        }
    )

    GateFrame {
        Icon(
            Icons.Filled.Star,
            contentDescription = null,
            tint = if (lowTime) PhenoColors.warning else PhenoColors.accent,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(10.dp))
        Text("Child mode", style = PhenoType.Title, color = PhenoColors.textPrimary)
        Spacer(Modifier.height(16.dp))
        Text(
            "%02d:%02d".format(minutesPart, secondsPart),
            style = PhenoType.Display.copy(fontSize = 56.sp),
            color = if (lowTime) PhenoColors.warning else PhenoColors.textPrimary
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Enjoy your time, $name.",
            style = PhenoType.Body,
            color = PhenoColors.textSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "When the timer ends the phone locks itself and needs the parent PIN.",
            style = PhenoType.Caption,
            color = PhenoColors.textTertiary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(22.dp))
        TextButton(onClick = { showPin = true }) {
            Text("Parent access", style = PhenoType.Caption, color = PhenoColors.textSecondary)
        }
    }
}

// ── Shared gate frame ────────────────────────────────────────────────────────

@Composable
private fun GateFrame(content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(PhenoColors.canvas),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(PhenoColors.surface)
                .border(1.dp, PhenoColors.border, RoundedCornerShape(20.dp))
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content
        )
    }
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled) PhenoColors.accent else PhenoColors.surfaceAlt)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            style = PhenoType.Body.copy(fontWeight = FontWeight.Medium),
            color = if (enabled) PhenoColors.onAccent else PhenoColors.textTertiary
        )
    }
}

// ── PIN prompt dialog (parent-only actions) ──────────────────────────────────

@Composable
fun PinPromptDialog(
    title: String,
    visible: Boolean,
    onDismiss: () -> Unit,
    onVerify: (pin: String) -> Boolean
) {
    if (!visible) return
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }

    fun submit() {
        if (pin.length != 4) {
            error = true
            return
        }
        if (onVerify(pin)) {
            pin = ""
            error = false
            onDismiss()
        } else {
            error = true
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = pin,
                    onValueChange = {
                        pin = it.filter { c -> c.isDigit() }
                        error = false
                        if (pin.length == 4) submit()
                    },
                    label = { Text("Enter 4-digit PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    isError = error,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Incorrect PIN",
                        color = PhenoColors.danger,
                        style = PhenoType.Caption
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }) { Text("OK") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
