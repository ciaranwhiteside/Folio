import fs from 'node:fs'
import {createHash} from 'node:crypto'
import assert from 'node:assert/strict'

// Verify the complete ZIM trailer and produce a reproducible identity without retaining the archive.
const file=process.argv[2]
const fd=fs.openSync(file,'r')
const length=fs.fstatSync(fd).size
const head=Buffer.alloc(80)
const footer=Buffer.alloc(16)
assert.equal(fs.readSync(fd,head,0,80,0),80)
assert.equal(head.readUInt32LE(0),0x044d495a)
assert.equal(head.readBigUInt64LE(72)+16n,BigInt(length))
assert.equal(fs.readSync(fd,footer,0,16,length-16),16)
fs.closeSync(fd)
const md5=createHash('md5')
const sha=createHash('sha256')
for await(const bytes of fs.createReadStream(file,{end:length-17,highWaterMark:1024*1024})){
    md5.update(bytes)
    sha.update(bytes)
}
assert.deepEqual(md5.digest(),footer)
console.log(JSON.stringify({file,length,entryCount:head.readUInt32LE(24),uuid:head.subarray(8,24).toString('hex'),checksum:footer.toString('hex'),sha256:sha.update(footer).digest('hex')}))
