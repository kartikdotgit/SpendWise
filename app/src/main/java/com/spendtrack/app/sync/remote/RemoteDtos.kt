package com.spendtrack.app.sync.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

sealed interface SyncRemoteDto {
    val syncId: String
    val userId: String
    val updatedAt: Long
    val serverUpdatedAt: Long?
    val deletedAt: Long?
}

@Serializable
data class UpsertAck(
    @SerialName("sync_id") val syncId: String,
    @SerialName("server_updated_at") val serverUpdatedAt: Long,
)

@Serializable
data class AccountRemoteDto(
    @SerialName("sync_id") override val syncId: String,
    @SerialName("user_id") override val userId: String,
    val name: String,
    val bank: String = "",
    @SerialName("masked_number") val maskedNumber: String = "",
    @SerialName("balance_paise") val balancePaise: Long = 0L,
    @SerialName("is_credit_card") val isCreditCard: Boolean = false,
    @SerialName("credit_limit_paise") val creditLimitPaise: Long? = null,
    @SerialName("statement_cycle_day") val statementCycleDay: Int? = null,
    @SerialName("due_day") val dueDay: Int? = null,
    @SerialName("minimum_balance_paise") val minimumBalancePaise: Long = 0L,
    @SerialName("interest_rate_bps") val interestRateBps: Int = 0,
    @SerialName("interest_calculation_method") val interestCalculationMethod: String = "DAILY",
    @SerialName("interest_credit_frequency") val interestCreditFrequency: String = "QUARTERLY",
    @SerialName("last_interest_posting_epoch_day") val lastInterestPostingEpochDay: Long? = null,
    @SerialName("interest_rate_schedule") val interestRateSchedule: String = "",
    @SerialName("is_slice_atom") val isSliceAtom: Boolean = false,
    @SerialName("parent_account_sync_id") val parentAccountSyncId: String? = null,
    @SerialName("updated_at") override val updatedAt: Long,
    @SerialName("server_updated_at") override val serverUpdatedAt: Long? = null,
    @SerialName("deleted_at") override val deletedAt: Long? = null,
) : SyncRemoteDto

@Serializable
data class CategoryRemoteDto(
    @SerialName("sync_id") override val syncId: String,
    @SerialName("user_id") override val userId: String,
    val name: String,
    @SerialName("is_income_category") val isIncomeCategory: Boolean = false,
    @SerialName("is_system_fallback") val isSystemFallback: Boolean = false,
    @SerialName("is_system_category") val isSystemCategory: Boolean = false,
    @SerialName("color_hex") val colorHex: String? = null,
    @SerialName("icon_name") val iconName: String? = null,
    @SerialName("is_disabled") val isDisabled: Boolean = false,
    @SerialName("record_as_income") val recordAsIncome: Boolean = true,
    @SerialName("external_key") val externalKey: String? = null,
    @SerialName("updated_at") override val updatedAt: Long,
    @SerialName("server_updated_at") override val serverUpdatedAt: Long? = null,
    @SerialName("deleted_at") override val deletedAt: Long? = null,
) : SyncRemoteDto

@Serializable
data class TransactionRemoteDto(
    @SerialName("sync_id") override val syncId: String,
    @SerialName("user_id") override val userId: String,
    @SerialName("date_epoch_day") val dateEpochDay: Long,
    val description: String,
    @SerialName("amount_paise") val amountPaise: Long,
    @SerialName("category_sync_id") val categorySyncId: String? = null,
    @SerialName("account_sync_id") val accountSyncId: String? = null,
    val type: String = "EXPENSE",
    @SerialName("is_shared") val isShared: Boolean = false,
    @SerialName("my_share_paise") val mySharePaise: Long? = null,
    @SerialName("shared_with") val sharedWith: String = "",
    @SerialName("destination_account_sync_id") val destinationAccountSyncId: String? = null,
    @SerialName("is_excluded_from_reports") val isExcludedFromReports: Boolean = false,
    @SerialName("original_expense_sync_id") val originalExpenseSyncId: String? = null,
    @SerialName("is_loan_repayment") val isLoanRepayment: Boolean = false,
    @SerialName("split_details") val splitDetails: String = "",
    @SerialName("record_as_income") val recordAsIncome: Boolean = true,
    @SerialName("keep_in_account_balance") val keepInAccountBalance: Boolean = false,
    @SerialName("is_statement_verified") val isStatementVerified: Boolean = false,
    @SerialName("settlement_group_id") val settlementGroupId: String? = null,
    @SerialName("is_settlement_roundoff") val isSettlementRoundoff: Boolean = false,
    @SerialName("affects_wallet_balance") val affectsWalletBalance: Boolean = true,
    @SerialName("original_pending_paise") val originalPendingPaise: Long? = null,
    @SerialName("actual_settled_paise") val actualSettledPaise: Long? = null,
    @SerialName("external_hash") val externalHash: String? = null,
    @SerialName("updated_at") override val updatedAt: Long,
    @SerialName("server_updated_at") override val serverUpdatedAt: Long? = null,
    @SerialName("deleted_at") override val deletedAt: Long? = null,
) : SyncRemoteDto

