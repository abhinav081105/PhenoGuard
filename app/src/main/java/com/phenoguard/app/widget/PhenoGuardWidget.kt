package com.phenoguard.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.phenoguard.app.MainActivity
import com.phenoguard.app.R
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.settings.WellbeingSettings
import com.phenoguard.app.domain.model.RiskTier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Home-screen widget: today's risk tier + screen time, rendered entirely
 * from the on-device Room database. Zero network, zero extra permissions.
 */
class PhenoGuardWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        renderAsync(context, appWidgetIds)
    }

    companion object {

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, PhenoGuardWidget::class.java)
            )
            if (ids.isNotEmpty()) {
                renderAsync(context, ids)
            }
        }

        private fun renderAsync(context: Context, ids: IntArray) {
            scope.launch(Dispatchers.IO) {
                val views = buildViews(context)
                val manager = AppWidgetManager.getInstance(context)
                manager.updateAppWidget(ids, views)
            }
        }

        private suspend fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_phenoguard)
            val openIntent = Intent(context, MainActivity::class.java)
            val pending = PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pending)

            val record = runCatching {
                AppDatabase.getInstance(context.applicationContext)
                    .usageMetricsDao().getLatestRecord()
            }.getOrNull()

            if (record == null) {
                views.setTextViewText(R.id.widget_percent, "--")
                views.setTextViewText(R.id.widget_tier, "No data yet")
                views.setTextViewText(R.id.widget_screen, "Run an analysis in the app")
                return views
            }

            val tier = record.getRiskTier()
            // RemoteViews render outside Compose, so the widget mirrors the
            // design tokens with fixed ARGB values (same hues as the app).
            val tierColor = when (tier) {
                RiskTier.HIGH_CONCERN -> 0xFF9B3A31.toInt()
                RiskTier.PROBLEMATIC -> 0xFF8A5A11.toInt()
                else -> 0xFF2C6B4F.toInt()
            }
            val goal = WellbeingSettings.dailyGoalMinutes(context)

            views.setTextViewText(R.id.widget_percent, "${record.riskProbabilityPercent}%")
            views.setTextViewText(R.id.widget_tier, tier.displayName)
            views.setTextColor(R.id.widget_percent, tierColor)
            views.setTextColor(R.id.widget_tier, tierColor)
            views.setTextViewText(
                R.id.widget_screen,
                "Screen time: ${formatMinutes(record.totalScreenTimeMinutes)} of ${formatMinutes(goal)} goal"
            )
            return views
        }

        private fun formatMinutes(minutes: Int): String {
            val h = minutes / 60
            val m = minutes % 60
            return if (h > 0) "${h}h ${m}m" else "${m}m"
        }
    }
}