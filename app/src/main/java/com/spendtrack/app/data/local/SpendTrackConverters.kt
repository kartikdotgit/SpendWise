package com.spendtrack.app.data.local

import androidx.room.TypeConverter
import com.spendtrack.app.sync.SyncStatus

class SyncInvalidEnumException(message: String) : IllegalArgumentException(message)

internal inline fun <reified T : Enum<T>> parseEnumStrict(
    raw: String,
    fieldName: String = T::class.java.simpleName,
): T = enumValues<T>().firstOrNull { it.name == raw }
    ?: throw SyncInvalidEnumException("Unrecognized ${T::class.java.simpleName} value '$raw' for $fieldName")

class SpendTrackConverters {
    @TypeConverter fun transactionTypeToString(value: TransactionType): String = value.name
    @TypeConverter fun stringToTransactionType(value: String): TransactionType =
        parseEnumStrict(value, "TransactionType")
    @TypeConverter fun owedDirectionToString(value: OwedDirection): String = value.name
    @TypeConverter fun stringToOwedDirection(value: String): OwedDirection =
        parseEnumStrict(value, "OwedDirection")
    @TypeConverter fun fixedDepositStatusToString(value: FixedDepositStatus): String = value.name
    @TypeConverter fun stringToFixedDepositStatus(value: String): FixedDepositStatus =
        parseEnumStrict(value, "FixedDepositStatus")
    @TypeConverter fun compoundingFrequencyToString(value: CompoundingFrequency): String = value.name
    @TypeConverter fun stringToCompoundingFrequency(value: String): CompoundingFrequency =
        parseEnumStrict(value, "CompoundingFrequency")
    @TypeConverter fun recurrenceFrequencyToString(value: RecurrenceFrequency): String = value.name
    @TypeConverter fun stringToRecurrenceFrequency(value: String): RecurrenceFrequency =
        parseEnumStrict(value, "RecurrenceFrequency")
    @TypeConverter fun pendingTransactionStatusToString(value: PendingTransactionStatus): String = value.name
    @TypeConverter fun stringToPendingTransactionStatus(value: String): PendingTransactionStatus =
        parseEnumStrict(value, "PendingTransactionStatus")
    @TypeConverter fun syncStatusToString(value: SyncStatus): String = value.name
    @TypeConverter fun stringToSyncStatus(value: String): SyncStatus =
        parseEnumStrict(value, "SyncStatus")
}
