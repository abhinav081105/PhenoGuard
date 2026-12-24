package com.phenoguard.app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phenoguard.app.domain.model.RiskTier
import com.phenoguard.app.ui.theme.PhenoColors
import com.phenoguard.app.ui.theme.PhenoType
import com.phenoguard.app.ui.theme.signalColor
import java.util.Locale

/**
 * Shared parent-side primitives, restyled for the "Quiet Instrument" language:
 * flat surfaces, one hairline border, no glow, no scanlines. Colour only ever
 * carries meaning.
 */

/** Plain elevated surface used by every parent card. */
@Composable
fun InstrumentCard(
    modifier: Modifier = Modifier,
    accent: Color? = null,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .clip(shape)
            .background(PhenoColors.surface)
            .border(1.dp, PhenoColors.border, shape)
    ) {
        if (accent != null) {
            // Thin semantic edge across the top of the card (clipped to the shape).
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .align(Alignment.TopCenter)
                    .background(accent.copy(alpha = 0.5f))
            )
        }
        Column(Modifier.padding(contentPadding), content = content)
    }
}

/** Retained for source compatibility; the ambient sweep is gone by design. */
@Composable
fun BoxScope.ScanlineSweep() {
    // Intentionally empty.
}

/** Quiet pulsing status dot. */
@Composable
fun LiveDot(modifier: Modifier = Modifier, color: Color = PhenoColors.accent) {
    val pulse = rememberInfiniteTransition(label = "live")
    val alpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
        label = "liveAlpha"
    )
    Box(modifier.size(6.dp).clip(CircleShape).background(color.copy(alpha = alpha)))
}

/** Section label + hairline rule. */
@Composable
fun SectionRule(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text.uppercase(Locale.US),
            style = PhenoType.SectionLabel,
            color = PhenoColors.textTertiary
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).height(1.dp).background(PhenoColors.divider))
    }
}

/** Clean single-stroke progress ring (replaces the radar-tick ring). */
@Composable
fun RiskRing(progress: Float, color: Color, modifier: Modifier = Modifier) {
    val track = PhenoColors.surfaceAlt
    Canvas(modifier) {
        val stroke = 9.dp.toPx()
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(inset, inset)
        val sweep = 360f * progress.coerceIn(0f, 1f)

        drawArc(
            color = track,
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        if (sweep > 0f) {
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
    }
}

/** Small accent marker for grouped content. */
@Composable
fun AccentDiamond(
    color: Color = PhenoColors.accent,
    size: Int = 7,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .size(size.dp)
            .rotate(45f)
            .clip(RoundedCornerShape(2.dp))
            .background(color)
    )
}

/** Hero metric card: one number, one tier, one driver. */
@Composable
fun RiskHero(
    riskPercent: Int,
    tier: RiskTier,
    driver: String,
    modifier: Modifier = Modifier
) {
    val color = tier.signalColor
    val shown by animateIntAsState(
        targetValue = riskPercent,
        animationSpec = tween(900),
        label = "heroRoll"
    )

    InstrumentCard(modifier.fillMaxWidth(), accent = color) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "SCREEN RISK",
                    style = PhenoType.SectionLabel,
                    color = PhenoColors.textTertiary
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$shown%", style = PhenoType.Display, color = color)
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    tier.displayName,
                    style = PhenoType.Body,
                    color = PhenoColors.textSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(5.dp).clip(CircleShape).background(color)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Main driver · $driver",
                        style = PhenoType.Caption,
                        color = PhenoColors.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Box(contentAlignment = Alignment.Center) {
                RiskRing(shown / 100f, color, Modifier.size(104.dp))
                Text(
                    "$shown",
                    style = PhenoType.DataValue.copy(fontSize = 24.sp),
                    color = PhenoColors.textPrimary
                )
            }
        }
    }
}
