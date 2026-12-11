package com.example.webviewbrowserbridge

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.webviewbrowserbridge.data.AppConfig
import com.example.webviewbrowserbridge.data.AppPreferences
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * Home screen after login (Branch B — visit-doctor-optional-params).
 * Buttons: Visit Doctor + Logout. Optional query: dependent, ignoreLocationCheck.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "WebViewBridge"
    }

    private lateinit var prefs: AppPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = AppPreferences(this)
        val config = prefs.getConfig()
        val session = prefs.getSession()

        if (config == null) {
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

        findViewById<TextView>(R.id.txtWelcome).text =
            getString(R.string.home_welcome, profile.displayName)

        val txtDomainInfo = findViewById<TextView>(R.id.txtDomainInfo)
        val folderModeRow = findViewById<View>(R.id.folderModeRow)
        val switchFolder = findViewById<SwitchMaterial>(R.id.switchFolder)
        val txtFolder1Label = findViewById<TextView>(R.id.txtFolder1Label)
        val txtFolder2Label = findViewById<TextView>(R.id.txtFolder2Label)
        val localModeRow = findViewById<View>(R.id.localModeRow)
        val switchLocal = findViewById<SwitchMaterial>(R.id.switchLocal)
        val localEnabled = AppDestinations.isLocalHostEnabled

        fun activeConfig(): AppConfig =
            config.withActiveFolder(switchFolder.isChecked && config.hasFolder2)

        fun refreshHostLabel() {
            txtDomainInfo.text = if (localEnabled && switchLocal.isChecked) {
                getString(R.string.home_local_info)
            } else {
                activeConfig().environmentUrl
            }
        }

        if (config.hasFolder2) {
            folderModeRow.visibility = View.VISIBLE
            txtFolder1Label.text = config.folder
            txtFolder2Label.text = config.folder2
            switchFolder.isChecked = prefs.isUsingFolder2()
            switchFolder.setOnCheckedChangeListener { _, checked ->
                prefs.setUsingFolder2(checked)
                refreshHostLabel()
            }
        } else {
            folderModeRow.visibility = View.GONE
            switchFolder.isChecked = false
            prefs.setUsingFolder2(false)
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

        val checkDependent = findViewById<MaterialCheckBox>(R.id.checkDependent)
        val checkIgnoreLocation = findViewById<MaterialCheckBox>(R.id.checkIgnoreLocation)
        val checkProtocolName = findViewById<MaterialCheckBox>(R.id.checkProtocolName)
        val layoutProtocolName = findViewById<TextInputLayout>(R.id.layoutProtocolName)
        val inputProtocolName = findViewById<TextInputEditText>(R.id.inputProtocolName)
        val checkMultiClinic = findViewById<MaterialCheckBox>(R.id.checkMultiClinic)
        val layoutMasterClinic = findViewById<TextInputLayout>(R.id.layoutMasterClinic)
        val inputMasterClinic = findViewById<TextInputEditText>(R.id.inputMasterClinic)

        val savedFlags = prefs.getVisitDoctorFlags()
        checkDependent.isChecked = savedFlags.dependent
        checkIgnoreLocation.isChecked = savedFlags.ignoreLocationCheck
        checkProtocolName.isChecked = savedFlags.protocolNameEnabled
        inputProtocolName.setText(savedFlags.protocolName)
        checkMultiClinic.isChecked = savedFlags.multiClinicEnabled
        inputMasterClinic.setText(savedFlags.masterClinic)

        fun hideKeyboardAndClearFocus(target: View) {
            target.clearFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(target.windowToken, 0)
            // Drop focus from any remaining field so IME doesn't stay open over a GONE view.
            findViewById<View>(R.id.root).requestFocus()
        }

        fun syncOptionalInputs() {
            if (!checkProtocolName.isChecked && inputProtocolName.hasFocus()) {
                hideKeyboardAndClearFocus(inputProtocolName)
            }
            if (!checkMultiClinic.isChecked && inputMasterClinic.hasFocus()) {
                hideKeyboardAndClearFocus(inputMasterClinic)
            }
            layoutProtocolName.visibility =
                if (checkProtocolName.isChecked) View.VISIBLE else View.GONE
            layoutMasterClinic.visibility =
                if (checkMultiClinic.isChecked) View.VISIBLE else View.GONE
        }
        syncOptionalInputs()

        fun currentFlags(): VisitDoctorFlags {
            return VisitDoctorFlags(
                dependent = checkDependent.isChecked,
                ignoreLocationCheck = checkIgnoreLocation.isChecked,
                protocolNameEnabled = checkProtocolName.isChecked,
                protocolName = inputProtocolName.text?.toString().orEmpty(),
                multiClinicEnabled = checkMultiClinic.isChecked,
                masterClinic = inputMasterClinic.text?.toString().orEmpty(),
            )
        }

        val persistFlags = { prefs.saveVisitDoctorFlags(currentFlags()) }
        checkDependent.setOnCheckedChangeListener { _, _ -> persistFlags() }
        checkIgnoreLocation.setOnCheckedChangeListener { _, _ -> persistFlags() }
        checkProtocolName.setOnCheckedChangeListener { _, checked ->
            if (!checked) hideKeyboardAndClearFocus(inputProtocolName)
            syncOptionalInputs()
            persistFlags()
        }
        checkMultiClinic.setOnCheckedChangeListener { _, checked ->
            if (!checked) hideKeyboardAndClearFocus(inputMasterClinic)
            syncOptionalInputs()
            persistFlags()
        }
        inputProtocolName.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) persistFlags()
        }
        inputMasterClinic.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) persistFlags()
        }

        val checkShrinkViewport = findViewById<MaterialCheckBox>(R.id.checkShrinkViewport)
        checkShrinkViewport.isChecked = prefs.isShrinkViewportOnKeyboard()
        checkShrinkViewport.setOnCheckedChangeListener { _, checked ->
            prefs.setShrinkViewportOnKeyboard(checked)
        }

        refreshHostLabel()

        findViewById<Button>(R.id.btnVisitDoctor).setOnClickListener {
            val flags = currentFlags()
            prefs.saveVisitDoctorFlags(flags)
            val shrinkViewport = checkShrinkViewport.isChecked
            prefs.setShrinkViewportOnKeyboard(shrinkViewport)
            val url = AppDestinations.visitDoctorUrl(
                activeConfig(),
                profile,
                switchLocal.isChecked,
                flags
            )
            Log.d(TAG, "Visit Doctor URL: $url shrinkViewport=$shrinkViewport")
            openWebView(url, showCloseButton = true, shrinkViewport = shrinkViewport)
        }

        findViewById<Button>(R.id.btnLogout).setOnClickListener {
            prefs.clearSession()
            startActivity(
                Intent(this, LoginActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
            )
            finish()
        }
    }

    private fun openWebView(
        url: String,
        showCloseButton: Boolean,
        shrinkViewport: Boolean = prefs.isShrinkViewportOnKeyboard(),
    ) {
        startActivity(WebViewActivity.createIntent(this, url, showCloseButton, shrinkViewport))
    }

    private fun applySystemBarInsets() {
        val root = findViewById<View>(R.id.root)
        // Capture once — do not add bars onto current padding (keyboard focus re-dispatches insets).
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
