package dev.cluvex.zedsecure.crypto.soft

internal class GcmTagException : Exception("authentication tag does not match")

internal class SoftAes(key: ByteArray) {
    private val rounds: Int
    private val words: IntArray

    init {
        require(key.size == 16 || key.size == 24 || key.size == 32) { "AES key must be 16, 24 or 32 bytes" }
        val nk = key.size / 4
        rounds = nk + 6
        val total = 4 * (rounds + 1)
        val w = IntArray(total)
        for (i in 0 until nk) {
            w[i] = ((key[4 * i].toInt() and 0xff) shl 24) or ((key[4 * i + 1].toInt() and 0xff) shl 16) or
                ((key[4 * i + 2].toInt() and 0xff) shl 8) or (key[4 * i + 3].toInt() and 0xff)
        }
        var rcon = 1
        for (i in nk until total) {
            var t = w[i - 1]
            if (i % nk == 0) {
                t = subWord((t shl 8) or (t ushr 24)) xor (rcon shl 24)
                rcon = xtime(rcon)
            } else if (nk > 6 && i % nk == 4) {
                t = subWord(t)
            }
            w[i] = w[i - nk] xor t
        }
        words = w
    }

    fun encryptBlock(input: ByteArray, inOff: Int, out: ByteArray, outOff: Int) {
        val s = IntArray(16) { input[inOff + it].toInt() and 0xff }
        val t = IntArray(16)
        addRoundKey(s, 0)
        for (round in 1 until rounds) {
            subShift(s, t)
            mixColumns(t)
            t.copyInto(s)
            addRoundKey(s, round)
        }
        subShift(s, t)
        t.copyInto(s)
        addRoundKey(s, rounds)
        for (i in 0 until 16) out[outOff + i] = s[i].toByte()
    }

    private fun addRoundKey(s: IntArray, round: Int) {
        for (c in 0 until 4) {
            val word = words[4 * round + c]
            s[4 * c] = s[4 * c] xor ((word ushr 24) and 0xff)
            s[4 * c + 1] = s[4 * c + 1] xor ((word ushr 16) and 0xff)
            s[4 * c + 2] = s[4 * c + 2] xor ((word ushr 8) and 0xff)
            s[4 * c + 3] = s[4 * c + 3] xor (word and 0xff)
        }
    }

    private fun subShift(s: IntArray, out: IntArray) {
        for (c in 0 until 4) {
            for (r in 0 until 4) {
                out[r + 4 * c] = SBOX[s[r + 4 * ((c + r) % 4)]]
            }
        }
    }

    private fun mixColumns(s: IntArray) {
        for (c in 0 until 4) {
            val a0 = s[4 * c]
            val a1 = s[4 * c + 1]
            val a2 = s[4 * c + 2]
            val a3 = s[4 * c + 3]
            s[4 * c] = xtime(a0) xor xtime(a1) xor a1 xor a2 xor a3
            s[4 * c + 1] = a0 xor xtime(a1) xor xtime(a2) xor a2 xor a3
            s[4 * c + 2] = a0 xor a1 xor xtime(a2) xor xtime(a3) xor a3
            s[4 * c + 3] = xtime(a0) xor a0 xor a1 xor a2 xor xtime(a3)
        }
    }

    private fun subWord(w: Int): Int =
        (SBOX[(w ushr 24) and 0xff] shl 24) or (SBOX[(w ushr 16) and 0xff] shl 16) or
            (SBOX[(w ushr 8) and 0xff] shl 8) or SBOX[w and 0xff]

    private companion object {
        fun xtime(x: Int): Int = ((x shl 1) xor (if (x and 0x80 != 0) 0x1b else 0)) and 0xff

        fun rotl8(x: Int, shift: Int): Int = ((x shl shift) or (x ushr (8 - shift))) and 0xff

        val SBOX = IntArray(256).also { box ->
            var p = 1
            var q = 1
            do {
                p = (p xor (p shl 1) xor (if (p and 0x80 != 0) 0x1b else 0)) and 0xff
                q = (q xor (q shl 1)) and 0xff
                q = (q xor (q shl 2)) and 0xff
                q = (q xor (q shl 4)) and 0xff
                if (q and 0x80 != 0) q = q xor 0x09
                val x = q xor rotl8(q, 1) xor rotl8(q, 2) xor rotl8(q, 3) xor rotl8(q, 4)
                box[p] = (x xor 0x63) and 0xff
            } while (p != 1)
            box[0] = 0x63
        }
    }
}

internal object SoftAesGcm {
    private const val TAG = 16

