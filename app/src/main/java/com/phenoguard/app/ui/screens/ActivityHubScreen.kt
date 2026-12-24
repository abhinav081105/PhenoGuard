package com.phenoguard.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.phenoguard.app.ui.components.GlassTopBar
import com.phenoguard.app.ui.theme.PhenoColors
import com.phenoguard.app.ui.theme.PhenoType

private enum class ActivityTab(val label: String) {
    Usage("Usage"),
    Timeline("Timeline"),
    Wellness("Wellness")
}

@Composable
fun ActivityHubScreen() {
    var tab by remember { mutableStateOf(ActivityTab.Usage) }

    Column(Modifier.fillMaxSize()) {
        GlassTopBar("Activity", subtitle = "Usage, timeline and wellness")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ActivityTab.values().forEach { item ->
                FilterChip(
                    selected = tab == item,
                    onClick = { tab = item },
                    label = { Text(item.label, style = PhenoType.Caption) }
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        when (tab) {
            ActivityTab.Usage -> AppUsageScreen(showTopBar = false)
            ActivityTab.Timeline -> TimelineScreen(showTopBar = false)
            ActivityTab.Wellness -> WellnessScreen(showTopBar = false)
        }
    }
}
