package com.hayderameen.accountant.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.hayderameen.accountant.MainActivity
import com.hayderameen.accountant.R

/**
 * Home screen widget with the Add screen's four first-step buttons. Each opens
 * the app on Add with that type already chosen, so the next step is the account.
 */
class QuickAddWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        render(context, manager, appWidgetIds)
    }

    companion object {
        /**
         * Re-attaches the button actions. Android drops them when the app is
         * force-stopped, so the app calls this on every start.
         */
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, QuickAddWidget::class.java))
            if (ids.isNotEmpty()) render(context, manager, ids)
        }

        private fun render(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
            val views = RemoteViews(context.packageName, R.layout.widget_quick_add)
            buttons.forEach { (viewId, type) -> views.setOnClickPendingIntent(viewId, openAdd(context, type)) }
            appWidgetIds.forEach { manager.updateAppWidget(it, views) }
        }

        /** Intent extra naming the type to start the Add wizard with ("Expense", "Income", ...). */
        const val EXTRA_ADD_TYPE = "com.hayderameen.accountant.ADD_TYPE"

        private val buttons = listOf(
            R.id.widget_expense to "Expense",
            R.id.widget_income to "Income",
            R.id.widget_transfer to "Transfer",
            R.id.widget_repayment to "Repayment",
        )

        private fun openAdd(context: Context, type: String): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                // A distinct URI per button keeps the four PendingIntents separate.
                .setData(Uri.parse("accountant://add/$type"))
                .putExtra(EXTRA_ADD_TYPE, type)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(
                context,
                type.hashCode(),
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}
