import Foundation
import UIKit

// Callback types from JavaScript -> native. Must match PTX bridge-action.constant.ts.
// type 1 WAITING_ROOM: { type: 1, data: { url, success, openInBrowser } }
//   or stacked in-app doc: { url, success, title, openInApp: true }
// type 2 SCHEDULE / CLOSE: { type: 2, data: { success: true } } or { close: true }
// type 3 OPEN_SCHEDULE_LINK: { type: 3, data: { url, success, openInBrowser } }
// type 4 OPEN_NATIVE_IMAGE_PICKER: { type: 4, data: { accept, source, multiple } }
//   Native answers with window.onNativeImagePicked(json).
// type 5 OPEN_NATIVE_VIDEO_PICKER: { type: 5, data: { accept: 'video/*', source, multiple } }
//   Native answers with window.onNativeVideoPicked(json).
// type 6 OPEN_NATIVE_FILE_PICKER: { type: 6, data: { accept: '*/*', source: 'files', multiple } }
//   Native answers with window.onNativeFilePicked(json).
// type 7 OPEN_EXTERNAL_LINK: { type: 7, data: { url, success, openInBrowser, target } }
//   url may be http(s) (browser/WebView) or tel:/mailto:/sms: (system dialer/mail/sms).
// type 8 GET_NATIVE_LOCATION: { type: 8, data: { enableHighAccuracy, timeout } }
//   Native answers with window.onNativeLocation(json).
// type 9 OPEN_NATIVE_PDF: { type: 9, data: { fileName, contentType, pdfBase64, title } }
//   Decodes base64 to a temp file and shows it in the stacked in-app viewer (RMX CAS e-MC / receipt).
enum BridgeAction: Int {
    case waitingRoom = 1
    case schedule = 2
    case openScheduleLink = 3
    case openNativeImagePicker = 4
    case openNativeVideoPicker = 5
    case openNativeFilePicker = 6
    case openExternalLink = 7
    case getNativeLocation = 8
    case openNativePdf = 9
}

struct UrlBridgeData {
    let url: String
    let success: Bool
    let openInBrowser: Bool
    let target: String
    let openInApp: Bool
    let title: String
}

struct ScheduleBridgeData {
    let success: Bool
    let close: Bool

    var shouldCloseWebView: Bool { success || close }
}

protocol BridgeCallbackHost: AnyObject {
    func loadUrlInWebView(_ url: String)
    func finishWithResult()
    func showBridgeMessage(_ message: String)
    func openStackedInApp(url: String, title: String)
    func openNativeImagePicker(multiple: Bool)
    func openNativeVideoPicker()
    func openNativeFilePicker()
    func getNativeLocation(enableHighAccuracy: Bool, timeoutMs: Int)
}

/// Parses `NativeApp.callback(json)` payloads from the WebView.
enum BrowserBridge {
    static let interfaceName = "NativeApp"
    static let messageHandlerName = "NativeApp"
    private static let defaultLocationTimeoutMs = 30_000
    /// Type 9 carries a whole PDF; never print it (size + patient data).
    private static let maxLogChars = 300
    private static let maxPdfBytes = 25 * 1024 * 1024
    private static let casDocPrefix = "cas-"
    private static let casDocMaxAge: TimeInterval = 60 * 60

    /// Injected so web pages can call `NativeApp.callback(...)` like on Android.
    static let injectionSource = """
    (function() {
      if (window.NativeApp && window.NativeApp.__iosBridge) { return; }
      window.NativeApp = {
        __iosBridge: true,
        callback: function(json) {
          try {
            var payload = (typeof json === 'string') ? json : JSON.stringify(json);
            window.webkit.messageHandlers.NativeApp.postMessage(payload);
          } catch (e) {
            console.warn('NativeApp bridge error', e);
          }
        }
      };
      window.callNative = function(type, data) {
        window.NativeApp.callback(JSON.stringify({ type: type, data: data }));
        return true;
      };
    })();
    """

