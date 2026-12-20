package app.koma.launcher.data

/**
 * A small QR code encoder: byte mode, error correction level L, versions 1 to 10 (up to 271 bytes).
 * [encode] returns the dark modules row by row, or null when the text is too long.
 */
object Qr {
    private val ECC = intArrayOf(0, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18)
    private val BLK = intArrayOf(0, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4)

    private fun rawModules(v: Int): Int {
        var r = (16 * v + 128) * v + 64
        if (v >= 2) {
            val n = v / 7 + 2
            r -= (25 * n - 10) * n - 55
            if (v >= 7) r -= 36
        }
        return r
    }

    private fun mul(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((y ushr i) and 1) * x)
        }
        return z and 0xFF
    }

    private fun divisor(deg: Int): IntArray {
        val res = IntArray(deg)
        res[deg - 1] = 1
        var root = 1
        repeat(deg) {
            for (j in 0 until deg) {
                res[j] = mul(res[j], root)
                if (j + 1 < deg) res[j] = res[j] xor res[j + 1]
            }
            root = mul(root, 2)
        }
        return res
    }

    private fun remainder(data: IntArray, div: IntArray): IntArray {
        val res = IntArray(div.size)
        for (b in data) {
            val f = b xor res[0]
            System.arraycopy(res, 1, res, 0, res.size - 1)
            res[res.size - 1] = 0
            for (i in res.indices) res[i] = res[i] xor mul(div[i], f)
        }
        return res
    }

    fun encode(text: String): Array<BooleanArray>? {
        val data = text.toByteArray(Charsets.UTF_8)
        var v = 1
        var cap = 0
        while (v <= 10) {
            cap = rawModules(v) / 8 - ECC[v] * BLK[v]
            if ((4 + (if (v <= 9) 8 else 16) + 8 * data.size + 7) / 8 <= cap) break
            v++
        }
        if (v > 10) return null

        val bits = ArrayList<Int>()
        fun put(value: Int, n: Int) { for (i in n - 1 downTo 0) bits.add((value ushr i) and 1) }
        put(4, 4)
        put(data.size, if (v <= 9) 8 else 16)
        for (b in data) put(b.toInt() and 0xFF, 8)
        put(0, minOf(4, cap * 8 - bits.size))
        put(0, (8 - bits.size % 8) % 8)
        var pad = 0xEC
        while (bits.size < cap * 8) { put(pad, 8); pad = pad xor 0xEC xor 0x11 }
        val cw = IntArray(cap) { i -> var x = 0; for (j in 0 until 8) x = (x shl 1) or bits[i * 8 + j]; x }

        val nb = BLK[v]
        val ecl = ECC[v]
        val raw = rawModules(v) / 8
        val short = nb - raw % nb
        val slen = raw / nb
        val div = divisor(ecl)
        val blocks = ArrayList<IntArray>()
        var k = 0
        for (i in 0 until nb) {
            val dl = slen - ecl + (if (i < short) 0 else 1)
            val d = cw.copyOfRange(k, k + dl)
            k += dl
            val e = remainder(d, div)
            val d2 = if (i < short) d + intArrayOf(0) else d
            blocks.add(d2 + e)
        }
        val out = ArrayList<Int>()
        for (i in 0 until blocks[0].size) {
            for (j in blocks.indices) if (i != slen - ecl || j >= short) out.add(blocks[j][i])
        }

        val n = v * 4 + 17
        val mod = Array(n) { BooleanArray(n) }
        val fn = Array(n) { BooleanArray(n) }
        fun setf(x: Int, y: Int, dark: Boolean) { mod[y][x] = dark; fn[y][x] = true }
        for (i in 0 until n) { setf(6, i, i % 2 == 0); setf(i, 6, i % 2 == 0) }
        fun finder(cx: Int, cy: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val dist = maxOf(Math.abs(dx), Math.abs(dy))
                val x = cx + dx
                val y = cy + dy
                if (x in 0 until n && y in 0 until n) setf(x, y, dist != 2 && dist != 4)
            }
        }
        finder(3, 3); finder(n - 4, 3); finder(3, n - 4)
        if (v >= 2) {
            val na = v / 7 + 2
            val step = (v * 4 + na * 2 + 1) / (na * 2 - 2) * 2
            val pos = IntArray(na)
            pos[0] = 6
            for (i in 1 until na) pos[i] = n - 7 - (na - 1 - i) * step
            for (i in 0 until na) for (j in 0 until na) {
                if ((i == 0 && j == 0) || (i == 0 && j == na - 1) || (i == na - 1 && j == 0)) continue
                for (dy in -2..2) for (dx in -2..2) setf(pos[i] + dx, pos[j] + dy, maxOf(Math.abs(dx), Math.abs(dy)) != 1)
            }
        }
        fun format(mask: Int) {
            val d = (1 shl 3) or mask
            var rem = d
            repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
            val f = ((d shl 10) or rem) xor 0x5412
            fun bit(i: Int) = (f ushr i) and 1 == 1
            for (i in 0..5) setf(8, i, bit(i))
            setf(8, 7, bit(6)); setf(8, 8, bit(7)); setf(7, 8, bit(8))
            for (i in 9..14) setf(14 - i, 8, bit(i))
            for (i in 0..7) setf(n - 1 - i, 8, bit(i))
            for (i in 8..14) setf(8, n - 15 + i, bit(i))
            setf(8, n - 8, true)
        }
        format(0)
        if (v >= 7) {
            var rem = v
            repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
            val vb = (v shl 12) or rem
            for (i in 0 until 18) {
                val bit = (vb ushr i) and 1 == 1
                val a = n - 11 + i % 3
                val c = i / 3
                setf(a, c, bit); setf(c, a, bit)
            }
        }
        var idx = 0
        var right = n - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (vert in 0 until n) for (j in 0..1) {
                val x = right - j
                val upward = ((right + 1) and 2) == 0
                val y = if (upward) n - 1 - vert else vert
                if (!fn[y][x] && idx < out.size * 8) {
                    mod[y][x] = ((out[idx shr 3] ushr (7 - (idx and 7))) and 1) == 1
                    idx++
                }
            }
            right -= 2
        }
        for (y in 0 until n) for (x in 0 until n) if (!fn[y][x] && (x + y) % 2 == 0) mod[y][x] = !mod[y][x]
        format(0)
        return mod
    }
}
