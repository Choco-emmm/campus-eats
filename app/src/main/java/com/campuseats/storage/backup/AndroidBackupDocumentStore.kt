package com.campuseats.storage.backup

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets

/**
 * SAF 文档读写接缝：支持按 URI 读写字节流（`.zip` / `.json`）与 UTF-8 文本，文档选择由 Compose 启动器负责。
 * JVM 单元测试不接触本类（备份核心走 `BackupFileStore` 与 `BackupPhotoPort` 目录实现）。
 */
class AndroidBackupDocumentStore(context: Context) {
    private val appContext = context.applicationContext

    suspend fun readBytes(uri: String): ByteArray = withContext(Dispatchers.IO) {
        appContext.contentResolver.openInputStream(Uri.parse(uri))?.use { stream ->
            stream.readBytes()
        } ?: error("无法读取所选文档")
    }

    suspend fun writeBytes(uri: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        appContext.contentResolver.openOutputStream(Uri.parse(uri))?.use { stream ->
            stream.write(bytes)
        } ?: error("无法写入所选文档")
    }

    suspend fun readText(uri: String): String = withContext(Dispatchers.IO) {
        appContext.contentResolver.openInputStream(Uri.parse(uri))?.use { stream ->
            stream.readBytes().toString(StandardCharsets.UTF_8)
        } ?: error("无法读取所选文档")
    }

    suspend fun writeText(uri: String, text: String) = withContext(Dispatchers.IO) {
        appContext.contentResolver.openOutputStream(Uri.parse(uri))?.use { stream ->
            stream.write(text.toByteArray(StandardCharsets.UTF_8))
        } ?: error("无法写入所选文档")
    }
}
