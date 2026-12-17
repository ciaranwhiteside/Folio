// Transfer to one disposable debug install without duplicating the ZIM in shared storage.
import {createServer} from "node:net"
import {randomBytes} from "node:crypto"
import {spawn,execFileSync} from "node:child_process"
import {createReadStream,statSync} from "node:fs"
import {pipeline} from "node:stream/promises"
import {once} from "node:events"
import assert from "node:assert/strict"

const serial=process.argv[2]
assert.match(serial,/^emulator-\d+$/)
const target=["-s",serial]
function adb(...args) {return execFileSync("adb",[...target,...args],{encoding:"utf8"}).trim()}
assert.equal(adb("emu","avd","name").split(/\r?\n/)[0].trim(),"FolioScale")
const src="build/large1.zim"
const size=statSync(src).size
assert.ok(size<=5217311744 && size>5217310720)
const token=randomBytes(24).toString('hex')
const server=createServer(socket=>{
    socket.setTimeout(120000,()=>socket.destroy())
    socket.once("data",chunk=>{
        if(chunk.toString()!==token)return socket.destroy()
        server.close()
        pipeline(createReadStream(src,{highWaterMark:512*1024}),socket).catch(console.error)
    })
})
server.listen(0,"127.0.0.1")
await once(server,"listening")
try {
    const cmd=["shell","am","instrument","-w","-e","volume","wiki","-e","port",String(server.address().port),"-e","token",token,"-e","class","io.folio.reader.DistinctTest","io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner"]
    const receiver=spawn("adb",[...target,...cmd],{stdio:["ignore","pipe","inherit"]})
    let report=""
    receiver.stdout.on("data",chunk=>{process.stdout.write(chunk);report+=chunk})
    assert.equal((await once(receiver,"close"))[0],0)
    assert.match(report,/OK \(1 test\)/)
} finally {server.close()}
