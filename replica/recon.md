# Recon map: Apple Photos (iOS 27) -> Ganesh Gallery (Android)

Scope: the Photos app core loop — browse library, view full-screen, organize
into collections/albums, search, edit, share — rebuilt clean-room on Android.
For: the device owner's personal photo library on Android.
Date: 2026-12-10

## Sources

| # | source | URL | notes |
| --- | --- | --- | --- |
| 1 | User-provided screenshots (6) | local attachments | Library, Viewer, Editor, Share sheet, Collections x2 states |
| 2 | User-provided screenshot (Collections detail) | local attachment | Recent Days / Memories / Trips / Featured / Media Types / Utilities / Albums + `•••` menu (Show All / Collapse All / Reorder + view modes) |
| 3 | Apple Photos public behaviour | — | Flows and states exercised daily by the user on iOS |
| 4 | Own device (Android clone) | — | Clone-side screenshots in `clone-screens/` for diff |

## Core loop

Open the library, find a moment, view it full-screen, optionally edit,
organize or share it — in under three taps from launch.

## Screens

| ID | screen | route / how to reach | purpose | key components | states seen |
| --- | --- | --- | --- | --- | --- |
| S01 | Library | launch (default tab) | browse everything | big title over grid, tune + Select pills, Years/Months/All pill, scrubber | filled, empty (sample photos), permission-off banner, loading |
| S02 | Collections | bottom pill -> Collections | curated entry points | section headers (title › + collapse circle), card rows, chips, albums cards, map card, `•••` popover menu | expanded, collapsed, reorder mode, faces-loading |
| S03 | Search | search circle | find by text/object/date/place | glass search field, suggestion chips, recent searches, people row, media types, results grid | landing, results, empty query, no results |
| S04 | Viewer | tap any thumbnail | full-screen view | HorizontalPager, date pill, type badge, star/chevron, filmstrip, circle toolbar | photo, video, live (hold), zoomed, chrome-hidden |
| S05 | Editor | viewer Edit (sliders) | adjust/crop/filter | Cancel/yellow Done, undo/redo, tool circles + ruler slider, EXPOSURE pill, 5-tab pill | Adjust, Styles, Portrait (depth+f-stop), Crop, Tools, loading |
| S06 | Share sheet | viewer/selection Share | send copies out | selected strip with check toggles, app targets row, action grid | 1 selected, many selected, location on/off |
| S07 | Detail (album/memory/person/place/day/media type/duplicates/burst) | tap any collection card | one collection's photos | back circle, title/subtitle, Select/Play/Shuffle pills, grid or grouped content | filled, empty, trash (recover/delete), duplicates groups |
| S08 | Slideshow | Play on memory/detail | memory playback | Ken Burns, progress segments, play/pause/skip/shuffle/speed/music/cast | playing, paused, chrome hidden |
| S09 | Settings | avatar (Collections) / menu | appearance + access | segmented appearance, glass tint slider, toggles, access buttons, shuffle wallpaper | light/dark/system |
| S10 | Markup / Clean Up | viewer ••• menu, editor Tools | annotate / remove objects | canvas strokes, color circles, brush ruler, yellow Done | drawing, eraser |
| S11 | Video Trim | viewer Edit on a video | trim clip | preview, yellow range slider, Start/End labels | trimming, saving |
| S12 | Collage | selection bar / detail menu | grid of photos | layout chips, background dots, spacing ruler | grid/vertical/horizontal/big+side |

## Flows

```
F01 Browse and view a moment
    S01 Library -> S04 Viewer (swipe L/R, filmstrip) -> back
    happy path clicks: 2. edge: pinch/grid zoom, swipe-down dismiss, video items
F02 Organize: select -> favorite / album / hide / delete
    S01 Select -> selection bar -> S06/S07-picker; delete -> Recently Deleted (30d)
    edge: 0 selected (disabled), undo toast, permanent delete consent dialog
F03 Edit a photo
    S04 -> S05 (Adjust/Styles/Portrait/Crop/Tools) -> Done saves a copy
    edge: discard confirm, hold-to-compare original, markup/cleanup detours
F04 Search by what's in the photo
    S03 type -> results (OCR text, ML labels, names, dates, places) -> S04
    edge: index still building (spinner line), no results state
F05 Tidy the library
    S02 Utilities -> Duplicates -> Merge (keeps sharpest/favorite)
    edge: finder still running, no duplicates state
F06 Trim a video
    S04 (video) -> S11 range -> Done -> trimmed copy in viewer
    edge: unsupported codec -> toast, keyframe-accurate start
F07 Make a collage
    S01/S07 multi-select -> Collage -> Done -> saved photo
    edge: 1 photo, many photos (grid layout wraps)
F08 Play a memory
    S02 Memories card -> S07 -> Play -> S08 with music + cast options
    edge: no music files on device (toast), no cast devices (dialog empty state)
```

