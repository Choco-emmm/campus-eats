package com.campuseats.storage.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * 备份回看配图字节读写端口：隔离本地文件 IO，供 `.zip` 归档打包与无损恢复使用。
 */
interface BackupPhotoPort {
    /** 读取本地图片压缩字节；文件缺失或不可读时返回 null，由上层静默跳过。 */
    suspend fun readBytes(localPath: String): ByteArray?

    /** 将压缩包内的图片写入应用私有目录，返回新的本地绝对路径（绝不覆盖或删除既有文件）。 */
    suspend fun writeRestoredImage(entryName: String, bytes: ByteArray): String?
}

/**
 * 基于应用私有图片目录的实现；每次恢复写入均生成唯一文件名，确保回滚快照引用的旧图文件始终完好。
 */
class DirectoryBackupPhotoStore(
    private val photoDir: File,
) : BackupPhotoPort {

    override suspend fun readBytes(localPath: String): ByteArray? = withContext(Dispatchers.IO) {
        if (localPath.isBlank()) return@withContext null
        runCatching {
            File(localPath).takeIf { it.isFile }?.readBytes()
        }.getOrNull()
    }

    override suspend fun writeRestoredImage(entryName: String, bytes: ByteArray): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                photoDir.mkdirs()
                val target = File(photoDir, uniqueSafeName(entryName))
                target.writeBytes(bytes)
                target.absolutePath
            }.getOrNull()
        }

    private fun uniqueSafeName(entryName: String): String {
        val rawName = entryName.substringAfterLast('/').substringAfterLast('\\')
        val ext = rawName.substringAfterLast('.', "")
            .lowercase()
            .replace(Regex("[^a-z0-9]"), "")
            .ifEmpty { "jpg" }
        val stem = rawName.substringBeforeLast('.', rawName)
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .trim('_')
            .take(32)
            .ifEmpty { "photo" }
        return "restored_${stem}_${UUID.randomUUID()}.$ext"
    }
}
