# Launch checklist — Ganesh Gallery v1.1 (2026-12-12)

## 1. App functionality
- App opens without crashing: PASS — cold start ~1.3s on Motorola Edge 50 Fusion (3 runs 1316/1278/1229ms TotalTime), release build installed and launched.
- All buttons work: PARTIAL — extensive buttons exercised across sessions (viewer, editor tabs/sliders, info sheet, menus, AI tools). Not exhaustively tapped (see unverified list below).
- Navigation between screens: PASS — viewer/detail/editor/tools/slideshow transitions verified across sessions; system Back verified from viewer (incl. reopen-after-Back B07), editor (discard confirm), long-press preview, AI tool screens have root BackHandlers.
- Login/registration: N/A — no accounts by design.
- Data saves correctly: PASS — ratings persisted to prefs and survived force-stop (verified end-to-end); captions/albums/vault use the same prefs+file mechanisms. Edited copies save to MediaStore (verified in earlier sessions).
- Data remains after closing/reopening: PASS — verified via rating persistence + onboarding-seen persistence across reinstalls/launches.
- Search and filters: PASS (earlier sessions) — text search, smart keywords, library filters. Empty-result state exists in code; not re-screenshotted this pass.
- Notifications work: PARTIAL — permission declared + requested only when the Rediscovery toggle is turned on; service code posts via NotificationManager with channel; not end-to-end exercised (toggle + forced job run not done while device in active owner use).
- Internet errors handled: PASS by code — Places tiles fail soft to dots (catch → null), WebDAV failures toast, ML Kit calls fail soft to empty/fallbacks. Not exercised with radios off this pass.
- Back button: PASS — multiple device-verified cases (see Navigation).

## 2. UI/UX
- Professional design: subjective — Liquid Glass theme consistent; onboarding added this pass.
- No overlapping text/buttons: one fixed — onboarding Continue was covered by the floating tab bar (fixed by hiding tab bar during onboarding). Styles tab sliders were below the fold (fixed by taller panel, verified).
- Different screen sizes: NOT VERIFIED — single device available; wm-size resize test not run (device in active use).
- Dark/light themes: PARTIAL — Light verified extensively; Dark palette is the default path in most testing (device system dark?). Explicit Light/Dark/Dynamic toggling not screenshotted this pass; Dynamic (Monet) implemented, unverified visually.
- Loading indicators: PASS in code — spinners/progress on editor saves, exports, indexing, cleanup analysis.
- Empty states: PASS in code — search no-results, empty albums/vault/cleanup states exist.
- Animations smooth: subjective; hero transitions + spring tab pills in place.

## 3. Security & privacy
- No passwords/API keys exposed: PASS — grep-verified (only UI label + crypto API names match). No API keys exist (ML Kit on-device via Play services).
- User information protected: PASS — allowBackup=false, FileProvider limited to cache/share+scan, exported surface minimal, VIEW/SEND content-only + capped (B16), cleartext only for user-configured WebDAV (documented in manifest).
- Permissions only when necessary: PASS — photo access on demand (Allow vs Pick), location only for Places, notifications only when Rediscovery is enabled, Nearby permissions only from the Nearby dialog, BLUETOOTH/WiFi for Nearby only.
- Sensitive data stored securely: PASS — vault AES-GCM with AndroidKeyStore key; WebDAV password Crypto-encrypted in prefs; hidden-album credential gate.
- Privacy policy available: PASS (added this pass) — Settings → Privacy Policy in-app + PRIVACY.md in repo.
- User data deletion: PASS (added this pass) — Settings → Clear All App Data (confirm dialog) wipes prefs/vault/caches and resets to first-run; library files untouched. Recently Deleted auto-purges at 30 days. No accounts to delete.

## 4. Performance
- Opens quickly: ~1.3s cold on test device (library loads async after first frame).
- No unexpected crashes: PASS across all test sessions (logcat clean of FATAL for the app).
- Battery/background: PASS — no jobs scheduled by default (verified in dumpsys jobscheduler); optional daily wallpaper/weekly rediscovery are single periodic JobScheduler jobs; no wakelock loops in code.
- Memory: TOTAL PSS ~184 MB after heavy editor/ML use (Java heap ~14 MB PSS of it; rest native/graphics + cached ML models) — reasonable for an image app; ThumbCache capped at 80 MB.
- Slow internet: Places degrade to dots; ML Kit thin models are the only first-use downloads and fail soft. Not tested under throttled network this pass.

## 5. Android release preparation
- App name/icon: "Photos" + adaptive pinwheel icon (+ 3 alternates): PASS.
- Package name: com.ganesh.gallery: PASS.
- Version: bumped this pass to 1.1 (versionCode 2): PASS.
- Signed release: release APK signed with the personal debug certificate (sideload continuity — installed updates preserve data incl. vault). For Play Store distribution, generate a private upload keystore and switch signing BEFORE first Play upload (changing key later breaks updates); build the AAB then. Not done here deliberately.
- Tested release build: PASS — release APK (1.1) installed over 1.0 and launched; update preserved existing data (prefs/onboarding/grids).
- Installation/update verified: PASS (adb install -r over previous release, data intact).
- Permissions checked: PASS — dumpsys verified declared set; dangerous ones ungranted until features used.
- Devices: Motorola Edge 50 Fusion ONLY (the attached device). No second device/emulator available in this environment — TV mode, small-screen layouts, and OEM variations remain unverified.

## Not verified this pass (device returned to active owner use mid-test)
Slideshow/video movie exports end-to-end, vault move/restore round-trip, document scanner flow, Nearby transfer (needs 2nd device), WebDAV upload (test-connection path also not run), Smart Album create/delete, Insights/Similar screens visual, batch rename, album cover set, geotag apply, daily wallpaper job execution, icon-pack switching, widget pinning/configuration, Dynamic theme visual, small-screen layout. All compile, pass lint + unit tests, and follow the same patterns as device-verified siblings.