@Serializable
data class BudgetRemoteDto(
    @SerialName("sync_id") override val syncId: String,
    @SerialName("user_id") override val userId: String,
    @SerialName("category_sync_id") val categorySyncId: String,
    @SerialName("month_key") val monthKey: String,
    @SerialName("limit_paise") val limitPaise: Long,
    @SerialName("updated_at") override val updatedAt: Long,
    @SerialName("server_updated_at") override val serverUpdatedAt: Long? = null,
    @SerialName("deleted_at") override val deletedAt: Long? = null,
) : SyncRemoteDto

@Serializable
data class LoanRemoteDto(
    @SerialName("sync_id") override val syncId: String,
    @SerialName("user_id") override val userId: String,
    val name: String,
    @SerialName("original_principal_paise") val originalPrincipalPaise: Long,
    @SerialName("current_outstanding_paise") val currentOutstandingPaise: Long,
    @SerialName("interest_rate_bps") val interestRateBps: Int,
    @SerialName("emi_paise") val emiPaise: Long,
    @SerialName("next_due_epoch_day") val nextDueEpochDay: Long,
    @SerialName("remaining_tenure_months") val remainingTenureMonths: Int,
    @SerialName("principal_paid_paise") val principalPaidPaise: Long,
    @SerialName("interest_paid_paise") val interestPaidPaise: Long,
    @SerialName("include_in_net_worth") val includeInNetWorth: Boolean = true,
    @SerialName("updated_at") override val updatedAt: Long,
    @SerialName("server_updated_at") override val serverUpdatedAt: Long? = null,
    @SerialName("deleted_at") override val deletedAt: Long? = null,
) : SyncRemoteDto

@Serializable
data class OwedRemoteDto(
    @SerialName("sync_id") override val syncId: String,
    @SerialName("user_id") override val userId: String,
    @SerialName("person_name") val personName: String,
    @SerialName("amount_paise") val amountPaise: Long,
    val direction: String,
    val note: String = "",
    @SerialName("source_transaction_sync_id") val sourceTransactionSyncId: String? = null,
    @SerialName("original_amount_paise") val originalAmountPaise: Long = 0L,
    @SerialName("repaid_amount_paise") val repaidAmountPaise: Long = 0L,
    @SerialName("linked_transaction_sync_id") val linkedTransactionSyncId: String? = null,
    @SerialName("is_settlement") val isSettlement: Boolean = false,
    @SerialName("date_epoch_day") val dateEpochDay: Long? = null,
    @SerialName("updated_at") override val updatedAt: Long,
    @SerialName("server_updated_at") override val serverUpdatedAt: Long? = null,
    @SerialName("deleted_at") override val deletedAt: Long? = null,
) : SyncRemoteDto

@Serializable
data class SettlementAllocationRemoteDto(
    @SerialName("sync_id") override val syncId: String,
    @SerialName("user_id") override val userId: String,
    @SerialName("settlement_transaction_sync_id") val settlementTransactionSyncId: String,
    @SerialName("owed_sync_id") val owedSyncId: String,
    @SerialName("applied_paise") val appliedPaise: Long,
    @SerialName("person_name") val personName: String,
    val direction: String,
    @SerialName("date_epoch_day") val dateEpochDay: Long,
    @SerialName("affected_account_balance") val affectedAccountBalance: Boolean = true,
    @SerialName("updated_at") override val updatedAt: Long,
    @SerialName("server_updated_at") override val serverUpdatedAt: Long? = null,
    @SerialName("deleted_at") override val deletedAt: Long? = null,
) : SyncRemoteDto

@Serializable
data class PersonRemoteDto(
    @SerialName("sync_id") override val syncId: String,
    @SerialName("user_id") override val userId: String,
    val name: String,
    @SerialName("normalized_name") val normalizedName: String,
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("updated_at") override val updatedAt: Long,
    @SerialName("server_updated_at") override val serverUpdatedAt: Long? = null,
    @SerialName("deleted_at") override val deletedAt: Long? = null,
) : SyncRemoteDto

