# Bugs

## B01 — S1 (fixed)
**Crash opening Collections after face detection.** Duplicate LazyRow key
`person_<coverHash>` when one photo covered two face clusters.
Steps: open Collections, wait for People detection (~20s).
Expected: people circles appear. Actual: FATAL IllegalArgumentException
duplicate key, app exits to launcher.
Fix: cluster id now includes quantized face centre; defensive merge by id in
`FaceClusterer.cluster`. Verified: Collections stable 25s+ with people shown.

## B02 — S2 (fixed)
**Viewer swipe left/right did not change photo.**
Cause: `detectTransformGestures` on the page consumed every drag past
touch-slop before HorizontalPager could receive it.
Fix: unified gesture handler — pinch only with 2 fingers, horizontal drags
pass through unconsumed, explicit swipe-to-page on release (>80px), pan only
when zoomed, vertical drag dismisses. Verified both directions on-device.

## B03 — S2 (fixed)
**Places always empty despite GPS photos.** Android redacts EXIF GPS from
MediaStore streams without `ACCESS_MEDIA_LOCATION`; all reads returned 0,0.
Fix: request ACCESS_MEDIA_LOCATION + ACCESS_FINE_LOCATION; filter 0,0 tags;
manual TIFF GPS parser fallback. Verified: real coordinates cached
(17.88/79.16 cluster), GPS test photo parsed.

## B04 — S3 (fixed)
**Collections/Search heavy indexes ran concurrently** (faces + duplicates +
OCR + geo) causing jank and LMK kills.
Fix: single heavy-index gate; jobs chain via `kickNextIndex()`.

## B05 — S3 (fixed)
**OCR/label indexing crawled** — new ML Kit client per photo, no timeouts.
Fix: shared singleton clients, 10s per-item timeout, 120-photo budget,
progress persisted every 15 items.

## B06 — S4 (fixed)
**Collections tab label wrapped** ("Collection / s") at 66dp segment width.
Fix: 82dp segments + single-line label.

## To check (not reproduced, needs a calm device session)
- Places tile visuals with a real GPS cluster (data verified in cache; tile fetch verified reachable)
- Collage screen visual (save path shared with verified editor save)
- Cast presentation to a real TV/display
- Widget pinning (long-press home screen -> Widgets -> Photos)

## B07 — Viewer instantly closes on every reopen after first Back press (S2, fixed)
- Symptom: after exiting the viewer once with system Back, tapping any photo/video reopened the viewer for ~300ms then returned to the grid (photos and videos, Library and Detail).
- Root cause: GalleryController.requestCloseViewer is a monotonic counter incremented by the BackHandler; ViewerScreen LaunchedEffect(ctrl.requestCloseViewer) treated any value > 0 as a close request, so every later composition immediately called closeWithHero().
- Fix: closeViewer() resets requestCloseViewer to 0, and ViewerScreen only reacts when the counter differs from its value at composition start. Verified on device: open viewer, Back, reopen — viewer now stays open.

## B08 — Lint errors: wrong muxer flags constant + missing coarse-location permission (fixed)
- VideoEdit.kt used MediaExtractor.SAMPLE_FLAG_* values directly as MediaCodec.BufferInfo.flags for MediaMuxer (different constants; encrypted bit 2 would become CODEC_CONFIG). Now translated: SAMPLE_FLAG_SYNC -> BUFFER_FLAG_KEY_FRAME. Also the trim ParcelFileDescriptor was never closed.
- AndroidManifest declared ACCESS_FINE_LOCATION without ACCESS_COARSE_LOCATION (lint CoarseFineLocation; Android 12+ requires both and lets users grant approximate only). Added manifest permission + runtime request. lintDebug now passes with 0 errors (107 cosmetic warnings remain: UseKtx style, obsolete SDK checks, framework ExifInterface, dependency updates).

## B09 — Chained person merges created duplicate cluster ids (S2, fixed)
- ensurePeople merge replay: with merges A->B and B->C stored, processing A folded into C, then processing B created a SECOND cluster with id C. Duplicate ids in a keyed LazyRow can crash the People list. Fixed by folding chain merges into the already-merged entry (mergedIndexById).

