package com.spendtrack.app.ui.update

import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppVersionCheckerTest {

    @Test
    fun semanticVersion_parsesComparesPreReleasesAndRejectsMalformed() {
        val v302 = SemanticVersion.parse("v3.0.2")!!
        val v3100 = SemanticVersion.parse("3.10.0")!!
        val v302Beta = SemanticVersion.parse("v3.0.2-beta.1+17")!!
        val v303Rc = SemanticVersion.parse("3.0.3-rc.1")!!

        assertTrue(v3100 > v302)
        assertTrue(v302 > v302Beta)
        assertTrue(v303Rc > v302)
        assertEquals(0, v302.compareTo(SemanticVersion.parse("3.0.2")!!))
        assertEquals("3.0.2", v302.normalizedString)
        assertNull(SemanticVersion.parse(""))
        assertNull(SemanticVersion.parse("latest"))
        assertNull(SemanticVersion.parse("v3"))

        // F19: absent optional patch stays 0, valid prerelease parses, and out-of-range components are rejected
        assertEquals(SemanticVersion(3, 1, 0), SemanticVersion.parse("v3.1"))
        assertEquals(SemanticVersion(3, 1, 0, "dev.6"), SemanticVersion.parse("v3.1.0-dev.6"))
        assertNull(SemanticVersion.parse("v999999999999.1.0"))
        assertNull(SemanticVersion.parse("v3.999999999999.0"))
        assertNull(SemanticVersion.parse("v3.1.999999999999"))
        assertTrue(
            GitHubReleaseParser.parseLatestRelease(
                installedVersionRaw = "3.0.2",
                response = AppUpdateFetchResponse.HttpSuccess("""{"tag_name": "v3.1.999999999999", "draft": false}"""),
            ) is AppUpdateCheckState.UnableToCheck,
        )
    }

    @Test
    fun parseLatestRelease_detectsUpToDateAndUpdateAvailableWithTrustedUrl() {
        val upToDateJson = """
            {
              "tag_name": "v3.0.2",
              "name": "SpendWise v3.0.2",
              "draft": false,
              "html_url": "https://github.com/kartikdotgit/SpendWise/releases/tag/v3.0.2"
            }
        """.trimIndent()
        val upToDate = GitHubReleaseParser.parseLatestRelease(
            installedVersionRaw = "3.0.2",
            response = AppUpdateFetchResponse.HttpSuccess(upToDateJson),
        )
        assertTrue(upToDate is AppUpdateCheckState.UpToDate)
        upToDate as AppUpdateCheckState.UpToDate
        assertEquals("3.0.2", upToDate.installedVersion)
        assertEquals("3.0.2", upToDate.latestVersion)

        val updateJsonWithUntrustedUrl = """
            {
              "tag_name": "v3.1.0",
              "name": "SpendWise v3.1.0",
              "draft": false,
              "html_url": "https://untrusted.example.invalid/SpendWise.apk"
            }
        """.trimIndent()
        val available = GitHubReleaseParser.parseLatestRelease(
            installedVersionRaw = "3.0.2",
            response = AppUpdateFetchResponse.HttpSuccess(updateJsonWithUntrustedUrl),
        )
        assertTrue(available is AppUpdateCheckState.UpdateAvailable)
        available as AppUpdateCheckState.UpdateAvailable
        assertEquals("3.1.0", available.availableVersion)
        assertEquals(AppVersionCheckerConfig.TRUSTED_RELEASES_PAGE_URL, available.releaseUrl)
    }

    @Test
    fun parseLatestRelease_neverReportsUpToDateOnErrorsOrMalformedPayloads() {
        val failureCases = listOf(
            AppUpdateFetchResponse.HttpSuccess(""),
            AppUpdateFetchResponse.HttpSuccess("{not-valid-json"),
            AppUpdateFetchResponse.HttpSuccess("""{"message": "Not Found"}"""),
            AppUpdateFetchResponse.HttpSuccess("""{"tag_name": "v3.9.0", "draft": true}"""),
            AppUpdateFetchResponse.HttpSuccess("""{"tag_name": "nightly-build", "draft": false}"""),
            AppUpdateFetchResponse.HttpError(404, "Not Found"),
            AppUpdateFetchResponse.HttpError(403, "Rate limit exceeded"),
            AppUpdateFetchResponse.HttpError(500, "Server error"),
            AppUpdateFetchResponse.NetworkFailure(SocketTimeoutException("timeout")),
            AppUpdateFetchResponse.NetworkFailure(UnknownHostException("offline host")),
        )

        for (failure in failureCases) {
            val result = GitHubReleaseParser.parseLatestRelease("3.0.2", failure)
            assertTrue("Expected UnableToCheck for $failure, got $result", result is AppUpdateCheckState.UnableToCheck)
        }
    }

    @Test
    fun controller_handlesOfflineRetryCoalescedRequestsAndCancellationCleanly() = runTest {
        var online = false
        val fetchCount = AtomicInteger(0)
        var nextBody = """{"tag_name": "v3.0.5", "draft": false}"""

        val controller = AppUpdateCheckController(
            installedVersionRaw = "3.0.2",
            isOnline = { online },
            fetchLatestRelease = {
                fetchCount.incrementAndGet()
                AppUpdateFetchResponse.HttpSuccess(nextBody)
            },
            ioDispatcher = Dispatchers.Unconfined,
        )

        // 1. Offline never triggers network and accurately reports Offline
        val offlineResult = controller.checkForUpdates()
        assertTrue(offlineResult is AppUpdateCheckState.Offline)
        assertEquals(0, fetchCount.get())

        // 2. Retry when online coalesces simultaneous calls into single flight
        online = true
        val gate = CompletableDeferred<Unit>()
        val gatedFetchCount = AtomicInteger(0)
        val gatedController = AppUpdateCheckController(
            installedVersionRaw = "3.0.2",
            isOnline = { true },
            fetchLatestRelease = {
                gatedFetchCount.incrementAndGet()
                gate.await()
                AppUpdateFetchResponse.HttpSuccess("""{"tag_name": "v3.2.0", "draft": false}""")
            },
            ioDispatcher = Dispatchers.Unconfined,
        )

        val d1 = async { gatedController.checkForUpdates() }
        val d2 = async { gatedController.checkForUpdates() }
        runCurrent()
        gate.complete(Unit)
        val results = awaitAll(d1, d2)
        assertEquals(1, gatedFetchCount.get())
        assertTrue(results.all { it is AppUpdateCheckState.UpdateAvailable && it.availableVersion == "3.2.0" })

        // 3. Coroutine cancellation resets Checking safely without poisoning state
        val cancelGate = CompletableDeferred<Unit>()
        val cancelController = AppUpdateCheckController(
            installedVersionRaw = "3.0.2",
            isOnline = { true },
            fetchLatestRelease = {
                cancelGate.await()
                AppUpdateFetchResponse.HttpSuccess(nextBody)
            },
            ioDispatcher = Dispatchers.Unconfined,
        )
        val cancelJob = launch {
            try {
                cancelController.checkForUpdates()
            } catch (_: CancellationException) {
            }
        }
        runCurrent()
        assertTrue(cancelController.state.value is AppUpdateCheckState.Checking)
        cancelJob.cancel()
        cancelJob.join()
        assertTrue(cancelController.state.value is AppUpdateCheckState.Idle)

        // 4. Subsequent check transitions offline controller to UpdateAvailable cleanly
        val onlineResult = controller.checkForUpdates()
        assertTrue(onlineResult is AppUpdateCheckState.UpdateAvailable)
        assertEquals(1, fetchCount.get())
    }
}
