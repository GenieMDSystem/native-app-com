import Foundation
import Observation

enum AppRoute: Equatable {
    case splash
    case setup
    case login
    case home
    case webView(url: String, showCloseButton: Bool)
}

struct StackedDoc: Equatable, Identifiable {
    let id: UUID
    let url: String
    let title: String

    init(url: String, title: String) {
        self.id = UUID()
        self.url = url
        self.title = title
    }
}

@Observable
final class AppState {
    var route: AppRoute = .splash
    var toastMessage: String?
    var config: AppConfig?
    var session: UserSession?
    var stackedDocs: [StackedDoc] = []

    /// When true, opens the legacy hybrid WebView (UIImagePickerController + main-thread inject)
    /// to help reproduce Photo Library dismiss freezes seen in client apps.
    var useLegacyWebView: Bool {
        didSet { UserDefaults.standard.set(useLegacyWebView, forKey: "use_legacy_webview") }
    }

    /// When true, Visit Doctor uses localhost:4201.
    var useLocalWebHost: Bool {
        didSet {
            if AppDestinations.isLocalHostEnabled {
                prefs.isLocalMode = useLocalWebHost
            }
        }
    }

    /// When true, WebView height shrinks with the keyboard instead of overlaying it.
    var shrinkViewportOnKeyboard: Bool {
        didSet { prefs.shrinkViewportOnKeyboard = shrinkViewportOnKeyboard }
    }

    private let prefs: AppPreferences
    private let api: GenieMdApi

    init(prefs: AppPreferences = .shared, api: GenieMdApi = GenieMdApi()) {
        self.prefs = prefs
        self.api = api
        self.config = prefs.getConfig()
        self.session = prefs.getSession()
        self.useLegacyWebView = UserDefaults.standard.bool(forKey: "use_legacy_webview")
        self.useLocalWebHost = AppDestinations.isLocalHostEnabled && prefs.isLocalMode
        self.shrinkViewportOnKeyboard = prefs.shrinkViewportOnKeyboard
    }

    @MainActor
    func resolveInitialRoute() async {
        // Brief splash so launch feels intentional (mirrors LauncherActivity routing)
        try? await Task.sleep(for: .milliseconds(900))

        if prefs.hasConfig == false {
            route = .setup
        } else if prefs.isLoggedIn == false {
            config = prefs.getConfig()
            route = .login
        } else {
            config = prefs.getConfig()
            session = prefs.getSession()
            route = .home
        }
    }

    func saveSetup(subdomain: String, folder: String) {
        prefs.saveConfig(subdomain: subdomain, folder: folder)
        config = prefs.getConfig()
        showToast("Environment saved")
        route = .login
    }

    /// Update folder from Home without leaving the screen.
    @discardableResult
    func updateFolder(_ folder: String) -> Bool {
        let trimmed = folder.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, let current = config else { return false }
        if trimmed == current.folder { return true }
        prefs.saveConfig(subdomain: current.subdomain, folder: trimmed)
        config = prefs.getConfig()
        return true
    }

    /// Saved environment used for WebView URLs.
    var activeConfig: AppConfig? { config }

    @MainActor
    func login(username: String, password: String) async throws {
        guard let config else { throw ApiError.invalidURL }
        let login = try await api.validateLogin(config: config, username: username, password: password)
        let profile = try await api.fetchProfile(config: config, token: login.token)
        prefs.saveSession(token: login.token, profile: profile)
        session = prefs.getSession()
        route = .home
    }

    /// Skip ValidateLogin: GET /resources/Profile/{userID} then enter Home.
    @MainActor
    func loginWithUserID(_ userID: String) async throws {
        guard let config else { throw ApiError.invalidURL }
        let profile = try await api.fetchProfile(config: config, token: userID)
        prefs.saveSession(token: userID, profile: profile)
        session = prefs.getSession()
        route = .home
    }

    func logout() {
        prefs.clearSession()
        session = nil
        route = .login
    }

    func openWebView(url: String, showCloseButton: Bool = false) {
        stackedDocs.removeAll()
        route = .webView(url: url, showCloseButton: showCloseButton)
    }

    func openStackedInApp(url: String, title: String) {
        stackedDocs.append(StackedDoc(url: url, title: title))
    }

    func popStackedDoc() {
        if !stackedDocs.isEmpty {
            stackedDocs.removeLast()
        }
    }

    func closeWebView() {
        stackedDocs.removeAll()
        route = .home
    }

    func showToast(_ message: String) {
        toastMessage = message
    }
}
