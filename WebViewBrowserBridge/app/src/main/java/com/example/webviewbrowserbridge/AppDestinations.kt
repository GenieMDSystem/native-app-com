package com.example.webviewbrowserbridge

import android.net.Uri
import com.example.webviewbrowserbridge.data.AppConfig
import com.example.webviewbrowserbridge.data.UserProfile

/**
 * Optional Visit Doctor query params (selected on Home).
 * Checkbox-only: [dependent], [ignoreLocationCheck].
 * Checkbox + value: [protocolNameEnabled]/[protocolName], [multiClinicEnabled]+[masterClinic].
 * Never auto-added: `showCQ`, `disableCamera`, `forWR`.
 */
data class VisitDoctorFlags(
    val dependent: Boolean = false,
    val ignoreLocationCheck: Boolean = false,
    val protocolNameEnabled: Boolean = false,
    val protocolName: String = "",
    val multiClinicEnabled: Boolean = false,
    val masterClinic: String = "",
)

/**
 * Builds WebView URLs from saved environment + logged-in profile.
 * Home uses [visitDoctorUrl] only (Branch B). Other builders remain for reference / bridge flows.
 */
object AppDestinations {

    const val LOCAL_ASSESSMENT_BASE = "http://localhost:4201"
    const val LOCAL_RPM_BASE = "http://localhost:4200/rpm"

    /** Localhost hosts are debug-only; release/prod always uses live URLs. */
    val isLocalHostEnabled: Boolean get() = BuildConfig.ENABLE_LOCAL_HOST

    private fun useLocalHost(requested: Boolean): Boolean = requested && isLocalHostEnabled

    private fun assessmentBase(config: AppConfig, useLocal: Boolean): String {
        return if (useLocalHost(useLocal)) {
            LOCAL_ASSESSMENT_BASE
        } else {
            "${config.baseUrl}/${config.folder}/assessment"
        }
    }

    private fun rpmBase(config: AppConfig, useLocal: Boolean): String {
        return if (useLocalHost(useLocal)) {
            LOCAL_RPM_BASE
        } else {
            "${config.baseUrl}/${config.folder}/rpm"
        }
    }

    /**
     * Visit Doctor (Branch B).
     *
     * Always: patientLanguageID, patientOEMID, fromWebView, openPickerInNative.
     * Optional checkboxes: dependent, ignoreLocationCheck.
     * Optional checkbox+input: protocolName; multiClinic=true + masterClinic (both only when enabled and value set).
     */
    fun visitDoctorUrl(
        config: AppConfig,
        profile: UserProfile,
        useLocal: Boolean = false,
        flags: VisitDoctorFlags = VisitDoctorFlags(),
    ): String {
        return buildString {
            append(assessmentBase(config, useLocal))
            append("/#/protocol/")
            append(profile.clinicID)
            append("/consent/")
            append(profile.userID)
            append("?patientLanguageID=")
            append(profile.languageId)
            append("&patientOEMID=")
            append(profile.oemID)
            append("&fromWebView=android")
            append("&openPickerInNative=true")
            if (flags.dependent) append("&dependent=true")
            if (flags.ignoreLocationCheck) append("&ignoreLocationCheck=true")

            val protocolName = flags.protocolName.trim()
            if (flags.protocolNameEnabled && protocolName.isNotEmpty()) {
                append("&protocolName=")
                append(Uri.encode(protocolName))
            }

            val masterClinic = flags.masterClinic.trim()
            if (flags.multiClinicEnabled && masterClinic.isNotEmpty()) {
                append("&multiClinic=true")
                append("&masterClinic=")
                append(Uri.encode(masterClinic))
            }
        }
    }

    fun scheduleVisitUrl(config: AppConfig, profile: UserProfile, useLocal: Boolean = false): String {
        return buildString {
            append(assessmentBase(config, useLocal))
            append("/#/protocol/")
            append(profile.clinicID)
            append("/consent/")
            append(profile.userID)
            append("?patientLanguageID=")
            append(profile.languageId)
            append("&patientOEMID=")
            append(profile.oemID)
            append("&protocolName=Revamp%20Scheudle%20a%20TeleConsultation&dependent=true&fromWebView=android&ignoreLocationCheck=true&disableCamera=true&openPickerInNative=true")
        }
    }

    fun schedulesListUrl(config: AppConfig, profile: UserProfile, useLocal: Boolean = false): String {
        return rpmWebviewUrl(config, profile, "patient-schedule", useLocal)
    }

    fun manageProfilesUrl(config: AppConfig, profile: UserProfile, useLocal: Boolean = false): String {
        return rpmWebviewUrl(config, profile, "manage-profiles", useLocal)
    }

    fun teleconsultationHistoryUrl(
        config: AppConfig,
        profile: UserProfile,
        useLocal: Boolean = false,
    ): String {
        return rpmWebviewUrl(config, profile, "teleconsultation-history", useLocal)
    }

    private fun rpmWebviewUrl(
        config: AppConfig,
        profile: UserProfile,
        path: String,
        useLocal: Boolean,
    ): String {
        return "${rpmBase(config, useLocal)}/#/webview/${profile.clinicID}/${profile.userID}/$path?fromWebView=android"
    }
}
