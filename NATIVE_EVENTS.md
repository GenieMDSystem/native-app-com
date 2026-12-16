# Native events (types 1–9)

Shared by Android and iOS on `v2-splash-login-page` and `visit-doctor-optional-params`.

The **payloads are the same**. Only host URLs differ (`fromWebView=android` vs `fromWebView=ios`) and which native APIs implement each type.

Web → native from a page loaded in the host WebView:

```javascript
window.callNative(type, data);
// or
NativeApp.callback(JSON.stringify({ type, data }));
```

Must match PTX `bridge-action.constant.ts`.

| | Android | iOS |
|--|---------|-----|
| Handler | `BrowserBridge.callback(json)` in `BrowserBridge.kt` | `BrowserBridge.handle(json:host:)` in `BrowserBridge.swift` |
| Host | `WebViewActivity` | `BridgeWebView` / `LegacyBridgeWebView` |
| Logs | Logcat tag **`WebViewBridge`** | Xcode **`[WebViewBridge]`** |
| External http | System browser | Safari |
| Photo library | Android photo picker | `PHPickerViewController` |
| Take / record camera | `TakePicture` / `CaptureVideo` | `UIImagePickerController` |
| Files | `GetContent` | `UIDocumentPickerViewController` |

| type | Constant | Meaning | Native → web |
|------|----------|---------|--------------|
| 1 | `WAITING_ROOM` | Waiting-room URL **or** stacked in-app document | — |
| 2 | `SCHEDULE` | Close WebView → home | — |
| 3 | `OPEN_SCHEDULE_LINK` | Open schedule URL | — |
| 4 | `OPEN_NATIVE_IMAGE_PICKER` | Photo picker | `window.onNativeImagePicked` |
| 5 | `OPEN_NATIVE_VIDEO_PICKER` | Video picker | `window.onNativeVideoPicked` |
| 6 | `OPEN_NATIVE_FILE_PICKER` | Document picker | `window.onNativeFilePicked` |
| 7 | `OPEN_EXTERNAL_LINK` | Open http(s) or `tel:` / `mailto:` / `sms:` | — (WebView stays open) |
| 8 | `GET_NATIVE_LOCATION` | Current GPS | `window.onNativeLocation` |
| 9 | `OPEN_NATIVE_PDF` | Base64 PDF → stacked in-app viewer (RMX CAS e-MC / receipt) | — (WebView stays open) |

Types **4 / 5 / 6** are separate. Never answer video or documents on `onNativeImagePicked`.

Picker and location callbacks always pass a **JSON string**. Register the handler **before** calling native:

```javascript
window.onNativeImagePicked(JSON.stringify({ ... }))
window.onNativeVideoPicked(JSON.stringify({ ... }))
window.onNativeFilePicked(JSON.stringify({ ... }))
window.onNativeLocation(JSON.stringify({ ... }))
```

---

## Type `1` — Waiting room / in-app doc (`WAITING_ROOM`)

Used after provider notify when `forWR=true`, and for teleconsult document links (e-MC, memo, referral, invoice) as a stacked native screen.

**Waiting room / external browser:**

```json
{
  "type": 1,
  "data": {
    "url": "https://…/rpm/#/…/connect?type=video&status=waitingroom&showCQ=true",
    "success": true,
    "openInBrowser": true
  }
}
```

**Stacked in-app document:**

```json
{
  "type": 1,
  "data": {
    "url": "https://…/document.pdf",
    "success": true,
    "title": "e-MC",
    "openInApp": true
  }
}
```

| Field | Description |
|-------|-------------|
| `url` | Waiting-room connect URL or document URL |
| `success` | `false` → error toast only |
| `openInBrowser` | `true` → system browser / Safari, then close WebView → home. `false` → same WebView |
| `openInApp` | `true` → push a **stacked native page on top of the current WebView** (does **not** close it). Toolbar: back, `title`, share. Takes priority over `openInBrowser`. |
| `title` | Toolbar title when `openInApp` is true (e.g. `e-MC`, `Memo`) |

**Share (toolbar):** downloads the document and shares the **local file** (PDF/image/etc.), not the URL. PDFs render natively in the stacked viewer.

`tel:` / `mailto:` / `sms:` open the system app and leave the WebView open.

---

## Type `2` — Close WebView (`SCHEDULE`)

```json
{ "type": 2, "data": { "success": true } }
```

or `{ "close": true }`. Either flag true → close WebView → home (and dismiss any stacked docs).

---

## Type `3` — Open schedule link (`OPEN_SCHEDULE_LINK`)

Same open rules as type 1 (browser vs WebView, then home when opening the browser). Also supports `openInApp` and `tel:` / `mailto:` / `sms:`.

```json
{
  "type": 3,
  "data": {
    "url": "https://example.com/schedule/1",
    "success": true,
    "openInBrowser": true
  }
}
```

---

## Type `4` — Native photo picker (`OPEN_NATIVE_IMAGE_PICKER`)

Use when `openPickerInNative=true`. Do **not** open `<input type="file">`.

Chooser: **Take Photo** / **Photo Library**.

```json
{
  "type": 4,
  "data": {
    "accept": "image/*",
    "source": "camera-or-library",
    "multiple": false
  }
}
```

| Field | Required | Description |
|-------|----------|-------------|
| `accept` | no | Logged; native always picks images |
| `source` | no | Logged; always shows Take Photo + Photo Library |
| `multiple` | no | `true` allows multiple library photos; camera always one file |

**Receive:** `window.onNativeImagePicked(jsonString)`

Success:

