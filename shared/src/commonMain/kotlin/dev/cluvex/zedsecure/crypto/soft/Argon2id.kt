package dev.cluvex.zedsecure.crypto.soft

internal class Blake2b(private val outLength: Int) {
    private val h = IV.copyOf()
    private val buffer = ByteArray(128)
    private var buffered = 0
    private var counter = 0L
    private val m = LongArray(16)
    private val v = LongArray(16)

    init {
        require(outLength in 1..64)
        h[0] = h[0] xor (0x01010000L or outLength.toLong())
    }

    fun update(data: ByteArray): Blake2b {
        var offset = 0
        while (offset < data.size) {
            if (buffered == 128) {
                counter += 128
                compress(last = false)
                buffered = 0
            }
            val n = minOf(128 - buffered, data.size - offset)
            data.copyInto(buffer, buffered, offset, offset + n)
            buffered += n
            offset += n
        }
        return this
    }

    fun digest(): ByteArray {
        counter += buffered
        for (i in buffered until 128) buffer[i] = 0
        compress(last = true)
        val out = ByteArray(outLength)
        for (i in 0 until outLength) out[i] = (h[i / 8] ushr (8 * (i % 8))).toByte()
        return out
    }

    private fun compress(last: Boolean) {
        for (i in 0 until 16) {
            var word = 0L
            for (k in 7 downTo 0) word = (word shl 8) or (buffer[i * 8 + k].toLong() and 0xff)
            m[i] = word
        }
        for (i in 0 until 8) {
            v[i] = h[i]
            v[i + 8] = IV[i]
        }
        v[12] = v[12] xor counter
        if (last) v[14] = v[14].inv()
        for (round in 0 until 12) {
            val s = SIGMA[round % 10]
            mix(0, 4, 8, 12, m[s[0]], m[s[1]])
            mix(1, 5, 9, 13, m[s[2]], m[s[3]])
            mix(2, 6, 10, 14, m[s[4]], m[s[5]])
            mix(3, 7, 11, 15, m[s[6]], m[s[7]])
            mix(0, 5, 10, 15, m[s[8]], m[s[9]])
            mix(1, 6, 11, 12, m[s[10]], m[s[11]])
            mix(2, 7, 8, 13, m[s[12]], m[s[13]])
            mix(3, 4, 9, 14, m[s[14]], m[s[15]])
        }
        for (i in 0 until 8) h[i] = h[i] xor v[i] xor v[i + 8]
    }

    private fun mix(a: Int, b: Int, c: Int, d: Int, x: Long, y: Long) {
        v[a] = v[a] + v[b] + x
        v[d] = (v[d] xor v[a]).rotateRight(32)
        v[c] = v[c] + v[d]
        v[b] = (v[b] xor v[c]).rotateRight(24)
        v[a] = v[a] + v[b] + y
        v[d] = (v[d] xor v[a]).rotateRight(16)
        v[c] = v[c] + v[d]
        v[b] = (v[b] xor v[c]).rotateRight(63)
    }

    private companion object {
        val IV = longArrayOf(
            0x6a09e667f3bcc908uL.toLong(), 0xbb67ae8584caa73buL.toLong(),
            0x3c6ef372fe94f82buL.toLong(), 0xa54ff53a5f1d36f1uL.toLong(),
            0x510e527fade682d1uL.toLong(), 0x9b05688c2b3e6c1fuL.toLong(),
            0x1f83d9abfb41bd6buL.toLong(), 0x5be0cd19137e2179uL.toLong(),
        )

        val SIGMA = arrayOf(
            intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
            intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
            intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4),
            intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
            intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13),
            intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
            intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11),
            intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
            intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5),
            intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0),
        )
    }
}

internal object Argon2id {
    private const val BLOCK_WORDS = 128
    private const val SYNC_POINTS = 4
    private const val VERSION = 0x13
    private const val TYPE_ID = 2

