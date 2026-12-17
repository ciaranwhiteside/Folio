// Create a disposable search fixture from the pinned Wikipedia climate mini archive.
// Preserve directory order, but hide the body index from libzim by changing its key.
const fs = require('node:fs')
const crypto = require('node:crypto')
const data = fs.readFileSync('build/climate.zim')
const sha = crypto.createHash('sha256').update(data).digest('hex')
if (sha !== 'dbcc313b4dd30cf7abbb1e6481c493d82937262158ea97624ca879a0bcf98b67')
    throw Error('Expected the 2026-10 climate-change mini archive')
const table = Number(data.readBigUInt64LE(32))
const count = data.readUInt32LE(24)
let changed = false
for (let i = count - 1; i >= 0; --i) {
    const offset = Number(data.readBigUInt64LE(table + 8 * i))
    if (data[offset + 3] !== 88) continue
    const key = offset + 16
    if (data.toString('utf8', key, data.indexOf(0, key)) === 'fulltext/xapian') {
        data.write('fulltexu/xapian', key)
        changed = true
        break
    }
}
if (!changed) throw Error('Missing full-text index')
crypto.createHash('md5').update(data.subarray(0, -16)).digest().copy(data, data.length - 16)
const path = 'build/noindex91.zim'
if (!fs.existsSync(path)) fs.writeFileSync(path, data, { flag: 'wx' })
if (!fs.readFileSync(path).equals(data)) throw Error('Existing fixture differs')
console.log('Verified', path)
