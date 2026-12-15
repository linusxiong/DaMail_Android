package app.damail.android.feature.settings.update

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Which step went wrong. */
enum class UpdateStep { Check, Download, Verify, Install }

sealed interface UpdateState {
    /** Nothing newer known. [checkedAt] is the last successful check (epoch ms), null if there has been none. */
    data class Idle(val checkedAt: Long?) : UpdateState

    data object Checking : UpdateState

    data class Available(val release: AppRelease) : UpdateState

    /** [progress] is 0..1. */
    data class Downloading(val release: AppRelease, val progress: Float) : UpdateState

    /** Handed to the system installer; waiting for the user to confirm (the app is replaced when they do). */
    data class Installing(val release: AppRelease) : UpdateState

    data class Failed(val step: UpdateStep, val release: AppRelease?) : UpdateState
}

/** The newer release this state is about, if any. */
val UpdateState.release: AppRelease?
    get() =
        when (this) {
            is UpdateState.Available -> release
            is UpdateState.Downloading -> release
            is UpdateState.Installing -> release
            is UpdateState.Failed -> release
            is UpdateState.Idle, UpdateState.Checking -> null
        }

/**
 * In-app updates (ADR 0027): reads the self-hosted F-Droid repository's index, downloads the APK there, checks it and
 * hands it to the system installer. Lives in the app scope, so leaving the page does not stop a download.
 *
 * Only builds signed with the release key update themselves ([enabled]); official F-Droid builds (F-Droid's key),
 * debug builds and forks never offer it. Automatic checks run at most once a day while the app is in front; by default
 * only when no other app (an F-Droid client, Obtainium) installed this one, since that app already handles updates.
 */
class AppUpdater(
    private val config: UpdateConfig,
    private val platform: UpdatePlatform,
    private val source: ReleaseSource,
    private val downloader: ApkDownloader,
    private val prefs: UpdatePrefs,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    /** Runs once per start with the installed version code: drops downloads that are no longer needed. */
    private val cleanDownloads: (Long) -> Unit = {},
) {
    val enabled: Boolean by lazy { config.configured && platform.signedWith(config.signerSha256) }

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle(null))
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** A release found by an automatic check that the user has not answered yet (the "new version" dialog). */
    private val _prompt = MutableStateFlow<AppRelease?>(null)
    val prompt: StateFlow<AppRelease?> = _prompt.asStateFlow()

    private val updatedByOtherApp by lazy { platform.installedByUpdaterApp() }

    /** The switch: the user's choice, or on unless another app keeps this one updated. */
    val autoCheck: Flow<Boolean> = prefs.autoCheck.map { it ?: !updatedByOtherApp }

    private var job: Job? = null
    private var lastAutoAttempt: Long? = null
    private val restored: Job

    init {
        UpdateRuntime.onResult = ::onInstallResult
        restored = scope.launch { restore() }
    }

    fun setAutoCheck(on: Boolean) {
        scope.launch { prefs.setAutoCheck(on) }
    }

    /** "Check for updates" pressed. */
    fun check() {
        if (enabled) launchExclusive { runCheck(auto = false) }
    }

    /** The app came to the front: checks if the switch is on and the last check is a day old. */
    fun checkIfDue() {
        if (!enabled) return
        scope.launch {
            restored.join()
            if (!autoCheck.first()) return@launch
            val t = now()
            val last = prefs.lastCheck()?.first
            if (last != null && t - last in 0 until CHECK_INTERVAL) return@launch
            // Offline or blocked: try again in an hour, not on every return to the app.
            if (lastAutoAttempt?.let { t - it in 0 until RETRY_INTERVAL } == true) return@launch
            lastAutoAttempt = t
            launchExclusive { runCheck(auto = true) }
        }
    }

    /** Downloads, verifies and installs [release] (default: the one the current state is about). */
    fun update(release: AppRelease? = state.value.release) {
        if (!enabled || release == null) return
        _prompt.value = null
        launchExclusive {
            _state.value = UpdateState.Downloading(release, 0f)
            val file: File =
                try {
                    downloader.download(release) { _state.value = UpdateState.Downloading(release, it) }
                } catch (_: UpdateFileException) {
                    _state.value = UpdateState.Failed(UpdateStep.Verify, release)
                    return@launchExclusive
                } catch (_: IOException) {
                    _state.value = UpdateState.Failed(UpdateStep.Download, release)
                    return@launchExclusive
                }
            if (!platform.verify(file, release.versionCode, config.signerSha256)) {
                file.delete()
                _state.value = UpdateState.Failed(UpdateStep.Verify, release)
                return@launchExclusive
            }
            _state.value = UpdateState.Installing(release)
            try {
                platform.install(file)
            } catch (_: IOException) {
                _state.value = UpdateState.Failed(UpdateStep.Install, release)
            }
        }
    }

    /** The dialog was closed without updating: not shown again for this version (the About page still offers it). */
    fun dismissPrompt() {
        val release = _prompt.value ?: return
        _prompt.value = null
        scope.launch { prefs.setDismissed(release.versionCode) }
    }

    internal fun onInstallResult(result: InstallResult) {
        val installing = _state.value as? UpdateState.Installing ?: return
        _state.value =
            when (result) {
                InstallResult.UserAction -> installing
                InstallResult.Success -> UpdateState.Idle(now())
                InstallResult.Aborted -> UpdateState.Available(installing.release)
                InstallResult.Failed -> UpdateState.Failed(UpdateStep.Install, installing.release)
            }
    }

    private suspend fun restore() {
        if (!enabled) return
        val installed = platform.installedVersionCode()
        cleanDownloads(installed)
        val last = prefs.lastCheck()
        val release = last?.second?.takeIf { it.versionCode > installed }
        _state.compareAndSet(UpdateState.Idle(null), if (release != null) UpdateState.Available(release) else UpdateState.Idle(last?.first))
    }

    private suspend fun runCheck(auto: Boolean) {
        restored.join()
        val before = _state.value
        _state.value = UpdateState.Checking
        val release =
            try {
                source.latest()
            } catch (_: IOException) {
                // A failed automatic check stays quiet; a pressed button gets an answer.
                _state.value = if (auto) before else UpdateState.Failed(UpdateStep.Check, before.release)
                return
            }
        val t = now()
        prefs.saveCheck(t, release)
        if (release != null && release.versionCode > platform.installedVersionCode()) {
            _state.value = UpdateState.Available(release)
            if (auto && prefs.dismissed() != release.versionCode) _prompt.value = release
        } else {
            _state.value = UpdateState.Idle(t)
        }
    }

    /** One check or update at a time; a second press while one runs does nothing. */
    private fun launchExclusive(block: suspend () -> Unit) {
        synchronized(this) {
            if (job?.isActive == true) return
            job = scope.launch { block() }
        }
    }

    private companion object {
        val CHECK_INTERVAL = TimeUnit.HOURS.toMillis(24)
        val RETRY_INTERVAL = TimeUnit.HOURS.toMillis(1)
    }
}
