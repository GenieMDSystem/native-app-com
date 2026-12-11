import Foundation

/// Optional Visit Doctor query params (selected on Home).
/// `showCQ` adds `showCQ=true` (show Connect Queue page).
struct VisitDoctorFlags: Equatable {
    var dependent = false
    var ignoreLocationCheck = false
    var showCQ = false
}

/// Builds WebView URLs from saved environment + logged-in profile.
/// Uses `fromWebView=ios` (Android uses `android`).
enum AppDestinations {
    private static let platform = "ios"

    static let localAssessmentBase = "http://localhost:4201"
    static let localRpmBase = "http://localhost:4200/rpm"

    /// Localhost hosts are debug-only; release/prod always uses live URLs.
    static var isLocalHostEnabled: Bool {
        #if DEBUG
        true
        #else
        false
        #endif
    }

    private static func useLocalHost(_ requested: Bool) -> Bool {
        requested && isLocalHostEnabled
    }

    private static func assessmentBase(config: AppConfig, useLocal: Bool) -> String {
        useLocalHost(useLocal) ? localAssessmentBase : "\(config.baseUrl)/\(config.folder)/assessment"
    }

    private static func rpmBase(config: AppConfig, useLocal: Bool) -> String {
        useLocalHost(useLocal) ? localRpmBase : "\(config.baseUrl)/\(config.folder)/rpm"
    }

    /// Visit Doctor
    /// live:  https://{subdomain}.geniemd.net/{folder}/assessment/#/protocol/...
    /// local: http://localhost:4201/#/protocol/...
    /// Always includes fromWebView + openPickerInNative.
    /// Optional flags are appended only when selected in the UI.
    /// protocolName, disableCamera, and forWR are not added.
    static func visitDoctorUrl(
        config: AppConfig,
        profile: UserProfileData,
        useLocal: Bool = false,
        flags: VisitDoctorFlags = VisitDoctorFlags()
    ) -> String {
        var url = "\(assessmentBase(config: config, useLocal: useLocal))/#/protocol/"
        url += "\(profile.clinicID)/consent/\(profile.userID)"
        url += "?patientLanguageID=\(profile.languageId)"
        url += "&patientOEMID=\(profile.oemID)"
        url += "&fromWebView=\(platform)"
        url += "&openPickerInNative=true"
        if flags.dependent { url += "&dependent=true" }
        if flags.ignoreLocationCheck { url += "&ignoreLocationCheck=true" }
        if flags.showCQ { url += "&showCQ=true" }
        return url
    }

    /// Schedule a teleconsultation
    static func scheduleVisitUrl(config: AppConfig, profile: UserProfileData, useLocal: Bool = false) -> String {
        var url = "\(assessmentBase(config: config, useLocal: useLocal))/#/protocol/"
        url += "\(profile.clinicID)/consent/\(profile.userID)"
        url += "?patientLanguageID=\(profile.languageId)"
        url += "&patientOEMID=\(profile.oemID)"
        url += "&protocolName=Revamp%20Scheudle%20a%20TeleConsultation"
        url += "&dependent=true"
        url += "&fromWebView=\(platform)"
        url += "&ignoreLocationCheck=true"
        url += "&disableCamera=true"
        url += "&openPickerInNative=true"
        return url
    }

    /// Schedules list
    /// live:  https://{subdomain}.geniemd.net/{folder}/rpm/#/webview/...
    /// local: http://localhost:4200/rpm/#/webview/...
    static func schedulesListUrl(config: AppConfig, profile: UserProfileData, useLocal: Bool = false) -> String {
        rpmWebviewUrl(config: config, profile: profile, path: "patient-schedule", useLocal: useLocal)
    }

    /// Manage profiles (dependents / account)
    static func manageProfilesUrl(config: AppConfig, profile: UserProfileData, useLocal: Bool = false) -> String {
        rpmWebviewUrl(config: config, profile: profile, path: "manage-profiles", useLocal: useLocal)
    }

    /// Teleconsultation history
    static func teleconsultationHistoryUrl(config: AppConfig, profile: UserProfileData, useLocal: Bool = false) -> String {
        rpmWebviewUrl(config: config, profile: profile, path: "teleconsultation-history", useLocal: useLocal)
    }

    private static func rpmWebviewUrl(
        config: AppConfig,
        profile: UserProfileData,
        path: String,
        useLocal: Bool
    ) -> String {
        "\(rpmBase(config: config, useLocal: useLocal))/#/webview/\(profile.clinicID)/\(profile.userID)/\(path)?fromWebView=\(platform)"
    }
}
