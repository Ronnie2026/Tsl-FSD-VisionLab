package com.tsl.fsd.visionlab.recorder

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Installation-local key stored outside the capture directory and excluded from backups. */
internal class CaptureSignalIds private constructor(key: ByteArray) {
    private val mac = Mac.getInstance("HmacSHA256").apply {
        init(SecretKeySpec(key, "HmacSHA256"))
    }

    @Synchronized
    fun identify(channel: String, address: String): String =
        mac.doFinal("$channel:${address.uppercase()}".toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }

    companion object {
        @Synchronized
        fun load(noBackupDirectory: File): CaptureSignalIds {
            val keyFile = File(noBackupDirectory, "capture_signal_key")
            if (!keyFile.exists()) {
                val key = ByteArray(32).also(SecureRandom()::nextBytes)
                val pending = File.createTempFile("capture_signal_", ".tmp", noBackupDirectory)
                try {
                    pending.outputStream().use {
                        it.write(key)
                        it.fd.sync()
                    }
                    Files.move(pending.toPath(), keyFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
                } finally {
                    pending.delete()
                }
            }
            val key = keyFile.readBytes()
            check(key.size == 32) { "Invalid capture signal key" }
            return CaptureSignalIds(key)
        }
    }
}
