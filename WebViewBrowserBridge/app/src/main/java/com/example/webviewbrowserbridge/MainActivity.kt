package com.example.webviewbrowserbridge

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.webviewbrowserbridge.data.AppConfig
import com.example.webviewbrowserbridge.data.AppPreferences
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText

/**
 * Home screen after login. Opens WebViews with URLs built from cached config + profile.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "WebViewBridge"
    }

    private lateinit var prefs: AppPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = AppPreferences(this)
        val initialConfig = prefs.getConfig()
        val session = prefs.getSession()

        if (initialConfig == null) {
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
            return
        }
        if (session == null) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        setContentView(R.layout.activity_main)
        applySystemBarInsets()

        val profile = session.profile
        var config: AppConfig = initialConfig

        findViewById<TextView>(R.id.txtWelcome).text =
            getString(R.string.home_welcome, profile.displayName)

        val txtDomainInfo = findViewById<TextView>(R.id.txtDomainInfo)
        val inputFolder = findViewById<TextInputEditText>(R.id.inputFolder)
        val localModeRow = findViewById<View>(R.id.localModeRow)
        val switchLocal = findViewById<SwitchMaterial>(R.id.switchLocal)
        val localEnabled = AppDestinations.isLocalHostEnabled

        inputFolder.setText(config.folder)

        fun refreshHostLabel() {
            txtDomainInfo.text = if (localEnabled && switchLocal.isChecked) {
                getString(R.string.home_local_info)
            } else {
                config.environmentUrl
            }
        }

        fun currentFolder(): String =
            inputFolder.text?.toString()?.trim().orEmpty()

        fun persistFolder(): Boolean {
            val folder = currentFolder()
            if (folder.isBlank()) {
                Toast.makeText(this, R.string.home_folder_required, Toast.LENGTH_SHORT).show()
                inputFolder.setText(config.folder)
                return false
            }
            if (folder == config.folder) return true
            prefs.saveConfig(subdomain = config.subdomain, folder = folder)
            config = prefs.getConfig() ?: config.copy(folder = folder)
            refreshHostLabel()
            Log.d(TAG, "Home folder updated: ${config.folder}")
            return true
        }

        inputFolder.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) persistFolder()
        }

        if (localEnabled) {
            localModeRow.visibility = View.VISIBLE
            switchLocal.isChecked = prefs.isLocalMode()
            switchLocal.setOnCheckedChangeListener { _, checked ->
                prefs.setLocalMode(checked)
                refreshHostLabel()
            }
        } else {
            localModeRow.visibility = View.GONE
            switchLocal.isChecked = false
        }

        refreshHostLabel()

        fun openDestination(buildUrl: (AppConfig) -> String, showClose: Boolean, label: String) {
            if (!persistFolder()) return
            val url = buildUrl(config)
            Log.d(TAG, "$label URL: $url")
            openWebView(url, showCloseButton = showClose)
        }

        findViewById<Button>(R.id.btnVisitDoctor).setOnClickListener {
            openDestination(
                { AppDestinations.visitDoctorUrl(it, profile, switchLocal.isChecked) },
                showClose = true,
                label = "Visit Doctor",
            )
        }

        findViewById<Button>(R.id.btnScheduleVisit).setOnClickListener {
            openDestination(
                { AppDestinations.scheduleVisitUrl(it, profile, switchLocal.isChecked) },
                showClose = true,
                label = "Schedule Visit",
            )
        }

        findViewById<Button>(R.id.btnSchedulesList).setOnClickListener {
            openDestination(
                { AppDestinations.schedulesListUrl(it, profile, switchLocal.isChecked) },
                showClose = false,
                label = "Schedules List",
            )
        }

        findViewById<Button>(R.id.btnManageProfiles).setOnClickListener {
            openDestination(
                { AppDestinations.manageProfilesUrl(it, profile, switchLocal.isChecked) },
                showClose = false,
                label = "Manage Profiles",
            )
        }

        findViewById<Button>(R.id.btnTeleconsultHistory).setOnClickListener {
            openDestination(
                { AppDestinations.teleconsultationHistoryUrl(it, profile, switchLocal.isChecked) },
                showClose = false,
                label = "Teleconsult History",
            )
        }

        findViewById<Button>(R.id.btnLogout).setOnClickListener {
            persistFolder()
            prefs.clearSession()
            startActivity(
                Intent(this, LoginActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
            )
            finish()
        }
    }

    private fun openWebView(url: String, showCloseButton: Boolean) {
        startActivity(WebViewActivity.createIntent(this, url, showCloseButton))
    }

    private fun applySystemBarInsets() {
        val root = findViewById<View>(R.id.root)
        val baseLeft = root.paddingLeft
        val baseTop = root.paddingTop
        val baseRight = root.paddingRight
        val baseBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                baseLeft + bars.left,
                baseTop + bars.top,
                baseRight + bars.right,
                baseBottom + bars.bottom
            )
            insets
        }
    }
}
