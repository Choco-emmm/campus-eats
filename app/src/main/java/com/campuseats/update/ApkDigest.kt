package com.campuseats.update

import java.io.File
import java.security.MessageDigest

/** 安装包完整性校验：与发版清单生成器使用同一 SHA-256 算法与小写十六进制表示。 */
object ApkDigest {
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