    static func handle(json: String, host: BridgeCallbackHost) {
        let logged = json.count > maxLogChars
            ? "\(json.prefix(maxLogChars))… (\(json.count) chars)"
            : json
        print("[WebViewBridge] Native callback received: \(logged)")
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let type = parseInt(root["type"])
        else {
            host.showBridgeMessage("Invalid callback JSON")
            return
        }

        guard let action = BridgeAction(rawValue: type) else {
            host.showBridgeMessage("Unknown bridge action: \(type)")
            return
        }

        guard let dataObj = root["data"] as? [String: Any] else {
            host.showBridgeMessage("Invalid bridge payload")
            return
        }

        switch action {
        case .waitingRoom, .openScheduleLink:
            handleUrlAction(action: action, payload: parseUrlData(dataObj), closeAfterBrowser: true, host: host)
        case .openExternalLink:
            handleUrlAction(action: action, payload: parseUrlData(dataObj), closeAfterBrowser: false, host: host)
        case .schedule:
            handleSchedule(parseScheduleData(dataObj), host: host)
        case .openNativeImagePicker:
            let multiple = parseBool(dataObj["multiple"])
            print("[WebViewBridge] OPEN_NATIVE_IMAGE_PICKER accept=\(dataObj["accept"] ?? "") source=\(dataObj["source"] ?? "") multiple=\(multiple)")
            DispatchQueue.main.async {
                host.openNativeImagePicker(multiple: multiple)
            }
        case .openNativeVideoPicker:
            print("[WebViewBridge] OPEN_NATIVE_VIDEO_PICKER accept=\(dataObj["accept"] ?? "") source=\(dataObj["source"] ?? "")")
            DispatchQueue.main.async {
                host.openNativeVideoPicker()
            }
        case .openNativeFilePicker:
            print("[WebViewBridge] OPEN_NATIVE_FILE_PICKER accept=\(dataObj["accept"] ?? "") source=\(dataObj["source"] ?? "")")
            DispatchQueue.main.async {
                host.openNativeFilePicker()
            }
        case .getNativeLocation:
            let enableHighAccuracy = parseBool(dataObj["enableHighAccuracy"])
            let timeoutMs = parseInt(dataObj["timeout"]) ?? defaultLocationTimeoutMs
            print("[WebViewBridge] GET_NATIVE_LOCATION enableHighAccuracy=\(enableHighAccuracy) timeout=\(timeoutMs)")
            DispatchQueue.main.async {
                host.getNativeLocation(enableHighAccuracy: enableHighAccuracy, timeoutMs: timeoutMs)
            }
        case .openNativePdf:
            handleNativePdf(dataObj, host: host)
        }
    }

