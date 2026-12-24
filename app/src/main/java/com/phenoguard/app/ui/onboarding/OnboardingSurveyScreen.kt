package com.phenoguard.app.ui.onboarding

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.phenoguard.app.data.local.onboarding.OnboardingPrefs
import com.phenoguard.app.data.local.onboarding.UserRole
import com.phenoguard.app.ui.components.InstrumentCard
import com.phenoguard.app.ui.theme.PhenoColors
import com.phenoguard.app.ui.theme.PhenoType
import kotlin.random.Random
import kotlinx.coroutines.launch

// ── ViewModel ────────────────────────────────────────────────────────────────

class OnboardingViewModel(app: Application) : AndroidViewModel(app) {

    var step by mutableIntStateOf(0)
        private set

    fun backToStep0() {
        if (step == 1) step = 0
    }

    fun selectChildDevice() {
        // One tap — a child device never enters parent config or PIN setup.
        viewModelScope.launch { OnboardingPrefs.get(getApplication()).complete(UserRole.CHILD) }
    }

    fun selectParentDevice() {
        step = 1
    }

    fun selectPairedSetup() {
        viewModelScope.launch { OnboardingPrefs.get(getApplication()).complete(UserRole.PARENT_PAIRED) }
    }

    fun selectSingleDeviceSetup() {
        viewModelScope.launch { OnboardingPrefs.get(getApplication()).complete(UserRole.PARENT_SINGLE_DEVICE) }
    }
}

// ── Survey Screen ────────────────────────────────────────────────────────────

@Composable
fun OnboardingSurveyScreen(vm: OnboardingViewModel = viewModel()) {
    val progress = (vm.step + 1) / 2f

    BackHandler {
        if (vm.step == 1) vm.backToStep0()
        // Step 0: intercept back — setup is required before using the app.
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(PhenoColors.Void)
    ) {
        StarfieldBackdrop(Modifier.fillMaxSize())

        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Spacer(Modifier.height(48.dp))

            Text(
                "SETUP // 0${vm.step + 1} / 02",
                style = PhenoType.SectionLabel,
                color = PhenoColors.SignalCyan
            )
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .clip(CircleShape)
                    .background(PhenoColors.Hairline)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .height(2.dp)
                        .background(PhenoColors.SignalCyan)
                )
            }

            Spacer(Modifier.height(40.dp))

            AnimatedContent(
                targetState = vm.step,
                transitionSpec = {
                    (slideInHorizontally(tween(300)) { it / 3 } + fadeIn(tween(240)))
                        .togetherWith(slideOutHorizontally(tween(300)) { -it / 3 } + fadeOut(tween(180)))
                },
                label = "survey-step"
            ) { currentStep ->
                when (currentStep) {
                    0 -> StepDeviceOwner(
                        onChild = vm::selectChildDevice,
                        onParent = vm::selectParentDevice
                    )
                    else -> StepChildDevice(
                        onPaired = vm::selectPairedSetup,
                        onSingleDevice = vm::selectSingleDeviceSetup
                    )
                }
            }

            Spacer(Modifier.weight(1f))
            Text(
                "// your answers configure the app for this device only",
                style = PhenoType.Caption,
                color = PhenoColors.TextLow
            )
        }
    }
}

// ── Steps ────────────────────────────────────────────────────────────────────

@Composable
private fun StepDeviceOwner(onChild: () -> Unit, onParent: () -> Unit) {
    Column {
        Text(
            "Who will use\nthis device?",
            style = PhenoType.Display.copy(fontSize = 34.sp, lineHeight = 40.sp),
            color = PhenoColors.TextHi
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "This choice configures PhenoGuard for this phone.",
            style = PhenoType.Body,
            color = PhenoColors.TextMid
        )

        Spacer(Modifier.height(32.dp))

        SurveyOptionCard(
            icon = "👦",
            title = "Child's device",
            subtitle = "This phone belongs to the child",
            accent = PhenoColors.SignalCyan,
            onClick = onChild
        )
        SurveyOptionCard(
            icon = "👨‍👩‍👧",
            title = "Parent's device",
            subtitle = "You are the parent or guardian",
            accent = PhenoColors.SignalViolet,
            onClick = onParent
        )
    }
}

@Composable
private fun StepChildDevice(onPaired: () -> Unit, onSingleDevice: () -> Unit) {
    Column {
        Text(
            "Does the child have\ntheir own device?",
            style = PhenoType.Display.copy(fontSize = 34.sp, lineHeight = 40.sp),
            color = PhenoColors.TextHi
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "With PhenoGuard installed on it too?",
            style = PhenoType.Body,
            color = PhenoColors.TextMid
        )

        Spacer(Modifier.height(32.dp))

        SurveyOptionCard(
            icon = "📱",
            title = "Yes — separate device",
            subtitle = "We'll pair the two phones with a pairing code",
            accent = PhenoColors.SignalCyan,
            onClick = onPaired
        )
        SurveyOptionCard(
            icon = "🏠",
            title = "No — child uses this device",
            subtitle = "Set up Child Mode on this phone with a screen-time limit",
            accent = PhenoColors.SignalAmber,
            onClick = onSingleDevice
        )
    }
}

// ── Option Card ──────────────────────────────────────────────────────────────

@Composable
private fun SurveyOptionCard(
    icon: String,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(120),
        label = "press"
    )

    InstrumentCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                pressed = true
                onClick()
            },
        accent = accent
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Text(icon, fontSize = 26.sp)
            }

            Spacer(Modifier.width(16.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = PhenoType.Body.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                    color = PhenoColors.TextHi
                )
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = PhenoType.Caption, color = PhenoColors.TextMid)
            }

            Icon(
                Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

// ── Backdrop ─────────────────────────────────────────────────────────────────

/** Quiet deterministic starfield — no animation, pure ambience. */
@Composable
fun StarfieldBackdrop(modifier: Modifier = Modifier) {
    val stars = remember {
        val rnd = Random(42)
        List(72) { i ->
            Triple(
                Offset(rnd.nextFloat(), rnd.nextFloat()) * 1f,
                (0.05f + rnd.nextFloat() * 0.09f),
                i % 17 == 0
            )
        }
    }
    // Read theme colours before the draw scope (draw lambdas are not composable).
    val tintColor = PhenoColors.accent
    val baseColor = PhenoColors.border
    Canvas(modifier) {
        stars.forEach { (pos, alpha, tinted) ->
            val c = if (tinted) tintColor else baseColor
            drawCircle(
                color = c.copy(alpha = alpha),
                radius = if (tinted) 1.2.dp.toPx() else 0.9.dp.toPx(),
                center = Offset(pos.x * size.width, pos.y * size.height)
            )
        }
    }
}