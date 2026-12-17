// Build a static folder that can be served anywhere, including a subdirectory.
import { readFileSync, writeFileSync, mkdirSync, copyFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, resolve } from 'node:path'

const root = dirname(fileURLToPath(import.meta.url))
const output = resolve(root, '../build/folio-site')
mkdirSync(output, { recursive: true })
for (const file of ['index.html', 'style.css', 'site.js']) {
  const text = readFileSync(resolve(root, file), 'utf8')
  const bundled = text.replaceAll(/\.\.\/brand\/([\w./-]+)/g, (source, path) => {
    const destination = resolve(output, 'brand', path)
    mkdirSync(dirname(destination), { recursive: true })
    copyFileSync(resolve(root, source), destination)
    return 'brand/' + path
  })
  writeFileSync(resolve(output, file), bundled)
}
for (const font of ['dmsans','fraunces']) {
  const license = 'brand/fonts/' + font + '.txt'
  copyFileSync(resolve(root, '..', license), resolve(output, license))
}
