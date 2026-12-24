package com.phenoguard.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.phenoguard.app.domain.evaluators.MoodCorrelation
import com.phenoguard.app.ui.theme.PhenoColors
import com.phenoguard.app.ui.theme.PhenoType

data class MoodOption(
    val moodKey: String,
    val label: String,
    val emoji: String,
    val color: Color
)

/**
 * Mood check-in.
 *
 * Deliberately word-based rather than emoji-based: five equal-weight options
 * read as a clinical instrument, which is the tone the rest of the dashboard
 * uses. Emoji are still carried on [MoodOption] because the value is persisted
 * with the record.
 */
@Composable
fun MoodCheckInCard(
    currentMoodKey: String?,
    correlation: MoodCorrelation?,
    onMoodSelected: (MoodOption) -> Unit
) {
    val options = listOf(
        MoodOption("stressed", "Tense", "😞", PhenoColors.danger),
        MoodOption("low", "Low", "🙁", PhenoColors.warning),
        MoodOption("neutral", "Okay", "😐", PhenoColors.textSecondary),
        MoodOption("good", "Good", "🙂", PhenoColors.success),
        MoodOption("great", "Great", "😄", PhenoColors.success)
    )

    InstrumentCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            "MOOD CHECK-IN",
            style = PhenoType.SectionLabel,
            color = PhenoColors.textTertiary
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "How are you feeling right now?",
            style = PhenoType.Body,
            color = PhenoColors.textSecondary
        )
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { mood ->
                val selected = currentMoodKey == mood.moodKey
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selected) mood.color.copy(alpha = 0.14f)
                            else PhenoColors.surfaceAlt
                        )
                        .border(
                            1.dp,
                            if (selected) mood.color.copy(alpha = 0.55f) else PhenoColors.border,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { onMoodSelected(mood) }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        mood.label,
                        style = PhenoType.Caption.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (selected) mood.color else PhenoColors.textSecondary
                    )
                }
            }
        }

        if (currentMoodKey != null) {
            Spacer(Modifier.height(10.dp))
            val label = options.firstOrNull { it.moodKey == currentMoodKey }?.label ?: currentMoodKey
            Text(
                "Logged for today · $label",
                style = PhenoType.Caption,
                color = PhenoColors.textTertiary
            )
        }

        correlation?.let { corr ->
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(16.dp).background(PhenoColors.ai))
                Spacer(Modifier.width(8.dp))
                Text(
                    corr.message,
                    style = PhenoType.Caption,
                    color = PhenoColors.textSecondary
                )
            }
        }
    }
}