    fun hash(
        password: ByteArray,
        salt: ByteArray,
        memoryKiB: Int,
        iterations: Int,
        parallelism: Int,
        length: Int,
    ): ByteArray {
        require(parallelism >= 1 && iterations >= 1 && length >= 4)
        val lanes = parallelism
        val segmentLength = maxOf(memoryKiB, 2 * SYNC_POINTS * lanes) / (lanes * SYNC_POINTS)
        val laneLength = segmentLength * SYNC_POINTS
        val blocks = laneLength * lanes
        val memory = LongArray(blocks * BLOCK_WORDS)

        val h0 = Blake2b(64)
            .update(le32(lanes)).update(le32(length)).update(le32(memoryKiB)).update(le32(iterations))
            .update(le32(VERSION)).update(le32(TYPE_ID))
            .update(le32(password.size)).update(password)
            .update(le32(salt.size)).update(salt)
            .update(le32(0)).update(le32(0))
            .digest()
        for (lane in 0 until lanes) {
            for (k in 0..1) {
                val bytes = hPrime(h0 + le32(k) + le32(lane), BLOCK_WORDS * 8)
                val base = (lane * laneLength + k) * BLOCK_WORDS
                for (w in 0 until BLOCK_WORDS) {
                    var word = 0L
                    for (b in 7 downTo 0) word = (word shl 8) or (bytes[w * 8 + b].toLong() and 0xff)
                    memory[base + w] = word
                }
            }
        }

        val state = State(memory, lanes, laneLength, segmentLength, blocks, iterations)
        for (pass in 0 until iterations) {
            for (slice in 0 until SYNC_POINTS) {
                for (lane in 0 until lanes) fillSegment(state, pass, lane, slice)
            }
        }

        val last = LongArray(BLOCK_WORDS)
        for (lane in 0 until lanes) {
            val base = (lane * laneLength + laneLength - 1) * BLOCK_WORDS
            for (w in 0 until BLOCK_WORDS) last[w] = last[w] xor memory[base + w]
        }
        val lastBytes = ByteArray(BLOCK_WORDS * 8)
        for (w in 0 until BLOCK_WORDS) {
            for (b in 0 until 8) lastBytes[w * 8 + b] = (last[w] ushr (8 * b)).toByte()
        }
        return hPrime(lastBytes, length)
    }

    private class State(
        val memory: LongArray,
        val lanes: Int,
        val laneLength: Int,
        val segmentLength: Int,
        val blocks: Int,
        val passes: Int,
    ) {
        val r = LongArray(BLOCK_WORDS)
        val keep = LongArray(BLOCK_WORDS)
        val address = LongArray(BLOCK_WORDS)
        val input = LongArray(BLOCK_WORDS)
    }

    private fun fillSegment(st: State, pass: Int, lane: Int, slice: Int) {
        val independent = pass == 0 && slice < SYNC_POINTS / 2
        if (independent) {
            st.input.fill(0L)
            st.input[0] = pass.toLong()
            st.input[1] = lane.toLong()
            st.input[2] = slice.toLong()
            st.input[3] = st.blocks.toLong()
            st.input[4] = st.passes.toLong()
            st.input[5] = TYPE_ID.toLong()
        }
        var start = 0
        if (pass == 0 && slice == 0) {
            start = 2
            if (independent) nextAddresses(st)
        }
        var current = lane * st.laneLength + slice * st.segmentLength + start
        var previous = if (current % st.laneLength == 0) current + st.laneLength - 1 else current - 1
        for (index in start until st.segmentLength) {
            if (current % st.laneLength == 1) previous = current - 1
            val random = if (independent) {
                if (index % BLOCK_WORDS == 0) nextAddresses(st)
                st.address[index % BLOCK_WORDS]
            } else {
                st.memory[previous * BLOCK_WORDS]
            }
            val refLane = if (pass == 0 && slice == 0) lane else ((random ushr 32) % st.lanes).toInt()
            val refIndex = indexAlpha(st, pass, slice, index, random and 0xFFFFFFFFL, refLane == lane)
            val ref = st.laneLength * refLane + refIndex
            fillBlock(st, previous * BLOCK_WORDS, ref * BLOCK_WORDS, current * BLOCK_WORDS, pass != 0)
            current++
            previous++
        }
    }

