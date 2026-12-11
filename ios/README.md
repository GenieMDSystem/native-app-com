# iOS WebBridge

SwiftUI + WKWebView host that mirrors the Android app (`fromWebView=ios`).

Full Android detail (both branches): [`../WebViewBrowserBridge/README.md`](../WebViewBrowserBridge/README.md)  
Native events: [`../NATIVE_EVENTS.md`](../NATIVE_EVENTS.md)

## Run

1. Install **Xcode**
2. Open `ios/WebBridge.xcodeproj` from the repo root
3. Select simulator or signed device
4. Set Development Team in Signing & Capabilities
5. Run (⌘R)

Flow: Splash → Setup → Login → Home → WebView.

Login has username/password **or** a **User ID** field. User ID calls `GET /ivisit.ComV5.00/resources/Profile/{userID}` (same Profile API as after ValidateLogin) and then opens Home.

### Setup folders

| Field | Required | Default |
|-------|----------|---------|
| Subdomain | yes | `mhc` |
| **Folder 1** | yes | `apps1` |
| **Folder 2** | optional | `apps2` (clear to disable) |

If **both** Folder 1 and Folder 2 are saved, Home shows a switch:

`apps1` ⇄ `apps2`

Same pattern as **Live ⇄ Local**. WebView URLs use the selected folder.

DEBUG: **Live ⇄ Local** toggle. Release always uses live hosts.  
**Legacy WebView** toggle reproduces the photo-picker hang vs current `BridgeWebView`.

---

## Shared links (merged branch)

| Home link | Notes |
|-----------|-------|
| **Visit Doctor Now** | Minimal always-on params; optional checkboxes (`dependent`, `ignoreLocationCheck`, `showCQ`); no `protocolName` / `forWR` / `disableCamera` |
| **Schedule Visit Now** | Full assessment params incl. `protocolName`, `disableCamera` |
| **Schedules List**, **Manage Profiles**, **Teleconsult History** | RPM webview links (`fromWebView` only) |

Only `fromWebView` differs (`ios` vs `android`). Optional Visit Doctor params and **Shrink viewport when keyboard opens** come from `visit-doctor-optional-params`; the other links, dual folders and stacked documents come from `v2-splash-login-page`.

#### Visit Doctor (optional params)

```
{assessmentBase}/#/protocol/{clinicID}/consent/{userID}
  ?patientLanguageID={languageId}
  &patientOEMID={oemID}
  &fromWebView=ios
  &openPickerInNative=true
  [&dependent=true]            // optional checkbox
  [&ignoreLocationCheck=true]  // optional checkbox
  [&showCQ=true]               // optional checkbox
```

Always included: `fromWebView`, `openPickerInNative`. Optional flags are appended only when selected on Home. `protocolName`, `disableCamera` and `forWR` are **not** added.

Multi-clinic: path `{clinicID}` = selected clinic id, plus `multiClinic=true&masterClinic={profileClinicID}`.

#### Schedule Visit Now

```
{assessmentBase}/#/protocol/{clinicID}/consent/{userID}
  ?patientLanguageID={languageId}
  &patientOEMID={oemID}
  &protocolName=Revamp%20Scheudle%20a%20TeleConsultation
  &dependent=true
  &fromWebView=ios
  &ignoreLocationCheck=true
  &disableCamera=true
  &openPickerInNative=true
```

#### Schedules List (`patient-schedule`) — extra RPM link

```
{rpmBase}/#/webview/{clinicID}/{userID}/patient-schedule
  ?fromWebView=ios
```

#### Manage Profiles (`manage-profiles`) — extra RPM link

```
{rpmBase}/#/webview/{clinicID}/{userID}/manage-profiles
  ?fromWebView=ios
```

#### Teleconsult History (`teleconsultation-history`) — extra RPM link

```
{rpmBase}/#/webview/{clinicID}/{userID}/teleconsultation-history
  ?fromWebView=ios
```

Only query param on RPM links: `fromWebView`. Live base: `https://{subdomain}.geniemd.net/{folder}/rpm`. Local: `http://localhost:4200/rpm`.

| Param | Visit Doctor | Schedule Visit | Schedules / Profiles / History |
|-------|--------------|----------------|--------------------------------|
| `protocolName` | no | yes | no |
| `dependent` | optional | yes | no |
| `fromWebView` | yes | yes | yes |
| `ignoreLocationCheck` | optional | yes | no |
| `disableCamera` | no | yes | no |
| `openPickerInNative` | yes | yes | no |
| `showCQ` | optional | no | no |
| `forWR` | no | no | no |

`showCQ=true` → PTX forwards so RMX shows the connect queue page.

Home also has **Shrink viewport when keyboard opens** (not a URL param). It is **not required** and defaults **off**: the keyboard overlays the WebView. Check it only if you want the WKWebView height to shrink so the layout viewport sits above the keyboard.

---

## Native bridge (types 1–8)

Full payloads, pickers, `openInApp`, `tel:` / `mailto:` / `sms:`, and JS helper:

**[`../NATIVE_EVENTS.md`](../NATIVE_EVENTS.md)**

Same contract as Android. Web: `NativeApp.callback(...)` or `window.callNative(type, data)`.

Handler: `BrowserBridge.handle(json:host:)` in `BrowserBridge.swift`. Must match PTX `bridge-action.constant.ts`.

| type | Meaning | Native → web |
|------|---------|--------------|
| 1 | Waiting room **or** stacked in-app document | — |
| 2 | Close WebView | — |
| 3 | Open schedule link | — |
| 4 | Photo picker | `window.onNativeImagePicked` |
| 5 | Video picker (Record / Library / File) | `window.onNativeVideoPicked` |
| 6 | Document picker | `window.onNativeFilePicked` |
| 7 | Open http(s) or `tel:` / `mailto:` / `sms:` | — (does not close) |
| 8 | Current location | `window.onNativeLocation` |

Types 4–6 are separate. Callbacks are **JSON strings**. Register `window.onNative*` before sending.

---

## Native logs

Filter Xcode console for **`[WebViewBridge]`**.
