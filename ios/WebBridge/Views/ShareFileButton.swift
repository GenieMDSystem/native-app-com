import SwiftUI
import UIKit

/// Downloads a remote document, then shares the local file (not the URL).
struct ShareFileButton: View {
    let remoteURLString: String
    let title: String
    var onError: (String) -> Void = { _ in }

    @State private var isPreparing = false

    var body: some View {
        Button {
            Task { await prepareAndShare() }
        } label: {
            Group {
                if isPreparing {
                    ProgressView()
                        .controlSize(.small)
                } else {
                    Image(systemName: "square.and.arrow.up")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(AppTheme.title)
                }
            }
            .frame(width: 44, height: 44)
        }
        .disabled(isPreparing)
        .accessibilityLabel("Share")
    }

    @MainActor
    private func prepareAndShare() async {
        guard let remote = URL(string: remoteURLString) else {
            onError("Unable to share this document")
            return
        }
        isPreparing = true
        defer { isPreparing = false }

        do {
            let local = try await downloadToTempFile(from: remote)
            presentShareSheet(for: local)
        } catch {
            print("[WebViewBridge] Share download failed: \(error)")
            onError("Unable to share this document")
        }
    }

    private func downloadToTempFile(from remote: URL) async throws -> URL {
        let (data, response) = try await URLSession.shared.data(from: remote)
        guard !data.isEmpty else {
            throw URLError(.zeroByteResource)
        }

        let ext = fileExtension(for: remote, response: response)
        let safeTitle = title
            .replacingOccurrences(of: "[^A-Za-z0-9._-]", with: "_", options: .regularExpression)
            .prefix(40)
        let fileName = "\(safeTitle.isEmpty ? "document" : safeTitle).\(ext)"
        let dest = FileManager.default.temporaryDirectory.appendingPathComponent(fileName)
        if FileManager.default.fileExists(atPath: dest.path) {
            try FileManager.default.removeItem(at: dest)
        }
        try data.write(to: dest, options: .atomic)
        return dest
    }

    private func fileExtension(for remote: URL, response: URLResponse) -> String {
        let pathExt = remote.pathExtension.lowercased()
        if !pathExt.isEmpty { return pathExt }
        if let mime = (response as? HTTPURLResponse)?.mimeType?.lowercased() {
            switch mime {
            case "application/pdf": return "pdf"
            case "image/png": return "png"
            case "image/jpeg": return "jpg"
            default: break
            }
        }
        return "pdf"
    }

    private func presentShareSheet(for fileURL: URL) {
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene,
              let root = scene.windows.first(where: { $0.isKeyWindow })?.rootViewController
        else {
            onError("Unable to share this document")
            return
        }

        var presenter = root
        while let presented = presenter.presentedViewController {
            presenter = presented
        }

        let activity = UIActivityViewController(activityItems: [fileURL], applicationActivities: nil)
        if let pop = activity.popoverPresentationController {
            pop.sourceView = presenter.view
            pop.sourceRect = CGRect(
                x: presenter.view.bounds.midX,
                y: presenter.view.safeAreaInsets.top + 28,
                width: 1,
                height: 1
            )
            pop.permittedArrowDirections = []
        }
        presenter.present(activity, animated: true)
    }
}