    fun encrypt(key: ByteArray, nonce: ByteArray, aad: ByteArray, plain: ByteArray): ByteArray {
        val aes = SoftAes(key)
        val j0 = counterBlock(nonce)
        val out = ByteArray(plain.size + TAG)
        ctr(aes, j0, plain, plain.size, out)
        tag(aes, j0, aad, out, plain.size).copyInto(out, plain.size)
        return out
    }

    fun decrypt(key: ByteArray, nonce: ByteArray, aad: ByteArray, sealed: ByteArray): ByteArray {
        if (sealed.size < TAG) throw GcmTagException()
        val aes = SoftAes(key)
        val j0 = counterBlock(nonce)
        val size = sealed.size - TAG
        val expected = tag(aes, j0, aad, sealed, size)
        var diff = 0
        for (i in 0 until TAG) diff = diff or (expected[i].toInt() xor sealed[size + i].toInt())
        if (diff != 0) throw GcmTagException()
        val out = ByteArray(size)
        ctr(aes, j0, sealed, size, out)
        return out
    }

    private fun counterBlock(nonce: ByteArray): ByteArray {
        require(nonce.size == 12) { "GCM nonce must be 12 bytes" }
        return ByteArray(16).also {
            nonce.copyInto(it)
            it[15] = 1
        }
    }

    private fun increment(counter: ByteArray) {
        for (i in 15 downTo 12) {
            val v = (counter[i].toInt() and 0xff) + 1
            counter[i] = v.toByte()
            if (v <= 0xff) return
        }
    }

    private fun ctr(aes: SoftAes, j0: ByteArray, input: ByteArray, size: Int, out: ByteArray) {
        val counter = j0.copyOf()
        val stream = ByteArray(16)
        var offset = 0
        while (offset < size) {
            increment(counter)
            aes.encryptBlock(counter, 0, stream, 0)
            val n = minOf(16, size - offset)
            for (i in 0 until n) out[offset + i] = (input[offset + i].toInt() xor stream[i].toInt()).toByte()
            offset += n
        }
    }

    private fun tag(aes: SoftAes, j0: ByteArray, aad: ByteArray, cipher: ByteArray, size: Int): ByteArray {
        val h = ByteArray(16).also { aes.encryptBlock(ByteArray(16), 0, it, 0) }
        val ghash = GHash(h)
        var i = 0
        while (i < aad.size) {
            ghash.block(aad, i, minOf(16, aad.size - i))
            i += 16
        }
        i = 0
        while (i < size) {
            ghash.block(cipher, i, minOf(16, size - i))
            i += 16
        }
        val lengths = ByteArray(16)
        putLong(lengths, 0, aad.size.toLong() * 8)
        putLong(lengths, 8, size.toLong() * 8)
        ghash.block(lengths, 0, 16)
        val mask = ByteArray(16).also { aes.encryptBlock(j0, 0, it, 0) }
        val out = ByteArray(16)
        putLong(out, 0, ghash.hi)
        putLong(out, 8, ghash.lo)
        for (k in 0 until 16) out[k] = (out[k].toInt() xor mask[k].toInt()).toByte()
        return out
    }

    private fun putLong(target: ByteArray, at: Int, value: Long) {
        for (k in 0 until 8) target[at + k] = (value ushr (56 - 8 * k)).toByte()
    }

    private class GHash(h: ByteArray) {
        private val hHi = readLong(h, 0)
        private val hLo = readLong(h, 8)
        var hi = 0L
        var lo = 0L

        fun block(data: ByteArray, offset: Int, length: Int) {
            var xHi = 0L
            var xLo = 0L
            for (k in 0 until 16) {
                val b = if (k < length) data[offset + k].toLong() and 0xff else 0L
                if (k < 8) xHi = xHi or (b shl (56 - 8 * k)) else xLo = xLo or (b shl (56 - 8 * (k - 8)))
            }
            xHi = xHi xor hi
            xLo = xLo xor lo
            var zHi = 0L
            var zLo = 0L
            var vHi = hHi
            var vLo = hLo
            for (bit in 0 until 128) {
                val set = if (bit < 64) (xHi ushr (63 - bit)) and 1L else (xLo ushr (127 - bit)) and 1L
                if (set != 0L) {
                    zHi = zHi xor vHi
                    zLo = zLo xor vLo
                }
                val carry = vLo and 1L
                vLo = (vLo ushr 1) or (vHi shl 63)
                vHi = vHi ushr 1
                if (carry != 0L) vHi = vHi xor R
            }
            hi = zHi
            lo = zLo
        }

        private companion object {
            const val R = -0x1f00000000000000L

            fun readLong(b: ByteArray, at: Int): Long {
                var v = 0L
                for (k in 0 until 8) v = (v shl 8) or (b[at + k].toLong() and 0xff)
                return v
            }
        }
    }
}
