# WebViewBrowserBridge

Kotlin Android app that:

1. Saves environment config (subdomain + folder) and user session
2. Builds WebView URLs from that data
3. Hosts those pages in a native WebView with a **JavaScript bridge** (`NativeApp`)

This README matches the PTX host-link / bridge docs and covers both native branches:

- **Branch A** `v2-splash-login-page` — **Parkway** WebView links
- **Branch B** `visit-doctor-optional-params` — **GenieMD** WebView links (this sample)

| File | Role |
|------|------|
| [`../NATIVE_EVENTS.md`](../NATIVE_EVENTS.md) | Native events types 1–8 (Android + iOS) |
| `AppDestinations.kt` | Builds Visit Doctor / Schedule Visit / Schedules List URLs |
| `BrowserBridge.kt` | `NativeApp.callback` types 1–8 |
| `WebViewActivity.kt` | Full-screen WebView + native pickers |
| `MainActivity.kt` | Home buttons |
| `NativeLocationHelper.kt` | Type 8 location |

Must stay aligned with PTX:

- `assessment-query-params.service.ts`
- `bridge-action.constant.ts`
- `utility.ts` (`callNativeBridge`, `buildWaitingRoomConnectUrl`)

---

## Local hosts

| App | Dev server | Emulator forward |
|-----|------------|------------------|
| Assessment (PTX) | `http://localhost:4201` | `adb reverse tcp:4201 tcp:4201` |
| RPM (schedules + WR connect) | `http://localhost:4200/rpm` | `adb reverse tcp:4200 tcp:4200` |

```bash
adb reverse tcp:4200 tcp:4200
adb reverse tcp:4201 tcp:4201
```

Setup defaults (current v2 sample): `subdomain=mhc`, `folder=apps2` → `https://mhc.geniemd.net/apps2`.

```xml
<string name="default_subdomain">mhc</string>
<string name="default_folder">apps2</string>
```

---

## Shared links by native branch

| Branch | Audience / links | Home | Notes |
|--------|------------------|------|-------|
| **A** `v2-splash-login-page` | **Parkway** WebView links | Visit Doctor Now, Schedule Visit Now, Schedules List, Manage Profiles, Teleconsult History | Full fixed Parkway query set (`protocolName`, `forWR`, `showCQ`, `disableCamera`, …) |
| **B** `visit-doctor-optional-params` | **GenieMD** WebView links | Visit Doctor + Logout only | Minimal always-on params; optional Home checkboxes / inputs. Never auto-sends `forWR` / `showCQ` / `disableCamera` |

### This branch (`visit-doctor-optional-params`)

Home follows **Branch B** (GenieMD WebView links): **Visit Doctor** + **Logout** only.
Optional query UI: `dependent`, `ignoreLocationCheck`, `protocolName` (checkbox + text — run a **specific assessment**), `multiClinic` (checkbox + `masterClinic` text).
Text fields are **hidden** until their checkbox is enabled; params are appended only when enabled **and** the value is non-empty.
Also keeps dual folders, Live/Local, shrink-viewport, close button, and stacked `openInApp` from the v2 merge.

### Path params (assessment links)

| Path segment | Description |
|--------------|-------------|
| `{clinicID}` | Clinic for the protocol route. Single-clinic: profile clinic id. Multi-clinic: **selected** clinic id (not the profile/master clinic). |
| `consent` | Starts at the consent screen. |
| `{userID}` | Logged-in patient / profile user id from native login. |

### Path params (RPM webview links)

| Path segment | Description |
|--------------|-------------|
| `{clinicID}` | Clinic id for the RPM webview |
| `{userID}` | Logged-in user id |
| `patient-schedule` | Schedules list route |
| `manage-profiles` | Manage profiles (dependents / account) |
| `teleconsultation-history` | Teleconsultation history list |

---

## Branch A — `v2-splash-login-page` (Parkway links)

**Parkway** native WebView destinations: full home button set with fixed assessment / RPM query strings used by the Parkway host flow.

Builders (reference on that branch): `visitDoctorUrl`, `scheduleVisitUrl`, `schedulesListUrl`, `manageProfilesUrl`, `teleconsultationHistoryUrl` in `AppDestinations.kt`.

### 1. Visit Doctor Now (waiting room / teleconsult)

```
{assessmentBase}/#/protocol/{clinicID}/consent/{userID}
  ?patientLanguageID={languageId}
  &patientOEMID={oemID}
  &protocolName=Revamp%20TeleConsultation
  &dependent=true
  &fromWebView=android
  &ignoreLocationCheck=true
  &disableCamera=true
  &openPickerInNative=true
  &forWR=true
  &showCQ=true
```

