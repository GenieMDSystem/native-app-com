import Foundation

/// Optional Visit Doctor query params (selected on Home).
/// Checkbox-only: `dependent`, `ignoreLocationCheck`.
/// Checkbox + value: `protocolNameEnabled`+`protocolName`, `multiClinicEnabled`+`masterClinic`.
struct VisitDoctorFlags: Equatable {
    var dependent = false
    var ignoreLocationCheck = false
    var protocolNameEnabled = false
    var protocolName = ""
    var multiClinicEnabled = false
    var masterClinic = ""
}

/// Builds WebView URLs from saved environment + logged-in profile.
/// Uses `fromWebView=ios` (Android uses `android`).
/// Home uses `visitDoctorUrl` only (Branch B).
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

    /// Visit Doctor (Branch B).
    /// Always: patientLanguageID, patientOEMID, fromWebView, openPickerInNative.
    /// Optional checkboxes: dependent, ignoreLocationCheck.
    /// Optional checkbox+input: protocolName; multiClinic=true + masterClinic.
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

        let protocolName = flags.protocolName.trimmingCharacters(in: .whitespacesAndNewlines)
        if flags.protocolNameEnabled, !protocolName.isEmpty {
            let encoded = protocolName.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? protocolName
            url += "&protocolName=\(encoded)"
        }

        let masterClinic = flags.masterClinic.trimmingCharacters(in: .whitespacesAndNewlines)
        if flags.multiClinicEnabled, !masterClinic.isEmpty {
            let encoded = masterClinic.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? masterClinic
            url += "&multiClinic=true&masterClinic=\(encoded)"
        }

        return url
    }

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

    static func schedulesListUrl(config: AppConfig, profile: UserProfileData, useLocal: Bool = false) -> String {
        rpmWebviewUrl(config: config, profile: profile, path: "patient-schedule", useLocal: useLocal)
    }

    static func manageProfilesUrl(config: AppConfig, profile: UserProfileData, useLocal: Bool = false) -> String {
        rpmWebviewUrl(config: config, profile: profile, path: "manage-profiles", useLocal: useLocal)
    }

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
