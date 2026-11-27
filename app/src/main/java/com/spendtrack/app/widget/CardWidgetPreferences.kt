package com.spendtrack.app.widget

import android.content.Context

/** Stores the selected credit card account ID per specific-card widget instance. */
object CardWidgetPreferences {
    private const val PREF_NAME = "spendtrack_card_widgets"
    private const val KEY_PREFIX = "card_widget_account_"

    fun getSelectedCardId(context: Context, appWidgetId: Int): Long? {
        if (appWidgetId <= 0) return null
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getLong("$KEY_PREFIX$appWidgetId", -1L)
        return if (raw > 0L) raw else null
    }

    fun setSelectedCardId(context: Context, appWidgetId: Int, accountId: Long) {
        if (appWidgetId <= 0) return
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong("$KEY_PREFIX$appWidgetId", accountId)
            .commit()
    }

    fun removeWidget(context: Context, appWidgetId: Int) {
        if (appWidgetId <= 0) return
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("$KEY_PREFIX$appWidgetId")
            .commit()
    }
}
