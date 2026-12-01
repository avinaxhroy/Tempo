package me.avinas.tempo.data.musicolet

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Musicolet's backup members are Blowfish-ECB encrypted with a fixed, hard-coded key.
 *
 * Musicolet (Krosbits) writes every file inside its backup ZIP — the `DB_SONGS_LOG`
 * SQLite database and each `PCs_*` play-count database — through the same Blowfish
 * ECB cipher using the literal key `JSTMUSIC_2`, PKCS#5/PKCS#7 padded. This is
 * obfuscation rather than secrecy: the key ships inside the app and two independent
 * third-party decoders use the same constant.
 *
 * The cipher is requested with no explicit provider so the platform picks one:
 * `Blowfish/ECB/NoPadding` is served by `SunJCE` on the JVM and by
 * `com.android.org.bouncycastle` on Android, which registers
 * `Cipher.BLOWFISH -> Blowfish$ECB` and keeps `BlowfishEngine` in its non-removed
 * set. Padding is stripped by hand because Musicolet's trailing pad byte is not
 * always well-formed; a strict `PKCS5Padding` would throw on the truncated final
 * block some backups contain.
 *
 * Nothing here is secret-dependent, and nothing is trusted: a member that does not
 * decrypt to a SQLite header is reported as not-a-database rather than parsed.
 */
internal object MusicoletCrypto {
    /** The literal key Musicolet uses for every backup member. */
    const val KEY = "JSTMUSIC_2"

    private const val TRANSFORMATION = "Blowfish/ECB/NoPadding"
    private const val KEY_ALGORITHM = "Blowfish"
    private const val BLOCK_SIZE = 8
    private const val SQLITE_HEADER_SIZE = 100
    private const val STREAM_BUFFER_SIZE = 64 * 1024

    /** Every SQLite database file starts with this 16-byte header. */
    private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    /** True when [bytes] begins with the SQLite file header. */
    fun looksLikeSqlite(bytes: ByteArray): Boolean = looksLikeSqlite(bytes, bytes.size)

    fun looksLikeSqlite(
        bytes: ByteArray,
        length: Int,
    ): Boolean {
        if (length < SQLITE_MAGIC.size) return false
        for (i in SQLITE_MAGIC.indices) {
            if (bytes[i] != SQLITE_MAGIC[i]) return false
        }
        return true
    }

    /**
     * Returns the SQLite database in [raw], decrypting it when necessary.
     *
     * Returns the bytes unchanged when they are already a SQLite file — which is what
     * a user who decrypted the database themselves will hand us, and what a future
     * Musicolet that stops encrypting would produce. Returns null when [raw] is
     * neither a database nor Blowfish ciphertext that decrypts to one.
     */
    fun decryptSqlite(raw: ByteArray): ByteArray? {
        if (looksLikeSqlite(raw)) return raw

        // Blowfish is a 64-bit block cipher: anything not a whole number of blocks
        // is not ciphertext this key produced.
        if (raw.isEmpty() || raw.size % BLOCK_SIZE != 0) return null

        val plain =
            try {
                val cipher = newDecryptCipher()
                cipher.doFinal(raw)
            } catch (e: Exception) {
                // A platform without a Blowfish provider, or malformed input: both are
                // "this member is not a database we can read", never a crash.
                return null
            }

        if (!looksLikeSqlite(plain)) return null
        val pageSize = parseSqlitePageSize(plain, plain.size)
        return stripPadding(plain, pageSize)
    }