### 2. Schedule Visit Now

```
{assessmentBase}/#/protocol/{clinicID}/consent/{userID}
  ?patientLanguageID={languageId}
  &patientOEMID={oemID}
  &protocolName=Revamp%20Scheudle%20a%20TeleConsultation
  &dependent=true
  &fromWebView=android
  &ignoreLocationCheck=true
  &disableCamera=true
  &openPickerInNative=true
```

No `forWR` / `showCQ` on Schedule Visit.

### 3. Schedules List (`patient-schedule`) — RPM webview

Opens the RPM patient schedule list (not an assessment protocol).

```
{rpmBase}/#/webview/{clinicID}/{userID}/patient-schedule
  ?fromWebView=android
```

### 4. Manage Profiles (`manage-profiles`) — RPM webview

```
{rpmBase}/#/webview/{clinicID}/{userID}/manage-profiles
  ?fromWebView=android
```

### 5. Teleconsult History (`teleconsultation-history`) — RPM webview

```
{rpmBase}/#/webview/{clinicID}/{userID}/teleconsultation-history
  ?fromWebView=android
```

| | Live | Local |
|-|------|-------|
| Base | `https://{subdomain}.geniemd.net/{folder}/rpm` | `http://localhost:4200/rpm` |
| Schedules | `…/rpm/#/webview/{clinicID}/{userID}/patient-schedule?fromWebView=android` | same on `localhost:4200/rpm` |
| Manage Profiles | `…/manage-profiles?fromWebView=android` | same |
| Teleconsult History | `…/teleconsultation-history?fromWebView=android` | same |

Only query param on RPM webview links: **`fromWebView`**. No `protocolName`, `forWR`, `showCQ`, `openPickerInNative`, etc.

| Param on v2 | Visit Doctor | Schedule Visit | Schedules / Profiles / History |
|-------------|--------------|----------------|--------------------------------|
| `patientLanguageID` | yes | yes | no |
| `patientOEMID` | yes | yes | no |
| `protocolName` | yes | yes | no |
| `dependent` | yes (always) | yes (always) | no |
| `fromWebView` | yes | yes | yes |
| `ignoreLocationCheck` | yes (always) | yes (always) | no |
| `disableCamera` | yes | yes | no |
| `openPickerInNative` | yes | yes | no |
| `forWR` | yes | no | no |
| `showCQ` | yes | no | no |

**Examples** (`subdomain=mhc`, `folder=apps2`, `clinicID=1000254`, `languageId=1`, `oemID=100`):

**Visit Doctor:**
```
https://mhc.geniemd.net/apps2/assessment/#/protocol/1000254/consent/0b4a…?patientLanguageID=1&patientOEMID=100&protocolName=Revamp%20TeleConsultation&dependent=true&fromWebView=android&ignoreLocationCheck=true&disableCamera=true&openPickerInNative=true&forWR=true&showCQ=true
```

**Schedule Visit:**
```
https://mhc.geniemd.net/apps2/assessment/#/protocol/1000254/consent/0b4a…?patientLanguageID=1&patientOEMID=100&protocolName=Revamp%20Scheudle%20a%20TeleConsultation&dependent=true&fromWebView=android&ignoreLocationCheck=true&disableCamera=true&openPickerInNative=true
```

**Schedules List:**
```
https://mhc.geniemd.net/apps2/rpm/#/webview/1000254/0b4a…/patient-schedule?fromWebView=android
```

**Manage Profiles:**
```
https://mhc.geniemd.net/apps2/rpm/#/webview/1000254/0b4a…/manage-profiles?fromWebView=android
```

**Teleconsult History:**
```
https://mhc.geniemd.net/apps2/rpm/#/webview/1000254/0b4a…/teleconsultation-history?fromWebView=android
```

---

## Branch B — `visit-doctor-optional-params` (GenieMD WebView links)

**GenieMD** native WebView destinations for this sample host: lean Visit Doctor URL with optional query controls.

Home UI: **Visit Doctor** + **Logout**. Optional query controls are checkboxes (and checkbox + text where noted). Params are appended **only when enabled** (and when a text value is non-empty). Unchecked → not sent. Text fields stay **hidden** until their checkbox is on.

### Visit Doctor — always included

```
{assessmentBase}/#/protocol/{clinicID}/consent/{userID}
  ?patientLanguageID={languageId}
  &patientOEMID={oemID}
  &fromWebView=android
  &openPickerInNative=true
```

- `disableCamera`, `forWR`, and `showCQ` are **not** on Home and are **never** added to the URL.
- This branch does **not** ship Schedule Visit, Schedules List, Manage Profiles, or Teleconsult History home buttons.

