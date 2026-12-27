package com.example.sshclient.ssh

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow

/**
 * Byte-bounded scrollback for one session.
 *
 * The shell appends chunks as they arrive; any number of terminal views
 * can [stream] them. A view that attaches late (coming back from SFTP,
 * rotating the screen) first receives everything still held here, then
 * follows live output. Bursts are naturally coalesced: a collector that
 * was busy picks up everything that accumulated in one piece.
 */
class OutputBuffer(private val capacityBytes: Int = 768 * 1024) {
    private val lock = Any()
    private val chunks = ArrayDeque<ByteArray>()
    private var firstSeq = 0L          // sequence number of chunks.first()
    private var nextSeq = 0L           // sequence number the next chunk gets
    private var size = 0
    private val version = MutableStateFlow(0L)

    val isEmpty: Boolean get() = synchronized(lock) { chunks.isEmpty() }

    fun append(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        synchronized(lock) {
            chunks.addLast(bytes)
            size += bytes.size
            nextSeq++
            while (size > capacityBytes && chunks.size > 1) {
                size -= chunks.removeFirst().size
                firstSeq++
            }
        }
        version.value = nextSeq
    }

    fun clear() {
        synchronized(lock) {
            chunks.clear()
            size = 0
            firstSeq = nextSeq
        }
    }

    fun stream(): Flow<ByteArray> = flow {
        var cursor = 0L
        version.collect {
            val merged = synchronized(lock) {
                if (cursor < firstSeq) cursor = firstSeq
                val from = (cursor - firstSeq).toInt()
                if (from >= chunks.size) null
                else {
                    var total = 0
                    for (i in from until chunks.size) total += chunks[i].size
                    val out = ByteArray(total)
                    var off = 0
                    for (i in from until chunks.size) {
                        val c = chunks[i]
                        System.arraycopy(c, 0, out, off, c.size)
                        off += c.size
                    }
                    cursor = nextSeq
                    out
                }
            }
            if (merged != null) emit(merged)
        }
    }
}
