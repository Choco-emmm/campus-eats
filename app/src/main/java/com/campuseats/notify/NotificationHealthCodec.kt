package com.campuseats.notify

import com.campuseats.parser.ModelResponseCleaner
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 持久化条目：与 [NotificationHealthRecord] 白名单字段一一对应，缺字段带默认值容错。 */
@Serializable
internal data class NotificationHealthRecordDto(
    val epochMillis: Long = 0L,
    val sourceAppPackage: String = "",
    val bodyLength: Int = 0,
    val titlePresent: Boolean = false,
    val bodyPresent: Boolean = false,
)

/** 健康元数据序列化 / 宽松反序列化：损坏 JSON、缺字段时回退为空列表，不夹带任何消息内容。 */
internal object NotificationHealthCodec {

    private val json: Json = ModelResponseCleaner.LenientJson

    fun encode(records: List<NotificationHealthRecord>): String =
        json.encodeToString(
            ListSerializer(NotificationHealthRecordDto.serializer()),
            records.map(::toDto),
        )

    fun decode(raw: String?): List<NotificationHealthRecord> =
        if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching {
                json.decodeFromString(ListSerializer(NotificationHealthRecordDto.serializer()), raw)
            }.getOrDefault(emptyList()).map(::toDomain)
        }

    private fun toDto(record: NotificationHealthRecord) = NotificationHealthRecordDto(
        epochMillis = record.epochMillis,
        sourceAppPackage = record.sourceAppPackage,
        bodyLength = record.bodyLength,
        titlePresent = record.titlePresent,
        bodyPresent = record.bodyPresent,
    )

    private fun toDomain(dto: NotificationHealthRecordDto) = NotificationHealthRecord(
        epochMillis = dto.epochMillis,
        sourceAppPackage = dto.sourceAppPackage,
        bodyLength = dto.bodyLength,
        titlePresent = dto.titlePresent,
        bodyPresent = dto.bodyPresent,
    )
}
