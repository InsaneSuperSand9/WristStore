package io.github.insanesupersand9.wriststore

import android.app.Application
import android.content.Context
import android.content.pm.PackageInstaller
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class UiState(
    val apps: List<IndexApp> = emptyList(),
    /** packageName -> what's installed (only installed apps are in the map) */
    val installed: Map<String, Installed> = emptyMap(),
    val canInstall: Boolean = true,
    val loadingIndex: Boolean = false,
    val busy: Boolean = false,
    val progress: Float? = null,
    val status: String = "",
    /** The app the status line is about (shown on its detail screen), or null for general messages. */
    val statusPackage: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(UiState(status = app.getString(R.string.status_loading)))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val ctx: Context get() = getApplication<Application>()

    /** App currently being installed; install results are reported for it. */
    private var currentPackage: String? = null

    init {
        refreshIndex()
    }

    /** Loads the cached list right away, then downloads a fresh one. */
    fun refreshIndex() {
        if (_state.value.loadingIndex) return
        _state.update { it.copy(loadingIndex = true) }

        viewModelScope.launch {
            if (_state.value.apps.isEmpty()) {
                val cached = withContext(Dispatchers.IO) { WearIndex.cached(ctx) }
                if (cached != null) {
                    _state.update { it.copy(apps = cached) }
                    refreshInstalled()
                }
            }
            try {
                val apps = withContext(Dispatchers.IO) { WearIndex.fetch(ctx) }
                _state.update {
                    it.copy(
                        apps = apps,
                        loadingIndex = false,
                        status = if (it.busy) it.status else ctx.resources.getQuantityString(R.plurals.status_app_count, apps.size, apps.size),
                        statusPackage = if (it.busy) it.statusPackage else null,
                    )
                }
                refreshInstalled()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = e.message ?: e.javaClass.simpleName
                _state.update {
                    it.copy(
                        loadingIndex = false,
                        status = when {
                            it.busy -> it.status
                            it.apps.isEmpty() -> ctx.getString(R.string.status_no_list, reason)
                            else -> ctx.getString(R.string.status_offline, reason)
                        },
                        statusPackage = if (it.busy) it.statusPackage else null,
                    )
                }
            }
        }
    }

    fun refreshInstalled() {
        val pm = ctx.packageManager
        val apps = _state.value.apps
        val installed = buildMap<String, Installed> {
            for (a in apps) {
                pm.packageInfoOrNull(a.packageName)?.let { info ->
                    put(a.packageName, Installed(info.versionName ?: info.longVersionCode.toString(), info.longVersionCode))
                }
            }
        }
        _state.update { it.copy(installed = installed, canInstall = pm.canRequestPackageInstalls()) }
    }

    fun showAdbHint() {
        _state.update {
            it.copy(
                status = ctx.getString(R.string.status_adb_hint, ctx.packageName),
                statusPackage = null,
            )
        }
    }

    /** A message about one app, e.g. from Open / Uninstall in MainActivity. */
    fun showMessage(text: String, packageName: String?) {
        _state.update { it.copy(status = text, statusPackage = packageName) }
    }

    fun install(app: IndexApp) {
        if (_state.value.busy) return
        val pkg = app.packageName

        val version = app.bestVersion()
        if (version == null) {
            showMessage(ctx.getString(R.string.status_no_compatible, app.name), pkg)
            return
        }
        val installedCode = _state.value.installed[pkg]?.versionCode
        if (installedCode != null && installedCode >= version.versionCode) {
            showMessage(ctx.getString(R.string.status_up_to_date, app.name, version.versionName), pkg)
            return
        }
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            _state.update { it.copy(canInstall = false) }
            showMessage(ctx.getString(R.string.status_allow_first), pkg)
            return
        }

        currentPackage = pkg
        _state.update { it.copy(busy = true, progress = null, status = ctx.getString(R.string.status_wifi), statusPackage = pkg) }

        viewModelScope.launch {
            val lease = WifiLease(ctx)
            var apk: File? = null
            try {
                val network = lease.acquire(timeoutMs = 8_000)
                val downloading = if (network != null) R.string.status_downloading_wifi else R.string.status_downloading
                setStatus(ctx.getString(downloading, app.name, version.versionName))

                val dir = File(ctx.cacheDir, "apk").apply { mkdirs() }
                val file = File(dir, "${app.packageName}_${version.versionCode}.apk")
                apk = file
                withContext(Dispatchers.IO) {
                    Http.download(version.apkUrl, file, network, version.sha256) { p ->
                        _state.update { it.copy(progress = p) }
                    }
                }
                lease.release()

                setStatus(ctx.getString(R.string.status_verifying))
                val info = ctx.packageManager.archiveInfoOrNull(file)
                    ?: error("Not a valid APK file")
                check(info.packageName == app.packageName) { "Wrong package in APK: ${info.packageName}" }
                check(info.longVersionCode == version.versionCode) { "Wrong version in APK: ${info.longVersionCode}" }

                setStatus(
                    ctx.getString(
                        if (pkg == ctx.packageName) R.string.status_self_restart else R.string.status_installing,
                    ),
                )
                withContext(Dispatchers.IO) { Installer.install(ctx, file, app.packageName) }
                // The final result arrives in onInstallStatus(). Don't block the UI meanwhile:
                // if the user swipes the confirm screen away, Android sometimes sends nothing.
                finish(ctx.getString(R.string.status_confirm))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                finish(ctx.getString(R.string.status_error, e.message ?: e.javaClass.simpleName))
            } finally {
                lease.release()
                apk?.delete()
            }
        }
    }

    fun onInstallStatus(status: Int, message: String?) {
        val msg = message ?: ""
        val text = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> ctx.getString(R.string.status_confirm)
            PackageInstaller.STATUS_SUCCESS -> ctx.getString(R.string.install_success)
            PackageInstaller.STATUS_FAILURE_ABORTED -> ctx.getString(R.string.install_aborted)
            PackageInstaller.STATUS_FAILURE_BLOCKED -> ctx.getString(R.string.install_blocked, msg)
            PackageInstaller.STATUS_FAILURE_CONFLICT -> ctx.getString(R.string.install_conflict, msg)
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> ctx.getString(R.string.install_incompatible, msg)
            PackageInstaller.STATUS_FAILURE_INVALID -> ctx.getString(R.string.install_invalid, msg)
            PackageInstaller.STATUS_FAILURE_STORAGE -> ctx.getString(R.string.install_storage, msg)
            else -> ctx.getString(R.string.install_failed, status, msg)
        }
        _state.update { it.copy(busy = false, progress = null, status = text.trim(), statusPackage = currentPackage) }
        if (status == PackageInstaller.STATUS_SUCCESS) refreshInstalled()
    }

    private fun setStatus(text: String) {
        _state.update { it.copy(status = text, progress = null, statusPackage = currentPackage) }
    }

    private fun finish(text: String) {
        _state.update { it.copy(busy = false, progress = null, status = text, statusPackage = currentPackage) }
    }
}