## Components

| component | variants | states | used on |
| --- | --- | --- | --- |
| Liquid Glass circle button | default, tinted (yellow in editor) | default, pressed (scale .9 + glow), disabled | S01,S02,S04,S05 |
| Liquid Glass pill button | default, blue-tint, yellow (Done) | default, pressed, disabled (empty selection) | all |
| Floating tab bar | Library mode (icon + Years/Months/All + search), Collections mode (Library/Collections labeled pill + detached search circle) | selected segment morphs (spring color/scale), haptic tick | S01,S02,S03 |
| Section header | title + ›, collapse circle (rotates), nav circle (›), trailing Edit/Done, reorder handles ↑↓ | expanded, collapsed, reorder | S02 |
| Media chip | icon + label, lock badge, faded-when-empty | default, empty/disabled alpha | S02 Media Types + Utilities |
| Card (memory/trip/day/album) | image, gradient, bottom-left label, collage strip (Recent Days) | default, pressed | S02 |
| Filmstrip | 44dp thumbs, blue selection ring, centered auto-scroll | current, adjacent | S04 |
| Tool circle (editor) | icon + value when selected, yellow ring | selected, unselected | S05 Adjust |
| Ruler slider | tick canvas + yellow center tick, white thumb | dragging (haptic ticks) | S05, S10 |
| Glass sheet / popover / dialog | bottom sheet, anchored menu, centered confirm | entering (spring slide), drag-down dismiss | S04,S06,S07 |
| Share app tile | circle icon, label, More (…) | default | S06 |

## Inferred data model

```
MediaItem   id, content_uri, kind(photo|video), date_taken, album(bucket), name,
            width, height, duration, size, gps (lat,lon)?, is_favorite(store flag)
            evidence: S01 grid, S04 info sheet EXIF rows   confidence: high
CustomAlbum name, item_keys[], created, shared   evidence: S02 Albums, S07   confidence: high
Person      stable id (cover photo + face centre), items[], cover, faceCentre,
            displayName?, favorite?, removedCoverKeys, merges src->dst
            evidence: S02 People & Pets, S07 person detail   confidence: medium
PlaceGroup  label (geocoded), lat, lon, items[]   evidence: S02 Places map   confidence: high
Memory      title, subtitle, items[] (computed: On This Day / trips / favorites)
            evidence: S02 Memories cards   confidence: medium
DuplicateGroup  items[] sharing a perceptual hash (Hamming <= 6)   evidence: F05   confidence: high
SectionPrefs    order[], collapsed set, pinned keys[]   evidence: S02 ••• menu   confidence: high
AiIndex     ocrTextByKey{}, labelsByKey{} (newest 120 photos)   evidence: S03 results   confidence: medium
TrashEntry  itemKey -> deletedAtMs (30-day expiry)   evidence: S07 Recently Deleted   confidence: high
```

Relationships: Album n-n MediaItem (by key), Person n-n MediaItem, PlaceGroup 1-n MediaItem,
DuplicateGroup n MediaItem, SectionPrefs 1-1 user.

## Feature matrix

See `features.csv`. Must: 17, should: 13, could: 8, skip: 3.

## Out of scope (cannot or should not be cloned)

- iCloud Photos / Shared Library sync and their servers (their network, not a feature)
- Apple Maps tile data (replaced with OpenStreetMap tiles)
- SF Symbols / SF Pro font files (proprietary; Material icons + system sans used instead)
- Spatial Photos/Video (Vision Pro hardware)
- The original's photos, artwork and marketing screenshots (reference only, never shipped)

## Size

Screens 12, flows 8, entities 9. Hard parts: OCR/label indexing without jank,
perceptual-hash duplicates over a real library, EXIF GPS under Android
redaction rules, video remux without re-encode. Size: L (the app skeleton
already existed; this pass was the parity rebuild).
