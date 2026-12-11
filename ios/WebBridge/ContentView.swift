import SwiftUI

struct ContentView: View {
    @Bindable var appState: AppState

    var body: some View {
        Group {
            switch appState.route {
            case .splash:
                SplashView()
            case .setup:
                SetupView(appState: appState)
            case .login:
                LoginView(appState: appState)
            case .home:
                HomeView(appState: appState)
            case .webView(let url, let showClose):
                ZStack {
                    WebViewScreen(
                        appState: appState,
                        urlString: url,
                        showCloseButton: showClose,
                        onClose: { appState.closeWebView() },
                        onStackedInApp: { docURL, title in
                            appState.openStackedInApp(url: docURL, title: title)
                        }
                    )
                    if let doc = appState.stackedDocs.last {
                        WebViewScreen(
                            appState: appState,
                            urlString: doc.url,
                            showCloseButton: false,
                            openInApp: true,
                            documentTitle: doc.title,
                            onBack: { appState.popStackedDoc() },
                            onClose: { appState.popStackedDoc() },
                            onStackedInApp: { docURL, title in
                                appState.openStackedInApp(url: docURL, title: title)
                            }
                        )
                        .id(doc.id)
                        .transition(.move(edge: .trailing))
                    }
                }
            }
        }
        .animation(.easeInOut(duration: 0.25), value: routeKey)
        .animation(.easeInOut(duration: 0.25), value: appState.stackedDocs.count)
        .overlay(alignment: .bottom) {
            if let message = appState.toastMessage {
                Text(message)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12)
                    .background(AppTheme.title.opacity(0.92))
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    .padding(.horizontal, 24)
                    .padding(.bottom, 32)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                    .onAppear {
                        Task {
                            try? await Task.sleep(for: .seconds(2.5))
                            if appState.toastMessage == message {
                                appState.toastMessage = nil
                            }
                        }
                    }
            }
        }
        .animation(.spring(duration: 0.35), value: appState.toastMessage)
        .task {
            if appState.route == .splash {
                await appState.resolveInitialRoute()
            }
        }
    }

    private var routeKey: String {
        switch appState.route {
        case .splash: return "splash"
        case .setup: return "setup"
        case .login: return "login"
        case .home: return "home"
        case .webView: return "webview"
        }
    }
}

#Preview {
    ContentView(appState: AppState())
}
