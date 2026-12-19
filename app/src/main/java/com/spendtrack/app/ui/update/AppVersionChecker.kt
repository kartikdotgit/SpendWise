package com.spendtrack.app.ui.update

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object AppVersionCheckerConfig {
    const val TRUSTED_REPO_OWNER = "kartikdotgit"
    const val TRUSTED_REPO_NAME = "SpendWise"
    const val TRUSTED_REPO_WEB_URL = "https://github.com/$TRUSTED_REPO_OWNER/$TRUSTED_REPO_NAME"
    const val TRUSTED_README_URL = "$TRUSTED_REPO_WEB_URL#readme"
    const val TRUSTED_RELEASES_PAGE_URL = "$TRUSTED_REPO_WEB_URL/releases/latest"
    const val TRUSTED_ISSUES_NEW_URL = "$TRUSTED_REPO_WEB_URL/issues/new"
    const val TRUSTED_LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/$TRUSTED_REPO_OWNER/$TRUSTED_REPO_NAME/releases/latest"
    internal const val MAX_RESPONSE_BYTES = 256 * 1024
    internal const val CONNECT_TIMEOUT_MS = 8_000
    internal const val READ_TIMEOUT_MS = 8_000
}

/**
 * Semantic version model supporting tags like `v3.0.2` and `v3.0.2-beta.1`.
 */