### Optional Home controls

| Control | UI | Appended when |
|---------|----|----------------|
| Dependent | checkbox | checked → `&dependent=true` |
| Ignore location check | checkbox | checked → `&ignoreLocationCheck=true` |
| Protocol name | checkbox + text field | checked **and** text non-empty → `&protocolName={URL-encoded value}` (runs that **specific assessment**) |
| Multi-clinic | checkbox + `masterClinic` text | checked **and** `masterClinic` non-empty → `&multiClinic=true&masterClinic={value}` |

**Always (no optional flags):**

```
…/consent/{userID}?patientLanguageID=1&patientOEMID=100&fromWebView=android&openPickerInNative=true
```

**Optional flags + fields filled:**

```
…/consent/{userID}?patientLanguageID=1&patientOEMID=100&fromWebView=android&openPickerInNative=true
  &dependent=true
  &ignoreLocationCheck=true
  &protocolName=Revamp%20TeleConsultation
  &multiClinic=true
  &masterClinic=1000254
```

### Multi-clinic (when enabled on Home)

- Path `{clinicID}` = clinic used in the route (typically the **selected** clinic)
- Query (only if multi-clinic checkbox is on **and** masterClinic has a value):
  `multiClinic=true&masterClinic={enteredMasterClinicId}`

```
…/#/protocol/{clinicID}/consent/{userID}
  ?patientLanguageID={languageId}
  &patientOEMID={oemID}
  &fromWebView=android
  &openPickerInNative=true
  &multiClinic=true
  &masterClinic={masterClinic}
```

Do **not** enable multi-clinic / leave masterClinic empty for a single-clinic user — those params will not be sent.

### WebView option (not a URL param)

| Checkbox | Default | When unchecked | When checked |
|----------|---------|----------------|--------------|
| Shrink viewport when keyboard opens | **off** | Keyboard overlays the WebView | WebView height shrinks with the IME |

Cached in native prefs and passed into `WebViewActivity` — not part of the PTX query string.

| Param on visit-doctor branch | Always | Optional checkbox | Optional checkbox + text | Not used |
|------------------------------|--------|-------------------|--------------------------|----------|
| `patientLanguageID` | yes | | | |
| `patientOEMID` | yes | | | |
| `fromWebView` | yes | | | |
| `openPickerInNative` | yes | | | |
| `dependent` | | yes | | |
| `ignoreLocationCheck` | | yes | | |
| `protocolName` | | | yes | |
| `multiClinic` / `masterClinic` | | | yes (both together) | |
| `disableCamera` | | | | not added |
| `forWR` | | | | not added |
| `showCQ` | | | | not added |

---

## Query params — detailed reference

##### `patientLanguageID`

- **Type:** string number (e.g. `1`)
- **Source:** native profile `languageId`
- **Purpose:** Selects the Language API locale for assessment copy.
- **Branches:** always on assessment links (both branches). Not on Schedules List.

##### `patientOEMID`

- **Type:** string number (e.g. `100`, `110`)
- **Source:** native profile `oemID`
- **Purpose:** OEM / brand context for clinic config and localization.
- **Branches:** always on assessment links (both branches). Not on Schedules List.

##### `protocolName`

- **Type:** URL-encoded protocol title
- **Examples:** `Revamp%20TeleConsultation`, `Revamp%20Scheudle%20a%20TeleConsultation`
- **Purpose:** Run a **specific assessment** — tells PTX which protocol / assessment definition to load. Must match Protocol Designer (GenieMD) exactly. Without it, the clinic / route default protocol is used.
- **Branches:** always on **Branch A (Parkway)** Visit + Schedule; optional checkbox + text on **Branch B (GenieMD)** Visit Doctor (sent only when enabled and non-empty). Not on Schedules List.
- **Note:** Spaces must be `%20` (native encodes the text field).

##### `dependent`

- **Type:** `true` \| `1` \| `yes` → dependent flow
- **Purpose:** Caregiver-for-another-patient assessment instead of self.
- **Branches:** always on **v2** Visit/Schedule; optional checkbox on **visit-doctor-optional-params**

##### `fromWebView`

- **Type:** `android` (this app) \| `ios` (iOS host)
- **Purpose:** Marks the session as inside a native WebView. When set:
  - External links go through the native bridge
  - Waiting-room / schedule open uses bridge types 1 / 3
  - With `disableCamera` + `openPickerInNative` enables native media pickers
- **Branches:** always on all links including **Schedules List**

##### `ignoreLocationCheck`

