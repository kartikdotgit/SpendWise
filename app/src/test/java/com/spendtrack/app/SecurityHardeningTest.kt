package com.spendtrack.app

import androidx.biometric.BiometricManager
import com.spendtrack.app.data.local.BoundedFileReader
import com.spendtrack.app.data.local.PendingTransactionEntity
import com.spendtrack.app.data.local.PendingTransactionStatus
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.notifications.DraftNotificationHelper
import com.spendtrack.app.ui.security.BiometricAuthHelper
import com.spendtrack.app.widget.resolveCardWidgetHeader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class SecurityHardeningTest {

    private fun readProjectFile(vararg candidates: String): String =
        candidates.map(::File).first { it.exists() }.readText()

    @Test
    fun testBuildAndManifestSecurityConfiguration() {
        val appGradle = readProjectFile("build.gradle.kts", "app/build.gradle.kts")
        assertFalse("Release build must never use debug signing", appGradle.contains("signingConfigs.getByName(\"debug\")"))
        assertTrue(appGradle.contains("isShrinkResources = true"))
        assertTrue(appGradle.contains("androidx.fragment:fragment-ktx"))
        assertTrue(appGradle.contains("bcpkix-jdk15to18"))

        val settingsGradle = readProjectFile("../settings.gradle.kts", "settings.gradle.kts")
        assertFalse("Unused jitpack repo should not be configured", settingsGradle.contains("jitpack.io"))

        val manifest = readProjectFile("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("android:allowBackup=\"false\""))
        assertTrue(manifest.contains("android:fullBackupContent=\"false\""))
        assertTrue(manifest.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
        assertFalse(manifest.contains("WRITE_EXTERNAL_STORAGE"))

        val extractionRules = readProjectFile("src/main/res/xml/data_extraction_rules.xml", "app/src/main/res/xml/data_extraction_rules.xml")
        assertTrue(extractionRules.contains("<cloud-backup>"))
        assertTrue(extractionRules.contains("<device-transfer>"))
        assertTrue(extractionRules.contains("domain=\"database\""))
        assertTrue(extractionRules.contains("domain=\"sharedpref\""))
    }

    @Test
    fun testCardWidgetAndConfigAndAppLockGates() {
        val lockedHeader = resolveCardWidgetHeader(cardName = "HDFC Regalia", maskedNumber = "4321", isLocked = true)
        assertEquals("Credit Card" to "Locked", lockedHeader)

        val unlockedHeader = resolveCardWidgetHeader(cardName = "HDFC Regalia", maskedNumber = "4321", isLocked = false)
        assertEquals("HDFC Regalia" to "••4321", unlockedHeader)

        val fallbackHeader = resolveCardWidgetHeader(cardName = null, maskedNumber = null, isLocked = false)
        assertEquals("Credit Card Limit" to "Select card", fallbackHeader)

        val configSource = readProjectFile(
            "src/main/java/com/spendtrack/app/widget/CardWidgetConfigActivity.kt",
            "app/src/main/java/com/spendtrack/app/widget/CardWidgetConfigActivity.kt"
        )
        assertTrue(configSource.contains("FragmentActivity()"))
        assertTrue(configSource.contains("FLAG_SECURE"))
        assertTrue(configSource.contains("BiometricPreferences.isEnabled"))
        assertTrue(configSource.contains("BiometricLockScreen("))
        assertTrue(configSource.contains("BiometricAuthHelper.authenticate"))

        val spendTrackAppSource = readProjectFile(
            "src/main/java/com/spendtrack/app/ui/SpendTrackApp.kt",
            "app/src/main/java/com/spendtrack/app/ui/SpendTrackApp.kt"
        )
        assertTrue(spendTrackAppSource.contains("if (isAppLocked) {\n                    BiometricLockScreen(onUnlockRequest)\n                } else {"))
        assertTrue(spendTrackAppSource.contains("LaunchedEffect(isAppLocked, widgetAction, draftDeepLinkDraftId)"))
    }

    @Test
    fun testBiometricAuthHelperPrefersStrongOverWeak() {
        assertEquals(
            BiometricManager.Authenticators.BIOMETRIC_STRONG,
            BiometricAuthHelper.resolveEnrollmentAuthenticators(hasStrong = true, hasWeak = true)
        )
        assertEquals(
            BiometricManager.Authenticators.BIOMETRIC_WEAK,
            BiometricAuthHelper.resolveEnrollmentAuthenticators(hasStrong = false, hasWeak = true)
        )
        assertNull(BiometricAuthHelper.resolveEnrollmentAuthenticators(hasStrong = false, hasWeak = false))

        val (usesDeviceCredApi30, authApi30) = BiometricAuthHelper.resolvePromptAuthenticators(
            allowDeviceCredential = true,
            sdkInt = 30,
            hasStrong = true
        )
        assertTrue(usesDeviceCredApi30)
        assertEquals(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            authApi30
        )

        val (usesDeviceCredEnroll, authEnrollWeakOnly) = BiometricAuthHelper.resolvePromptAuthenticators(
            allowDeviceCredential = false,
            sdkInt = 34,
            hasStrong = false
        )
        assertFalse(usesDeviceCredEnroll)
        assertEquals(BiometricManager.Authenticators.BIOMETRIC_WEAK, authEnrollWeakOnly)
    }

    @Test
    fun testDailyBackupTargetsPrivateAppStorageWithoutPublicMediaStore() {
        val dailyBackupSource = readProjectFile(
            "src/main/java/com/spendtrack/app/data/backup/DailyBackupManager.kt",
            "app/src/main/java/com/spendtrack/app/data/backup/DailyBackupManager.kt"
        )
        assertTrue(dailyBackupSource.contains("const val BACKUP_DIR_NAME = \"SpendWise Backups\""))
        assertTrue(dailyBackupSource.contains("context.filesDir"))
        assertFalse(dailyBackupSource.contains("MediaStore"))
        assertFalse(dailyBackupSource.contains("getExternalStoragePublicDirectory"))
    }

    @Test
    fun testDraftNotificationPresentationRedactsSensitiveDetailsWhenLocked() {
        val draft = PendingTransactionEntity(
            id = 42L,
            rawTitle = "AD-HDFCBK",
            rawText = "Rs. 1,450.00 spent at Swiggy on Card XX1234",
            sourcePackage = "com.google.android.apps.messaging",
            postedAt = 1_700_000_000_000L,
            amountPaise = 1450_00L,
            type = TransactionType.EXPENSE,
            merchantName = "Swiggy",
            utrOrRef = "612345678901",
            status = PendingTransactionStatus.PENDING,
        )

        val locked = DraftNotificationHelper.buildPresentation(
            draft = draft,
            accountName = "HDFC Regalia",
            categoryName = "Dining",
            sourceLabel = "Messages",
            isMergedUpdate = false,
            isLocked = true
        )
        assertFalse(locked.title.contains("1,450"))
        assertFalse(locked.contentText.contains("Swiggy"))
        assertFalse(locked.contentText.contains("Regalia"))
        assertFalse(locked.bigText.contains("612345678901"))
        assertFalse(locked.showQuickActions)

        val unlocked = DraftNotificationHelper.buildPresentation(
            draft = draft,
            accountName = "HDFC Regalia",
            categoryName = "Dining",
            sourceLabel = "Messages",
            isMergedUpdate = false,
            isLocked = false
        )
        assertTrue(unlocked.title.contains("1,450"))
        assertTrue(unlocked.contentText.contains("Swiggy"))
        assertTrue(unlocked.bigText.contains("612345678901"))
        assertTrue(unlocked.showQuickActions)
    }

    @Test
    fun testBoundedFileReaderEnforcesByteLimitAndPdfHeader() {
        val small = "hello world".toByteArray(Charsets.UTF_8)
        assertArrayEquals(small, BoundedFileReader.readBytes(ByteArrayInputStream(small), maxBytes = 64L))

        val overLimit = ByteArray(128) { 0x41 }
        try {
            BoundedFileReader.readBytes(ByteArrayInputStream(overLimit), maxBytes = 64L)
            fail("Expected IllegalArgumentException for oversized stream")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        assertTrue(BoundedFileReader.hasPdfHeader("%PDF-1.7\n...".toByteArray()))
        assertFalse(BoundedFileReader.hasPdfHeader("PK\u0003\u0004zip".toByteArray()))
        assertFalse(BoundedFileReader.hasPdfHeader("%PD".toByteArray()))
    }
}
