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
    val status: String = "Ładuję listę…",
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val ctx: Context get() = getApplication<Application>()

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
                        status = if (it.busy) it.status else "${apps.size} apek na Wear OS",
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
                            it.apps.isEmpty() -> "Brak listy: $reason"
                            else -> "Lista offline ($reason)"
                        },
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
                status = "Brak tego ekranu na zegarku. Z komputera:\n" +
                    "adb shell appops set ${ctx.packageName} REQUEST_INSTALL_PACKAGES allow",
            )
        }
    }

    fun install(app: IndexApp) {
        if (_state.value.busy) return

        val version = app.bestVersion()
        if (version == null) {
            _state.update { it.copy(status = "${app.name}: brak wersji na ten zegarek") }
            return
        }
        val installedCode = _state.value.installed[app.packageName]?.versionCode
        if (installedCode != null && installedCode >= version.versionCode) {
            _state.update { it.copy(status = "${app.name}: masz najnowszą (${version.versionName})") }
            return
        }
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            _state.update { it.copy(canInstall = false, status = "Najpierw zezwól na instalację") }
            return
        }

        _state.update { it.copy(busy = true, progress = null, status = "Szukam Wi-Fi…") }

        viewModelScope.launch {
            val lease = WifiLease(ctx)
            var apk: File? = null
            try {
                val network = lease.acquire(timeoutMs = 8_000)
                val via = if (network != null) " (Wi-Fi)" else ""
                setStatus("Pobieram ${app.name} ${version.versionName}$via…")

                val dir = File(ctx.cacheDir, "apk").apply { mkdirs() }
                val file = File(dir, "${app.packageName}_${version.versionCode}.apk")
                apk = file
                withContext(Dispatchers.IO) {
                    Http.download(version.apkUrl, file, network, version.sha256) { p ->
                        _state.update { it.copy(progress = p) }
                    }
                }
                lease.release()

                setStatus("Sprawdzam APK…")
                val info = ctx.packageManager.archiveInfoOrNull(file)
                    ?: error("Plik nie jest poprawnym APK")
                check(info.packageName == app.packageName) { "Inny pakiet w APK: ${info.packageName}" }
                check(info.longVersionCode == version.versionCode) { "Inna wersja w APK: ${info.longVersionCode}" }

                setStatus("Instaluję…")
                withContext(Dispatchers.IO) { Installer.install(ctx, file, app.packageName) }
                // The final result arrives in onInstallStatus(). Don't block the UI meanwhile:
                // if the user swipes the confirm screen away, Android sometimes sends nothing.
                finish("Potwierdź instalację…")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                finish("Błąd: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                lease.release()
                apk?.delete()
            }
        }
    }

    fun onInstallStatus(status: Int, message: String?) {
        val msg = message ?: ""
        val text = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> "Potwierdź instalację na zegarku"
            PackageInstaller.STATUS_SUCCESS -> "Zainstalowano ✔"
            PackageInstaller.STATUS_FAILURE_ABORTED -> "Anulowano"
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "Zablokowane przez system. $msg"
            PackageInstaller.STATUS_FAILURE_CONFLICT -> "Konflikt (inny podpis? odinstaluj starą). $msg"
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "Niekompatybilna z zegarkiem. $msg"
            PackageInstaller.STATUS_FAILURE_INVALID -> "Uszkodzony APK. $msg"
            PackageInstaller.STATUS_FAILURE_STORAGE -> "Brak miejsca. $msg"
            else -> "Błąd instalacji ($status). $msg"
        }
        _state.update { it.copy(busy = false, progress = null, status = text.trim()) }
        if (status == PackageInstaller.STATUS_SUCCESS) refreshInstalled()
    }

    private fun setStatus(text: String) {
        _state.update { it.copy(status = text, progress = null) }
    }

    private fun finish(text: String) {
        _state.update { it.copy(busy = false, progress = null, status = text) }
    }
}
