## Parity: 92.9 / 100

features 92.9  (55 counted, must-haves 20 of 22 done)

Not shippable yet: 2 must-have features are not done.

## By area, weakest first
- search                        75.0  (3 features)
- memories                      75.0  (2 features)
- editor                        84.2  (8 features)
- collections                   90.3  (12 features)
- sharing                       91.7  (3 features)
- library                      100.0  (9 features)
- viewer                       100.0  (11 features)
- organize                     100.0  (5 features)
- widgets                      100.0  (2 features)

## Missing, in build order
- [must] collections: Media Types chips (Videos Portrait Selfies Panoramas Live Slo-mo), partial  (Slo-mo via fps metadata; Portrait prefers GDepth/DepthMap-tagged photos with orientation-heuristic fallback)
- [must] collections: Utilities chips (Favorites Duplicates Hidden Receipts Deleted Handwriting), partial  (Receipts/Handwriting from OCR+label heuristics)
- [should] editor: Editor Clean Up object removal, partial  (Diffusion inpainting; not generative AI)
- [should] editor: Editor Portrait lighting and depth blur, partial  (Simulated radial depth around detected face)
- [should] editor: Video trim editor, partial  (Remux trim plus retime speeds (0.25x slo-mo / 2x / 4x timelapse via PTS scaling); no video filters)
- [should] memories: Memory slideshow with music, partial  (Device songs; no auto-generated movie edits)
- [should] search: Search by text in photos (OCR), partial  (Newest 250 photos indexed on-device via ML Kit)
- [could] search: Semantic Ask Photos search, partial  (Labels+OCR+metadata; no CLIP embeddings)
- [could] sharing: Cast slideshow to TV, partial  (Presentation displays via MediaRouter)

## Left out on purpose (not scored)
- iCloud Photos sync and Shared Library: Their network and servers; not rebuildable
- Spatial Photos and Video: Requires Apple Vision Pro hardware
- Apple Maps data in Places: Replaced with OpenStreetMap tiles
