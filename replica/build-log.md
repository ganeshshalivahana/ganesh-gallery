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
