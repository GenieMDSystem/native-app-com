# Teleconsult History — mobile integration guide

For **Android / iOS** developers integrating the Teleconsult History WebView.

RPM page that lists past teleconsultations. Open it in the same host WebView you already use for assessment / RPM.

Full bridge reference: [`NATIVE_EVENTS.md`](NATIVE_EVENTS.md)

---

## 1. Open Teleconsult History (URL)

Build this URL after login and load it in your host WebView.

### Template

```
{rpmBase}/#/webview/{clinicID}/{userID}/teleconsultation-history?fromWebView={platform}
```

| Part | Live | Local (debug) |
|------|------|----------------|
| `{rpmBase}` | `https://{subdomain}.geniemd.net/{folder}/rpm` | `http://localhost:4200/rpm` |
| `{clinicID}` | Logged-in profile clinic id | same |
| `{userID}` | Logged-in profile user id | same |
| `{platform}` | `android` or `ios` | same |

### Query params

| Param | Required | Notes |
|-------|----------|--------|
| `fromWebView` | **yes** | Must be `android` or `ios` so the web app uses the native bridge |

Do **not** add assessment-only query params on this link (`protocolName`, `patientLanguageID`, `patientOEMID`, `dependent`, `forWR`, `showCQ`, etc.).

### Examples

```
https://mhc.geniemd.net/apps2/rpm/#/webview/1000254/{userID}/teleconsultation-history?fromWebView=android
```

```
https://mhc.geniemd.net/apps2/rpm/#/webview/1000254/{userID}/teleconsultation-history?fromWebView=ios
```

---

## 2. Native events — what you already have vs what’s new

Web calls native the same way on **assessment and RPM** (including Teleconsult History):

```javascript
window.callNative(type, data);
// or
NativeApp.callback(JSON.stringify({ type, data }));
```

### Already defined (shared — RPM + assessment)

These events should **already** be on your host bridge. Keep them for both assessment and RPM WebViews. **Please confirm** types **4**, **5**, and **6** are present and wired to the correct callbacks.

| type | Typical use | Native action (existing) | Mobile action |
|------|-------------|---------------------------|---------------|
| **1** | Open waiting-room / URL | Open system browser or load in WebView (per `openInBrowser`) | Already defined |
| **2** | Close | Close WebView → native Home | Already defined |
| **3** | Open schedule / related link | Same open rules as type 1 | Already defined |
| **4** | Native photo picker | → `window.onNativeImagePicked` | Already defined — **confirm** |
| **5** | Native video picker | → `window.onNativeVideoPicked` | Already defined — **confirm** |
| **6** | Native file / document picker | → `window.onNativeFilePicked` | Already defined — **confirm** |

Teleconsult History still uses **type 1** and **type 2** with the existing rules. Types **3**–**6** stay on the shared bridge for other assessment / RPM flows.

### New for mobile to implement

| type | What to add |
|------|-------------|
| **1 + `openInApp`** | **Extension of type 1** (not a new type number). When `openInApp: true`, stack an in-app document viewer on top of the current WebView. |
| **7** | Open external http(s) or `tel:` / `mailto:` / `sms:` **without** closing the WebView |

Type **8** (location) is optional for History itself; implement if you share one WebView host for all destinations.

