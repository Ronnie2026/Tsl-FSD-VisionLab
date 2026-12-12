package com.tsl.fsd.visionlab.recorder

import java.io.InputStream
import java.security.MessageDigest

/** SHA-256 of concatenated binary SHA-256 digests of consecutive 4 MiB chunks. */
object VideoIdentity {
    fun fingerprint(input: InputStream): String {
        val root = MessageDigest.getInstance("SHA-256")
        val chunk = MessageDigest.getInstance("SHA-256")
        val bytes = ByteArray(64 * 1024)
        val limit = 4 * 1024 * 1024
        var used = 0
        while (true) {
            val count = input.read(bytes, 0, minOf(bytes.size, limit - used))
            if (count < 0) break
            chunk.update(bytes, 0, count)
            used += count
            if (used == limit) {
                root.update(chunk.digest())
                used = 0
            }
        }
        if (used > 0) root.update(chunk.digest())
        return "vl1:" + root.digest().joinToString("") { "%02x".format(it) }
    }
}
