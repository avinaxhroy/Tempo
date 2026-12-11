package me.avinas.tempo.desktop

/**
 * Compact Crockford Base32 IPv4 codec with an 8-bit checksum for zero-scan
 * local pairing between the Android app and browser extension.
 *
 * - `192.168.c.d` -> 5 chars formatted `XX-XXX` (e.g. `192.168.1.42` -> `02-AMV`)
 * - Other RFC1918 / CGNAT IPs (`10.x`, `172.16-31.x`, `100.64-127.x`) -> 8 chars `XXXX-XXXX`
 */
object ShortPairCode {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    private fun checksum(a: Int, b: Int, c: Int, d: Int): Int =
        (a * 73 + b * 37 + c * 19 + d * 7 + 0x5A) and 0xFF

    fun encode(ip: String): String? {
        val trimmed = ip.trim()
        if (!LocalNetworkResolver.isRoutableLocalIpv4(trimmed)) return null
        val parts = trimmed.split('.')
        if (parts.size != 4) return null
        val a = parts[0].toIntOrNull() ?: return null
        val b = parts[1].toIntOrNull() ?: return null
        val c = parts[2].toIntOrNull() ?: return null
        val d = parts[3].toIntOrNull() ?: return null
        val chk = checksum(a, b, c, d)

        if (a == 192 && b == 168) {
            val packed = (c shl 16) or (d shl 8) or chk
            val chars = CharArray(5)
            for (i in 0 until 5) {
                val shift = (4 - i) * 5
                chars[i] = ALPHABET[(packed ushr shift) and 0x1F]
            }
            return "${chars[0]}${chars[1]}-${chars[2]}${chars[3]}${chars[4]}"
        }

        val packed =
            (a.toLong() shl 32) or
                (b.toLong() shl 24) or
                (c.toLong() shl 16) or
                (d.toLong() shl 8) or
                chk.toLong()
        val chars = CharArray(8)
        for (i in 0 until 8) {
            val shift = (7 - i) * 5
            chars[i] = ALPHABET[((packed ushr shift) and 0x1FL).toInt()]
        }
        val raw = String(chars)
        return "${raw.substring(0, 4)}-${raw.substring(4, 8)}"
    }

    fun decode(raw: String): String? {
        val normalized = buildString(raw.length) {
            for (ch in raw.uppercase()) {
                when (ch) {
                    ' ', '\t', '\n', '\r', '-' -> Unit
                    'O' -> append('0')
                    'I', 'L' -> append('1')
                    else -> append(ch)
                }
            }
        }

        return when (normalized.length) {
            5 -> {
                var value = 0
                for (ch in normalized) {
                    val idx = ALPHABET.indexOf(ch)
                    if (idx < 0) return null
                    value = (value shl 5) or idx
                }
                if ((value ushr 24) != 0) return null
                val c = (value ushr 16) and 0xFF
                val d = (value ushr 8) and 0xFF
                val chk = value and 0xFF
                if (checksum(192, 168, c, d) != chk) return null
                "192.168.$c.$d"
            }
            8 -> {
                var value = 0L
                for (ch in normalized) {
                    val idx = ALPHABET.indexOf(ch)
                    if (idx < 0) return null
                    value = (value shl 5) or idx.toLong()
                }
                val a = ((value ushr 32) and 0xFFL).toInt()
                val b = ((value ushr 24) and 0xFFL).toInt()
                val c = ((value ushr 16) and 0xFFL).toInt()
                val d = ((value ushr 8) and 0xFFL).toInt()
                val chk = (value and 0xFFL).toInt()
                if (checksum(a, b, c, d) != chk) return null
                val ip = "$a.$b.$c.$d"
                if (!LocalNetworkResolver.isRoutableLocalIpv4(ip)) return null
                ip
            }
            else -> null
        }
    }
}
