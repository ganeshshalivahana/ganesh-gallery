# Build log

Replica pass against the iOS 27 Photos reference screenshots (clean-room:
layout/behaviour matched, no Apple assets, fonts or copy lifted).

- S01 Library — done. Title-over-grid header, tune popover, Years/Months/All
  pill, 1dp hairline grid gaps, pinch-to-resize columns, date scrubber.
- S02 Collections — done. Recent Days collage cards, People & Pets nav circle,
  Memories (+ Type to Create), Trips (square cards), Featured Photos,
  Media Types + Utilities chips, Albums horizontal cards, Places OSM map,
  Pinned, Folders; per-section collapse (persisted), ••• popover with view
  modes / Show All / Collapse All / Reorder (persisted order).
- S03 Search — done. Glass field, suggestion chips incl. AI label chips,
  recent searches, OCR + label index (ML Kit, newest 120, persisted),
  stopword-stripped natural queries.
- S04 Viewer — done. Unified gesture handler (pager/pinch/pan/dismiss),
  filmstrip centered, badge + star row, frosted circle toolbar, hero transition.
- S05 Editor — done. Adjust/Styles(Filters)/Portrait(depth ƒ + lighting)/
  Crop/Tools, ruler slider with haptic ticks, hold-to-compare, yellow Done.
- S06 Share — done. Included-strip toggles, real app targets, location
  include/exclude (strips EXIF by re-encode when off), action grid.
- S07 Detail — done. Generic grid + Duplicates groups (Merge) + Burst groups
  (Best Shot) + People-all grid + album/memory/person/place pinning/merging.
- S08 Slideshow — done. Ken Burns, segments, music from device library, cast
  to presentation displays.
- S10 Markup/Clean Up — done. Stroke drawing flatten; diffusion inpainting.
  Clean Up is the hardest approximation (not generative).
- S11 Video Trim — done. Extractor/Muxer remux (video+audio), keyframe start.
- S12 Collage — done (code complete; screenshot verification pending a calm session).
- Widget — done. 2x2 recent-photos collage, 30-min refresh.

Harder than expected: Android EXIF GPS redaction (needs runtime permission +
manual TIFF fallback), ML Kit client lifecycle during indexing, and the
duplicate-key crash from two faces sharing one cover photo (B01).

## Premium pass — Tier S/A/B features (2026-12-12)

Tier S: filter intensity + grain/vignette (preview overlays + full-res pixel
finish), ambient-glow viewer backdrop, star ratings + color labels (Info sheet,
long-press preview, grid badges), burst stacks in the Library grid, Storage
Cleanup suggestions (Collections → Cleanup), full-resolution (4096px) editor
saves, first-run onboarding (permission priming), On-This-Day widget selection
with per-photo tap intents.

Tier A: Encrypted Vault (AES-GCM/Keystore, originals removed from MediaStore,
`ganeshvault://` scheme handled in PhotoRepository), Portrait depth v2 via
subject-segmentation mask, Selective edits (Subject/Sky/Background masked
adjust), Auto Albums (date+place/folder clustering) + Best Shots (sharpness +
ML Kit face quality; People detection now ML Kit-first with eyes-open/smile
quality and framework fallback), Clean Up tap-to-remove via ML Kit object
detection (brush fallback), ML Kit Document Scanner to a Documents album
(camera-capture + OCR-caption fallback), Memories movie export (Ken Burns
render to .mp4 with optional device music, progress + cancel), Year in Review
(stats/month chart/highlights slideshow).

Tier B: visual-similarity “More Like This” (color histogram + label/person
overlap — no CLIP model bundled), Nearby Connections photo sharing (real
peer-to-peer send/receive, receivers save to Pictures/GaneshGallery),
WebDAV backup to the user's own server (password Crypto-encrypted at rest,
resume-by-HEAD skip, Settings UI), pro video export (filters/music/speed
ramp rendered frame-by-frame via VideoRender, plain trims still remux),
privacy share mode (master Privacy Mode switch = blur faces via ML Kit +
strip location/metadata; videos keep metadata — re-encode not implemented).

Device-verified (adb on the owner's phone): onboarding render, editor
filters/grain/vignette/selective-subject/portrait-depth engagement, ratings
persistence, ambient glow in slideshow, burst badges, cleanup manual brush.
Not device-verified (device in active owner use during the test window, and
some need a second device/server): slideshow/video movie exports end-to-end,
vault move/restore round-trip, document scanner flow, Nearby transfer,
WebDAV upload (connection-test path compiled but unexercised), widget pinning.
Clean Up auto-detection did not mark an object during testing (fails soft to
manual brushing; detection timeout/model warm-up suspected).

## Wave 2 — WOW/Pro/Memory/Personalization (2026-12-12)

Implemented: 3D Parallax (animated preview + MP4/GIF export via VideoRender +
new GifEncoder), Color Splash, Sky Replacement, Smart Crop (subject-aware,
drag-adjustable), Hue Shift (tap-pick + HSV range shift), Perspective/Upright
sliders in the editor crop tab, Burst Stack averaging + burst GIF, Text &
Translate (tap-word-to-copy OCR + ML Kit translation overlay), Smart Albums
(rules engine: label/rating/color/type/favorites/screenshots/person), Library
Insights dashboard, Similar-photos grouping (aHash + histogram, Keep Best),
XMP sidecars + album ZIP export with manifest, Photo Book + Calendar PDF
generation, batch rename ({n}/{date}/{name}), custom album covers, geotag
suggestion (Info sheet + bulk nearest-neighbor in Cleanup; EXIF written via
writable fd, fails soft for other apps' media), For You feed section,
Daily Shuffle Wallpaper + weekly Rediscovery notifications (JobScheduler),
TV slideshow mode (leanback launcher entry), Dynamic Monet appearance,
launcher icon packs (activity-alias switching), configurable photo widget
(per-instance source via WidgetConfigActivity) + 4x1 People widget.

Note: release APK grew 52.7 MB -> 117.8 MB, mostly the bundled ML Kit
Translate/Language-ID models (chosen so translation works on first use
offline; thin Play-services variants would shrink it if ever needed).

Device-verified this wave: Color Splash preview (subject in color, B&W
background — excellent). Everything else compiled + lint/unit tests pass;
sky/smart-crop/hue/parallax/text screens, smart albums, insights/similar,
exports, and platform features were not exercised on device (phone returned
to active owner use mid-test; automation stopped rather than fight for the
device). TV mode needs a TV/emulator to verify.