    /**
     * Streams [input] into [target] in O(1) memory, decrypting Blowfish-ECB on the fly
     * when needed and validating the SQLite header on the very first 16 bytes.
     *
     * Returns the number of decrypted bytes written, or null when [input] is not a
     * readable SQLite file (plaintext or Blowfish-encrypted) or exceeds [maxBytes].
     */
    fun decryptSqliteToFile(
        input: InputStream,
        target: File,
        maxBytes: Long,
    ): Long? {
        val head = ByteArray(SQLITE_MAGIC.size)
        val headRead = readFully(input, head, 0, head.size)
        if (headRead < SQLITE_MAGIC.size) return null

        if (looksLikeSqlite(head, headRead)) {
            return copyPlainSqlite(head, headRead, input, target, maxBytes)
        }

        val cipher =
            try {
                newDecryptCipher()
            } catch (_: Exception) {
                return null
            }

        val firstPlain = cipher.update(head, 0, head.size) ?: return null
        if (!looksLikeSqlite(firstPlain, firstPlain.size)) return null

        var totalRaw = headRead.toLong()
        if (totalRaw > maxBytes) return null

        val headerCapture = ByteArray(SQLITE_HEADER_SIZE)
        var headerCaptured = 0
        fun captureHeader(
            bytes: ByteArray,
            len: Int,
        ) {
            if (headerCaptured >= SQLITE_HEADER_SIZE) return
            val take = minOf(len, SQLITE_HEADER_SIZE - headerCaptured)
            System.arraycopy(bytes, 0, headerCapture, headerCaptured, take)
            headerCaptured += take
        }
        captureHeader(firstPlain, firstPlain.size)

        // Hold the final 8-byte block until EOF so we can strip PKCS#5 padding accurately
        // without loading the entire database into heap.
        val tail = ByteArray(BLOCK_SIZE)
        System.arraycopy(firstPlain, BLOCK_SIZE, tail, 0, BLOCK_SIZE)

        val readBuf = ByteArray(STREAM_BUFFER_SIZE)
        val carry = ByteArray(BLOCK_SIZE)
        var carryLen = 0
        var writtenBytes = 0L

        try {
            FileOutputStream(target).use { out ->
                // Write the first 8 bytes (bytes 0..7 of SQLite magic); bytes 8..15 sit in tail.
                out.write(firstPlain, 0, BLOCK_SIZE)
                writtenBytes += BLOCK_SIZE

                while (true) {
                    val n = input.read(readBuf)
                    if (n < 0) break
                    if (n == 0) continue

                    totalRaw += n
                    if (totalRaw > maxBytes) {
                        out.close()
                        target.delete()
                        return null
                    }

                    val combinedLen = carryLen + n
                    val fullBlocks = (combinedLen / BLOCK_SIZE) * BLOCK_SIZE
                    if (fullBlocks == 0) {
                        System.arraycopy(readBuf, 0, carry, carryLen, n)
                        carryLen = combinedLen
                        continue
                    }

                    val decrypted =
                        if (carryLen == 0) {
                            cipher.update(readBuf, 0, fullBlocks)
                        } else {
                            val firstBlock = ByteArray(BLOCK_SIZE)
                            System.arraycopy(carry, 0, firstBlock, 0, carryLen)
                            val fromRead = BLOCK_SIZE - carryLen
                            System.arraycopy(readBuf, 0, firstBlock, carryLen, fromRead)
                            val headBlockPlain = cipher.update(firstBlock, 0, BLOCK_SIZE)
                            val remainingFull = fullBlocks - BLOCK_SIZE
                            if (remainingFull > 0) {
                                val restPlain = cipher.update(readBuf, fromRead, remainingFull)
                                if (headBlockPlain != null && restPlain != null) {
                                    headBlockPlain + restPlain
                                } else {
                                    headBlockPlain ?: restPlain
                                }
                            } else {
                                headBlockPlain
                            }
                        }

                    val newCarryLen = combinedLen - fullBlocks
                    if (newCarryLen > 0) {
                        val readOffset = n - newCarryLen
                        System.arraycopy(readBuf, readOffset, carry, 0, newCarryLen)
                    }
                    carryLen = newCarryLen

                    if (decrypted != null && decrypted.isNotEmpty()) {
                        captureHeader(decrypted, decrypted.size)
                        // Flush previous tail + all newly decrypted bytes except the new final block.
                        out.write(tail, 0, BLOCK_SIZE)
                        writtenBytes += BLOCK_SIZE
                        val middleLen = decrypted.size - BLOCK_SIZE
                        if (middleLen > 0) {
                            out.write(decrypted, 0, middleLen)
                            writtenBytes += middleLen
                        }
                        System.arraycopy(decrypted, middleLen, tail, 0, BLOCK_SIZE)
                    }
                }

                // Blowfish is a 64-bit block cipher: leftover bytes mean this was not valid ciphertext.
                if (carryLen != 0) {
                    out.close()
                    target.delete()
                    return null
                }

                val totalPlainLen = writtenBytes + BLOCK_SIZE
                val pageSize = parseSqlitePageSize(headerCapture, headerCaptured)
                val padToStrip = validPaddingLength(tail, totalPlainLen, pageSize)
                val tailKeep = BLOCK_SIZE - padToStrip
                if (tailKeep > 0) {
                    out.write(tail, 0, tailKeep)
                    writtenBytes += tailKeep
                }
            }
        } catch (_: Exception) {
            target.delete()
            return null
        }

        normalizeWalHeader(target)
        return writtenBytes
    }