data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null,
) : Comparable<SemanticVersion> {

    val normalizedString: String
        get() = buildString {
            append("$major.$minor.$patch")
            if (!preRelease.isNullOrBlank()) {
                append('-')
                append(preRelease)
            }
        }

    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)

        val thisPre = preRelease?.takeIf { it.isNotBlank() }
        val otherPre = other.preRelease?.takeIf { it.isNotBlank() }
        if (thisPre == null && otherPre == null) return 0
        if (thisPre == null) return 1
        if (otherPre == null) return -1

        val aParts = thisPre.split('.')
        val bParts = otherPre.split('.')
        val count = maxOf(aParts.size, bParts.size)
        for (i in 0 until count) {
            val a = aParts.getOrNull(i) ?: return -1
            val b = bParts.getOrNull(i) ?: return 1
            val aNum = a.toLongOrNull()
            val bNum = b.toLongOrNull()
            val cmp = when {
                aNum != null && bNum != null -> aNum.compareTo(bNum)
                aNum != null -> -1
                bNum != null -> 1
                else -> a.compareTo(b)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    companion object {
        private val SEMVER_REGEX =
            Regex("""^[vV]?(\d+)\.(\d+)(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?$""")

        fun parse(raw: String?): SemanticVersion? {
            val trimmed = raw?.trim().orEmpty()
            val match = SEMVER_REGEX.matchEntire(trimmed) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patchRaw = match.groupValues[3]
            val patch = if (patchRaw.isEmpty()) 0 else (patchRaw.toIntOrNull() ?: return null)
            val preRelease = match.groupValues[4].takeIf { it.isNotBlank() }
            return SemanticVersion(major = major, minor = minor, patch = patch, preRelease = preRelease)
        }
    }
}

sealed interface AppUpdateCheckState {
    val installedVersion: String

    data class Idle(override val installedVersion: String) : AppUpdateCheckState

    data class Checking(override val installedVersion: String) : AppUpdateCheckState

    data class UpToDate(
        override val installedVersion: String,
        val latestVersion: String,
        val releaseUrl: String,
    ) : AppUpdateCheckState

    data class UpdateAvailable(
        override val installedVersion: String,
        val availableVersion: String,
        val releaseUrl: String,
        val releaseName: String? = null,
    ) : AppUpdateCheckState

    data class Offline(
        override val installedVersion: String,
        val message: String = "No internet connection. Connect to check for updates.",
    ) : AppUpdateCheckState

    data class UnableToCheck(
        override val installedVersion: String,
        val message: String,
    ) : AppUpdateCheckState
}

sealed interface AppUpdateFetchResponse {
    data class HttpSuccess(val body: String) : AppUpdateFetchResponse
    data class HttpError(val code: Int, val message: String = "") : AppUpdateFetchResponse
    data class NetworkFailure(val cause: Throwable) : AppUpdateFetchResponse
}

internal data class ParsedGitHubRelease(
    val version: SemanticVersion,
    val releaseUrl: String,
    val releaseName: String?,
)

internal object GitHubReleaseParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseLatestRelease(
        installedVersionRaw: String,
        response: AppUpdateFetchResponse,
    ): AppUpdateCheckState {
        val installed = SemanticVersion.parse(installedVersionRaw)
            ?: return AppUpdateCheckState.UnableToCheck(
                installedVersion = installedVersionRaw.ifBlank { "unknown" },
                message = "Unable to check: installed version format is invalid.",
            )

        return when (response) {
            is AppUpdateFetchResponse.HttpError -> {
                val detail = when (response.code) {
                    404 -> "Release metadata not found on GitHub (HTTP 404)."
                    403, 429 -> "GitHub release check temporarily rate-limited (HTTP ${response.code})."
                    else -> "GitHub returned HTTP ${response.code}."
                }
                AppUpdateCheckState.UnableToCheck(
                    installedVersion = installed.normalizedString,
                    message = detail,
                )
            }
            is AppUpdateFetchResponse.NetworkFailure -> {
                if (response.cause is SocketTimeoutException) {
                    AppUpdateCheckState.UnableToCheck(
                        installedVersion = installed.normalizedString,
                        message = "Connection timed out while contacting GitHub.",
                    )
                } else {
                    AppUpdateCheckState.UnableToCheck(
                        installedVersion = installed.normalizedString,
                        message = "Network error while checking for updates. Please try again.",
                    )
                }
            }
            is AppUpdateFetchResponse.HttpSuccess -> {
                val parsed = parseJsonRelease(response.body)
                if (parsed == null) {
                    AppUpdateCheckState.UnableToCheck(
                        installedVersion = installed.normalizedString,
                        message = "Received an unreadable release response from GitHub.",
                    )
                } else if (parsed.version > installed) {
                    AppUpdateCheckState.UpdateAvailable(
                        installedVersion = installed.normalizedString,
                        availableVersion = parsed.version.normalizedString,
                        releaseUrl = parsed.releaseUrl,
                        releaseName = parsed.releaseName,
                    )
                } else {
                    AppUpdateCheckState.UpToDate(
                        installedVersion = installed.normalizedString,
                        latestVersion = parsed.version.normalizedString,
                        releaseUrl = parsed.releaseUrl,
                    )
                }
            }
        }
    }

    internal fun parseJsonRelease(rawBody: String): ParsedGitHubRelease? {
        if (rawBody.isBlank() || rawBody.length > AppVersionCheckerConfig.MAX_RESPONSE_BYTES) {
            return null
        }
        val obj: JsonObject = runCatching {
            json.parseToJsonElement(rawBody).jsonObject
        }.getOrNull() ?: return null

        val isDraft = obj["draft"]?.jsonPrimitive?.booleanOrNull == true
        if (isDraft) return null

        val tagName = obj["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val parsedVersion = SemanticVersion.parse(tagName) ?: return null

        val rawHtmlUrl = obj["html_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val safeUrl = if (rawHtmlUrl.startsWith("${AppVersionCheckerConfig.TRUSTED_REPO_WEB_URL}/releases/")) {
            rawHtmlUrl
        } else {
            AppVersionCheckerConfig.TRUSTED_RELEASES_PAGE_URL
        }

        val releaseName = obj["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        return ParsedGitHubRelease(
            version = parsedVersion,
            releaseUrl = safeUrl,
            releaseName = releaseName,
        )
    }
}

/**
 * Single-flight, lifecycle-safe on-demand release checker against `kartikdotgit/SpendWise`.
 * Never initiates automatic APK downloads/installs or background polling.
 */
class AppUpdateCheckController(
    installedVersionRaw: String,
    private val isOnline: () -> Boolean,
    private val fetchLatestRelease: suspend () -> AppUpdateFetchResponse,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val normalizedInstalled =
        SemanticVersion.parse(installedVersionRaw)?.normalizedString
            ?: installedVersionRaw.trim().ifBlank { "unknown" }

    private val lock = Any()
    private var inFlightCheck: CompletableDeferred<AppUpdateCheckState>? = null
    private val _state = MutableStateFlow<AppUpdateCheckState>(
        AppUpdateCheckState.Idle(normalizedInstalled),
    )
    val state: StateFlow<AppUpdateCheckState> = _state.asStateFlow()

    suspend fun checkForUpdates(): AppUpdateCheckState {
        val existing: CompletableDeferred<AppUpdateCheckState>?
        val ownedDeferred: CompletableDeferred<AppUpdateCheckState>?
        val previousNonChecking: AppUpdateCheckState
        synchronized(lock) {
            val active = inFlightCheck
            if (active != null && !active.isCompleted) {
                existing = active
                ownedDeferred = null
                previousNonChecking = _state.value
            } else {
                val created = CompletableDeferred<AppUpdateCheckState>()
                inFlightCheck = created
                existing = null
                ownedDeferred = created
                val current = _state.value
                previousNonChecking = if (current is AppUpdateCheckState.Checking) {
                    AppUpdateCheckState.Idle(normalizedInstalled)
                } else {
                    current
                }
            }
        }

        if (existing != null) {
            return existing.await()
        }

        val deferred = ownedDeferred!!
        try {
            if (!isOnline()) {
                val offlineState = AppUpdateCheckState.Offline(normalizedInstalled)
                _state.value = offlineState
                deferred.complete(offlineState)
                return offlineState
            }

            _state.value = AppUpdateCheckState.Checking(normalizedInstalled)
            val response = withContext(ioDispatcher) {
                fetchLatestRelease()
            }
            val nextState = when {
                response is AppUpdateFetchResponse.NetworkFailure &&
                    (
                        !isOnline() ||
                            response.cause is UnknownHostException ||
                            response.cause is ConnectException
                        ) -> {
                    if (!isOnline()) {
                        AppUpdateCheckState.Offline(normalizedInstalled)
                    } else {
                        AppUpdateCheckState.UnableToCheck(
                            installedVersion = normalizedInstalled,
                            message = "Unable to reach GitHub Releases. Please retry in a moment.",
                        )
                    }
                }
                else -> GitHubReleaseParser.parseLatestRelease(normalizedInstalled, response)
            }
            _state.value = nextState
            deferred.complete(nextState)
            return nextState
        } catch (ce: CancellationException) {
            if (_state.value is AppUpdateCheckState.Checking) {
                _state.value = previousNonChecking
            }
            deferred.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            val fallbackState = if (!isOnline()) {
                AppUpdateCheckState.Offline(normalizedInstalled)
            } else {
                AppUpdateCheckState.UnableToCheck(
                    installedVersion = normalizedInstalled,
                    message = "Unable to check for updates right now.",
                )
            }
            _state.value = fallbackState
            deferred.complete(fallbackState)
            return fallbackState
        } finally {
            synchronized(lock) {
                if (inFlightCheck === deferred) {
                    inFlightCheck = null
                }
            }
        }
    }

    companion object {
        fun createDefault(context: Context, installedVersionRaw: String): AppUpdateCheckController {
            val appContext = context.applicationContext
            return AppUpdateCheckController(
                installedVersionRaw = installedVersionRaw,
                isOnline = { hasNetworkConnectivity(appContext) },
                fetchLatestRelease = { fetchLatestReleaseOverHttps() },
            )
        }

        fun hasNetworkConnectivity(context: Context): Boolean {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }

        private fun fetchLatestReleaseOverHttps(
            endpointUrl: String = AppVersionCheckerConfig.TRUSTED_LATEST_RELEASE_API_URL,
        ): AppUpdateFetchResponse {
            var connection: HttpURLConnection? = null
            return try {
                val url = URL(endpointUrl)
                connection = (url.openConnection() as? HttpURLConnection)
                    ?: return AppUpdateFetchResponse.NetworkFailure(IOException("Unsupported URL connection"))
                connection.requestMethod = "GET"
                connection.connectTimeout = AppVersionCheckerConfig.CONNECT_TIMEOUT_MS
                connection.readTimeout = AppVersionCheckerConfig.READ_TIMEOUT_MS
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                connection.setRequestProperty("User-Agent", "SpendWise-Android")

                val code = connection.responseCode
                if (code in 200..299) {
                    val body = readBoundedUtf8(connection.inputStream)
                    if (body == null) {
                        AppUpdateFetchResponse.NetworkFailure(IOException("Response exceeded safe size limit"))
                    } else {
                        AppUpdateFetchResponse.HttpSuccess(body)
                    }
                } else {
                    AppUpdateFetchResponse.HttpError(code = code, message = connection.responseMessage.orEmpty())
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                AppUpdateFetchResponse.NetworkFailure(t)
            } finally {
                connection?.disconnect()
            }
        }

        internal fun readBoundedUtf8(input: InputStream?): String? {
            if (input == null) return ""
            input.use { stream ->
                val buffer = ByteArray(4096)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = stream.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > AppVersionCheckerConfig.MAX_RESPONSE_BYTES) {
                        return null
                    }
                    out.write(buffer, 0, read)
                }
                return out.toString(Charsets.UTF_8.name())
            }
        }
    }
}
