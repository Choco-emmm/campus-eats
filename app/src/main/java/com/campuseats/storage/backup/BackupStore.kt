package com.campuseats.storage.backup

import java.io.File

/**
 * 回滚快照落盘接缝（ADR-0002「清空恢复前强制留存可恢复快照」）。
 *
 * 生产实现落在 app `filesDir/backups`；JVM 测试注入临时目录实现，不依赖 Android 文件选择器。
 */
interface BackupFileStore {
    /** 写入一份回滚快照，返回可用于读回的快照名。 */
    suspend fun writeSnapshot(name: String, content: String): String

    /** 按快照名读回内容；不存在返回 null。 */
    suspend fun readSnapshot(name: String): String?

    /** 列出已留存的快照名（最新在后）。 */
    suspend fun listSnapshots(): List<String>
}

/** 基于本地目录的 UTF-8 文本实现，生产与测试共用。 */
class DirectoryBackupFileStore(
    private val rootDir: File,
) : BackupFileStore {

    override suspend fun writeSnapshot(name: String, content: String): String {
        rootDir.mkdirs()
        val file = File(rootDir, sanitize(name))
        file.writeText(content, Charsets.UTF_8)
        return file.name
    }

    override suspend fun readSnapshot(name: String): String? {
        val file = File(rootDir, sanitize(name))
        return if (file.isFile) file.readText(Charsets.UTF_8) else null
    }

    override suspend fun listSnapshots(): List<String> =
        rootDir.listFiles()
            ?.filter { it.isFile }
            ?.sortedBy { it.lastModified() }
            ?.map { it.name }
            ?: emptyList()

    private fun sanitize(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._-]"), "_")
}
