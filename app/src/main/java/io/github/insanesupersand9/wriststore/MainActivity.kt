package io.github.insanesupersand9.wriststore

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.content.IntentCompat

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WearApp(vm = vm, onOpenInstallSettings = ::openInstallSettings)
        }
        // Status can also arrive as a fresh launch (if the activity was not on top).
        if (savedInstanceState == null) handleInstallStatus(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleInstallStatus(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.refreshInstalled()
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

    private fun openInstallSettings() {
        val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
        try {
            startActivity(i)
        } catch (e: ActivityNotFoundException) {
            vm.showAdbHint()
        }
    }
}
