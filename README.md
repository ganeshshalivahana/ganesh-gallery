# Ganesh Gallery — iOS 27 Photos clone (Android)

A working Android gallery app styled after the iOS 27 **Photos** app with the
**Liquid Glass** design language (floating glass tab bar, glass buttons/sheets,
specular rims, Ultraclear → Fully-Tinted glass tint setting).

Package: `com.ganesh.gallery`  •  App name on the launcher: **Photos**

## Install (ready-made APK)

Download `Ganesh-Gallery.apk` from the [v1.1 release](../../releases/tag/v1.1),
allow "install unknown apps" for your browser/file manager, and open the APK.
The release build is signed with a personal certificate (sideload-only).

## Build & install from source

```bat
cd GaneshGallery
gradlew.bat assembleRelease
adb install -r app\build\outputs\apk\release\app-release.apk
```

(`assembleDebug` also works for development.)

## Features (all functional, on-device)

**Library**
- All photos & videos from MediaStore, grouped by month with a right-edge
  date scrubber; Years / Months / Days / All grouping segmented control
- Pinch the grid (or use the ••• menu) to change thumbnail size (2–6 across)
- Sort newest/oldest, filter (Favorites, Videos, Live Photos, Screenshots,
  Selfies, Portraits, Panoramas), long-press to multi-select
- Selection bar: Share, Favorite, Add to Album, Delete

**Collections**
- Memories (On This Day, Last Month, Favorites, Recent Days, Trips) with
  Ken Burns slideshow playback, shuffle and speed control
- Trips clustered by album + date gaps
- People & Pets — on-device face detection (`android.media.FaceDetector`)
  with clustering, face-crop previews and person naming; pet albums by folder/name
- Places — EXIF GPS map (custom canvas map + geocoded place names), tap a pin/place to browse
- Media Types: Favorites, Videos, Live Photos, Screenshots, Screen Recordings,
  Selfies, Portraits, Panoramas, Bursts, Recently Added
- Albums: Recents, Favorites, Videos, Hidden (device-credential locked),
  Recently Deleted (30-day trash with restore/permanent delete), folders,
  plus custom albums (create/rename/delete/share, add photos)

**Search**
- Glass search field; searches names, albums, captions, dates, places and
  smart keywords (`videos`, `favorites`, `live`, `screenshots`, …)
- Suggestions built from your library, recent searches, people & media types

**Viewer**
- Swipe pager, tap to hide chrome, double-tap/pinch zoom, swipe-down to dismiss
- Video playback with play/pause, scrubber and mute; press-and-hold **Live**
  playback when a paired motion video exists
- Glass toolbar: Share, Favorite, Info, Edit, Delete
- Info sheet: date, EXIF camera/settings, dimensions, size, album, GPS mini-map
  (tap to open Maps), editable caption, duplicate / hide / adjust date & time
- ••• menu: Open With, Copy, Print, Set as Wallpaper, Add to Album, Slideshow

**Editor**
- Adjust: Auto Enhance, Brightness / Contrast / Saturation sliders
- Filters: Original, Vivid, Dramatic, Mono, Noir, Chrome, Fade, Instant, Cool, Warm
  (live thumbnails + preview)
- Crop: aspect ratios (Square, 4:5, 3:4, 16:9, 9:16, 3:2, 2:3), rotate, flip,
  straighten slider, rule-of-thirds overlay
- Done saves an edited copy to `Pictures/GaneshGallery`

**Settings**
- Appearance (System/Light/Dark), Liquid Glass tint slider, sort, grid size,
  grouping, Hidden-album visibility, photo-access management

## Everything update — full iOS parity pass

Implemented in this build (all on-device):

- **Premium motion:** hero scale/fade viewer transition, spring-morphing tab
  pills, haptics (tabs, selection, favorite, editor ruler ticks), shimmer
  thumbnail placeholders, centered filmstrip, press-and-hold original
  compare in the editor, face-crop fix for People circles.
- **Utilities section** (Duplicates · Hidden · Recently Deleted) and a
  **Featured Photos** collection (favorites + people + recent highlights).
- **Duplicates finder:** 64-bit perceptual hashing on-device; groups with a
  **Merge** action (keeps the sharpest/favorite copy, trashes the rest).
- **Ask Photos search:** ML Kit OCR + image labeling index the newest 250
  photos (persisted), matched alongside names/albums/dates/places/people and
  stopword-stripped natural queries ("find photos of my dog at the beach").
  Label chips appear in Search suggestions. Indexing is gated so heavy jobs
  (faces, duplicates, OCR, geo) run one at a time and chain automatically.
