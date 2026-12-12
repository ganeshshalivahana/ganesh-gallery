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

## B17 — Collections duplicate LazyRow keys (S2, fixed)
- Album tiles were keyed by title only: a custom album named "Favorites"/"Recents"/"Videos" (or two albums renamed to the same name) collided with the built-in tiles -> duplicate-key crash on Collections (same class as B01/B15). Trips (keyed by bucket+date-range title) and Memories (title+subtitle) could collide the same way (two same-bucket trips spanning the same days).
- Fix: index-prefixed keys for album tiles, trips and memories; MediaGrid's empty-row fallback key is now index-suffixed instead of the constant "row". Verified on device: Collections stable 30s+ with People detection completing.

## B18 — Editor/PNG saves orphaned pending MediaStore rows (fixed)
- B15 fixed duplicateItem, but saveBitmapCopy (editor/markup/cleanup/collage) and savePngCopy (subject cutout) ignored compress()'s Boolean result and cleared IS_PENDING even when the write failed or the output stream was null — empty/corrupt photos in Pictures/GaneshGallery reported as successful saves. Video trim had the same hole (empty pending row in Movies/GaneshGallery on copy failure).
- Fix: all three check the write result and delete the destination row on failure, returning null. Trim tracks the dest Uri and deletes it in finally unless the copy completed.

## B19 — MediaMetadataRetriever / ML Kit client leaks on exception paths (fixed)
- All retriever sites called release() only on the happy path; a throwing setDataSource()/extractMetadata()/getFrameAtTime() leaked the native retriever (7 sites: itemForUri, loadBitmap, exifInfo, preview aspect, long-exposure composite, slo-mo scan, video-edit rotation). All now release in finally.
- AiVision detectObjects/segmentSubject closed their ML Kit clients only on the happy path; now closed in finally.

## B20 — System Back exited the app from Editor and long-press Preview (S2, fixed)
- No BackHandler covered editingItem (the root viewer handler is disabled while editing, and the EditScreen had none): Back in the editor finished the activity instead of returning to the viewer — and would have bypassed the discard-changes confirm anyway. PhotoPreviewOverlay likewise had no handler: Back exited the app instead of closing the preview.
- Fix: EditScreen registers its own BackHandler -> tryClose() (discard confirm when modified); PhotoPreviewOverlay registers BackHandler -> onDismiss(). Verified on device (editor Back returns to viewer, with confirm when edits are unsaved; preview Back returns to library).

## B21 — VIEW/SEND intents while app already running were ignored (fixed)
- launchMode is singleTop but onNewIntent was never overridden and incoming URIs were parsed only in onCreate: sharing/viewing another photo while the app was running did nothing. The VIEW intent-filter also still advertised file://, contradicting B16's content-only runtime filter.
- Fix: MainActivity holds incoming URIs + a sequence counter in Compose state and implements onNewIntent (seq bump re-processes even the same URI shared twice); GalleryApp's effect keys on (uris, seq) and opens the viewer for any non-empty resolution. file:// scheme removed from the manifest. Verified on device: VIEW for a video delivered to the running instance opened the viewer and played it.

## B22 — VideoPlayer kept the first item's VideoView (fixed)
- AndroidView's factory runs once per node, but VideoPlayer's state is remember(item.key): at reused call sites (slideshow advancing to a video slide; pager page reuse after the list shrinks) the keyed state reset while the old VideoView/factory survived, so videoView/prepared never got set for the new item and the spinner showed forever.
- Fix: AndroidView is now wrapped in key(item.key, uri). Also guarded the position/bounce polling loops (currentPosition/duration can throw on error/released players — an uncaught throw in LaunchedEffect would crash) and clamped the scrubber fraction to 0..1 (an out-of-range Slider value crashes).

## B23 — Editor slider crash with Auto Enhance (S3, fixed)
- Tools-tab sliders display *effective* values (auto-enhance adds +6/+12/+22), so brightness 60 became 66 in a -60..60 Slider -> IllegalArgumentException on recomposition. Same for the Adjust ruler.
- Fix: RulerSlider and EditSliderRow clamp the displayed value into range. Verified on device: brightness eff=62 with Auto Enhance on, no crash.

## B24 — Double-tap Done saved twice (fixed)
- EditScreen.doSave and the Markup/Clean Up/Collage Done handlers set `saving = true` but never checked it: rapid double-taps launched duplicate saves (VideoEdit already guarded).
- Fix: early return when already saving in all four paths.

## B25 — Video trim "2x" speed was inverted (fixed)
- The speed list mapped "2x" to a PTS factor of 2f, which *stretches* timestamps (0.5x playback). 0.25x (4f) and 4x (0.25f) were correct; 2x is now 0.5f.

## B26 — itemForUri full-library scans; heavy-index failure handling; widget crash path (fixed)
- itemForUri loaded the entire images/videos table once per URI just to find one _ID (up to 50 VIEW/SEND URIs = 50 full scans). Now queries with an _id=? selection.
- ensurePeople/ensureDuplicates/ensureAiIndex/ensurePlaces had try/finally but no catch: an exception left the state stuck at "loading" forever (never retried, silently unavailable) and propagated to the Supervisor scope's uncaught handler. Now they land in a terminal "failed" state for the session (Places keeps placesLoaded=true) — no crash, and no retry loop through kickNextIndex().
- PhotosWidgetProvider.requestUpdateAll launched buildViews() with no try/catch (unlike onUpdate): a failure crashed the app at startup. Now guarded.
- Also corrected the ensureAiIndex comment (code takes newest 250, comment said 150).

## B27 — Items without DATE_TAKEN showed Jan 1, 1970 (fixed)
- Downloads and many videos have NULL/0 DATE_TAKEN; the app used 0 directly, showing 1970 dates and sorting/grouping them at the dawn of time. Verified on device: this OEM's provider also returns NULL DATE_ADDED for videos, with only DATE_MODIFIED populated.
- Fix: fallback chain DATE_TAKEN (ms) -> DATE_ADDED (s) -> DATE_MODIFIED (s) in the shared MediaStore query. Verified on device: the same video went from "Jan 1, 1970" to its real Oct 2024 date.

Verification for B17-B27: lintDebug passes (0 errors), testDebugUnitTest passes (new BugsRegressionTest: collage cell invariants, crop aspect ratios, EXIF date parsing), assembleDebug + assembleRelease succeed, and the B20/B21/B23/B27 paths plus a Collections/People long-stay (B01 regression), viewer Back/reopen (B07) were exercised on a physical device via adb. The earlier "To check" items (Places tile visuals, collage screen visual, Cast to a real TV, widget pinning) still need a device session with those specific peripherals/flows.