- **Type:** `true`
- **Purpose:** Skips the web geolocation gate (native type 8 can still provide location).
- **Branches:** always on **v2** Visit/Schedule; optional checkbox on **visit-doctor-optional-params**

##### `disableCamera`

- **Type:** `true`
- **Purpose:** Hides in-page “Take Photo” / camera capture UI; prefer file / native picker.
- **Branches:** **v2** Visit + Schedule only. Hidden on **visit-doctor-optional-params**. Not on Schedules List.

##### `openPickerInNative`

- **Type:** `true`
- **Purpose:** Web must **not** open `<input type="file">`. Use bridge types **4 / 5 / 6**.
- **Required for native image library in PTX:** `fromWebView` + `disableCamera` + `openPickerInNative`
- **Branches:** always on assessment links (both branches). Not on Schedules List.
- **Why:** Avoids iOS WKWebView freezes with Limited Photos access.

##### `forWR`

- **Type:** `true`
- **Purpose (for Waiting Room):**
  1. Forces waiting-room encounter type/status on submit
  2. After provider notify, opens the waiting-room connect URL (bridge type 1)
- Does **not** create `Meetings/Create` by itself.
- **Branches:** **v2 Visit Doctor only**

##### `showCQ`

- **Type:** `true`
- **Purpose (show Connect Queue):** PTX forwards `&showCQ=true` onto the WR connect URL so RMX shows the connect queue page (“Connecting to a Doctor”).
- **Branches:** **v2 Visit Doctor only**

##### `multiClinic` / `masterClinic`

- **`multiClinic=true`:** path clinic is the selected clinic for the visit
- **`masterClinic={id}`:** profile / master clinic id (Home text field on Branch B)
- **Branches:** optional checkbox + `masterClinic` text on **visit-doctor-optional-params** — both query params are sent together only when the checkbox is on **and** `masterClinic` is non-empty. Also valid if v2 sends them.
- Do not send for single-clinic users

---

## Native bridge events

Full payloads, pickers, `openInApp`, `tel:` / `mailto:` / `sms:`, and JS helper:

**[`../NATIVE_EVENTS.md`](../NATIVE_EVENTS.md)**

Web → native: `window.callNative(type, data)` or `NativeApp.callback(JSON.stringify({ type, data }))`.

Handler: `BrowserBridge.callback(json)` in `BrowserBridge.kt`. Must match PTX `bridge-action.constant.ts`.

`fromWebView=android` on Visit Doctor / Schedule Visit URLs.

| type | Constant | Meaning | Native → web |
|------|----------|---------|--------------|
| 1 | `WAITING_ROOM` | Waiting-room URL **or** stacked in-app document | — |
| 2 | `SCHEDULE` | Close WebView → home | — |
| 3 | `OPEN_SCHEDULE_LINK` | Open schedule URL | — |
| 4 | `OPEN_NATIVE_IMAGE_PICKER` | Photo picker | `window.onNativeImagePicked` |
| 5 | `OPEN_NATIVE_VIDEO_PICKER` | Video picker (Record / Library / File) | `window.onNativeVideoPicked` |
| 6 | `OPEN_NATIVE_FILE_PICKER` | Document picker | `window.onNativeFilePicked` |
| 7 | `OPEN_EXTERNAL_LINK` | Open http(s) or `tel:` / `mailto:` / `sms:` | — (WebView stays open) |
| 8 | `GET_NATIVE_LOCATION` | Current GPS | `window.onNativeLocation` |

Types **4 / 5 / 6** are separate. Callbacks pass a **JSON string**. Register handlers before calling native.

### Security notes

- Only expose types 1–8.
- Validate URLs (`http` / `https` with a host, or allowed app schemes) before opening.
- Prefer trusted origins only.
- Keep ProGuard rules for `@JavascriptInterface` if minify is enabled.

---

## App flow

```
Launcher → Setup (first time) → Login → Home → WebView
                                      ↑___________|
                                   type 2 close / logout
```

- **Login:** username/password (`ValidateLogin` then `GET /resources/Profile/{token}`) **or** User ID (`GET /resources/Profile/{userID}`)
- **This branch (Branch B — GenieMD WebView links) home:** Visit Doctor + Logout; optional `dependent` / `ignoreLocationCheck` / `protocolName` (specific assessment) / `multiClinic`+`masterClinic`; shrink-viewport option  
- **Logout:** clears session only; config remains  

---

## Logcat

Filter tag: **`WebViewBridge`**

Useful messages: URL loads, bridge callbacks, browser launch, permission / file-chooser events.

iOS mirror: [`../ios/README.md`](../ios/README.md) (`fromWebView=ios`).