```json
{
  "cancelled": false,
  "success": true,
  "files": [
    {
      "mimeType": "image/jpeg",
      "fileName": "native-photo.jpg",
      "dataUrl": "data:image/jpeg;base64,/9j/4AAQ..."
    }
  ]
}
```

Cancel: `{ "cancelled": true, "success": false, "files": [] }`

---

## Type `5` — Native video picker (`OPEN_NATIVE_VIDEO_PICKER`)

Answers on `window.onNativeVideoPicked` only.

| Chooser option | Source |
|----------------|--------|
| Record Video | Device camera (+ microphone) |
| Video Library | Photos picker, videos only |
| Choose File | Files picker, video types |

```json
{
  "type": 5,
  "data": {
    "accept": "video/*",
    "source": "camera-or-library",
    "multiple": false
  }
}
```

`multiple` ignored; always one video. Same `files[]` shape (`mimeType` e.g. `video/mp4`).

---

## Type `6` — Native document picker (`OPEN_NATIVE_FILE_PICKER`)

→ `window.onNativeFilePicked`

```json
{
  "type": 6,
  "data": {
    "accept": "*/*",
    "source": "files",
    "multiple": false
  }
}
```

Same `files[]` shape (`mimeType` e.g. `application/pdf`).

---

## Type `7` — Open a URL (`OPEN_EXTERNAL_LINK`)

Does **not** close the WebView (unlike types 1 / 3 for http browser opens). Also supports `openInApp`.

**http(s):**

```json
{
  "type": 7,
  "data": {
    "url": "https://example.com",
    "success": true,
    "openInBrowser": true,
    "target": "_blank"
  }
}
```

**App schemes:**

```json
{ "type": 7, "data": { "url": "tel:911", "success": true } }
```

```json
{ "type": 7, "data": { "url": "mailto:support@example.com", "success": true } }
```

```json
{ "type": 7, "data": { "url": "sms:+15555550100", "success": true } }
```

| Field / URL | Behavior |
|-------------|----------|
| `target: "_blank"` or `openInBrowser: true` | System browser / Safari; keep WebView open |
| `target: "_self"` | Load inside same WebView |
| `openInApp: true` | Stacked in-app viewer (back + `title` + share **file**) |
| `tel:` | System dialer (Call 911) |
| `mailto:` | System mail |
| `sms:` | System SMS |

In-page `<a href="tel:…">` (and mailto/sms) are intercepted the same way.

---

## Type `8` — Current location (`GET_NATIVE_LOCATION`)

```json
{
  "type": 8,
  "data": {
    "enableHighAccuracy": false,
    "timeout": 30000
  }
}
```

**Receive:** `window.onNativeLocation(jsonString)`

Granted: `{ "success": true, "latitude": 37.77, "longitude": -122.42 }`  
Failed: `{ "success": false, "code": 1 }` (`1` denied, `2` unavailable, `3` timeout)

---

## Type `9` — Open a base64 PDF (`OPEN_NATIVE_PDF`)

Used by RMX Teleconsult History for **Parkway CAS** e-MC and receipt. The CAS API returns the PDF as base64, not a URL, and a WebView cannot render PDFs or `blob:` / `data:` PDF URLs, so the page hands the bytes to native.

```json
{
  "type": 9,
  "data": {
    "fileName": "mc-894.pdf",
    "contentType": "application/pdf",
    "pdfBase64": "JVBERi0xLjcg…",
    "title": "e-MC"
  }
}
```

| Field | Description |
|-------|-------------|
| `pdfBase64` | Raw base64, no `data:` prefix. Required. |
| `contentType` | Must contain `pdf`. |
| `fileName` | Used for the cache file name (sanitized, `.pdf` forced). |
| `title` | Toolbar title (e.g. `e-MC`, `Receipt`). |

Native decodes it, checks it starts with `%PDF`, writes it to app cache, then shows it in the **same stacked in-app viewer as type 1 + `openInApp`** (back, `title`, share the **file**). The WebView underneath stays open. No native → web callback.

| | Android | iOS |
|--|---------|-----|
| Cache file | `cacheDir/docs/cas-<ms>-<name>.pdf` | `tmp/cas-docs/cas-<ms>-<name>.pdf` |
| Viewer | `openStackedInApp("file://…", title)` → `PdfRenderer` | `openStackedInApp(url: "file://…", title:)` → same `WebViewScreen` |
| Cleanup | `cas-*` files older than 1 h deleted on the next call | same |
| Limit | 25 MB decoded | 25 MB decoded |

Do **not** log the full payload (patient document). Both hosts log only the first 300 characters.

---

## Example helper

```javascript
function sendToNative(type, data) {
  if (window.NativeApp && window.NativeApp.callback) {
    window.NativeApp.callback(JSON.stringify({ type: type, data: data }));
  } else if (typeof window.callNative === "function") {
    window.callNative(type, data);
  } else {
    console.warn("Native bridge not available");
  }
}

sendToNative(2, { close: true });
sendToNative(1, { url: "https://example.com", success: true, openInBrowser: true });
sendToNative(1, { url: "https://example.com/doc.pdf", success: true, title: "e-MC", openInApp: true });
sendToNative(4, { accept: "image/*", multiple: false });
sendToNative(5, { accept: "video/*", source: "camera-or-library", multiple: false });
sendToNative(6, { accept: "*/*", source: "files", multiple: false });
sendToNative(7, { url: "tel:911", success: true });
sendToNative(8, { enableHighAccuracy: false, timeout: 30000 });
sendToNative(9, { fileName: "mc-894.pdf", contentType: "application/pdf", pdfBase64: "JVBERi0…", title: "e-MC" });
```
