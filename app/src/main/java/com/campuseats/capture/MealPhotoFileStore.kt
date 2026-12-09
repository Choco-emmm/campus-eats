package com.campuseats.capture

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 回看图本地文件删除接缝：引用计数由用餐记录仓储负责，本接缝只做受限的文件删除。
 */
interface MealPhotoFilePort {
    /**
     * 删除私有图片目录内的指定图片文件。
     * 路径越出私有目录、文件不存在或删除失败时返回 false，不抛异常。
     */
    suspend fun deleteLocalPhoto(path: String): Boolean
}

/**
 * 基于给定目录的本地实现；测试可注入临时目录做真实 IO 断言，生产装配指向私有 `meal_photos` 目录。
 */
class LocalMealPhotoFileStore(
    private val baseDir: File,
) : MealPhotoFilePort {

    override suspend fun deleteLocalPhoto(path: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (path.isBlank()) return@runCatching false
            val base = baseDir.canonicalFile
            val file = File(path).canonicalFile
            if (file != base && !file.startsWith(base)) return@runCatching false
            file.delete()
        }.getOrElse { false }
    }
}
