package com.spendtrack.app.notifications

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

enum class AppCategory(val label: String) {
    SMS("SMS"),
    UPI("UPI"),
    BANK("Bank"),
    EMAIL("Email")
}

data class AllowlistedAppSpec(
    val packageName: String,
    val displayName: String,
    val category: AppCategory,
    val bankHint: String? = null
)

data class InstalledAllowlistedApp(
    val spec: AllowlistedAppSpec,
    val isInstalled: Boolean,
    val isEnabled: Boolean,
    val isCustom: Boolean = false
)

/**
 * Strict package allowlist for Indian SMS, UPI, and major banking apps.
 * Notifications from any package outside this allowlist are discarded immediately
 * before inspecting extras so personal chats and social apps are never read.
 */
object AllowlistedApps {

    val allSpecs: List<AllowlistedAppSpec> = listOf(
        // Indian SMS Apps
        AllowlistedAppSpec("com.google.android.apps.messaging", "Google Messages", AppCategory.SMS),
        AllowlistedAppSpec("com.android.mms", "Messages (System / HyperOS)", AppCategory.SMS),
        AllowlistedAppSpec("com.miui.mms", "MIUI Messages", AppCategory.SMS),
        AllowlistedAppSpec("com.xiaomi.mms", "Xiaomi Messages", AppCategory.SMS),
        AllowlistedAppSpec("com.samsung.android.messaging", "Samsung Messages", AppCategory.SMS),
        AllowlistedAppSpec("com.oplus.mms", "OPlus Messages", AppCategory.SMS),
        AllowlistedAppSpec("com.coloros.mms", "ColorOS Messages", AppCategory.SMS),
        AllowlistedAppSpec("com.oneplus.mms", "OnePlus Messages", AppCategory.SMS),

        // Indian UPI Apps
        AllowlistedAppSpec("com.google.android.apps.nbu.paisa.user", "Google Pay", AppCategory.UPI),
        AllowlistedAppSpec("com.phonepe.app", "PhonePe", AppCategory.UPI),
        AllowlistedAppSpec("net.one97.paytm", "Paytm", AppCategory.UPI),
        AllowlistedAppSpec("in.org.npci.upiapp", "BHIM", AppCategory.UPI),
        AllowlistedAppSpec("com.dreamplug.androidapp", "CRED", AppCategory.UPI),
        AllowlistedAppSpec("money.super.payments", "SuperMoney", AppCategory.UPI),
        AllowlistedAppSpec("indwin.c3.shareapp", "Slice", AppCategory.UPI, bankHint = "Slice"),
        AllowlistedAppSpec("in.amazon.mShop.android.shopping", "Amazon Pay", AppCategory.UPI),

        // Major Indian Banking Apps
        AllowlistedAppSpec("com.hdfcbank.android.now", "HDFC Bank", AppCategory.BANK, bankHint = "HDFC"),
        AllowlistedAppSpec("com.snapwork.hdfc", "HDFC MobileBanking", AppCategory.BANK, bankHint = "HDFC"),
        AllowlistedAppSpec("com.csam.icici.bank.imobile", "ICICI iMobile", AppCategory.BANK, bankHint = "ICICI"),
        AllowlistedAppSpec("com.kotak.bank.mobile", "Kotak Bank", AppCategory.BANK, bankHint = "Kotak"),
        AllowlistedAppSpec("com.msf.kbank.mobile", "Kotak Mobile Banking", AppCategory.BANK, bankHint = "Kotak"),
        AllowlistedAppSpec(
            "com.kotak811mobilebankingapp.instantsavingsupiscanandpayrecharge",
            "Kotak811",
            AppCategory.BANK,
            bankHint = "Kotak"
        ),
        AllowlistedAppSpec("com.sbi.lotusintouch", "YONO SBI", AppCategory.BANK, bankHint = "SBI"),
        AllowlistedAppSpec("com.sbi.SBIFreedomPlus", "Yono Lite SBI", AppCategory.BANK, bankHint = "SBI"),
        AllowlistedAppSpec("com.axis.mobile", "Axis Mobile", AppCategory.BANK, bankHint = "Axis"),

        // Allowlisted Email Clients (100% offline notification preview parsing)
        AllowlistedAppSpec("com.google.android.gm", "Gmail", AppCategory.EMAIL),
        AllowlistedAppSpec("com.microsoft.office.outlook", "Outlook", AppCategory.EMAIL),
        AllowlistedAppSpec("com.samsung.android.email.provider", "Samsung Email", AppCategory.EMAIL),
        AllowlistedAppSpec("com.fsck.k9", "K-9 Mail", AppCategory.EMAIL),
        AllowlistedAppSpec("net.thunderbird.android", "Thunderbird", AppCategory.EMAIL),
        AllowlistedAppSpec("ch.protonmail.android", "Proton Mail", AppCategory.EMAIL),
        AllowlistedAppSpec("com.yahoo.mobile.client.android.mail", "Yahoo Mail", AppCategory.EMAIL)
    )

    private val byPackage: Map<String, AllowlistedAppSpec> = allSpecs.associateBy { it.packageName }

    val allowlistedPackages: Set<String> = byPackage.keys

