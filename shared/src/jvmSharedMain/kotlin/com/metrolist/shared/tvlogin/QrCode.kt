package com.metrolist.shared.tvlogin

/** A small QR encoder for the short address on the TV sign-in screen: byte mode, error correction M, versions 1 to 5. */
class QrCode private constructor(
    val size: Int,
    private val modules: Array<BooleanArray>,
) {
    fun isDark(
        x: Int,
        y: Int,
    ): Boolean = modules[y][x]

    private class Version(
        val number: Int,
        val dataPerBlock: Int,
        val eccPerBlock: Int,
        val blocks: Int,
    ) {
        val dataSize get() = dataPerBlock * blocks

        // The mode takes 4 bits and the length 8.
        val capacity get() = dataSize - 2
        val size get() = number * 4 + 17
    }

    private class Canvas(
        val size: Int,
    ) {
        val dark = Array(size) { BooleanArray(size) }
        val reserved = Array(size) { BooleanArray(size) }

        fun reserve(
            x: Int,
            y: Int,
            isDark: Boolean,
        ) {
            dark[y][x] = isDark
            reserved[y][x] = true
        }
    }

    companion object {
        private val versions =
            listOf(
                Version(1, 16, 10, 1),
                Version(2, 28, 16, 1),
                Version(3, 44, 26, 1),
                Version(4, 32, 18, 2),
                Version(5, 43, 24, 2),
            )

        fun encode(text: String): QrCode {
            val bytes = text.encodeToByteArray()
            val version = requireNotNull(versions.firstOrNull { bytes.size <= it.capacity }) { "Text is too long for a QR code." }
            val codewords = interleave(version, dataCodewords(version, bytes))
            return (0..7)
                .map { mask -> draw(version, codewords, mask) }
                .minBy(::penalty)
                .let { QrCode(it.size, it) }
        }

        private fun dataCodewords(
            version: Version,
            bytes: ByteArray,
        ): IntArray {
            val bits = ArrayList<Boolean>(version.dataSize * 8)

            fun append(
                value: Int,
                count: Int,
            ) {
                for (bit in count - 1 downTo 0) bits += (value ushr bit) and 1 == 1
            }
            append(0b0100, 4)
            append(bytes.size, 8)
            bytes.forEach { append(it.toInt() and 0xff, 8) }
            append(0, minOf(4, version.dataSize * 8 - bits.size))
            while (bits.size % 8 != 0) bits += false
            val used = bits.size / 8
            return IntArray(version.dataSize) { index ->
                if (index < used) {
                    (0..7).fold(0) { value, bit -> (value shl 1) or if (bits[index * 8 + bit]) 1 else 0 }
                } else if ((index - used) % 2 == 0) {
                    0xec
                } else {
                    0x11
                }
            }
        }

        private fun interleave(
            version: Version,
            data: IntArray,
        ): IntArray {
            val blocks = List(version.blocks) { data.copyOfRange(it * version.dataPerBlock, (it + 1) * version.dataPerBlock) }
            val divisor = eccDivisor(version.eccPerBlock)
            val ecc = blocks.map { eccRemainder(it, divisor) }
            return buildList {
                for (index in 0 until version.dataPerBlock) blocks.forEach { add(it[index]) }
                for (index in 0 until version.eccPerBlock) ecc.forEach { add(it[index]) }
            }.toIntArray()
        }

        private fun multiply(
            left: Int,
            right: Int,
        ): Int {
            var result = 0
            for (bit in 7 downTo 0) {
                result = (result shl 1) xor ((result ushr 7) * 0x11d)
                result = result xor (((right ushr bit) and 1) * left)
            }
            return result
        }

        private fun eccDivisor(degree: Int): IntArray {
            val result = IntArray(degree).also { it[degree - 1] = 1 }
            var root = 1
            repeat(degree) {
                for (index in result.indices) {
                    result[index] = multiply(result[index], root)
                    if (index + 1 < degree) result[index] = result[index] xor result[index + 1]
                }
                root = multiply(root, 2)
            }
            return result
        }

        private fun eccRemainder(
            data: IntArray,
            divisor: IntArray,
        ): IntArray {
            val result = IntArray(divisor.size)
            data.forEach { value ->
                val factor = value xor result[0]
                result.copyInto(result, 0, 1)
                result[result.lastIndex] = 0
                divisor.forEachIndexed { index, coefficient -> result[index] = result[index] xor multiply(coefficient, factor) }
            }
            return result
        }

        private fun draw(
            version: Version,
            codewords: IntArray,
            mask: Int,
        ): Array<BooleanArray> {
            val canvas = Canvas(version.size)
            drawFixedPatterns(canvas, version)
            drawFormat(canvas, mask)
            drawCodewords(canvas, codewords)
            for (y in 0 until canvas.size) {
                for (x in 0 until canvas.size) {
                    if (!canvas.reserved[y][x] && isMasked(mask, x, y)) canvas.dark[y][x] = !canvas.dark[y][x]
                }
            }
            return canvas.dark
        }

        private fun drawFixedPatterns(
            canvas: Canvas,
            version: Version,
        ) {
            val size = canvas.size
            for (index in 0 until size) {
                canvas.reserve(6, index, index % 2 == 0)
                canvas.reserve(index, 6, index % 2 == 0)
            }
            listOf(3 to 3, size - 4 to 3, 3 to size - 4).forEach { (centerX, centerY) ->
                for (dy in -4..4) {
                    for (dx in -4..4) {
                        val x = centerX + dx
                        val y = centerY + dy
                        val ring = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                        if (x in 0 until size && y in 0 until size) canvas.reserve(x, y, ring != 2 && ring != 4)
                    }
                }
            }
            if (version.number >= 2) {
                val center = size - 7
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        canvas.reserve(center + dx, center + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
                    }
                }
            }
        }

        private fun drawFormat(
            canvas: Canvas,
            mask: Int,
        ) {
            // Correction level M is encoded as 00, so only the mask remains.
            var remainder = mask
            repeat(10) { remainder = (remainder shl 1) xor ((remainder ushr 9) * 0x537) }
            val bits = ((mask shl 10) or remainder) xor 0x5412

            fun bit(index: Int) = (bits ushr index) and 1 == 1
            val size = canvas.size
            for (index in 0..5) canvas.reserve(8, index, bit(index))
            canvas.reserve(8, 7, bit(6))
            canvas.reserve(8, 8, bit(7))
            canvas.reserve(7, 8, bit(8))
            for (index in 9..14) canvas.reserve(14 - index, 8, bit(index))
            for (index in 0..7) canvas.reserve(size - 1 - index, 8, bit(index))
            for (index in 8..14) canvas.reserve(8, size - 15 + index, bit(index))
            canvas.reserve(8, size - 8, true)
        }

        private fun drawCodewords(
            canvas: Canvas,
            codewords: IntArray,
        ) {
            val size = canvas.size
            var index = 0
            var right = size - 1
            while (right >= 1) {
                if (right == 6) right = 5
                for (step in 0 until size) {
                    for (column in 0..1) {
                        val x = right - column
                        val upward = (right + 1) and 2 == 0
                        val y = if (upward) size - 1 - step else step
                        if (!canvas.reserved[y][x] && index < codewords.size * 8) {
                            canvas.dark[y][x] = (codewords[index ushr 3] ushr (7 - (index and 7))) and 1 == 1
                            index++
                        }
                    }
                }
                right -= 2
            }
        }

        private fun isMasked(
            mask: Int,
            x: Int,
            y: Int,
        ): Boolean =
            when (mask) {
                0 -> (x + y) % 2 == 0
                1 -> y % 2 == 0
                2 -> x % 3 == 0
                3 -> (x + y) % 3 == 0
                4 -> (x / 3 + y / 2) % 2 == 0
                5 -> x * y % 2 + x * y % 3 == 0
                6 -> (x * y % 2 + x * y % 3) % 2 == 0
                else -> ((x + y) % 2 + x * y % 3) % 2 == 0
            }

        /** Long runs, solid squares and an uneven share of dark modules make a code harder to read. */
        private fun penalty(modules: Array<BooleanArray>): Int {
            val size = modules.size
            var result = 0
            for (line in 0 until size) {
                for (rows in listOf(true, false)) {
                    var run = 0
                    var previous = false
                    for (index in 0 until size) {
                        val dark = if (rows) modules[line][index] else modules[index][line]
                        run = if (index > 0 && dark == previous) run + 1 else 1
                        previous = dark
                        if (run == 5) result += 3 else if (run > 5) result++
                    }
                }
            }
            for (y in 0 until size - 1) {
                for (x in 0 until size - 1) {
                    val dark = modules[y][x]
                    if (dark == modules[y][x + 1] && dark == modules[y + 1][x] && dark == modules[y + 1][x + 1]) result += 3
                }
            }
            val share = modules.sumOf { row -> row.count { it } } * 100 / (size * size)
            return result + kotlin.math.abs(share - 50) / 5 * 10
        }
    }
}
