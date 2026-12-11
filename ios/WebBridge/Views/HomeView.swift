import SwiftUI

struct HomeView: View {
    @Bindable var appState: AppState
    @State private var flags = VisitDoctorFlags()
    @FocusState private var focusedField: OptionalField?

    private enum OptionalField {
        case protocolName, masterClinic
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                Text("Welcome, \(appState.session?.profile.displayName ?? "")")
                    .font(.system(size: 24, weight: .bold))
                    .foregroundStyle(AppTheme.title)
                    .multilineTextAlignment(.center)
                    .padding(.top, 32)
                    .padding(.bottom, 4)

                Text(hostLabel)
                    .font(.system(size: 13))
                    .foregroundStyle(AppTheme.subtitle)
                    .multilineTextAlignment(.center)
                    .padding(.bottom, 8)

                Text("Open Visit Doctor in WebView")
                    .font(.system(size: 15))
                    .foregroundStyle(AppTheme.subtitle)
                    .multilineTextAlignment(.center)
                    .padding(.bottom, 16)

                if let config = appState.config, config.hasFolder2 {
                    HStack(spacing: 12) {
                        Text(config.folder)
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(appState.useFolder2 ? AppTheme.subtitle : AppTheme.title)
                        Toggle("Folder switch", isOn: $appState.useFolder2)
                            .labelsHidden()
                            .tint(AppTheme.primary)
                        Text(config.folder2 ?? "")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(appState.useFolder2 ? AppTheme.title : AppTheme.subtitle)
                    }
                    .padding(.bottom, 16)
                }

                if AppDestinations.isLocalHostEnabled {
                    HStack(spacing: 12) {
                        Text("Live")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(appState.useLocalWebHost ? AppTheme.subtitle : AppTheme.title)
                        Toggle("Local WebView host", isOn: $appState.useLocalWebHost)
                            .labelsHidden()
                            .tint(AppTheme.primary)
                        Text("Local")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(appState.useLocalWebHost ? AppTheme.title : AppTheme.subtitle)
                    }
                    .padding(.bottom, 24)
                }

                Toggle(isOn: $appState.useLegacyWebView) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Legacy WebView (reproduce hang)")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(AppTheme.title)
                        Text("Uses old UIImagePickerController and encodes the photo on the main thread after dismiss.")
                            .font(.system(size: 12))
                            .foregroundStyle(AppTheme.subtitle)
                    }
                }
                .tint(AppTheme.primary)
                .padding(.bottom, 24)

                VStack(alignment: .leading, spacing: 8) {
                    Text("Optional query params")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AppTheme.title)
                    flagToggle("dependent=true", isOn: $flags.dependent)
                    flagToggle("ignoreLocationCheck=true", isOn: $flags.ignoreLocationCheck)

                    flagToggle("protocolName", isOn: Binding(
                        get: { flags.protocolNameEnabled },
                        set: { enabled in
                            flags.protocolNameEnabled = enabled
                            if !enabled { focusedField = nil }
                        }
                    ))
                    if flags.protocolNameEnabled {
                        TextField("Protocol name (e.g. Revamp TeleConsultation)", text: $flags.protocolName)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .focused($focusedField, equals: .protocolName)
                            .padding(12)
                            .background(Color.white)
                            .overlay(
                                RoundedRectangle(cornerRadius: 8)
                                    .stroke(AppTheme.subtitle.opacity(0.35), lineWidth: 1)
                            )
                    }

                    flagToggle("multiClinic=true", isOn: Binding(
                        get: { flags.multiClinicEnabled },
                        set: { enabled in
                            flags.multiClinicEnabled = enabled
                            if !enabled { focusedField = nil }
                        }
                    ))
                    if flags.multiClinicEnabled {
                        TextField("masterClinic (profile / master clinic id)", text: $flags.masterClinic)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .focused($focusedField, equals: .masterClinic)
                            .padding(12)
                            .background(Color.white)
                            .overlay(
                                RoundedRectangle(cornerRadius: 8)
                                    .stroke(AppTheme.subtitle.opacity(0.35), lineWidth: 1)
                            )
                    }
                }
                .padding(.bottom, 16)
                .onChange(of: flags.protocolNameEnabled) { _, enabled in
                    if !enabled { focusedField = nil }
                }
                .onChange(of: flags.multiClinicEnabled) { _, enabled in
                    if !enabled { focusedField = nil }
                }

                VStack(alignment: .leading, spacing: 4) {
                    Text("WebView options")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AppTheme.title)
                    flagToggle("Shrink viewport when keyboard opens", isOn: $appState.shrinkViewportOnKeyboard)
                }
                .padding(.bottom, 16)

                Button {
                    openVisitDoctor()
                } label: {
                    Text("Visit Doctor Now")
                        .font(.system(size: 16, weight: .semibold))
                        .frame(maxWidth: .infinity)
                        .frame(height: 56)
                }
                .buttonStyle(.borderedProminent)
                .tint(AppTheme.primary)
                .padding(.bottom, 24)

                Button {
                    appState.logout()
                } label: {
                    Text("Logout")
                        .font(.system(size: 16, weight: .medium))
                        .frame(maxWidth: .infinity)
                        .frame(height: 48)
                }
                .buttonStyle(.bordered)
                .tint(AppTheme.primary)
            }
            .padding(24)
        }
        .background(AppTheme.background.ignoresSafeArea())
        .onAppear {
            flags = AppPreferences.shared.visitDoctorFlags
        }
        .onChange(of: flags) { _, newFlags in
            AppPreferences.shared.visitDoctorFlags = newFlags
        }
    }

    private var hostLabel: String {
        if appState.useLocalWebHost && AppDestinations.isLocalHostEnabled {
            return "Local: localhost:4201 (visit) · localhost:4200/rpm (schedules / profiles / history)"
        }
        return appState.activeConfig?.environmentUrl ?? appState.config?.environmentUrl ?? ""
    }

    private func openVisitDoctor() {
        guard let config = appState.activeConfig, let profile = appState.session?.profile else { return }
        AppPreferences.shared.visitDoctorFlags = flags
        let url = AppDestinations.visitDoctorUrl(
            config: config,
            profile: profile,
            useLocal: appState.useLocalWebHost,
            flags: flags
        )
        print("[WebViewBridge] Visit Doctor: \(url)")
        appState.openWebView(url: url, showCloseButton: true)
    }

    private func flagToggle(_ title: String, isOn: Binding<Bool>) -> some View {
        Toggle(title, isOn: isOn)
            .font(.system(size: 15))
            .foregroundStyle(AppTheme.title)
            .tint(AppTheme.primary)
    }
}