@Serializable
data class CardPaymentRemoteDto(
    @SerialName("sync_id") override val syncId: String,
    @SerialName("user_id") override val userId: String,
    @SerialName("card_account_sync_id") val cardAccountSyncId: String,
    @SerialName("source_account_sync_id") val sourceAccountSyncId: String? = null,
    @SerialName("amount_paise") val amountPaise: Long,
    @SerialName("date_epoch_day") val dateEpochDay: Long,
    @SerialName("transaction_sync_id") val transactionSyncId: String? = null,
    @SerialName("updated_at") override val updatedAt: Long,
    @SerialName("server_updated_at") override val serverUpdatedAt: Long? = null,
    @SerialName("deleted_at") override val deletedAt: Long? = null,
) : SyncRemoteDto

@Serializable
data class FixedDepositRemoteDto(
    @SerialName("sync_id") override val syncId: String,
    @SerialName("user_id") override val userId: String,
    val name: String,
    @SerialName("linked_account_sync_id") val linkedAccountSyncId: String,
    @SerialName("principal_paise") val principalPaise: Long,
    @SerialName("interest_rate_bps") val interestRateBps: Int,
    @SerialName("start_date_epoch_day") val startDateEpochDay: Long,
    @SerialName("maturity_date_epoch_day") val maturityDateEpochDay: Long,
    @SerialName("maturity_amount_paise") val maturityAmountPaise: Long,
    val description: String = "",
    val status: String = "ACTIVE",
    @SerialName("compounding_frequency") val compoundingFrequency: String = "QUARTERLY",
    @SerialName("is_existing") val isExisting: Boolean = false,
    @SerialName("updated_at") override val updatedAt: Long,
    @SerialName("server_updated_at") override val serverUpdatedAt: Long? = null,
    @SerialName("deleted_at") override val deletedAt: Long? = null,
) : SyncRemoteDto

@Serializable
data class RecurringTransactionRemoteDto(
    @SerialName("sync_id") override val syncId: String,
    @SerialName("user_id") override val userId: String,
    val description: String,
    @SerialName("amount_paise") val amountPaise: Long,
    @SerialName("category_sync_id") val categorySyncId: String? = null,
    @SerialName("account_sync_id") val accountSyncId: String,
    val type: String = "EXPENSE",
    val frequency: String = "MONTHLY",
    @SerialName("start_date_epoch_day") val startDateEpochDay: Long,
    @SerialName("end_date_epoch_day") val endDateEpochDay: Long? = null,
    @SerialName("next_occurrence_epoch_day") val nextOccurrenceEpochDay: Long,
    @SerialName("is_enabled") val isEnabled: Boolean = true,
    @SerialName("is_shared") val isShared: Boolean = false,
    @SerialName("my_share_paise") val mySharePaise: Long? = null,
    @SerialName("shared_with") val sharedWith: String = "",
    @SerialName("destination_account_sync_id") val destinationAccountSyncId: String? = null,
    @SerialName("updated_at") override val updatedAt: Long,
    @SerialName("server_updated_at") override val serverUpdatedAt: Long? = null,
    @SerialName("deleted_at") override val deletedAt: Long? = null,
) : SyncRemoteDto

@Serializable
data class RecurringOccurrenceRemoteDto(
    @SerialName("sync_id") override val syncId: String,
    @SerialName("user_id") override val userId: String,
    @SerialName("schedule_sync_id") val scheduleSyncId: String,
    @SerialName("occurrence_epoch_day") val occurrenceEpochDay: Long,
    @SerialName("transaction_sync_id") val transactionSyncId: String,
    @SerialName("updated_at") override val updatedAt: Long,
    @SerialName("server_updated_at") override val serverUpdatedAt: Long? = null,
    @SerialName("deleted_at") override val deletedAt: Long? = null,
) : SyncRemoteDto

@Serializable
data class MerchantRuleRemoteDto(
    @SerialName("sync_id") override val syncId: String,
    @SerialName("user_id") override val userId: String,
    @SerialName("normalized_merchant") val normalizedMerchant: String,
    @SerialName("category_sync_id") val categorySyncId: String? = null,
    @SerialName("default_type") val defaultType: String = "EXPENSE",
    @SerialName("match_count") val matchCount: Int = 1,
    @SerialName("last_updated_at") val lastUpdatedAt: Long,
    @SerialName("updated_at") override val updatedAt: Long,
    @SerialName("server_updated_at") override val serverUpdatedAt: Long? = null,
    @SerialName("deleted_at") override val deletedAt: Long? = null,
) : SyncRemoteDto
