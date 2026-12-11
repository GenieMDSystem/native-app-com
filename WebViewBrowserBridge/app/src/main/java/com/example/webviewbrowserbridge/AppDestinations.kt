package com.example.webviewbrowserbridge

import com.example.webviewbrowserbridge.data.AppConfig
import com.example.webviewbrowserbridge.data.UserProfile

/**
 * Optional Visit Doctor query params (selected on Home).
 * [showCQ] adds `showCQ=true` (show Connect Queue page).
 */
data class VisitDoctorFlags(
    val dependent: Boolean = false,
    val ignoreLocationCheck: Boolean = false,
    val showCQ: Boolean = false,
)

/**
 * Builds WebView URLs from saved environment + logged-in profile.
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
     * Visit Doctor url.
     *
     * live:  https://{subdomain}.geniemd.net/{folder}/assessment/#/protocol/...
     * local: http://localhost:4201/#/protocol/...
     *
     * Always includes fromWebView + openPickerInNative.
     * Optional flags are appended only when selected in the UI.
     * protocolName, disableCamera and forWR are never added.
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
            if (flags.showCQ) append("&showCQ=true")
        }
    }

    /** schedule a teleconsultation url. */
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

    /**
     * schedules list url.
     *
     * live:  https://{subdomain}.geniemd.net/{folder}/rpm/#/webview/...
     * local: http://localhost:4200/rpm/#/webview/...
     */
    fun schedulesListUrl(config: AppConfig, profile: UserProfile, useLocal: Boolean = false): String {
        return rpmWebviewUrl(config, profile, "patient-schedule", useLocal)
    }

    /**
     * manage profiles url (dependents / account).
     *
     * live:  https://{subdomain}.geniemd.net/{folder}/rpm/#/webview/.../manage-profiles
     * local: http://localhost:4200/rpm/#/webview/.../manage-profiles
     */
    fun manageProfilesUrl(config: AppConfig, profile: UserProfile, useLocal: Boolean = false): String {
        return rpmWebviewUrl(config, profile, "manage-profiles", useLocal)
    }

    /**
     * teleconsultation history url.
     *
     * live:  https://{subdomain}.geniemd.net/{folder}/rpm/#/webview/.../teleconsultation-history
     * local: http://localhost:4200/rpm/#/webview/.../teleconsultation-history
     */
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