    fun isAllowlisted(packageName: String?): Boolean =
        !packageName.isNullOrBlank() && byPackage.containsKey(packageName)

    fun isAllowlisted(packageName: String?, customPackages: Set<String>): Boolean =
        !packageName.isNullOrBlank() && (byPackage.containsKey(packageName) || packageName in customPackages)

    fun isAllowlisted(context: Context, packageName: String?): Boolean =
        isAllowlisted(packageName, NotificationAutoDraftPreferences.getCustomAllowlistedPackages(context))

    fun specFor(packageName: String?): AllowlistedAppSpec? =
        if (packageName.isNullOrBlank()) null else byPackage[packageName]

    fun displayName(packageName: String?): String =
        specFor(packageName)?.displayName ?: packageName.orEmpty().ifBlank { "Notification" }

    fun compactDisplayName(packageName: String?): String = when (packageName) {
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.miui.mms",
        "com.xiaomi.mms",
        "com.samsung.android.messaging",
        "com.oplus.mms",
        "com.coloros.mms",
        "com.oneplus.mms" -> "Messages"
        "com.hdfcbank.android.now",
        "com.snapwork.hdfc" -> "HDFC"
        "com.csam.icici.bank.imobile" -> "ICICI"
        "com.kotak.bank.mobile",
        "com.msf.kbank.mobile" -> "Kotak"
        "com.sbi.lotusintouch",
        "com.sbi.SBIFreedomPlus" -> "SBI"
        "com.axis.mobile" -> "Axis"
        "com.google.android.gm" -> "Gmail"
        "com.microsoft.office.outlook" -> "Outlook"
        "com.samsung.android.email.provider" -> "Samsung Email"
        "com.fsck.k9" -> "K-9 Mail"
        "net.thunderbird.android" -> "Thunderbird"
        "ch.protonmail.android" -> "Proton Mail"
        "com.yahoo.mobile.client.android.mail" -> "Yahoo Mail"
        else -> displayName(packageName)
    }

    fun isUpiApp(packageName: String?): Boolean =
        specFor(packageName)?.category == AppCategory.UPI

    fun isSmsApp(packageName: String?): Boolean =
        specFor(packageName)?.category == AppCategory.SMS

    fun isEmailApp(packageName: String?): Boolean =
        specFor(packageName)?.category == AppCategory.EMAIL

    fun channelForPackage(packageName: String?): NotificationSourceChannel = when {
        isEmailApp(packageName) -> NotificationSourceChannel.EMAIL_NOTIFICATION
        isSmsApp(packageName) -> NotificationSourceChannel.SMS_NOTIFICATION
        else -> NotificationSourceChannel.BANK_UPI_APP
    }

    fun sourceProvenanceLabel(
        sourceChannelsCsv: String?,
        primaryPackage: String?,
        secondaryPackage: String? = null
    ): String {
        val fromCsv = NotificationSourceChannel.displayLabel(sourceChannelsCsv)
        if (fromCsv.isNotBlank()) return fromCsv
        val channels = buildList {
            if (!primaryPackage.isNullOrBlank()) add(channelForPackage(primaryPackage))
            if (!secondaryPackage.isNullOrBlank()) add(channelForPackage(secondaryPackage))
        }.distinct().sortedBy { it.sortOrder }
        return if (channels.isNotEmpty()) {
            channels.joinToString(" + ") { it.label }
        } else {
            compactDisplayName(primaryPackage)
        }
    }

    fun mergedSourceDisplayName(primaryPackage: String?, secondaryPackage: String?): String {
        val primary = compactDisplayName(primaryPackage)
        val secondary = secondaryPackage
            ?.takeIf { it.isNotBlank() && it != primaryPackage }
            ?.let { compactDisplayName(it) }
        return if (secondary != null && !secondary.equals(primary, ignoreCase = true)) {
            "$primary + $secondary"
        } else {
            primary
        }
    }

    fun isPackageInstalled(packageManager: PackageManager, packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun resolveAppLabel(packageManager: PackageManager, packageName: String): String? =
        runCatching {
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(packageName, 0)
            }
            packageManager.getApplicationLabel(appInfo).toString().takeIf { it.isNotBlank() }
        }.getOrNull()

    fun queryAppsWithInstallStatus(context: Context): List<InstalledAllowlistedApp> {
        val pm = context.packageManager
        val builtIn = allSpecs.map { spec ->
            InstalledAllowlistedApp(
                spec = spec,
                isInstalled = isPackageInstalled(pm, spec.packageName),
                isEnabled = NotificationAutoDraftPreferences.isPackageEnabled(context, spec.packageName)
            )
        }
        val custom = NotificationAutoDraftPreferences.getCustomAllowlistedPackages(context)
            .filter { !byPackage.containsKey(it) }
            .sorted()
            .map { pkg ->
                val label = resolveAppLabel(pm, pkg) ?: pkg
                InstalledAllowlistedApp(
                    spec = AllowlistedAppSpec(pkg, label, AppCategory.BANK),
                    isInstalled = isPackageInstalled(pm, pkg),
                    isEnabled = NotificationAutoDraftPreferences.isPackageEnabled(context, pkg),
                    isCustom = true
                )
            }
        return builtIn + custom
    }
}
