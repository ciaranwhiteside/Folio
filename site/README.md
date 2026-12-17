# Folio landing page

Open `site/index.html` in a browser to preview the page from the checkout. It reads the local artwork, screenshots and fonts in `brand/`. No CDN or external scripts are required.

Run `node site/pack.mjs` to create a portable copy in `build/folio-site/` with its own assets and font notices. Serve that folder as a static site. The ZIP does not include any Folio binaries.

The download links point to the private GitHub 0.1 Preview. Update both the links and file sizes in `site/index.html` for a new release. The download dialogs reuse those links.