    /// Type 9: base64 PDF -> temp file -> stacked in-app viewer (same one type 1 + openInApp uses).
    /// The viewer loads `.pdf` paths through `URLSession`, which reads `file://` URLs, and the
    /// share button re-reads the same URL, so no host changes are needed.
    private static func handleNativePdf(_ data: [String: Any], host: BridgeCallbackHost) {
        let base64 = data["pdfBase64"] as? String ?? ""
        let contentType = data["contentType"] as? String ?? "application/pdf"
        let title = (data["title"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let fileName = data["fileName"] as? String ?? "document.pdf"
        print("[WebViewBridge] OPEN_NATIVE_PDF fileName=\(fileName) contentType=\(contentType) title=\(title) base64Chars=\(base64.count)")

        guard !base64.isEmpty, contentType.lowercased().contains("pdf") else {
            host.showBridgeMessage("Invalid document")
            return
        }

        DispatchQueue.global(qos: .userInitiated).async {
            guard let bytes = Data(base64Encoded: base64, options: .ignoreUnknownCharacters),
                  !bytes.isEmpty,
                  bytes.count <= maxPdfBytes,
                  bytes.starts(with: [0x25, 0x50, 0x44, 0x46]) // %PDF
            else {
                DispatchQueue.main.async { host.showBridgeMessage("Unable to open document") }
                return
            }

            do {
                let dir = FileManager.default.temporaryDirectory.appendingPathComponent("cas-docs", isDirectory: true)
                try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
                pruneOldCasDocs(in: dir)

                let base = (fileName as NSString).deletingPathExtension
                    .replacingOccurrences(of: "[^A-Za-z0-9._-]", with: "_", options: .regularExpression)
                let safe = String((base.isEmpty ? "document" : base).prefix(40))
                let file = dir.appendingPathComponent("\(casDocPrefix)\(Int(Date().timeIntervalSince1970 * 1000))-\(safe).pdf")
                try bytes.write(to: file, options: .atomic)

                DispatchQueue.main.async {
                    host.openStackedInApp(url: file.absoluteString, title: title)
                }
            } catch {
                print("[WebViewBridge] OPEN_NATIVE_PDF failed: \(error)")
                DispatchQueue.main.async { host.showBridgeMessage("Unable to open document") }
            }
        }
    }

    /// Keep temp storage small. Skips recent files so an open viewer / share still works.
    private static func pruneOldCasDocs(in dir: URL) {
        let cutoff = Date().addingTimeInterval(-casDocMaxAge)
        let files = (try? FileManager.default.contentsOfDirectory(
            at: dir,
            includingPropertiesForKeys: [.contentModificationDateKey]
        )) ?? []
        for file in files where file.lastPathComponent.hasPrefix(casDocPrefix) {
            let modified = (try? file.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate
            if let modified, modified < cutoff {
                try? FileManager.default.removeItem(at: file)
            }
        }
    }

    private static func handleUrlAction(
        action: BridgeAction,
        payload: UrlBridgeData,
        closeAfterBrowser: Bool,
        host: BridgeCallbackHost
    ) {
        logReceivedUrl(action: action, payload: payload)

        if !payload.success {
            host.showBridgeMessage("\(actionLabel(action)) failed")
            return
        }

        // tel:/mailto:/sms: must open the system app — never load in the WebView.
        if isAppSchemeURL(payload.url) {
            DispatchQueue.main.async {
                openAppScheme(payload.url, host: host)
            }
            return
        }

        guard isValidHTTPURL(payload.url) else {
            host.showBridgeMessage("Invalid URL")
            return
        }

        DispatchQueue.main.async {
            if payload.openInApp {
                host.openStackedInApp(url: payload.url, title: payload.title)
            } else if payload.openInBrowser || payload.target != "_self" {
                openInBrowser(payload.url, host: host)
                if closeAfterBrowser {
                    host.finishWithResult()
                }
            } else {
                host.loadUrlInWebView(payload.url)
            }
        }
    }

    private static func handleSchedule(_ payload: ScheduleBridgeData, host: BridgeCallbackHost) {
        DispatchQueue.main.async {
            if payload.shouldCloseWebView {
                host.finishWithResult()
            }
        }
    }

    private static func logReceivedUrl(action: BridgeAction, payload: UrlBridgeData) {
        let label: String
        switch action {
        case .waitingRoom: label = "WAITING_ROOM callback (type 1)"
        case .openScheduleLink: label = "SCHEDULE_LINK callback (type 3)"
        case .openExternalLink: label = "OPEN_EXTERNAL_LINK callback (type 7)"
        default: label = "\(action) callback"
        }
        print("[WebViewBridge] ========== \(label) ==========")
        print("[WebViewBridge] url=\(payload.url)")
        print("[WebViewBridge] success=\(payload.success) openInBrowser=\(payload.openInBrowser) openInApp=\(payload.openInApp) title=\(payload.title) target=\(payload.target)")
        print("[WebViewBridge] ==========================================")
    }

    private static func parseUrlData(_ data: [String: Any]) -> UrlBridgeData {
        let target = (data["target"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedTarget = (target?.isEmpty == false) ? target! : "_blank"
        let openInApp = parseBool(data["openInApp"])
        let openInBrowser: Bool
        if openInApp {
            openInBrowser = false
        } else if data["openInBrowser"] != nil {
            openInBrowser = parseBool(data["openInBrowser"])
        } else {
            openInBrowser = resolvedTarget != "_self"
        }
        return UrlBridgeData(
            url: data["url"] as? String ?? "",
            success: parseBool(data["success"]),
            openInBrowser: openInBrowser,
            target: resolvedTarget,
            openInApp: openInApp,
            title: (data["title"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        )
    }

    private static func parseScheduleData(_ data: [String: Any]) -> ScheduleBridgeData {
        ScheduleBridgeData(
            success: parseBool(data["success"]),
            close: parseBool(data["close"])
        )
    }

    static func parseBool(_ value: Any?) -> Bool {
        if let bool = value as? Bool { return bool }
        if let number = value as? NSNumber { return number.boolValue }
        if let string = value as? String {
            return string == "true" || string == "1"
        }
        return false
    }

    static func parseInt(_ value: Any?) -> Int? {
        if let int = value as? Int { return int }
        if let number = value as? NSNumber { return number.intValue }
        if let double = value as? Double { return Int(double) }
        if let string = value as? String { return Int(string) }
        return nil
    }

    private static func openInBrowser(_ urlString: String, host: BridgeCallbackHost) {
        guard let url = URL(string: urlString) else {
            host.showBridgeMessage("Invalid URL")
            return
        }
        UIApplication.shared.open(url) { success in
            if !success {
                host.showBridgeMessage("Failed to open browser")
            }
        }
    }

    /** Opens dialer / mail / sms for non-http schemes from type 7 (e.g. Call 911 → tel:911). */
    private static func openAppScheme(_ urlString: String, host: BridgeCallbackHost) {
        guard let url = URL(string: urlString) else {
            host.showBridgeMessage("Invalid URL")
            return
        }
        UIApplication.shared.open(url) { success in
            if !success {
                host.showBridgeMessage("Unable to open link")
            }
        }
    }

    private static func isAppSchemeURL(_ urlString: String) -> Bool {
        guard !urlString.isEmpty,
              let url = URL(string: urlString),
              let scheme = url.scheme?.lowercased()
        else { return false }
        return scheme == "tel" || scheme == "mailto" || scheme == "sms"
    }

    private static func isValidHTTPURL(_ urlString: String) -> Bool {
        guard !urlString.isEmpty,
              let url = URL(string: urlString),
              let scheme = url.scheme?.lowercased(),
              (scheme == "http" || scheme == "https"),
              url.host != nil
        else { return false }
        return true
    }

    private static func actionLabel(_ action: BridgeAction) -> String {
        switch action {
        case .waitingRoom: return "Waiting room"
        case .schedule: return "Schedule"
        case .openScheduleLink: return "Schedule link"
        case .openNativeImagePicker: return "Photo library"
        case .openNativeVideoPicker: return "Video picker"
        case .openNativeFilePicker: return "File picker"
        case .openExternalLink: return "Open link"
        case .getNativeLocation: return "Location"
        case .openNativePdf: return "Document"
        }
    }
}