## B10 — ThumbLoader in-flight map leaked forever (fixed)
- ConcurrentHashMap entries were never removed after decode completed: unbounded growth (one entry per photo/size ever requested). Now removed in finally after caching.

## B11 — AI index published live mutable maps to UI (race, fixed)
- ensureAiIndex assigned the working HashMaps directly to ocrMap/labelMap state while the IO thread kept mutating them; UI reads then raced writes (HashMap corruption/infinite-loop risk). Now publishes HashMap copies.

## B12 — Places map drew previous-zoom tiles at wrong positions (fixed)
- Tile state map was remembered across zoom changes; tile keys (ty*100000+tx) collide across zooms, so old tiles were drawn at new coordinates and matching new tiles were skipped as "already loaded". Map is now keyed by zoom.

## B13 — Viewer pager could index past end when list shrinks mid-layout (fixed)
- HorizontalPager content read currentList[page] directly; deleting/undo during pager layout could compose page == old lastIndex against the shrunken list. Now getOrNull-guarded.

## B14 — GPS scan read entire photo files into memory (fixed)
- exifLatLon readBytes() loaded whole files (tens of MB) for the manual TIFF fallback; allocation failure (OOM, an Error) would escape catch(Exception). Now capped at 1 MiB (GPS IFD sits in the first segments). Places pass also writes the latlon cache once per pass (putLatLons batch) instead of rewriting the whole set per photo.

## B15 — Duplicates list key could collide (fixed); failed copies orphaned pending rows (fixed)
- LazyColumn keyed duplicate groups by List.hashCode() (collision = duplicate-key crash); now keyed by first item key.
- PhotoRepository.duplicateItem left an empty IS_PENDING MediaStore row when the copy stream failed; now deletes the destination on failure.
- Hardened 11 getStringSet(...)!! sites against null platform returns.

## B16 — Security audit (Android app; web checklist items mapped to platform equivalents) (fixed)
- Secrets: no .env, no git repo/history in project, no hardcoded API keys/tokens/passwords in source (grep-verified); local.properties holds only sdk.dir. Added .gitignore (local.properties, keystores, builds) so a future git init can't leak them. ML Kit runs on-device via Play services — no API keys exist to leak.
- Access control: no accounts/server. Exported surface audited: MainActivity (LAUNCHER/VIEW/SEND/SEND_MULTIPLE/BROWSABLE) and widget receiver (framework-required). Incoming VIEW/SEND URIs were accepted from any scheme and unbounded in count — now content:// only, capped at 50. FileProvider previously exposed files-path "." (all app-private files incl. prefs with hidden keys/OCR/GPS caches grantable) — removed; only cache/share remains. Dead WRITE_EXTERNAL_STORAGE (maxSdk 28 < minSdk 29) removed; remaining permissions each justified (media, media-location+fine/coarse for EXIF GPS, audio for slideshow music, wallpaper).
- Input/API: no WebView (no XSS surface), no SQL/raw queries (no injection surface; search is in-memory), only network use is HTTPS OpenStreetMap tiles. android:usesCleartextTraffic="false" now explicit.
- Configuration: android:allowBackup true -> false (prefs with hidden-album keys, GPS cache, OCR text no longer backup-extractable). Shipped APK switched from debuggable debug build to a release build (non-debuggable verified on device: flags=0x0) signed with the personal debug cert for sideload upgrades. NOTE: generate a private keystore before distributing beyond own devices — the default debug cert is public knowledge.
- Logging: removed all Log.d (GeoFix wrote filenames + diagnostics; PinchGrid gesture logs). lintDebug passes with 0 errors.
- Dependencies: removed unused lifecycle-runtime-ktx (compile-verified via transitive runtime), core-ktx 1.17.0 -> 1.19.1. Compose BOM / Kotlin / Haze major upgrades deliberately NOT applied blind (behavior/API migration risk) — recommend a dedicated upgrade+retest cycle.