| type | What to add |
|------|-------------|
| **9** | Open a **base64 PDF** (Parkway CAS **e-MC** and **receipt** on the Review Session page) in the same stacked viewer as type 1 + `openInApp`. See [`NATIVE_EVENTS.md`](NATIVE_EVENTS.md#type-9--open-a-base64-pdf-open_native_pdf). |

Types 5–8 already exist on the host (video picker, file picker, open URL, location). Type **9** is the next free number.

---

## 3. Type 1 — new: `openInApp` (Teleconsult History documents)

History rows open e-MC / memo / referral / invoice / PDF with **type 1** plus `openInApp` and `title`.

This is the main **new** behavior for History on top of your existing type 1 handler.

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

| Field | Behavior |
|-------|----------|
| `url` | Document URL |
| `success` | `false` → show error / toast only |
| `openInApp` | `true` → push **stacked** native page (back + title + share). Takes priority over `openInBrowser`. **Do not close** the History WebView underneath. |
| `title` | Toolbar title (e.g. `e-MC`, `Memo`) |

**Share:** download and share the **local file**, not the URL string.

**Back:** pop the stacked viewer and return to History (parent WebView still open).

Existing type 1 without `openInApp` (browser / in-WebView open) should keep working as today for assessment and RPM.

---

## 4. Types 4 / 5 / 6 — already defined (confirm)

These pickers should **already** be implemented on the shared WebView bridge (assessment / RPM with `openPickerInNative`). They are not History-list-specific.

**Mobile team:** confirm each type is already defined and returns on the correct callback.

| type | Native UI | Web callback (JSON **string**) | Status |
|------|-----------|--------------------------------|--------|
| **4** | Take photo / photo library | `window.onNativeImagePicked(...)` | Already defined — **confirm** |
| **5** | Record video / video library / choose video file | `window.onNativeVideoPicked(...)` | Already defined — **confirm** |
| **6** | Document / files picker | `window.onNativeFilePicked(...)` | Already defined — **confirm** |

Register callbacks **before** the web page calls native. Do not answer video or files on `onNativeImagePicked`.

Success shape (all three):

```json
{
  "cancelled": false,
  "success": true,
  "files": [
    {
      "mimeType": "image/jpeg",
      "fileName": "native-photo.jpg",
      "dataUrl": "data:image/jpeg;base64,…"
    }
  ]
}
```

Cancel: `{ "cancelled": true, "success": false, "files": [] }`

---

## 5. Type 7 — new: open link without closing WebView

Unlike older type 1 / 3 browser opens that may return Home, type **7** opens a link and **keeps** the current WebView open (including Teleconsult History).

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

| URL / flag | Behavior |
|------------|----------|
| `openInBrowser: true` or `target: "_blank"` | System browser / Safari; WebView stays open |
| `target: "_self"` | Load inside same WebView |
| `tel:` / `mailto:` / `sms:` | System dialer / mail / SMS; WebView stays open |

---

## 6. Type 2 on History (existing)

Unchanged from your current close handling:

```json
{ "type": 2, "data": { "success": true } }
```

or `{ "close": true }` → close WebView → native Home. If a stacked `openInApp` doc is open, dismiss it too.

---

## 7. Host checklist (Teleconsult History)

1. User logged in (`clinicID`, `userID` available).
2. Build History URL with `fromWebView=android` or `ios`.
3. Open full-screen WebView with your existing bridge (`NativeApp` / `callNative`).
4. **Existing:** types **1** (non–openInApp), **2**, **3** work for assessment + RPM.
5. **Confirm existing:** types **4**, **5**, **6** (photo / video / file pickers + correct callbacks).
6. **New:** handle type **1** with `openInApp` + `title` (stack viewer; don’t close History).
7. **New:** implement type **7** on the same bridge.
8. **New:** implement type **9** (base64 PDF → stacked viewer) for CAS e-MC / receipt.

---

## 8. QA checklist

**History URL**

- [ ] Opens with correct `clinicID` / `userID` / `fromWebView`

**Existing bridge**

- [ ] Type **2** closes History → Home
- [ ] Type **1** without `openInApp` still behaves as before (assessment / RPM)
- [ ] Type **4** already defined → `onNativeImagePicked` (**confirm**)
- [ ] Type **5** already defined → `onNativeVideoPicked` (**confirm**)
- [ ] Type **6** already defined → `onNativeFilePicked` (**confirm**)

**New**

- [ ] Type **1** + `openInApp` + `title` stacks document; Back returns to History
- [ ] Share sends a **file**, not a URL
- [ ] Type **7** opens browser / tel / mailto / sms without closing History
- [ ] Type **9** opens the PDF in the stacked viewer; Back returns to Review Session; Share sends the **file**
