# Components (measured from the iOS 27 Photos references)

## Liquid Glass Circle Button
variants: default 42-54dp, editor 40dp, tinted (yellow auto-enhance)
states: default, pressed (scale 0.9 + white/glow bloom), disabled
tokens: bg surfaceElevated alpha .92-97 gradient, rim glassBorderHighlight 1dp, radius pill
used on: S01 tune, S02 .../avatar/collapse, S04 back/more/share/delete, S05 undo/redo/wand/more

## Liquid Glass Pill Button
variants: ghost (glass), accent-tinted (blue), edit-yellow (Done)
states: default, pressed (scale .94), disabled (empty selection)
used on: Select, Play/Shuffle, Merge, Done (S05/S10/S11/S12)

## Floating Tab Bar
variants: Library mode = [icon circle][Years|Months|All dark pill][search circle];
  Collections/Search mode = [Library|Collections labeled segments pill][detached search circle]
states: selected segment morphs (spring color + icon scale 1.12), haptic tick on switch
tokens: dark pill #17171c alpha .78, selected capsule white alpha .24; light pill surfaceElevated
used on: S01, S02, S03

## Section Header
variants: title + › (nav), collapse circle (blue alpha .18, chevron rotates 180 when collapsed),
  nav circle (blue alpha .18, ›), trailing Edit/Done text, reorder handles in reorder mode
tokens: title lg/700, chevron muted, blue #007aff
used on: S02 all sections

## Media Chip
variants: icon + label, lock badge right, faded (alpha .35) when empty
tokens: bg surface, radius md (12), padding 12h/13v, icon 19 muted
used on: S02 Media Types, Utilities

## Cards (memory / trip / day / album / featured)
variants: image, bottom gradient, bottom-left bold label; Recent Days adds mini-thumb strip with date chips;
  Memories first card is Type-to-Create (sparkle pill)
sizes: memory/trip 172x210, recent-day 262x196, featured 132x132, album 152x152
used on: S02

## Filmstrip
variants: 44dp thumbs, 6dp gaps, 2.5dp blue ring on current, auto-centers current
used on: S04

## Editor tool circle + ruler slider
variants: 58dp circle, selected = yellow 2.5dp ring + value under icon; ruler =
  tick canvas (41 ticks, yellow center) + white-thumb slider, haptic tick per integer
used on: S05 Adjust/Portrait/Crop/Tools, S10 brush size

## Glass Sheet / Popover / Dialog
variants: bottom sheet (radius 30 top, drag-down dismiss, spring in),
  anchored popover (radius 28, view-mode segmented icons + menu rows), centered confirm (radius 26)
tokens: surfaceElevated alpha .99 gradient, rim highlight 1dp, shadow pop
used on: S04 info/more, S06 share (as sheet), S02 ••• menu (popover), confirms everywhere

## Share Sheet
strip: 104x118 thumbs with blue check / empty circle toggles; app targets: 56dp circles + labels;
action grid: 54dp gray circles + 11sp labels (Copy Photo, Add to Shared Album, Add to Album, AirPlay, Print, Wallpaper, Save a Copy, More)
used on: S06

## Toggle / Switch
iOS switch: green track #34c759 when on, gray #e5e5ea off, white thumb
used on: S06 Options, S09 settings rows
