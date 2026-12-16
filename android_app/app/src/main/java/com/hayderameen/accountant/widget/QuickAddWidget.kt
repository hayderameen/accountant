package com.hayderameen.accountant.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import androidx.annotation.IdRes
import androidx.annotation.LayoutRes
import com.hayderameen.accountant.MainActivity
import com.hayderameen.accountant.R

/**
 * Home screen widgets with buttons from the Add screen's first step. Each
 * button opens the app on Add with that type already chosen, so the next step
 * is the account.
 */
abstract class QuickAddWidgetBase(
    @LayoutRes private val layout: Int,
    /** Button view id to Add type ("Expense", "Income", ...). */
    private val buttons: List<Pair<Int, String>>,
) : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        render(context, manager, appWidgetIds)
    }

    internal fun render(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val views = RemoteViews(context.packageName, layout)
        buttons.forEach { (viewId, type) -> views.setOnClickPendingIntent(viewId, openAdd(context, type)) }
        appWidgetIds.forEach { manager.updateAppWidget(it, views) }
    }

    companion object {
        /** Intent extra naming the type to start the Add wizard with ("Expense", "Income", ...). */
        const val EXTRA_ADD_TYPE = "com.hayderameen.accountant.ADD_TYPE"

        /**
         * Re-attaches every widget's button actions. Android drops them when the
         * app is force-stopped, so the app calls this on every start.
         */
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            listOf(QuickAddWidget(), QuickAddSmallWidget()).forEach { widget ->
                val ids = manager.getAppWidgetIds(ComponentName(context, widget::class.java))
                if (ids.isNotEmpty()) widget.render(context, manager, ids)
            }
        }

        private fun openAdd(context: Context, type: String): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                // A distinct URI per type keeps the PendingIntents separate.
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

/** 4x1: Expense, Income, Transfer, Repay. */
class QuickAddWidget : QuickAddWidgetBase(
    R.layout.widget_quick_add,
    listOf(
        R.id.widget_expense to "Expense",
        R.id.widget_income to "Income",
        R.id.widget_transfer to "Transfer",
        R.id.widget_repayment to "Repayment",
    ),
)

/** 2x1: Expense and Income only. */
class QuickAddSmallWidget : QuickAddWidgetBase(
    R.layout.widget_quick_add_small,
    listOf(
        R.id.widget_small_expense to "Expense",
        R.id.widget_small_income to "Income",
    ),
)
