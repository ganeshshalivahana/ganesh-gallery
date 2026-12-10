# Test plan (generated from recon flows)

Device: user's Android phone, real library (~2,500 photos). Clone tested via
adb taps/dumps + screenshots per screen. Automated UI tests: none (no
instrumented suite in project); flows below were driven on-device.

## F01 Browse and view
- F01-H1 Open app -> Library grid fills, title over photos, bottom pill visible. PASS (screenshot)
- F01-H2 Tap photo -> viewer opens with hero scale/fade; swipe left -> next photo; swipe right -> previous. PASS (screenshots w1/w2/w3: page advanced and returned)
- F01-H3 Pinch grid -> columns 2..6 change. PASS by code (transform detector on grid wrapper) — recheck manually
- F01-E1 Empty library (permission denied) -> sample photos + Allow/Pick banner. PASS (pre-permission screenshots)
- F01-E2 Video item -> plays with scrubber/mute, pauses off-page. PASS (video viewer screenshot + trim flow)

## F02 Organize
- F02-H1 Long-press/select 2 -> selection bar; Favorite adds; Album adds; Delete moves to trash with Undo. PASS (selection bar screenshots; trash count 47)
- F02-E1 Delete all -> empty Recently Deleted state. NOT RUN

## F03 Edit
- F03-H1 Editor opens; Adjust slider changes preview; Done saves copy to Pictures/GaneshGallery and opens it. PASS (edited file in MediaStore + viewer screenshot)
- F03-H2 Portrait depth slider blurs background around face. PASS (Portrait tab screenshot; blur path code-verified)
- F03-E1 Cancel with changes -> discard confirm. PASS by code path (dialog wired)

## F04 Search
- F04-H1 Type "General" -> OCR results (3 screenshots). PASS (live screenshot)
- F04-H2 Type "Videos" -> category results. PASS (results grid screenshot)
- F04-E1 Nonsense query -> No Results empty state. PASS by code (emptyContent)
- F04-E2 Index still building -> "Indexing photos…" line under search field. PASS by code (aiIndexState)

## F05 Duplicates
- F05-H1 Utilities -> Duplicates -> groups render, Merge keeps best. PASS (217 sets screenshot; Merge code path same as trash-move tested in F02)

## F06 Video trim
- F06-H1 Open video -> Edit -> range slider -> Done -> trimmed file in Movies/GaneshGallery. PASS (MediaStore row VID_..._trimmed.mp4)

## F07 Collage
- F07-H1 Select 2+ -> Collage -> layout preview -> Done saves. NOT SCREENSHOT-VERIFIED (adb taps repeatedly hijacked by launcher overlay); code path reviewed, save uses same copy pipeline as editor (verified there)

## F08 Memory playback
- F08-H1 Memory card Play -> slideshow advances, music toggle plays device song. NOT SCREENSHOT-VERIFIED (same hijack issue); MediaPlayer wiring code-reviewed

## Bugs found and fixed this cycle
See bugs.md (B01-B06), all fixed and re-verified where noted.
