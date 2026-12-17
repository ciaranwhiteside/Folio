// From the repository root, run node brand/tools/showcase.cjs after installing the brand renderer.
const fs = require('node:fs')
const { Resvg } = require('../../build/identity/node_modules/@resvg/resvg-js')
const vector = name => fs.readFileSync('brand/' + name + '.svg', 'utf8')
  .replace(/^<svg[^>]*>|<\/svg>/g, '')
const screen = (name, x, y, width, height, radius) => {
  const data = fs.readFileSync('brand/screenshots/' + name + '.png').toString('base64')
  return `<g transform="translate(${x} ${y})">
    <rect width="${width}" height="${height}" rx="${radius}" fill="#061e1e" stroke="#061e1e" stroke-width="14" filter="url(#shadow)"/>
    <clipPath id="${name}"><rect width="${width}" height="${height}" rx="${radius}"/></clipPath>
    <image width="${width}" height="${height}" clip-path="url(#${name})" xlink:href="data:image/png;base64,${data}"/>
  </g>`
}
const art = `<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="1440" height="688">
  <defs>
    <filter id="shadow" x="-40%" y="-40%" width="180%" height="180%">
      <feDropShadow dx="0" dy="16" stdDeviation="16" flood-color="#001512" flood-opacity=".48"/>
    </filter>
    <linearGradient id="veil"><stop stop-color="#062b26" stop-opacity=".92"/><stop offset=".63" stop-color="#082c29" stop-opacity="0"/><stop offset="1" stop-color="#082c29"/></linearGradient>
  </defs>
  <rect width="1440" height="688" fill="#103c33"/>
  <g transform="translate(-487 -80) scale(1.22)">
    <g id="landscape">${vector('atlas')}</g>
    <use xlink:href="#landscape" transform="translate(2399 0) scale(-1 1)"/>
  </g>
  <rect width="1440" height="688" fill="url(#veil)"/>
  <g transform="translate(66 117) scale(1.34)">${vector('reverse')}</g>
  <g fill="#fff9e9" font-family="Fraunces" font-size="68">
    <text x="82" y="353">Your library,</text>
    <text x="82" y="433">anywhere.</text>
  </g>
  <text x="86" y="522" font-family="DM Sans" font-size="24" letter-spacing="5" fill="#abe7d1">ANDROID  /  WINDOWS</text>
  ${screen('windows-library', 686, 64, 693, 528, 14)}
  ${screen('android-reader', 599, 224, 180, 400, 21)}
</svg>`
const font = { loadSystemFonts: false, fontFiles: ['brand/fonts/fraunces.ttf', 'brand/fonts/dmsans.ttf'] }
fs.writeFileSync('brand/showcase.png', new Resvg(art, { font, fitTo: { mode: 'width', value: 2160 } }).render().asPng())
