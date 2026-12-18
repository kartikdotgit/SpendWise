package com.spendtrack.app.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.test.platform.app.InstrumentationRegistry
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate

internal object UiScreenshotFixtures {
    val today: Long = LocalDate.now().toEpochDay()

    val accounts: List<AccountEntity> = listOf(
        AccountEntity(
            id = 1L,
            name = "HDFC Savings",
            maskedNumber = "4821",
            balancePaise = 1_42_850_00L,
            minimumBalancePaise = 10_000_00L,
            interestRateBps = 300,
        ),
        AccountEntity(
            id = 2L,
            name = "Slice Savings",
            maskedNumber = "1017",
            balancePaise = 68_420_50L,
            interestRateBps = 550,
        ),
        AccountEntity(
            id = 3L,
            name = "Cash Wallet",
            balancePaise = 4_760_00L,
        ),
        AccountEntity(
            id = 4L,
            name = "Amazon Pay ICICI",
            maskedNumber = "9012",
            balancePaise = 14_280_00L,
            isCreditCard = true,
            creditLimitPaise = 1_50_000_00L,
            statementCycleDay = 20,
            dueDay = 5,
        ),
        AccountEntity(
            id = 5L,
            name = "Axis Atlas",
            maskedNumber = "3344",
            balancePaise = 38_400_00L,
            isCreditCard = true,
            creditLimitPaise = 1_20_000_00L,
            statementCycleDay = 25,
            dueDay = 12,
        ),
    )

    val categories: List<CategoryEntity> = listOf(
        CategoryEntity(id = 1L, name = "Groceries", isIncomeCategory = false),
        CategoryEntity(id = 2L, name = "Dining Out", isIncomeCategory = false),
        CategoryEntity(id = 3L, name = "Transport", isIncomeCategory = false),
        CategoryEntity(id = 4L, name = "Utilities", isIncomeCategory = false),
        CategoryEntity(id = 5L, name = "Shopping", isIncomeCategory = false),
        CategoryEntity(id = 6L, name = "Health", isIncomeCategory = false),
        CategoryEntity(id = 7L, name = "Salary", isIncomeCategory = true),
        CategoryEntity(id = 8L, name = "Cashback & Interest", isIncomeCategory = true),
    )

    val sampleExpense: TransactionEntity = TransactionEntity(
        id = 101L,
        dateEpochDay = today,
        description = "Blinkit Groceries",
        amountPaise = 1_480_00L,
        categoryId = 1L,
        accountId = 4L,
        type = TransactionType.EXPENSE,
    )

    val transactions: List<TransactionEntity> = listOf(
        sampleExpense,
        TransactionEntity(
            id = 102L,
            dateEpochDay = today,
            description = "Metro SmartCard Top-up",
            amountPaise = 500_00L,
            categoryId = 3L,
            accountId = 1L,
            type = TransactionType.EXPENSE,
        ),
        TransactionEntity(
            id = 103L,
            dateEpochDay = today - 1L,
            description = "Monthly Salary Credit",
            amountPaise = 78_000_00L,
            categoryId = 7L,
            accountId = 1L,
            type = TransactionType.INCOME,
        ),
    )
}

internal object UiCaptureSupport {
    fun captureIfRequested(
        compose: ComposeContentTestRule,
        fileName: String,
        useDialog: Boolean = false,
    ) {
        val subDir = InstrumentationRegistry.getArguments().getString("captureDir")
            ?.takeIf { it.isNotBlank() } ?: return
        val baseDir = InstrumentationRegistry.getInstrumentation().targetContext
            .getExternalFilesDir("ui-screenshots") ?: return
        val targetDir = File(baseDir, subDir).apply { mkdirs() }
        val targetFile = File(targetDir, "$fileName.png")
        compose.waitForIdle()
        val node = if (useDialog) compose.onNode(isDialog()) else compose.onRoot()
        val bitmap = node.captureToImage().asAndroidBitmap()
        try {
            FileOutputStream(targetFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } finally {
            bitmap.recycle()
        }
    }
}
