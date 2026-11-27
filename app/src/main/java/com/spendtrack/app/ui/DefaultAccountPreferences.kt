package com.spendtrack.app.ui

import android.content.Context
import com.spendtrack.app.data.local.AccountEntity

/** Stores the user's optional default account ID for new transactions and transfers. */
object DefaultAccountPreferences {
    private const val FILE_NAME = "spendtrack_accounts"
    private const val KEY_DEFAULT_ACCOUNT_ID = "default_account_id"

    fun getDefaultAccountId(context: Context): Long? {
        val raw = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_DEFAULT_ACCOUNT_ID, -1L)
        return if (raw > 0L) raw else null
    }

    fun setDefaultAccountId(context: Context, accountId: Long?) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_DEFAULT_ACCOUNT_ID, accountId ?: -1L)
            .apply()
    }

    fun resolveAccountIndex(
        accounts: List<AccountEntity>,
        initialAccountId: Long?,
        defaultAccountId: Long?,
    ): Int {
        if (accounts.isEmpty()) return 0
        if (initialAccountId != null) {
            val initialIdx = accounts.indexOfFirst { it.id == initialAccountId }
            if (initialIdx >= 0) return initialIdx
        }
        if (defaultAccountId != null) {
            val defaultIdx = accounts.indexOfFirst { it.id == defaultAccountId }
            if (defaultIdx >= 0) return defaultIdx
        }
        return 0
    }
}