- **Real Places map:** OpenStreetMap tiles (progressive parallel load, cached)
  with zoom +/- controls and tappable clusters. EXIF GPS is read via the
  framework parser with a manual TIFF/GPS fallback; the app requests
  `ACCESS_MEDIA_LOCATION` + fine location (denying it just leaves Places empty,
  since Android otherwise redacts EXIF location).
- **People upgrades:** stable IDs, favorite people (sorted first), merge two
  people, remove a person, pet-named clusters.
- **Memories editor + music:** edit a memory's photos (saved as an album) and
  slideshow plays a song from your device library (Music button in playback).
- **Live Photos:** press-and-hold playback (unchanged) plus burst groups with
  a sharpest-shot picker in the Bursts collection.
- **Portrait depth:** ƒ/1.4–ƒ/8 background blur around the detected face,
  alongside the lighting presets.
- **Markup:** freehand drawing with colors/brush sizes/eraser, flattened on save.
- **Clean Up:** brush over an object and it is inpainted from surrounding pixels.
- **Copy Subject / Visual Look Up:** ML Kit subject segmentation cutout saved
  as transparent PNG (flood-fill fallback); ML Kit labels + object-detection
  bounding boxes shown in the Info sheet.
- **Video editor:** trim with a range slider, remuxed (video + audio) into
  `Movies/GaneshGallery` — no re-encode.
- **Collage:** from any selection or album menu — Grid / Vertical /
  Horizontal / Big+Side layouts, background color and spacing controls,
  saved as a new photo.
- **30-day trash purge:** expired Recently Deleted items are auto-removed
  (system consent dialog only when Android requires it for other apps' media);
  the Info sheet shows days remaining.
- **Customizable Pinned:** pin/unpin albums, people, places, folders and
  Featured Photos from their ••• menus (persisted).
- **Cast:** slideshow Cast button discovers presentation displays via
  MediaRouter and plays full-screen on the TV/display.
- **Home-screen widget:** 2×2 recent-photos collage refreshing every 30 min
  (long-press home screen → Widgets → Photos). Plus a **Shuffle Wallpaper**
  button in Settings.

**Collections layout (matched to the iOS 27 reference):** Recent Days collage
cards → People & Pets (nav-circle header) → Memories (with "Type to Create"
card) → Trips → Featured Photos → Media Types & Utilities as pale 2-column
chips (incl. Receipts/Handwriting from the OCR index, lock badges, faded
empty chips like Slo-mo) → Albums as horizontal cover cards → Places map →
Pinned → Folders. Every section has a blue collapse chevron (persisted), the
`•••` glass popover offers view modes (Expanded/Compact/Focused), Show All /
Collapse All and **Reorder** (sections can be rearranged with ↑/↓ and the
order persists). Bottom bar: Library|Collections labeled pill + detached
search circle (Library tab keeps its Years/Months/All pill).

Known approximations vs iOS: Places tiles need network (OpenStreetMap);
semantic search is OCR + ML Kit labels + metadata (no CLIP embeddings);
Portrait blur is a simulated radial depth falloff, not true depth data;
Clean Up is diffusion inpainting, not generative AI; subject lifting uses
ML Kit segmentation with a flood-fill fallback; Cast targets presentation
displays (Chromecast-style receivers need a full Cast SDK app).

## Performance

- Thumbnails: 80 MB LRU cache, requests bucketed to standard sizes (160/256/384/512px)
  matched to the real tile width, duplicate decodes coalesced, and the next rows are
  prefetched while scrolling — tiles appear instantly instead of reloading.
- The visible photo list is cached (stable identity), so the grid no longer rebuilds
  all rows on every recomposition; scroll position is observed via `snapshotFlow`
  instead of being read in composition.
- Background scans are budgeted and off the thumbnail path: Places EXIF reads at most
  the newest 300 uncached photos per pass (cached GPS applies to the whole library
  with no file IO), face detection runs on the CPU dispatcher (80 photos, 384px).
- Liquid Glass gradient brushes are cached instead of recreating shaders per frame.
- Library reloads are throttled, show no spinner flicker on refresh, and no longer
  run on every resume (the MediaStore observer covers real changes).

## Notes

- No broad permission is forced at launch: use **Allow** for full-library
  access, or **Pick…** (system photo picker) to grant specific photos.
  Until access is granted, sample photos are shown so the app can be explored.
- Permanent deletion uses Android's system consent dialog
  (`MediaStore.createDeleteRequest`, API 30+).
- Favorites are stored in MediaStore (`IS_FAVORITE`, API 30+) with an
  app-level override fallback; albums/trash/hidden/captions are stored
  on-device in SharedPreferences.
- Also opens photos sent to it (`VIEW` / `SEND` / `SEND_MULTIPLE` intents).
