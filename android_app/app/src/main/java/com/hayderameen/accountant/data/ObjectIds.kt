package com.hayderameen.accountant.data

import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger

/**
 * Generates MongoDB-compatible ObjectIds on the device, so records created
 * offline keep the same id once they reach the server.
 * Layout: 4-byte seconds timestamp, 5 random bytes, 3-byte counter.
 */
object ObjectIds {
    private val random = SecureRandom()
    private val processUnique = ByteArray(5).also { random.nextBytes(it) }
    private val counter = AtomicInteger(random.nextInt(0xFFFFFF))

    fun next(): String {
        val seconds = (System.currentTimeMillis() / 1000).toInt()
        val count = counter.getAndIncrement() and 0xFFFFFF
        val bytes = ByteArray(12)
        bytes[0] = (seconds ushr 24).toByte()
        bytes[1] = (seconds ushr 16).toByte()
        bytes[2] = (seconds ushr 8).toByte()
        bytes[3] = seconds.toByte()
        System.arraycopy(processUnique, 0, bytes, 4, 5)
        bytes[9] = (count ushr 16).toByte()
        bytes[10] = (count ushr 8).toByte()
        bytes[11] = count.toByte()
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
