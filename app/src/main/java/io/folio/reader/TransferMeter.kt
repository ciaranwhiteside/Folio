package io.folio.reader

/** Ignore resumed bytes, phase transitions and retries when measuring throughput. */
internal class TransferMeter {
    private var previous = 0L
    private var time = 0L
    private var phase = ""
    private var speed = 0L

    fun sample(label: String, bytes: Long, now: Long): Long {
        if (phase != label || bytes < previous || now <= time) speed = 0
        else {
            val instantaneous = (bytes - previous) * 1000 / (now - time)
            speed = if (speed == 0L) instantaneous else (speed * 3 + instantaneous) / 4
        }
        previous = bytes
        time = now
        phase = label
        return speed
    }
}