    private fun indexAlpha(st: State, pass: Int, slice: Int, index: Int, random32: Long, sameLane: Boolean): Int {
        val area: Long = if (pass == 0) {
            when {
                slice == 0 -> (index - 1).toLong()
                sameLane -> (slice * st.segmentLength + index - 1).toLong()
                else -> (slice * st.segmentLength + if (index == 0) -1 else 0).toLong()
            }
        } else {
            if (sameLane) {
                (st.laneLength - st.segmentLength + index - 1).toLong()
            } else {
                (st.laneLength - st.segmentLength + if (index == 0) -1 else 0).toLong()
            }
        }
        var relative = (random32 * random32) ushr 32
        relative = area - 1 - ((area * relative) ushr 32)
        val startPosition = if (pass != 0 && slice != SYNC_POINTS - 1) (slice + 1) * st.segmentLength else 0
        return ((startPosition + relative) % st.laneLength).toInt()
    }

    private fun fillBlock(st: State, prev: Int, ref: Int, next: Int, withXor: Boolean) {
        val mem = st.memory
        val r = st.r
        val keep = st.keep
        for (w in 0 until BLOCK_WORDS) {
            r[w] = mem[ref + w] xor mem[prev + w]
            keep[w] = if (withXor) r[w] xor mem[next + w] else r[w]
        }
        permute(r)
        for (w in 0 until BLOCK_WORDS) mem[next + w] = keep[w] xor r[w]
    }

    private fun nextAddresses(st: State) {
        st.input[6]++
        compressZero(st.input, st.address)
        compressZero(st.address.copyOf(), st.address)
    }

    private fun compressZero(source: LongArray, target: LongArray) {
        val r = source.copyOf()
        permute(r)
        for (w in 0 until BLOCK_WORDS) target[w] = source[w] xor r[w]
    }

    private fun permute(v: LongArray) {
        for (i in 0 until 8) round(v, ROWS[i])
        for (i in 0 until 8) round(v, COLUMNS[i])
    }

    private fun round(v: LongArray, x: IntArray) {
        mix(v, x[0], x[4], x[8], x[12])
        mix(v, x[1], x[5], x[9], x[13])
        mix(v, x[2], x[6], x[10], x[14])
        mix(v, x[3], x[7], x[11], x[15])
        mix(v, x[0], x[5], x[10], x[15])
        mix(v, x[1], x[6], x[11], x[12])
        mix(v, x[2], x[7], x[8], x[13])
        mix(v, x[3], x[4], x[9], x[14])
    }

    private fun mix(v: LongArray, a: Int, b: Int, c: Int, d: Int) {
        v[a] = blaMka(v[a], v[b])
        v[d] = (v[d] xor v[a]).rotateRight(32)
        v[c] = blaMka(v[c], v[d])
        v[b] = (v[b] xor v[c]).rotateRight(24)
        v[a] = blaMka(v[a], v[b])
        v[d] = (v[d] xor v[a]).rotateRight(16)
        v[c] = blaMka(v[c], v[d])
        v[b] = (v[b] xor v[c]).rotateRight(63)
    }

    private fun blaMka(x: Long, y: Long): Long = x + y + 2L * (x and 0xFFFFFFFFL) * (y and 0xFFFFFFFFL)

    private val ROWS = Array(8) { i -> IntArray(16) { 16 * i + it } }

    private val COLUMNS = Array(8) { i -> IntArray(16) { k -> 2 * i + (k % 2) + 16 * (k / 2) } }

    private fun hPrime(input: ByteArray, length: Int): ByteArray {
        if (length <= 64) return Blake2b(length).update(le32(length)).update(input).digest()
        val out = ByteArray(length)
        var v = Blake2b(64).update(le32(length)).update(input).digest()
        v.copyInto(out, 0, 0, 32)
        var position = 32
        val r = (length + 31) / 32 - 2
        for (i in 2..r) {
            v = Blake2b(64).update(v).digest()
            v.copyInto(out, position, 0, 32)
            position += 32
        }
        val tail = length - 32 * r
        Blake2b(tail).update(v).digest().copyInto(out, position)
        return out
    }

    private fun le32(value: Int): ByteArray =
        byteArrayOf(value.toByte(), (value ushr 8).toByte(), (value ushr 16).toByte(), (value ushr 24).toByte())
}