    /**
     * If a decrypted backup copy of a SQLite database has WAL header flags (bytes 18–19 = 2)
     * without accompanying `-wal`/`-shm` sidecar files, Android's `OPEN_READONLY` can refuse
     * to open it. Resetting both bytes to 1 (legacy rollback journal) on our private temp copy
     * makes the snapshot safely readable read-only.
     */
    fun normalizeWalHeader(dbFile: File) {
        if (!dbFile.isFile || dbFile.length() < SQLITE_HEADER_SIZE) return
        try {
            RandomAccessFile(dbFile, "rw").use { raf ->
                val header = ByteArray(20)
                if (raf.read(header) < 20) return
                if (!looksLikeSqlite(header, 16)) return
                if (header[18].toInt() == 2 && header[19].toInt() == 2) {
                    raf.seek(18L)
                    raf.writeByte(1)
                    raf.writeByte(1)
                }
            }
        } catch (_: Exception) {
            // Read-only test fixture or filesystem quirk; leave as-is and let SQLite try.
        }
    }

    private fun copyPlainSqlite(
        head: ByteArray,
        headLen: Int,
        input: InputStream,
        target: File,
        maxBytes: Long,
    ): Long? {
        var total = headLen.toLong()
        if (total > maxBytes) return null
        val buf = ByteArray(STREAM_BUFFER_SIZE)
        try {
            FileOutputStream(target).use { out ->
                out.write(head, 0, headLen)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    total += n
                    if (total > maxBytes) {
                        out.close()
                        target.delete()
                        return null
                    }
                    out.write(buf, 0, n)
                }
            }
        } catch (_: Exception) {
            target.delete()
            return null
        }
        normalizeWalHeader(target)
        return total
    }

    private fun newDecryptCipher(): Cipher {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(KEY.toByteArray(Charsets.UTF_8), KEY_ALGORITHM))
        return cipher
    }

    /**
     * Reads SQLite's page size from header bytes 16..17 (big-endian unsigned 16-bit;
     * 1 represents 65536). Returns null if the header is too short or invalid.
     */
    private fun parseSqlitePageSize(
        header: ByteArray,
        length: Int,
    ): Int? {
        if (length < SQLITE_HEADER_SIZE) return null
        val raw = ((header[16].toInt() and 0xFF) shl 8) or (header[17].toInt() and 0xFF)
        val size = if (raw == 1) 65_536 else raw
        return size.takeIf { it in 512..65_536 && (it and (it - 1)) == 0 }
    }

    /**
     * Determines how many PKCS#5/PKCS#7 padding bytes to strip from the final 8-byte block.
     *
     * A real SQLite database file's size is always an exact multiple of its page size
     * (at least 512 bytes, always a multiple of 8). If an unpadded SQLite file happens
     * to end in byte `0x01`, blind PKCS#5 unpadding would truncate its last page; checking
     * [pageSize] prevents that corruption while still stripping valid padding on both real
     * SQLite databases and synthetic test payloads.
     */
    private fun validPaddingLength(
        lastBlock: ByteArray,
        totalPlainLength: Long,
        pageSize: Int?,
    ): Int {
        if (lastBlock.isEmpty()) return 0
        val pad = lastBlock[lastBlock.size - 1].toInt() and 0xFF
        if (pad < 1 || pad > BLOCK_SIZE || pad > lastBlock.size || pad.toLong() > totalPlainLength) return 0
        for (i in lastBlock.size - pad until lastBlock.size) {
            if ((lastBlock[i].toInt() and 0xFF) != pad) return 0
        }
        if (pageSize != null && totalPlainLength >= pageSize.toLong()) {
            // Already page-aligned -> unpadded SQLite file, never strip trailing bytes.
            if (totalPlainLength % pageSize.toLong() == 0L) return 0
            // Strip only if stripping restores exact page alignment.
            if ((totalPlainLength - pad) % pageSize.toLong() != 0L) return 0
        }
        return pad
    }

    /**
     * Removes PKCS#5/PKCS#7 padding, tolerating a pad byte that does not match the
     * block it claims to be (some Musicolet versions leave the tail block raw).
     */
    private fun stripPadding(
        plain: ByteArray,
        pageSize: Int?,
    ): ByteArray {
        if (plain.size < BLOCK_SIZE) return plain
        val tail = plain.copyOfRange(plain.size - BLOCK_SIZE, plain.size)
        val pad = validPaddingLength(tail, plain.size.toLong(), pageSize)
        return if (pad == 0) plain else plain.copyOf(plain.size - pad)
    }

    private fun readFully(
        stream: InputStream,
        buf: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        var total = 0
        while (total < length) {
            val n = stream.read(buf, offset + total, length - total)
            if (n < 0) break
            total += n
        }
        return total
    }
}
