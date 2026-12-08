package com.campuseats.release

import java.io.File
import java.security.MessageDigest

/** 计算 APK 的 SHA-256（小写十六进制），供清单与客户端校验共用同一算法。 */
object ApkChecksum {
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }
}
