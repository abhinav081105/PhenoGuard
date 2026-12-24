package com.phenoguard.app.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.entity.AlertEntity
import com.phenoguard.app.ui.components.InstrumentCard
import com.phenoguard.app.ui.theme.PhenoColors
import com.phenoguard.app.ui.theme.PhenoType
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Module 4.6 — alert history with timestamp, severity and full details. */
@Composable
fun AlertHistoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { AppDatabase.getInstance(context).alertDao() }
    val alerts by dao.all().collectAsState(initial = emptyList())
    val dateFormat = remember { SimpleDateFormat("dd MMM, HH:mm:ss", Locale.getDefault()) }

    Column(
        Modifier
            .fillMaxSize()
            .background(PhenoColors.canvas)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 18.dp, top = 18.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, PhenoColors.border, RoundedCornerShape(12.dp))
                    .clickable { onBack() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.ArrowBack, "Back", tint = PhenoColors.textSecondary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Alert history", style = PhenoType.Title, color = PhenoColors.textPrimary)
                Text(
                    "${alerts.size} recorded alert${if (alerts.size == 1) "" else "s"}",
                    style = PhenoType.Caption,
                    color = PhenoColors.textTertiary
                )
            }
            if (alerts.isNotEmpty()) {
                TextButton(onClick = { scope.launch { dao.clear() } }) {
                    Text("Clear", style = PhenoType.Caption, color = PhenoColors.danger)
                }
            }
        }

        if (alerts.isEmpty()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                InstrumentCard(Modifier.fillMaxWidth()) {
                    Text(
                        "No alerts yet",
                        style = PhenoType.Body.copy(fontWeight = FontWeight.Medium),
                        color = PhenoColors.textPrimary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Risky usage, restricted apps and new installs will appear here " +
                            "with the app, duration and time.",
                        style = PhenoType.Caption,
                        color = PhenoColors.textSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(alerts, key = { it.id }) { alert ->
                    AlertRow(alert, dateFormat.format(Date(alert.timestamp)))
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun AlertRow(alert: AlertEntity, time: String) {
    val color = when (alert.severity.uppercase(Locale.getDefault())) {
        "URGENT", "CRITICAL", "NEEDS_ACTION" -> PhenoColors.danger
        "WARNING", "RISKY", "HIGH" -> PhenoColors.warning
        else -> PhenoColors.accent
    }
    InstrumentCard(Modifier.fillMaxWidth(), accent = color) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                alert.title,
                style = PhenoType.Body.copy(fontWeight = FontWeight.SemiBold),
                color = PhenoColors.textPrimary,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            alert.body,
            style = PhenoType.Caption,
            color = PhenoColors.textSecondary
        )
        Spacer(Modifier.height(8.dp))
        Row {
            Text(
                alert.severity.uppercase(Locale.getDefault()).replace('_', ' '),
                style = PhenoType.SectionLabel,
                color = color
            )
            Spacer(Modifier.width(12.dp))
            Text(time, style = PhenoType.Caption, color = PhenoColors.textTertiary)
            if (alert.durationMinutes > 0) {
                Spacer(Modifier.width(12.dp))
                Text("${alert.durationMinutes} min", style = PhenoType.Caption, color = PhenoColors.textTertiary)
            }
        }
    }
}
