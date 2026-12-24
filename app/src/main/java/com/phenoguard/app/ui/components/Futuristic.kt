package com.phenoguard.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phenoguard.app.ui.theme.HudCaption
import com.phenoguard.app.ui.theme.HudMedium
import com.phenoguard.app.ui.theme.PhenoColors
import com.phenoguard.app.ui.theme.PhenoType

/**
 * Shared chrome: card surfaces, ambient background, top bar and bottom nav.
 *
 * The old "deep space" layer — radial cyan/violet glows, holographic glints and
 * iridescent borders — is replaced by flat surfaces and a single hairline.
 */

/** Uniform panel radius (the asymmetric instrument shape is retired). */
fun glassShape(radius: Dp = 18.dp): RoundedCornerShape = RoundedCornerShape(radius)

/** Hairline border brush in the active theme. */
@Composable
fun edgeBrush(
    @Suppress("UNUSED_PARAMETER") violetAlpha: Float = 1f,
    @Suppress("UNUSED_PARAMETER") cyanAlpha: Float = 1f,
    @Suppress("UNUSED_PARAMETER") falloffAlpha: Float = 1f
): Brush {
    val line = PhenoColors.border
    return Brush.linearGradient(listOf(line, line, line))
}

/** Standard panel: surface fill, one hairline, no glow. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") tint: Color = PhenoColors.accent,
    @Suppress("UNUSED_PARAMETER") glint: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    shape: Shape = glassShape(),
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .clip(shape)
            .background(PhenoColors.surface)
            .border(1.dp, PhenoColors.border, shape)
            .padding(contentPadding),
        content = content
    )
}

/** Flat canvas behind every screen. Kept as a name for existing call sites. */
@Composable
fun BoxScope.NebulaAmbient() {
    Box(Modifier.matchParentSize().background(PhenoColors.canvas))
}

/** Retired holographic sheen — deliberately renders nothing. */
@Composable
fun HoloGlint(
    modifier: Modifier = Modifier,
    shape: Shape,
    alpha: Float = 1f
) {
    // Intentionally empty.
}

/** Small label with an accent dot. */
@Composable
fun SectionHeader(
    text: String,
    accent: Color = PhenoColors.accent,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(accent)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text.uppercase(),
            style = PhenoType.SectionLabel,
            color = PhenoColors.textTertiary
        )
    }
}

/** Numeric / status read-out. */
@Composable
fun HudText(
    text: String,
    style: TextStyle = HudMedium,
    color: Color = PhenoColors.textPrimary,
    modifier: Modifier = Modifier
) {
    Text(text = text, style = style, color = color, modifier = modifier)
}

/** Header strip shared by the secondary screens. */
@Composable
fun GlassTopBar(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = PhenoType.Title,
                        color = PhenoColors.textPrimary
                    )
                    subtitle?.let {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            it,
                            style = PhenoType.Caption,
                            color = PhenoColors.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            actions()
        }
    }
}

data class NavTabData(
    val label: String,
    val icon: ImageVector,
    val contentDescription: String = label,
    val badgeCount: Int = 0
)

/** Bottom navigation: flat bar, hairline top, quiet selected state. */
@Composable
fun FloatingNavBar(
    tabs: List<NavTabData>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(PhenoColors.surface)
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(PhenoColors.border))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, tab ->
                val selected = selectedIndex == index
                val iconColor by animateColorAsState(
                    targetValue = if (selected) PhenoColors.accent else PhenoColors.textTertiary,
                    animationSpec = tween(180),
                    label = "navIcon"
                )
                val chipColor by animateColorAsState(
                    targetValue = if (selected) PhenoColors.accentSoft else Color.Transparent,
                    animationSpec = tween(180),
                    label = "navChip"
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(chipColor)
                        .clickable { onSelected(index) }
                        .padding(horizontal = 9.dp, vertical = 7.dp)
                ) {
                    Box {
                        Icon(
                            tab.icon,
                            contentDescription = tab.contentDescription,
                            tint = iconColor,
                            modifier = Modifier.size(20.dp)
                        )
                        if (tab.badgeCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(PhenoColors.danger)
                            )
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        tab.label,
                        style = HudCaption.copy(fontSize = 10.sp),
                        color = iconColor
                    )
                }
            }
        }
    }
}
