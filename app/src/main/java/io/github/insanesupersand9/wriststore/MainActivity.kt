package io.github.insanesupersand9.wriststore

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.IntentCompat

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WearApp(
                vm = vm,
                actions = AppActions(
                    openInstallSettings = ::openInstallSettings,
                    openApp = ::openApp,
                    uninstall = ::uninstallApp,
                ),
            )
        }
        // Status can also arrive as a fresh launch (if the activity was not on top).
        if (savedInstanceState == null) handleInstallStatus(intent)

        UpdateCheckWorker.schedule(this)
        askForNotificationsOnce()
    }

    /** Android 13+ needs permission for the daily "updates available" notification. Asked only once. */
    private fun askForNotificationsOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (UpdateNotifier.canNotify(this)) return
        val prefs = getSharedPreferences("main", MODE_PRIVATE)
        if (prefs.getBoolean("asked_notifications", false)) return
        prefs.edit().putBoolean("asked_notifications", true).apply()
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleInstallStatus(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.refreshInstalled()
        UpdateNotifier.dismiss(this)
    }

    private fun handleInstallStatus(intent: Intent) {
        if (intent.action != Installer.ACTION_INSTALL_STATUS) return

        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // System wants the user to confirm: show its install screen.
            val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
            if (confirm == null) {
                vm.onInstallStatus(PackageInstaller.STATUS_FAILURE, getString(R.string.install_no_confirm_screen))
                return
            }
            try {
                startActivity(confirm)
                vm.onInstallStatus(status, message)
            } catch (e: ActivityNotFoundException) {
                vm.onInstallStatus(PackageInstaller.STATUS_FAILURE, getString(R.string.install_no_installer))
            }
            return
        }

        vm.onInstallStatus(status, message)
    }

    private fun openApp(pkg: String) {
        val launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch == null) {
            vm.showMessage(getString(R.string.status_cannot_open, pkg), pkg)
            return
        }
        try {
            startActivity(launch)
        } catch (e: ActivityNotFoundException) {
            vm.showMessage(getString(R.string.status_cannot_open, pkg), pkg)
        }
    }

    /** System uninstall screen; the list refreshes in onResume when we come back. */
    private fun uninstallApp(pkg: String) {
        // Clear an old "Installed ✔" for this app; the system shows its own "Uninstalled" message.
        vm.showMessage("", pkg)
        try {
            startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")))
        } catch (e: ActivityNotFoundException) {
            vm.showMessage(getString(R.string.status_no_uninstaller, pkg), pkg)
        }
    }

    private fun openInstallSettings() {
        val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
        try {
            startActivity(i)
        } catch (e: ActivityNotFoundException) {
            vm.showAdbHint()
        }
    }
}
