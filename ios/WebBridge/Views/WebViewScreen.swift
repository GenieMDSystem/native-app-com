import SwiftUI

struct WebViewScreen: View {
    @Bindable var appState: AppState
    let urlString: String
    var showCloseButton: Bool = false
    var openInApp: Bool = false
    var documentTitle: String = ""
    var onBack: () -> Void = {}
    var onClose: () -> Void = {}
    var onStackedInApp: (String, String) -> Void = { _, _ in }
    @State private var isLoading = true

    var body: some View {
        VStack(spacing: 0) {
            if openInApp {
                HStack {
                    Button(action: onBack) {
                        Image(systemName: "chevron.left")
                            .font(.system(size: 17, weight: .semibold))
                            .foregroundStyle(AppTheme.title)
                            .frame(width: 44, height: 44)
                    }
                    .accessibilityLabel("Back")

                    Text(documentTitle.isEmpty ? "Document" : documentTitle)
                        .font(.system(size: 18, weight: .bold))
                        .foregroundStyle(AppTheme.title)
                        .lineLimit(1)
                        .frame(maxWidth: .infinity)

                    if let shareURL = URL(string: urlString) {
                        ShareLink(item: shareURL) {
                            Image(systemName: "square.and.arrow.up")
                                .font(.system(size: 16, weight: .semibold))
                                .foregroundStyle(AppTheme.title)
                                .frame(width: 44, height: 44)
                        }
                        .accessibilityLabel("Share")
                    } else {
                        Color.clear.frame(width: 44, height: 44)
                    }
                }
                .padding(.horizontal, 4)
                .frame(height: 56)
                .background(AppTheme.background)
            }

            ZStack {
                if let url = URL(string: urlString) {
                    if appState.useLegacyWebView {
                        webContent(
                            LegacyBridgeWebView(
                                url: url,
                                onClose: onClose,
                                onMessage: { appState.showToast($0) },
                                onStackedInApp: onStackedInApp,
                                onLoadingChange: { isLoading = $0 }
                            )
                        )
                    } else {
                        webContent(
                            BridgeWebView(
                                url: url,
                                onClose: onClose,
                                onMessage: { appState.showToast($0) },
                                onStackedInApp: onStackedInApp,
                                onLoadingChange: { isLoading = $0 }
                            )
                        )
                    }
                } else {
                    ContentUnavailableView(
                        "Invalid URL",
                        systemImage: "exclamationmark.triangle",
                        description: Text(urlString)
                    )
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .overlay {
                if openInApp && isLoading {
                    VStack(spacing: 12) {
                        ProgressView()
                            .controlSize(.large)
                        Text("Loading…")
                            .font(.subheadline)
                            .foregroundStyle(AppTheme.title)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Color.white.opacity(0.96))
                }
            }
            .overlay(alignment: .topTrailing) {
                if showCloseButton && !openInApp {
                    Button {
                        onClose()
                    } label: {
                        Image(systemName: "xmark")
                            .font(.system(size: 14, weight: .bold))
                            .foregroundStyle(.white)
                            .frame(width: 40, height: 40)
                            .background(
                                Circle().fill(Color(red: 15 / 255, green: 23 / 255, blue: 42 / 255).opacity(0.8))
                            )
                    }
                    .accessibilityLabel("Close WebView")
                    .padding(.top, 8)
                    .padding(.trailing, 12)
                }
            }
        }
        .background(Color.white.ignoresSafeArea())
    }

    @ViewBuilder
    private func webContent<Content: View>(_ content: Content) -> some View {
        if openInApp {
            content.frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            content.ignoresSafeArea()
        }
    }
}
