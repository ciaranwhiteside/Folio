# Folio · Field Atlas

Open Folio.html directly. It contains its own fonts, illustration, contrast table and downloadable vectors. Edit the CSS properties in :root for a local variation. The next regeneration replaces those edits.

Use signature.svg for light surfaces and reverse.svg on dark surfaces. The wordmark is outlined. mark.svg includes the rounded square, symbol.svg is transparent and mono.svg is for single-ink printing. icon.png is 512 × 512. feature.png is 1024 × 500. atlas.svg and feature.svg are editable. forest-study.png is the earlier alternate illustration. library.png is captured from the Android preview. Keep notices in fonts/ with the typefaces.

In the source checkout, run brand/tools/identity.py with fontTools, then node brand/tools/atlas.cjs with @resvg/resvg-js installed under build/identity. Update library.png with a clean test capture. Run node brand/tools/brand.cjs to rebuild the guide. tokens.json carries the Android light and dark role pairs in that order. Mirror token changes in the platform themes and rerun visual checks. The brand kit does not grant a license to the app or identity.

## GitHub showcase

The [screenshots](screenshots/) show Folio’s interface without device frames. The Android captures came from the 0.1 Preview universal APK on an API 36 emulator. Capture Explore after the Wikipedia feed loads. For search, type **night** in the library and dismiss the keyboard. Open **Ocean Life** and choose **Whale song** for the collection and reader views.

The Windows captures use the desktop Compose content area, including desktop navigation and the built-in guides, rendered on Windows without operating system chrome. Run `./gradlew :desktop:test --tests "*ReadmeCapture" --rerun-tasks` and review the PNGs under `desktop/build/screenshots/` before copying them here.

Run `node brand/tools/showcase.cjs` from the repository root with the renderer below installed to compose the banner from the atlas, wordmark, bundled fonts and two screenshots. Keep the original screenshots accessible separately.

## Explore illustrations

The original SVGs in topics encode Wikipedia as a globe, Wikivoyage as a train crossing a mountain pass, Project Gutenberg as books, TED as a microphone and Wiktionary as a bilingual conversation. The general library motif is a shelf of volumes. These are navigation aids and do not indicate the media inside an edition.

To regenerate, use Node with ImageMagick on PATH. From the project root run `npm install --prefix build/identity @resvg/resvg-js@2.6.2`, then `node brand/tools/topics.cjs`. The renderer exports the editable vectors and Android WebP resources. Wide artwork has additional vertical bleed for different aspect ratios.
