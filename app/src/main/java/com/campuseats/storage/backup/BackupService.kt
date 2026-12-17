package com.campuseats.storage.backup

import androidx.room.withTransaction
import com.campuseats.core.Clock
import com.campuseats.parser.ParseMode
import com.campuseats.parser.TriggerAttachmentKind
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.ActivityChannelChoice
import com.campuseats.storage.ActivityChannelChoiceCodec
import com.campuseats.storage.ActivityCustomEntry
import com.campuseats.storage.ActivityCustomEntryDto
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingState
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.BookingWindowRulesEnvelope
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.legacyRules
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.CourierType
import com.campuseats.storage.ActivityTags
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.MealBookingWindow
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantSchedule
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.TimeSource
import com.campuseats.storage.TasteProfileRepository
import com.campuseats.storage.TrackedItemTag
import com.campuseats.storage.db.ActivityPickupPointEntity
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.ChannelEntryEntity
import com.campuseats.storage.db.CustomGroupEntity
import com.campuseats.storage.db.GroupBuyActivityEntity
import com.campuseats.storage.db.GroupBuyOrderEntity
import com.campuseats.storage.db.MealRecordEntity
import com.campuseats.storage.db.MerchantEntity
import com.campuseats.storage.db.MerchantGroupCrossRef
import com.campuseats.storage.db.MerchantPickupPointEntity
import com.campuseats.storage.db.MerchantSuspectedRuleEntity
import com.campuseats.storage.db.PantryItemEntity
import com.campuseats.storage.db.PriceCheckPlanEntity
import com.campuseats.storage.db.PickupPointEntity
import com.campuseats.storage.db.SourcePickupPointEntity
import com.campuseats.storage.db.TrackedItemEntity
import com.campuseats.storage.db.WatchSourceEntity
import com.campuseats.storage.db.dayMaskToDays
import com.campuseats.storage.db.daysToDayMask
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import java.time.DayOfWeek

/** 全量备份导入方式。 */
enum class FullImportMode {
    /** 非破坏性增量合并：已存在的记录保留本地编辑，只补缺。 */
    MERGE,

    /** 清空恢复：先落回滚快照，再清库写入备份内容。 */
    RESTORE,
}

data class ImportSummary(
    var merchantsAdded: Int = 0,
    var channelsAdded: Int = 0,
    var groupsAdded: Int = 0,
    var mealsAdded: Int = 0,
    var plansAdded: Int = 0,
    var activitiesAdded: Int = 0,
    var ordersAdded: Int = 0,
    /**
     * 增量合并时因本地已存在（同 id 或归一化同名）而跳过、保留本地编辑的记录条数。
     * 清空恢复不跳过任何记录，该计数恒为 0。
     */
    var skipped: Int = 0,
    /**
     * 增量合并时因父记录（商家 / 活动 / 取餐点）在本机缺失、无法落地而放弃的记录条数，
     * 避免外键悬空。清空恢复整库替换，该计数恒为 0。
     */
    var conflicts: Int = 0,
    /** 导入前写入的回滚快照名；MERGE 与 RESTORE 两种模式都会留存。 */
    var snapshotName: String? = null,
)

/**
 * 导出概览：本次备份文件各条目类型的条数，直接用 [BackupFile] 各列表 size 计算，
 * 让用户导出后能看见「这次备份包含什么」。
 */
data class ExportSummary(
    val mode: BackupMode,
    val merchants: Int = 0,
    val channels: Int = 0,
    val groups: Int = 0,
    val meals: Int = 0,
    val plans: Int = 0,
    val activities: Int = 0,
    val orders: Int = 0,
    val pickupPoints: Int = 0,
    val watchSources: Int = 0,
    val images: Int = 0,
) {
    companion object {
        fun from(
            file: BackupFile,
            images: Int = file.meals.sumOf { it.photoEntries.size } +
                file.groupBuyOrders.sumOf { it.orderImageEntries.size },
        ): ExportSummary = ExportSummary(
            mode = file.mode,
            merchants = file.merchants.size,
            channels = file.channels.size,
            groups = file.groups.size,
            meals = file.meals.size,
            plans = file.priceCheckPlans.size,
            activities = file.groupBuyActivities.size,
            orders = file.groupBuyOrders.size,
            pickupPoints = file.pickupPoints.size,
            watchSources = file.watchSources.size,
            images = images,
        )
    }
}

/** `.zip` 个人全量备份导出产物：二进制归档字节流与实际打入包内的概览计数。 */
data class ArchiveExportResult(
    val bytes: ByteArray,
    val summary: ExportSummary,
)

/** 规范化去重键：去空白、转小写。 */
internal fun normalizeName(raw: String): String =
    raw.trim().lowercase().replace(Regex("\\s+"), "")

/** 取餐点原文归一：空串 / 纯空白回退 null。 */
internal fun normalizePickupRaw(raw: String?): String? =
    raw?.trim()?.takeIf { it.isNotEmpty() }

/**
 * 双模式 JSON 导入导出核心（ADR-0002）。
 *
 * - 导出全部经白名单 DTO 构造，不直接序列化 Room entity；
 * - 模板模式剥离立场、私人备注与用餐记录；
 * - 导入软去重键：稳定 UUID，退化时「平台 + 规范化名称」；
 * - 清空恢复必须先落盘并读回校验回滚快照，失败则中止清库。
 */
class BackupService(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
    private val merchants: MerchantRepository,
    /** 饮食偏好读写；为 null 时备份文件不携带也不写入偏好。 */
    private val profiles: TasteProfileRepository? = null,
    /** 「本地识别词表」定制读写；为 null 时备份文件不携带也不写入词表。 */
    private val keywords: LocalKeywordStore? = null,
    /** 个人偏好（三温区空间配置、采购建议自动生成）读写；为 null 时备份文件不携带也不写入。 */
    private val preferences: PersonalPreferencesBackupStore? = null,
    /** 本地回看图字节读写端口；为 null 时仅做结构化 JSON 往返，不读写图片文件。 */
    private val photoPort: BackupPhotoPort? = null,
) {
    private val merchantDao get() = database.merchantDao()
    private val groupDao get() = database.customGroupDao()
    private val channelDao get() = database.merchantDao()
    private val mealDao get() = database.mealRecordDao()
    private val activityDao get() = database.groupBuyActivityDao()
    private val orderDao get() = database.groupBuyOrderDao()
    private val planDao get() = database.priceCheckPlanDao()
    private val pantryDao get() = database.pantryItemDao()
    private val trackedDao get() = database.trackedItemDao()
    private val pickupPointDao get() = database.pickupPointDao()
    private val watchSourceDao get() = database.watchSourceDao()
    private val sourceLinkDao get() = database.sourcePickupPointDao()
    private val activityLinkDao get() = database.activityPickupPointDao()
    private val merchantPickupPointDao get() = database.merchantPickupPointDao()
    private val merchantSuspectedRuleDao get() = database.merchantSuspectedRuleDao()

    // ---------------------------------------------------------------------
    // 导出
    // ---------------------------------------------------------------------

    /** 同校清单模板：商家 + 渠道入口 + 自定义分组，剥离立场 / 私人备注 / 用餐记录。 */
    suspend fun exportTemplate(): BackupFile {
        val merchants = merchantDao.getAllMerchants()
            .filter { it.deletedAtEpochMillis == null }
            .map { it.toDomain() }
        val merchantIds = merchants.map { it.id }.toSet()
        val channels = channelDao.getAllChannels().filter { it.merchantId in merchantIds }
        val groups = groupDao.getAllGroups()
        val refs = merchantDao.getAllCrossRefs()
        val tracked = trackedDao.getAll().filter { it.merchantId in merchantIds }

        return BackupFile(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            mode = BackupMode.TEMPLATE,
            exportedAtEpochMillis = clock.nowEpochMillis(),
            merchants = merchants.map { m ->
                MerchantDto(
                    id = m.id,
                    name = m.name,
                    aliases = m.aliases,
                    supplyMode = m.supplyMode.code,
                    stance = null,
                    noteUrl = null,
                    groupIds = refs.filter { it.merchantId == m.id }.map { it.groupId }.distinct(),
                    // 同校模板不携带个人归档标记：不写该字段，导入方按未归档处理。
                )
            },
            channels = channels.map { it.toDto() },
            groups = groups.map { GroupDto(id = it.id, name = it.name, sortOrder = it.sortOrder) },
            meals = emptyList(),
            priceCheckPlans = emptyList(),
            groupBuyActivities = emptyList(),
            // 模板保留关注单品线索；私人囤货库存整段剥离，不写入 pantryItems。
            trackedItems = tracked.map { it.toDto() },
        )
    }

    /** 个人全量备份（纯文本 JSON）：全部结构化业务记录；不含本机回看配图字节或路径。 */
    suspend fun exportFull(): BackupFile {
        val merchants = merchantDao.getAllMerchants()
            .filter { it.deletedAtEpochMillis == null }
            .map { it.toDomain() }
        val merchantIds = merchants.map { it.id }.toSet()
        val channels = channelDao.getAllChannels().filter { it.merchantId in merchantIds }
        val groups = groupDao.getAllGroups()
        val refs = merchantDao.getAllCrossRefs()
        val merchantDefaultPoints = merchantPickupPointDao.listAll().groupBy { it.merchantId }
        val suspectedRules = merchants.flatMap { merchant ->
            merchantSuspectedRuleDao.listForMerchant(merchant.id).map { it.toDto() }
        }
        val activities = activityDao.getAllActivities().filter { it.merchantId in merchantIds }
        val activityIds = activities.map { it.id }.toSet()
        val activityLinks = activityLinkDao.listAll().groupBy { it.activityId }

        return BackupFile(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = clock.nowEpochMillis(),
            merchants = merchants.map { m ->
                MerchantDto(
                    id = m.id,
                    name = m.name,
                    aliases = m.aliases,
                    supplyMode = m.supplyMode.code,
                    stance = m.stance.name,
                    noteUrl = m.noteUrl,
                    notes = m.notes,
                    ruleNote = m.ruleNote,
                    lunchBookingWindow = m.lunchBookingWindow.encodeWindow(),
                    dinnerBookingWindow = m.dinnerBookingWindow.encodeWindow(),
                    bookingWindowRules = m.bookingWindowRules.map { it.toDto() },
                    schedule = m.schedule.code,
                    openOnEpochDay = m.openOnEpochDay,
                    groupIds = refs.filter { it.merchantId == m.id }.map { it.groupId }.distinct(),
                    defaultPickupPointIds = merchantDefaultPoints[m.id].orEmpty().map { it.pickupPointId },
                    isArchived = m.isArchived,
                )
            },
            channels = channels.map { it.toDto() },
            groups = groups.map { GroupDto(id = it.id, name = it.name, sortOrder = it.sortOrder) },
            meals = mealDao.getAllRecords()
                // 未归属餐不挂商家，必须随全量备份一起带走（#208）。
                .filter { it.merchantId == null || it.merchantId in merchantIds }
                .map { it.toDto() },
            priceCheckPlans = planDao.getAllPlans().map { it.toDto() },
            groupBuyActivities = activities.map { activity ->
                activity.toDto(activityLinks[activity.id].orEmpty().map { it.pickupPointId })
            },
            groupBuyOrders = orderDao.getAllOrders()
                .filter { it.activityId in activityIds }
                .map { it.toDto() },
            // 私人来源囤货条目归属为空，同样随全量备份保留；模板导出整段剥离。
            pantryItems = pantryDao.getAll()
                .filter { it.merchantId == null || it.merchantId in merchantIds }
                .map { it.toDto() },
            trackedItems = trackedDao.getAll()
                .filter { it.merchantId in merchantIds }
                .map { it.toDto() },
            // 画像与词表定制都属于个人偏好：模板导出不带，全量备份才同步；未定制时不写空字段。
            tasteProfile = profiles?.profile()?.toBackupDto(),
            localKeywords = keywords?.readKeywords()?.takeUnless { it.isEmpty },
            pickupPoints = pickupPointDao.getAll().map { it.toDto() },
            pantrySpaceConfigs = preferences?.readSpaceConfigs() ?: emptyList(),
            adviceAutoGenerate = preferences?.readAdviceAutoGenerate()?.takeUnless { it.isDefault },
            watchSources = watchSourceDao.getAll().map { it.toDto(sourceLinkDao.listPointIdsForSource(it.id)) },
            merchantSuspectedRules = suspectedRules,
        )
    }

    /** 个人全量备份（带图 `.zip` 归档）：打包 `backup.json` 与存在的本地回看配图；缺失图片静默跳过并按实际打包数计数。 */
    suspend fun exportFullArchive(): ArchiveExportResult {
        val base = exportFull()
        val images = linkedMapOf<String, ByteArray>()

        val mealEntities = mealDao.getAllRecords().associateBy { it.id }
        val updatedMeals = base.meals.map { dto ->
            val paths = mealEntities[dto.id]?.photoPaths.orEmpty()
            val entries = packImages("meals", dto.id, paths, images)
            dto.copy(photoEntries = entries, localPhotoPaths = null)
        }

        val orderEntities = orderDao.getAllOrders().associateBy { it.id }
        val updatedOrders = base.groupBuyOrders.map { dto ->
            val paths = orderEntities[dto.id]?.orderImagePaths.orEmpty()
            val entries = packImages("orders", dto.id, paths, images)
            dto.copy(orderImageEntries = entries, localOrderImagePaths = null)
        }

        val archiveFile = base.copy(
            meals = updatedMeals,
            groupBuyOrders = updatedOrders,
        )
        val jsonText = encode(archiveFile)
        val zipBytes = BackupArchiveCodec.encodeArchive(jsonText, images)
        val summary = ExportSummary.from(archiveFile, images = images.size)
        return ArchiveExportResult(bytes = zipBytes, summary = summary)
    }

    /**
     * 本机无损回滚快照：保留用餐记录与跟团订单的本机私有图片路径引用，
     * 供清空恢复后回滚时原样恢复旧图引用（清空恢复不删除私有目录图片文件）。
     */
    internal suspend fun exportFullSnapshot(): BackupFile {
        val base = exportFull()
        val mealEntities = mealDao.getAllRecords().associateBy { it.id }
        val orderEntities = orderDao.getAllOrders().associateBy { it.id }
        return base.copy(
            meals = base.meals.map { dto ->
                dto.copy(localPhotoPaths = mealEntities[dto.id]?.photoPaths.orEmpty())
            },
            groupBuyOrders = base.groupBuyOrders.map { dto ->
                dto.copy(localOrderImagePaths = orderEntities[dto.id]?.orderImagePaths.orEmpty())
            },
        )
    }

    private suspend fun packImages(
        bucket: String,
        recordId: String,
        localPaths: List<String>,
        outImages: MutableMap<String, ByteArray>,
    ): List<String> {
        val port = photoPort ?: return emptyList()
        if (localPaths.isEmpty()) return emptyList()
        val entries = mutableListOf<String>()
        for ((index, path) in localPaths.withIndex()) {
            val bytes = port.readBytes(path) ?: continue
            val ext = path.substringAfterLast('.', "")
                .lowercase()
                .replace(Regex("[^a-z0-9]"), "")
                .ifEmpty { "jpg" }
            val entryName = "photos/$bucket/${recordId}_$index.$ext"
            outImages[entryName] = bytes
            entries += entryName
        }
        return entries
    }

    fun encode(file: BackupFile): String =
        backupJson.encodeToString(BackupFile.serializer(), file)

    fun decode(text: String): BackupFile =
        backupJson.decodeFromString(BackupFile.serializer(), text)

    /**
     * 备份契约版本门禁：接受 v1（缺新字段按默认值回退）与当前版本；
     * 高于当前支持版本的文件明确拒绝并给可读原因，不静默降级丢字段。
     */
    private fun MealBookingWindow?.encodeWindow(): String? =
        this?.takeIf { it.isConfigured }?.let { backupJson.encodeToString(it) }

    private fun decodeWindow(raw: String?): MealBookingWindow? {
        if (raw.isNullOrBlank()) return null
        return runCatching { backupJson.decodeFromString<MealBookingWindow>(raw) }.getOrNull()
    }

    /** 规则集合优先；旧备份只有午 / 晚窗口时兼容转换为每天重复规则。 */
    private fun decodeRules(dto: MerchantDto): List<BookingWindowRule> =
        dto.bookingWindowRules?.mapNotNull { it.toRule() }
            ?: legacyRules(decodeWindow(dto.lunchBookingWindow), decodeWindow(dto.dinnerBookingWindow))

    private fun BookingWindowRule.toDto(): BookingWindowRuleDto = BookingWindowRuleDto(
        id = id,
        slot = slot.name,
        repeat = repeat.name,
        weekDays = weekDays,
        monthDays = monthDays,
        openMinuteOfDay = openMinuteOfDay,
        cutoffMinuteOfDay = cutoffMinuteOfDay,
        openDayOffset = openDayOffset,
        cutoffDayOffset = cutoffDayOffset,
        pickupMinuteOfDay = pickupMinuteOfDay,
    )

    private fun BookingWindowRuleDto.toRule(): BookingWindowRule? {
        val slot = CampusMealSlot.fromName(slot) ?: return null
        val repeat = runCatching { BookingRepeat.valueOf(this.repeat) }.getOrDefault(BookingRepeat.DAILY)
        return BookingWindowRule(
            id = id,
            slot = slot,
            repeat = repeat,
            weekDays = weekDays.filter { it in 1..7 },
            monthDays = monthDays.filter { it in 1..31 },
            openMinuteOfDay = openMinuteOfDay,
            cutoffMinuteOfDay = cutoffMinuteOfDay,
            openDayOffset = openDayOffset.coerceAtLeast(0),
            cutoffDayOffset = cutoffDayOffset.coerceAtLeast(0),
            pickupMinuteOfDay = pickupMinuteOfDay,
        )
    }

    private fun requireSupportedSchema(file: BackupFile) {        require(file.schemaVersion in BACKUP_SCHEMA_MIN_SUPPORTED..BACKUP_SCHEMA_VERSION) {
            "备份文件版本 ${file.schemaVersion} 高于当前应用支持的版本 ${BACKUP_SCHEMA_VERSION}，请升级应用后再导入"
        }
    }

    // ---------------------------------------------------------------------
    // 导入
    // ---------------------------------------------------------------------

    /** 模板导入：非破坏性增量合并，本地立场 / 备注 / 分组编辑不被覆盖。 */
    suspend fun importTemplate(file: BackupFile): ImportSummary {
        val sanitized = stripUntrustedLocalPaths(file)
        requireSupportedSchema(sanitized)
        val summary = ImportSummary()
        val groupIdMap = mergeGroups(sanitized.groups, summary)

        val existingMerchants = merchantDao.getAllMerchants().toMutableList()
        val existingChannels = channelDao.getAllChannels().toMutableList()
        val merchantIdMap = mutableMapOf<String, String>()

        for (dto in sanitized.merchants) {
            val match = existingMerchants.firstOrNull { it.id == dto.id }
                ?: existingMerchants.firstOrNull { candidate ->
                    normalizeName(candidate.name) == normalizeName(dto.name) &&
                        sharesPlatform(candidate.id, dto, sanitized, existingChannels)
                }
            if (match != null) {
                // 已存在：保留本地立场 / 备注，只补缺渠道与分组归属。
                merchantIdMap[dto.id] = match.id
                insertMissingChannels(dto, match.id, sanitized, existingChannels, summary)
                attachGroups(dto, match.id, groupIdMap)
                continue
            }

            val now = clock.nowEpochMillis()
            val entity = MerchantEntity(
                id = dto.id,
                name = dto.name.trim(),
                aliases = dto.aliases,
                supplyMode = parseSupplyMode(dto.supplyMode),
                stance = MerchantStance.TO_EXPLORE,
                noteUrl = null,
                notes = null,
                ruleNote = null,
                lunchBookingWindow = null,
                dinnerBookingWindow = null,
                schedule = MerchantSchedule.PERMANENT,
                openOnEpochDay = null,
                isArchived = dto.isArchived ?: false,
                deletedAtEpochMillis = null,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )
            merchants.upsertMerchantEntity(entity)
            existingMerchants.add(entity)
            merchantIdMap[dto.id] = dto.id
            summary.merchantsAdded++
            insertMissingChannels(dto, entity.id, sanitized, existingChannels, summary)
            attachGroups(dto, entity.id, groupIdMap)
        }
        mergeTracked(sanitized, merchantIdMap, summary)
        return summary
    }

    /** 全量备份导入（纯结构化）：增量合并或清空恢复；两种模式执行前都强制在本地留存可读回的回滚快照。 */
    suspend fun importFull(
        file: BackupFile,
        mode: FullImportMode,
        store: BackupFileStore,
    ): ImportSummary {
        val sanitized = stripUntrustedLocalPaths(file)
        requireSupportedSchema(sanitized)
        val snapshotName = writeRollbackSnapshot(store)
        val summary = when (mode) {
            FullImportMode.MERGE -> mergeFull(sanitized, emptyMap()).copy(snapshotName = snapshotName)
            FullImportMode.RESTORE -> restoreFull(sanitized, emptyMap(), trustLocalPaths = false)
                .copy(snapshotName = snapshotName)
        }
        persistPreferences(sanitized)
        return summary
    }

    /** 全量备份导入（自动识别 `.zip` 归档与纯文本 `.json`）：解压图片并落地前强制留存无损回滚快照。 */
    suspend fun importFullArchive(
        bytes: ByteArray,
        mode: FullImportMode,
        store: BackupFileStore,
    ): ImportSummary {
        val archive = BackupArchiveCodec.decodeAuto(bytes, ::decode)
        val sanitized = stripUntrustedLocalPaths(archive.file)
        requireSupportedSchema(sanitized)
        val snapshotName = writeRollbackSnapshot(store)
        val summary = when (mode) {
            FullImportMode.MERGE -> mergeFull(sanitized, archive.images).copy(snapshotName = snapshotName)
            FullImportMode.RESTORE -> restoreFull(sanitized, archive.images, trustLocalPaths = false)
                .copy(snapshotName = snapshotName)
        }
        persistPreferences(sanitized)
        return summary
    }

    /** 列出本地已留存的回滚快照名（最新在后）。 */
    suspend fun listSnapshots(store: BackupFileStore): List<String> = store.listSnapshots()

    /**
     * 回滚到指定快照：读回并校验快照 → **回滚前再留一份当前状态快照**（防「回滚错了」无法退回）→ 清库写回。
     * 返回的 [ImportSummary.snapshotName] 是回滚前新留存的这份快照名，可再次回滚。
     */
    suspend fun restoreSnapshot(name: String, store: BackupFileStore): ImportSummary {
        val text = store.readSnapshot(name)
            ?: throw IllegalArgumentException("找不到该备份快照：$name")
        val file = decode(text)
        requireSupportedSchema(file)
        // 先留退路：把当前库整份快照落盘并读回校验，失败则中止，绝不改动库内容。
        val safetySnapshot = writeRollbackSnapshot(store)
        val summary = restoreFull(file, emptyMap(), trustLocalPaths = true).copy(snapshotName = safetySnapshot)
        persistPreferences(file)
        return summary
    }

    /** 外部导入统一剥离未受信任的本机文件路径字段，避免外部 JSON 伪造或劫持本机私有目录引用。 */
    private fun stripUntrustedLocalPaths(file: BackupFile): BackupFile = file.copy(
        meals = file.meals.map { it.copy(localPhotoPaths = null) },
        groupBuyOrders = file.groupBuyOrders.map { it.copy(localOrderImagePaths = null) },
    )

    /** 词表与个人偏好的落盘；模板 / 旧备份缺字段时保留本机现有定制。 */
    private suspend fun persistPreferences(file: BackupFile) {
        // 旧版备份与同校模板不含词表字段：保留本机现有定制，不视为「清空词表」。
        file.localKeywords?.let { keywords?.writeKeywords(it) }
        // 缺字段的旧备份安全回退出厂默认：空间全部未设置、自动生成关闭；词表字段仍保留本机定制。
        preferences?.let { store ->
            if (file.pantrySpaceConfigs.isEmpty()) {
                store.writeSpaceConfigs(emptyList())
            } else {
                store.writeSpaceConfigs(file.pantrySpaceConfigs)
            }
            store.writeAdviceAutoGenerate(file.adviceAutoGenerate ?: AdviceAutoGenerateDto())
        }
    }

    /**
     * 导入前把当前库导成全量快照并落盘；读回校验通过前绝不改动库内容。
     * 增量合并与清空恢复共用同一道回滚保底。
     */
    private suspend fun writeRollbackSnapshot(store: BackupFileStore): String {
        val snapshot = exportFullSnapshot()
        val snapshotText = encode(snapshot)
        val snapshotName = store.writeSnapshot("rollback-${clock.nowEpochMillis()}.json", snapshotText)
        val readback = store.readSnapshot(snapshotName)
        require(!readback.isNullOrBlank()) { "回滚快照写入失败，已中止导入" }
        val parsedSnapshot = runCatching { decode(readback) }.getOrNull()
        requireNotNull(parsedSnapshot) { "回滚快照读回校验失败，已中止导入" }
        return snapshotName
    }

    private suspend fun mergeFull(
        file: BackupFile,
        archiveImages: Map<String, ByteArray>,
    ): ImportSummary {
        val summary = ImportSummary()
        val groupIdMap = mergeGroups(file.groups, summary)

        val existingMerchants = merchantDao.getAllMerchants().toMutableList()
        val existingChannels = channelDao.getAllChannels().toMutableList()
        val merchantIdMap = mutableMapOf<String, String>()
        val newlyAddedMerchants = mutableListOf<MerchantDto>()

        for (dto in file.merchants) {
            val match = existingMerchants.firstOrNull { it.id == dto.id }
                ?: existingMerchants.firstOrNull { candidate ->
                    normalizeName(candidate.name) == normalizeName(dto.name) &&
                        sharesPlatform(candidate.id, dto, file, existingChannels)
                }
            if (match != null) {
                // 非破坏性：本地已有记录保留本地编辑，只补缺渠道与分组归属。
                merchantIdMap[dto.id] = match.id
                summary.skipped++
                insertMissingChannels(dto, match.id, file, existingChannels, summary)
                attachGroups(dto, match.id, groupIdMap)
                continue
            }

            val now = clock.nowEpochMillis()
            val entity = MerchantEntity(
                id = dto.id,
                name = dto.name.trim(),
                aliases = dto.aliases,
                supplyMode = parseSupplyMode(dto.supplyMode),
                stance = parseStance(dto.stance),
                noteUrl = dto.noteUrl?.trim()?.takeIf { it.isNotEmpty() },
                notes = dto.notes?.trim()?.takeIf { it.isNotEmpty() },
                ruleNote = dto.ruleNote?.trim()?.takeIf { it.isNotEmpty() },
                lunchBookingWindow = BookingWindowRulesEnvelope(decodeRules(dto)),
                dinnerBookingWindow = null,
                schedule = parseSchedule(dto.schedule),
                openOnEpochDay = dto.openOnEpochDay,
                isArchived = dto.isArchived ?: false,
                deletedAtEpochMillis = null,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )
            merchants.upsertMerchantEntity(entity)
            existingMerchants.add(entity)
            merchantIdMap[dto.id] = entity.id
            newlyAddedMerchants += dto
            summary.merchantsAdded++
            insertMissingChannels(dto, entity.id, file, existingChannels, summary)
            attachGroups(dto, entity.id, groupIdMap)
        }

        mergeMeals(file, merchantIdMap, archiveImages, summary)
        mergePlans(file, merchantIdMap, summary)
        // 父表先于子表：先合并取餐点，再补商家默认取餐点、推测规律与发团来源，最后合并活动 / 订单。
        mergePickupPoints(file, summary)
        mergeMerchantDefaultPickupPoints(newlyAddedMerchants)
        mergeSuspectedRules(file, merchantIdMap)
        mergeWatchSources(file, summary)
        val activityIdMap = mergeActivities(file, merchantIdMap, summary)
        mergeOrders(file, activityIdMap, archiveImages, summary)
        mergePantry(file)
        mergeTracked(file, merchantIdMap, summary)
        // 增量合并保留本机画像手改，不被备份覆盖；画像随清空恢复路径整行覆写。
        return summary
    }

    private suspend fun restoreFull(
        file: BackupFile,
        archiveImages: Map<String, ByteArray>,
        trustLocalPaths: Boolean,
    ): ImportSummary {
        // 先于事务完成图片解包落盘（绝不删旧图，写新唯一文件名）；回滚快照则直接复用原有本机路径。
        val mealPhotosById: Map<String, List<String>> = if (trustLocalPaths) {
            file.meals.associate { it.id to (it.localPhotoPaths ?: emptyList()) }
        } else {
            file.meals.associate { it.id to unpackEntries(it.photoEntries, archiveImages) }
        }
        val orderPhotosById: Map<String, List<String>> = if (trustLocalPaths) {
            file.groupBuyOrders.associate { it.id to (it.localOrderImagePaths ?: emptyList()) }
        } else {
            file.groupBuyOrders.associate { it.id to unpackEntries(it.orderImageEntries, archiveImages) }
        }

        // 回滚快照已在 [importFull] 阶段写盘并读回校验通过；此处才清库并按依赖顺序写回备份。
        // 画像与用餐记录在同一事务内覆写，恢复后立即可读且一致。
        database.withTransaction {
            database.clearAllTables()
            insertAll(file, mealPhotosById, orderPhotosById)
            persistProfile(file.tasteProfile)
        }

        return ImportSummary(
            merchantsAdded = file.merchants.size,
            channelsAdded = file.channels.size,
            groupsAdded = file.groups.size,
            mealsAdded = file.meals.size,
            plansAdded = file.priceCheckPlans.size,
            activitiesAdded = file.groupBuyActivities.size,
            ordersAdded = file.groupBuyOrders.size,
        )
    }

    private suspend fun unpackEntries(
        entries: List<String>,
        archiveImages: Map<String, ByteArray>,
    ): List<String> {
        val port = photoPort ?: return emptyList()
        if (entries.isEmpty()) return emptyList()
        val restored = mutableListOf<String>()
        for (entryName in entries) {
            val bytes = archiveImages[entryName] ?: continue
            val path = port.writeRestoredImage(entryName, bytes) ?: continue
            restored += path
        }
        return restored
    }

    // ---------------------------------------------------------------------
    // 内部合并步骤
    // ---------------------------------------------------------------------

    private suspend fun mergeGroups(
        dtos: List<GroupDto>,
        summary: ImportSummary,
    ): Map<String, String> {
        val existing = groupDao.getAllGroups().toMutableList()
        val map = mutableMapOf<String, String>()
        for (dto in dtos) {
            val match = existing.firstOrNull { it.id == dto.id }
                ?: existing.firstOrNull { normalizeName(it.name) == normalizeName(dto.name) }
            if (match != null) {
                map[dto.id] = match.id
                summary.skipped++
                continue
            }
            val entity = CustomGroupEntity(
                id = dto.id,
                name = dto.name.trim(),
                sortOrder = dto.sortOrder,
                createdAtEpochMillis = clock.nowEpochMillis(),
            )
            groupDao.insertGroup(entity)
            existing.add(entity)
            map[dto.id] = dto.id
            summary.groupsAdded++
        }
        return map
    }

    private suspend fun insertMissingChannels(
        merchantDto: MerchantDto,
        targetMerchantId: String,
        file: BackupFile,
        existingChannels: MutableList<ChannelEntryEntity>,
        summary: ImportSummary,
    ) {
        val dtos = file.channels.filter { it.merchantId == merchantDto.id }
        for (dto in dtos) {
            val existing = existingChannels.firstOrNull { it.id == dto.id }
                ?: existingChannels.firstOrNull {
                    it.merchantId == targetMerchantId &&
                        it.platform.name == dto.platform &&
                        normalizeName(it.label) == normalizeName(dto.label)
                }
            if (existing != null) {
                summary.skipped++
                continue
            }
            val entity = ChannelEntryEntity(
                id = dto.id,
                merchantId = targetMerchantId,
                platform = parsePlatform(dto.platform),
                label = channelLabel(dto.platform, dto.label),
                rawTarget = dto.rawTarget.trim(),
                isPreferred = dto.isPreferred,
                createdAtEpochMillis = clock.nowEpochMillis(),
            )
            channelDao.insertChannels(listOf(entity))
            existingChannels.add(entity)
            summary.channelsAdded++
        }
    }

    private suspend fun attachGroups(
        merchantDto: MerchantDto,
        targetMerchantId: String,
        groupIdMap: Map<String, String>,
    ) {
        val targetGroupIds = merchantDto.groupIds.mapNotNull { groupIdMap[it] }.distinct()
        if (targetGroupIds.isEmpty()) return
        val existingRefs = merchantDao.getAllCrossRefs()
            .filter { it.merchantId == targetMerchantId }
            .map { it.groupId }
            .toSet()
        val missing = targetGroupIds.filter { it !in existingRefs }
        if (missing.isNotEmpty()) {
            merchantDao.insertGroupCrossRefs(missing.map { MerchantGroupCrossRef(targetMerchantId, it) })
        }
    }

    private suspend fun mergeMeals(
        file: BackupFile,
        merchantIdMap: Map<String, String>,
        archiveImages: Map<String, ByteArray>,
        summary: ImportSummary,
    ) {
        val existing = mealDao.getAllRecords().map { it.id }.toSet()
        for (dto in file.meals) {
            val sourceMerchantId = dto.merchantId?.takeIf { it.isNotEmpty() }
            val targetMerchantId = sourceMerchantId?.let { merchantIdMap[it] }
            // 未归属餐（sourceMerchantId == null）原样恢复；已归属但商家映射缺失才计冲突。
            if (sourceMerchantId != null && targetMerchantId == null) {
                summary.conflicts++
                continue
            }
            if (dto.id in existing) {
                summary.skipped++
                continue
            }
            val photoPaths = unpackEntries(dto.photoEntries, archiveImages)
            val entity = MealRecordEntity(
                id = dto.id,
                merchantId = targetMerchantId,
                channelEntryId = dto.channelEntryId?.takeIf { targetMerchantId != null },
                eatenAtEpochMillis = dto.eatenAtEpochMillis,
                mealSlot = MealSlot.fromRaw(dto.mealSlot),
                itemNames = dto.itemNames,
                paidPriceCents = dto.paidPriceCents,
                couponNote = dto.couponNote,
                sentiment = dto.sentiment?.let { runCatching { MealSentiment.valueOf(it) }.getOrNull() },
                reviewNote = dto.reviewNote,
                photoPaths = photoPaths,
                excludeFromTasteProfile = dto.excludeFromTasteProfile,
                merchantNameSnapshot = dto.merchantNameSnapshot,
                createdAtEpochMillis = dto.eatenAtEpochMillis ?: clock.nowEpochMillis(),
                updatedAtEpochMillis = dto.eatenAtEpochMillis ?: clock.nowEpochMillis(),
            )
            mealDao.upsert(entity)
            summary.mealsAdded++
        }
    }

    private suspend fun mergePlans(
        file: BackupFile,
        merchantIdMap: Map<String, String>,
        summary: ImportSummary,
    ) {
        val existing = planDao.getAllPlans().map { it.id }.toSet()
        for (dto in file.priceCheckPlans) {
            if (dto.id in existing) {
                summary.skipped++
                continue
            }
            val entity = PriceCheckPlanEntity(
                id = dto.id,
                name = dto.name.trim(),
                triggerMinuteOfDay = dto.triggerMinuteOfDay,
                repeatDayMask = daysToDayMask(parseDays(dto.repeatDays)),
                groupId = dto.groupId,
                merchantIds = dto.merchantIds.mapNotNull { merchantIdMap[it] ?: it }.distinct(),
                silentWhenLogged = dto.silentWhenLogged,
                enabled = dto.enabled,
                couponUrl = dto.couponUrl,
                createdAtEpochMillis = clock.nowEpochMillis(),
                updatedAtEpochMillis = clock.nowEpochMillis(),
                // 计划 DTO 未导出时间戳，合并时以当前时间落库。
            )
            planDao.upsert(entity)
            summary.plansAdded++
        }
    }

    private suspend fun mergeActivities(
        file: BackupFile,
        merchantIdMap: Map<String, String>,
        summary: ImportSummary,
    ): Map<String, String> {
        val existing = activityDao.getAllActivities().map { it.id }.toSet()
        val existingPointIds = pickupPointDao.getAll().map { it.id }.toSet()
        val activityIdMap = mutableMapOf<String, String>()
        val linkRows = mutableListOf<ActivityPickupPointEntity>()
        for (dto in file.groupBuyActivities) {
            val targetMerchantId = merchantIdMap[dto.merchantId]
            if (targetMerchantId == null) {
                summary.conflicts++
                continue
            }
            activityIdMap[dto.id] = dto.id
            if (dto.id in existing) {
                summary.skipped++
                continue
            }
            val entity = GroupBuyActivityEntity(
                id = dto.id,
                merchantId = targetMerchantId,
                activityMode = parseActivityMode(dto.activityMode),
                channelEntryId = encodedActivityChannel(dto),
                openAtEpochMillis = dto.openAtEpochMillis,
                cutoffAtEpochMillis = dto.cutoffAtEpochMillis,
                cutoffIsEstimated = dto.cutoffIsEstimated,
                pickupAtEpochMillis = dto.pickupAtEpochMillis,
                summary = dto.summary.trim(),
                isClosed = dto.isClosed,
                disposition = parseDisposition(dto.disposition),
                manuallyEdited = true,
                openLeadMinutesOverride = dto.openLeadMinutesOverride,
                cutoffLeadMinutesOverride = dto.cutoffLeadMinutesOverride,
                calendarEventId = null,
                tags = ActivityTags.normalize(dto.tags),
                pickupPointId = dto.pickupPointId?.takeIf { it in existingPointIds },
                pickupPointRaw = normalizePickupRaw(dto.pickupPointRaw),
                timeSource = TimeSource.fromName(dto.timeSource),
                mealDateEpochDay = dto.mealDateEpochDay,
                mealSlot = CampusMealSlot.fromName(dto.mealSlot),
                bookingKey = dto.bookingKey,
                bookingState = BookingState.fromName(dto.bookingState),
                followed = dto.followed,
                reminderAtEpochMillis = dto.reminderAtEpochMillis,
                createdAtEpochMillis = dto.createdAtEpochMillis,
                updatedAtEpochMillis = dto.updatedAtEpochMillis,
                actualPickupPointId = dto.actualPickupPointId?.takeIf { it in existingPointIds },
                pickupNote = normalizePickupRaw(dto.pickupNote),
            )
            activityDao.insertActivity(entity)
            val providedIds = (dto.providedPickupPointIds + listOfNotNull(dto.pickupPointId))
                .distinct()
                .filter { it in existingPointIds }
            linkRows += providedIds.map { ActivityPickupPointEntity(entity.id, it) }
            summary.activitiesAdded++
        }
        if (linkRows.isNotEmpty()) activityLinkDao.insertAll(linkRows)
        return activityIdMap
    }

    private suspend fun mergeOrders(
        file: BackupFile,
        activityIdMap: Map<String, String>,
        archiveImages: Map<String, ByteArray>,
        summary: ImportSummary,
    ) {
        val existing = orderDao.getAllOrders().map { it.id }.toSet()
        val existingPointIds = pickupPointDao.getAll().map { it.id }.toSet()
        for (dto in file.groupBuyOrders) {
            val targetActivityId = activityIdMap[dto.activityId]
            if (targetActivityId == null) {
                summary.conflicts++
                continue
            }
            if (dto.id in existing) {
                summary.skipped++
                continue
            }
            val orderImages = unpackEntries(dto.orderImageEntries, archiveImages)
            orderDao.upsert(
                GroupBuyOrderEntity(
                    id = dto.id,
                    activityId = targetActivityId,
                    items = dto.items.map { GroupBuyOrderItem(it.name, it.quantity, it.unitPriceCents) },
                    totalPaidCents = dto.totalPaidCents,
                    totalManuallyOverridden = dto.totalManuallyOverridden,
                    shipDateEpochDay = dto.shipDateEpochDay,
                    courier = dto.courier?.let { runCatching { CourierType.valueOf(it) }.getOrNull() },
                    origin = dto.origin,
                    notes = dto.notes,
                    orderImagePaths = orderImages,
                    pickupPointId = dto.pickupPointId?.takeIf { it in existingPointIds },
                    pickupPointRaw = normalizePickupRaw(dto.pickupPointRaw),
                    createdAtEpochMillis = dto.createdAtEpochMillis,
                    updatedAtEpochMillis = dto.updatedAtEpochMillis,
                )
            )
            summary.ordersAdded++
        }
    }

    private suspend fun mergePantry(file: BackupFile) {
        val existingIds = pantryDao.getAll().map { it.id }.toSet()
        for (dto in file.pantryItems) {
            if (dto.id in existingIds) continue
            pantryDao.insert(dto.toEntity())
        }
    }

    private suspend fun mergeTracked(
        file: BackupFile,
        merchantIdMap: Map<String, String>,
        summary: ImportSummary,
    ) {
        val existing = trackedDao.getAll()
        val existingIds = existing.map { it.id }.toSet()
        val existingKeys = existing.map { it.merchantId to it.itemName.trim() }.toSet()
        for (dto in file.trackedItems) {
            val targetMerchantId = merchantIdMap[dto.merchantId]
            if (targetMerchantId == null) {
                summary.conflicts++
                continue
            }
            val key = targetMerchantId to dto.itemName.trim()
            if (dto.id in existingIds || key in existingKeys) {
                summary.skipped++
                continue
            }
            trackedDao.insert(dto.toEntity(targetMerchantId))
        }
    }

    private suspend fun mergePickupPoints(file: BackupFile, summary: ImportSummary) {
        val existing = pickupPointDao.getAll()
        val existingIds = existing.map { it.id }.toSet()
        val existingKeys = existing.map { normalizeName(it.name) }.toSet()
        for (dto in file.pickupPoints) {
            if (dto.id in existingIds || normalizeName(dto.name) in existingKeys) {
                summary.skipped++
                continue
            }
            pickupPointDao.insert(dto.toEntity())
        }
    }

    /**
     * 仅为本次增量合并新增的商家补写默认常用取餐点；既有商家的本地配置保持不动，
     * 且过滤掉本机不存在的取餐点引用避免外键悬空。
     */
    private suspend fun mergeMerchantDefaultPickupPoints(newlyAddedMerchants: List<MerchantDto>) {
        if (newlyAddedMerchants.isEmpty()) return
        val existingPointIds = pickupPointDao.getAll().map { it.id }.toSet()
        for (dto in newlyAddedMerchants) {
            val validIds = dto.defaultPickupPointIds.distinct().filter { it in existingPointIds }
            if (validIds.isNotEmpty()) {
                merchantPickupPointDao.insertAll(
                    validIds.mapIndexed { index, pointId ->
                        MerchantPickupPointEntity(
                            merchantId = dto.id,
                            pickupPointId = pointId,
                            sortOrder = index,
                        )
                    },
                )
            }
        }
    }

    /**
     * 增量合并商家 AI 推测规律（含 `IGNORED` 屏蔽墓碑）：
     * 按 `merchantIdMap` 重映射所属商家，跳过同 id 或同 `(merchantId, category, normalizedText)` 的已有规律，
     * 确保本机已划掉屏蔽的规律不被外部备份复活。
     */
    private suspend fun mergeSuspectedRules(
        file: BackupFile,
        merchantIdMap: Map<String, String>,
    ) {
        if (file.merchantSuspectedRules.isEmpty()) return
        val seenIdsByMerchant = mutableMapOf<String, MutableSet<String>>()
        val seenKeysByMerchant = mutableMapOf<String, MutableSet<Pair<String, String>>>()

        for (dto in file.merchantSuspectedRules) {
            val targetMerchantId = merchantIdMap[dto.merchantId] ?: continue
            val ids = seenIdsByMerchant.getOrPut(targetMerchantId) {
                merchantSuspectedRuleDao.listForMerchant(targetMerchantId).map { it.id }.toMutableSet()
            }
            val keys = seenKeysByMerchant.getOrPut(targetMerchantId) {
                merchantSuspectedRuleDao.listForMerchant(targetMerchantId)
                    .map { suspectedRuleKey(it.category, it.text) }
                    .toMutableSet()
            }
            val key = suspectedRuleKey(dto.category, dto.text)
            if (dto.id in ids || key in keys) continue
            merchantSuspectedRuleDao.upsert(dto.toEntity(targetMerchantId))
            ids += dto.id
            keys += key
        }
    }

    private fun suspectedRuleKey(category: String, text: String): Pair<String, String> =
        category.trim().lowercase() to text.trim().lowercase()

    /**
     * 增量合并发团来源：已存在的来源保留本机启停 / 屏蔽词 / 取餐点关联，只补缺；
     * 来源所依赖的商家在本机缺失时记为冲突并放弃，避免外键悬空。
     */
    private suspend fun mergeWatchSources(file: BackupFile, summary: ImportSummary) {
        if (file.watchSources.isEmpty()) return
        val existingMerchantIds = merchantDao.getAllMerchants().map { it.id }.toSet()
        val existingPointIds = pickupPointDao.getAll().map { it.id }.toSet()
        val existingSourceIds = watchSourceDao.getAll().map { it.id }.toSet()
        for (dto in file.watchSources) {
            if (dto.id in existingSourceIds) {
                summary.skipped++
                continue
            }
            if (dto.merchantId !in existingMerchantIds) {
                summary.conflicts++
                continue
            }
            val entity = dto.toEntity().copy(
                lastPickupPointId = dto.lastPickupPointId?.takeIf { it in existingPointIds },
            )
            watchSourceDao.upsert(entity)
            val links = dto.supportedPickupPointIds.distinct().filter { it in existingPointIds }
            if (links.isNotEmpty()) {
                sourceLinkDao.insertAll(links.map { SourcePickupPointEntity(dto.id, it) })
            }
        }
    }

    private suspend fun insertAll(
        file: BackupFile,
        mealPhotosById: Map<String, List<String>>,
        orderPhotosById: Map<String, List<String>>,
    ) {
        val restoredPointIds = file.pickupPoints.map { it.id }.toSet()
        val restoredMerchantIds = file.merchants.map { it.id }.toSet()
        file.groups.forEach { dto ->
            groupDao.insertGroup(
                CustomGroupEntity(
                    id = dto.id,
                    name = dto.name.trim(),
                    sortOrder = dto.sortOrder,
                    createdAtEpochMillis = clock.nowEpochMillis(),
                )
            )
        }
        file.merchants.forEach { dto ->
            merchants.upsertMerchantEntity(
                MerchantEntity(
                    id = dto.id,
                    name = dto.name.trim(),
                    aliases = dto.aliases,
                    supplyMode = parseSupplyMode(dto.supplyMode),
                    stance = parseStance(dto.stance),
                    noteUrl = dto.noteUrl?.trim()?.takeIf { it.isNotEmpty() },
                    notes = dto.notes?.trim()?.takeIf { it.isNotEmpty() },
                    ruleNote = dto.ruleNote?.trim()?.takeIf { it.isNotEmpty() },
                    lunchBookingWindow = BookingWindowRulesEnvelope(decodeRules(dto)),
                    dinnerBookingWindow = null,
                    schedule = parseSchedule(dto.schedule),
                    openOnEpochDay = dto.openOnEpochDay,
                    isArchived = dto.isArchived ?: false,
                    deletedAtEpochMillis = null,
                    createdAtEpochMillis = clock.nowEpochMillis(),
                    updatedAtEpochMillis = clock.nowEpochMillis(),
                )
            )
        }
        file.channels.forEach { dto ->
            channelDao.insertChannels(
                listOf(
                    ChannelEntryEntity(
                        id = dto.id,
                        merchantId = dto.merchantId,
                        platform = parsePlatform(dto.platform),
                        label = channelLabel(dto.platform, dto.label),
                        rawTarget = dto.rawTarget.trim(),
                        isPreferred = dto.isPreferred,
                        createdAtEpochMillis = clock.nowEpochMillis(),
                    )
                )
            )
        }
        file.merchants.forEach { dto ->
            if (dto.groupIds.isNotEmpty()) {
                merchantDao.insertGroupCrossRefs(
                    dto.groupIds.distinct().map { MerchantGroupCrossRef(dto.id, it) }
                )
            }
        }
        // 父表先于子表：先写取餐点，再写商家默认取餐点、推测规律与发团来源，最后写活动 / 订单。
        file.pickupPoints.forEach { dto -> pickupPointDao.insert(dto.toEntity()) }
        file.merchants.forEach { dto ->
            val defaultPointIds = dto.defaultPickupPointIds.distinct().filter { it in restoredPointIds }
            if (defaultPointIds.isNotEmpty()) {
                merchantPickupPointDao.insertAll(
                    defaultPointIds.mapIndexed { index, pointId ->
                        MerchantPickupPointEntity(
                            merchantId = dto.id,
                            pickupPointId = pointId,
                            sortOrder = index,
                        )
                    },
                )
            }
        }
        file.merchantSuspectedRules.forEach { dto ->
            if (dto.merchantId in restoredMerchantIds) {
                merchantSuspectedRuleDao.upsert(dto.toEntity(dto.merchantId))
            }
        }
        file.watchSources.forEach { dto ->
            watchSourceDao.upsert(
                dto.toEntity().copy(
                    lastPickupPointId = dto.lastPickupPointId?.takeIf { it in restoredPointIds },
                ),
            )
        }
        file.watchSources.forEach { dto ->
            val links = dto.supportedPickupPointIds.distinct().filter { it in restoredPointIds }
            if (links.isNotEmpty()) {
                sourceLinkDao.insertAll(links.map { SourcePickupPointEntity(dto.id, it) })
            }
        }
        file.meals.forEach { dto ->
            mealDao.upsert(
                MealRecordEntity(
                    id = dto.id,
                    merchantId = dto.merchantId,
                    channelEntryId = dto.channelEntryId?.takeIf { dto.merchantId != null },
                    eatenAtEpochMillis = dto.eatenAtEpochMillis,
                    mealSlot = MealSlot.fromRaw(dto.mealSlot),
                    itemNames = dto.itemNames,
                    paidPriceCents = dto.paidPriceCents,
                    couponNote = dto.couponNote,
                    sentiment = dto.sentiment?.let { runCatching { MealSentiment.valueOf(it) }.getOrNull() },
                    reviewNote = dto.reviewNote,
                    photoPaths = mealPhotosById[dto.id].orEmpty(),
                    excludeFromTasteProfile = dto.excludeFromTasteProfile,
                    merchantNameSnapshot = dto.merchantNameSnapshot,
                    createdAtEpochMillis = dto.eatenAtEpochMillis ?: clock.nowEpochMillis(),
                    updatedAtEpochMillis = dto.eatenAtEpochMillis ?: clock.nowEpochMillis(),
                )
            )
        }
        file.priceCheckPlans.forEach { dto ->
            planDao.upsert(
                PriceCheckPlanEntity(
                    id = dto.id,
                    name = dto.name.trim(),
                    triggerMinuteOfDay = dto.triggerMinuteOfDay,
                    repeatDayMask = daysToDayMask(parseDays(dto.repeatDays)),
                    groupId = dto.groupId,
                    merchantIds = dto.merchantIds.distinct(),
                    silentWhenLogged = dto.silentWhenLogged,
                    enabled = dto.enabled,
                    couponUrl = dto.couponUrl,
                    createdAtEpochMillis = clock.nowEpochMillis(),
                    updatedAtEpochMillis = clock.nowEpochMillis(),
                )
            )
        }
        val restoredActivityLinks = mutableListOf<ActivityPickupPointEntity>()
        file.groupBuyActivities.forEach { dto ->
            activityDao.insertActivity(
                GroupBuyActivityEntity(
                    id = dto.id,
                    merchantId = dto.merchantId,
                    activityMode = parseActivityMode(dto.activityMode),
                    channelEntryId = encodedActivityChannel(dto),
                    openAtEpochMillis = dto.openAtEpochMillis,
                    cutoffAtEpochMillis = dto.cutoffAtEpochMillis,
                    cutoffIsEstimated = dto.cutoffIsEstimated,
                    pickupAtEpochMillis = dto.pickupAtEpochMillis,
                    summary = dto.summary.trim(),
                    isClosed = dto.isClosed,
                    disposition = parseDisposition(dto.disposition),
                    manuallyEdited = true,
                    openLeadMinutesOverride = dto.openLeadMinutesOverride,
                    cutoffLeadMinutesOverride = dto.cutoffLeadMinutesOverride,
                    calendarEventId = null,
                    tags = ActivityTags.normalize(dto.tags),
                    pickupPointId = dto.pickupPointId?.takeIf { it in restoredPointIds },
                    pickupPointRaw = normalizePickupRaw(dto.pickupPointRaw),
                    timeSource = TimeSource.fromName(dto.timeSource),
                    mealDateEpochDay = dto.mealDateEpochDay,
                    mealSlot = CampusMealSlot.fromName(dto.mealSlot),
                    bookingKey = dto.bookingKey,
                    bookingState = BookingState.fromName(dto.bookingState),
                    followed = dto.followed,
                    reminderAtEpochMillis = dto.reminderAtEpochMillis,
                    createdAtEpochMillis = dto.createdAtEpochMillis,
                    updatedAtEpochMillis = dto.updatedAtEpochMillis,
                    actualPickupPointId = dto.actualPickupPointId?.takeIf { it in restoredPointIds },
                    pickupNote = normalizePickupRaw(dto.pickupNote),
                )
            )
            val providedIds = (dto.providedPickupPointIds + listOfNotNull(dto.pickupPointId))
                .distinct()
                .filter { it in restoredPointIds }
            restoredActivityLinks += providedIds.map { ActivityPickupPointEntity(dto.id, it) }
        }
        if (restoredActivityLinks.isNotEmpty()) activityLinkDao.insertAll(restoredActivityLinks)
        file.groupBuyOrders.forEach { dto ->
            orderDao.upsert(
                GroupBuyOrderEntity(
                    id = dto.id,
                    activityId = dto.activityId,
                    items = dto.items.map { GroupBuyOrderItem(it.name, it.quantity, it.unitPriceCents) },
                    totalPaidCents = dto.totalPaidCents,
                    totalManuallyOverridden = dto.totalManuallyOverridden,
                    shipDateEpochDay = dto.shipDateEpochDay,
                    courier = dto.courier?.let { runCatching { CourierType.valueOf(it) }.getOrNull() },
                    origin = dto.origin,
                    notes = dto.notes,
                    orderImagePaths = orderPhotosById[dto.id].orEmpty(),
                    pickupPointId = dto.pickupPointId?.takeIf { it in restoredPointIds },
                    pickupPointRaw = normalizePickupRaw(dto.pickupPointRaw),
                    createdAtEpochMillis = dto.createdAtEpochMillis,
                    updatedAtEpochMillis = dto.updatedAtEpochMillis,
                )
            )
        }
        file.pantryItems.forEach { dto -> pantryDao.insert(dto.toEntity()) }
        file.trackedItems.forEach { dto -> trackedDao.insert(dto.toEntity(dto.merchantId)) }
    }

    // ---------------------------------------------------------------------
    // 映射小工具
    // ---------------------------------------------------------------------

    private fun sharesPlatform(
        merchantId: String,
        dto: MerchantDto,
        file: BackupFile,
        existingChannels: List<ChannelEntryEntity>,
    ): Boolean {
        val dtoPlatforms = file.channels
            .filter { it.merchantId == dto.id }
            .map { it.platform }
            .toSet()
        if (dtoPlatforms.isEmpty()) return true
        return existingChannels
            .filter { it.merchantId == merchantId }
            .any { it.platform.name in dtoPlatforms }
    }

    private fun parseSupplyMode(raw: String): SupplyMode = SupplyMode.fromCode(raw)

    private fun parseSchedule(raw: String?): MerchantSchedule =
        raw?.let { runCatching { MerchantSchedule.fromCode(it) }.getOrDefault(MerchantSchedule.PERMANENT) }
            ?: MerchantSchedule.PERMANENT

    private fun parseStance(raw: String?): MerchantStance =
        raw?.let { runCatching { MerchantStance.valueOf(it) }.getOrNull() } ?: MerchantStance.TO_EXPLORE

    private fun parsePlatform(raw: String): ChannelPlatform =
        runCatching { ChannelPlatform.fromRaw(raw) }.getOrDefault(ChannelPlatform.CUSTOM_LINK)

    /** 空别名回填：遗留小程序平台先保留旧展示名，其余回落到收拢后平台的默认名。 */
    private fun channelLabel(rawPlatform: String, label: String): String =
        label.trim().ifEmpty {
            ChannelPlatform.legacyDisplayName(rawPlatform) ?: parsePlatform(rawPlatform).displayName
        }

    private fun parseActivityMode(raw: String): GroupBuyActivityMode =
        runCatching { GroupBuyActivityMode.valueOf(raw) }.getOrDefault(GroupBuyActivityMode.CAMPUS_GROUP_MEAL)

    private fun parseDisposition(raw: String): GroupBuyDisposition =
        runCatching { GroupBuyDisposition.valueOf(raw) }.getOrDefault(GroupBuyDisposition.PENDING)

    private fun parseDays(raw: List<String>): Set<DayOfWeek> =
        raw.mapNotNull { runCatching { DayOfWeek.valueOf(it) }.getOrNull() }.toSet()

    private fun ChannelEntryEntity.toDto(): ChannelDto = ChannelDto(
        id = id,
        merchantId = merchantId,
        platform = platform.name,
        label = label,
        rawTarget = rawTarget,
        isPreferred = isPreferred,
    )

    private fun MealRecordEntity.toDto(): MealDto = MealDto(
        id = id,
        merchantId = merchantId,
        channelEntryId = channelEntryId,
        eatenAtEpochMillis = eatenAtEpochMillis,
        mealSlot = mealSlot?.name,
        itemNames = itemNames,
        paidPriceCents = paidPriceCents,
        couponNote = couponNote,
        sentiment = sentiment?.name,
        reviewNote = reviewNote,
        excludeFromTasteProfile = excludeFromTasteProfile,
        merchantNameSnapshot = merchantNameSnapshot,
    )

    private fun PriceCheckPlanEntity.toDto(): PriceCheckPlanDto = PriceCheckPlanDto(
        id = id,
        name = name,
        triggerMinuteOfDay = triggerMinuteOfDay,
        repeatDays = dayMaskToDays(repeatDayMask).map { it.name },
        groupId = groupId,
        merchantIds = merchantIds,
        silentWhenLogged = silentWhenLogged,
        enabled = enabled,
        couponUrl = couponUrl,
    )

    private fun GroupBuyActivityEntity.toDto(
        providedPointIds: List<String> = emptyList(),
    ): GroupBuyActivityDto {
        val choice = ActivityChannelChoiceCodec.decode(channelEntryId)
        val custom = (choice as? ActivityChannelChoice.Custom)?.entry
        return GroupBuyActivityDto(
        id = id,
        merchantId = merchantId,
        activityMode = activityMode.name,
        channelEntryId = (choice as? ActivityChannelChoice.Referenced)?.entryId,
        customEntry = custom?.let { ActivityCustomEntryDto(it.platform.name, it.label, it.rawTarget) },
        openAtEpochMillis = openAtEpochMillis,
        cutoffAtEpochMillis = cutoffAtEpochMillis,
        cutoffIsEstimated = cutoffIsEstimated,
        pickupAtEpochMillis = pickupAtEpochMillis,
        summary = summary,
        isClosed = isClosed,
        disposition = disposition.name,
        openLeadMinutesOverride = openLeadMinutesOverride,
        cutoffLeadMinutesOverride = cutoffLeadMinutesOverride,
        // 日历事件 id 属于本机系统资源，换机恢复后不复用，交给提醒调度按需重建。
        calendarEventId = null,
        tags = tags,
        pickupPointId = pickupPointId,
        pickupPointRaw = normalizePickupRaw(pickupPointRaw),
        providedPickupPointIds = providedPointIds,
        timeSource = timeSource.name,
        mealDateEpochDay = mealDateEpochDay,
        mealSlot = mealSlot?.name,
        bookingKey = bookingKey,
        bookingState = bookingState.name,
        followed = followed,
        reminderAtEpochMillis = reminderAtEpochMillis,
        actualPickupPointId = actualPickupPointId,
        pickupNote = normalizePickupRaw(pickupNote),
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )
    }

    /** 备份 DTO 还原为活动三态编码串：专用态优先，其次引用态；旧备份缺字段按 null。 */
    private fun encodedActivityChannel(dto: GroupBuyActivityDto): String? {
        dto.customEntry?.let { entry ->
            val platform = runCatching { ChannelPlatform.fromRaw(entry.platform) }
                .getOrDefault(ChannelPlatform.CUSTOM_LINK)
            return ActivityChannelChoiceCodec.encode(
                ActivityChannelChoice.Custom(ActivityCustomEntry(platform, entry.label, entry.rawTarget)),
            )
        }
        return dto.channelEntryId?.takeIf { it.isNotBlank() }
    }

    private fun GroupBuyOrderEntity.toDto(): GroupBuyOrderDto = GroupBuyOrderDto(
        id = id,
        activityId = activityId,
        items = items.map { GroupBuyOrderItemDto(it.name, it.quantity, it.unitPriceCents) },
        totalPaidCents = totalPaidCents,
        totalManuallyOverridden = totalManuallyOverridden,
        shipDateEpochDay = shipDateEpochDay,
        courier = courier?.name,
        origin = origin,
        notes = notes,
        pickupPointId = pickupPointId,
        pickupPointRaw = normalizePickupRaw(pickupPointRaw),
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )

    private suspend fun persistProfile(dto: TasteProfileDto?) {
        val repository = profiles ?: return
        dto ?: return
        repository.persistRestored(dto.toDomain())
    }

    private fun PantryItemEntity.toDto(): PantryItemDto = PantryItemDto(
        id = id,
        merchantId = merchantId,
        itemName = itemName,
        quantity = quantity,
        unit = unit,
        storageType = storageType.name,
        producedOnEpochDay = producedOnEpochDay,
        expiresOnEpochDay = expiresOnEpochDay,
        reminderDaysBefore = reminderDaysBefore,
        referencePriceCents = referencePriceCents,
        sourceOrderId = sourceOrderId,
        note = note,
        sourceLabel = sourceLabel,
        depletedAtEpochMillis = depletedAtEpochMillis,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )

    private fun TrackedItemEntity.toDto(): TrackedItemDto = TrackedItemDto(
        id = id,
        merchantId = merchantId,
        itemName = itemName,
        tag = tag.name,
        targetPriceNote = targetPriceNote,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )

    private fun PantryItemDto.toEntity(): PantryItemEntity = PantryItemEntity(
        id = id,
        merchantId = merchantId,
        itemName = itemName,
        quantity = quantity,
        unit = unit,
        storageType = PantryStorageType.fromRaw(storageType),
        producedOnEpochDay = producedOnEpochDay,
        expiresOnEpochDay = expiresOnEpochDay,
        reminderDaysBefore = reminderDaysBefore,
        referencePriceCents = referencePriceCents,
        sourceOrderId = sourceOrderId,
        note = note,
        sourceLabel = sourceLabel,
        depletedAtEpochMillis = depletedAtEpochMillis,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )

    private fun PickupPointEntity.toDto(): PickupPointDto = PickupPointDto(
        id = id,
        name = name,
        aliases = aliases,
        sortOrder = sortOrder,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )

    private fun PickupPointDto.toEntity(): PickupPointEntity = PickupPointEntity(
        id = id,
        name = name.trim(),
        aliases = aliases,
        sortOrder = sortOrder,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )

    private fun WatchSourceEntity.toDto(pointIds: List<String>): WatchSourceDto = WatchSourceDto(
        id = id,
        merchantId = merchantId,
        sourceName = sourceName,
        sourceType = sourceType.name,
        enabled = enabled,
        keywordList = keywordList,
        signalCreatesActivity = signalCreatesActivity,
        triggerMode = triggerMode.name,
        triggerAtAll = triggerAtAll,
        triggerSenders = triggerSenders,
        triggerAttachments = triggerAttachments,
        triggerKeywords = triggerKeywords,
        parseMode = parseMode.name,
        supportedPickupPointIds = pointIds,
        lastPickupPointId = lastPickupPointId,
        createdAtEpochMillis = createdAtEpochMillis,
    )

    private fun WatchSourceDto.toEntity(): WatchSourceEntity {
        val parsedTriggerMode = runCatching { TriggerMode.valueOf(triggerMode) }.getOrDefault(TriggerMode.CONDITIONAL)
        // #236：旧备份开启了「信号即开团」开关时，平滑迁移为「收到即触发」且不回退自动成场行为。
        val effectiveTriggerMode = if (signalCreatesActivity) TriggerMode.ANY_NOTIFICATION else parsedTriggerMode
        val normalizedKeywords = keywordList.normalized()
        val cleanedTriggerKw = triggerKeywords.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val unifiedOpen = normalizedKeywords.open.ifEmpty { cleanedTriggerKw }
        return WatchSourceEntity(
            id = id,
            merchantId = merchantId,
            sourceName = sourceName.trim(),
            sourceType = runCatching { WatchSourceType.valueOf(sourceType) }.getOrDefault(WatchSourceType.GROUP_CHAT),
            enabled = enabled,
            keywordList = normalizedKeywords.copy(open = unifiedOpen),
            signalCreatesActivity = false,
            triggerMode = effectiveTriggerMode,
            triggerAtAll = triggerAtAll,
            triggerSenders = triggerSenders.map { it.trim() }.filter { it.isNotEmpty() },
            triggerAttachments = triggerAttachments.mapNotNull { kindName ->
                runCatching { TriggerAttachmentKind.valueOf(kindName) }.getOrNull()
            }.map { it.name }.distinct(),
            triggerKeywords = unifiedOpen,
            parseMode = runCatching { ParseMode.valueOf(parseMode) }.getOrDefault(ParseMode.LOCAL_ONLY),
            lastPickupPointId = lastPickupPointId,
            createdAtEpochMillis = createdAtEpochMillis,
        )
    }

    private fun TrackedItemDto.toEntity(targetMerchantId: String): TrackedItemEntity = TrackedItemEntity(
        id = id,
        merchantId = targetMerchantId,
        itemName = itemName,
        tag = TrackedItemTag.fromRaw(tag),
        targetPriceNote = targetPriceNote,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )

    private fun TasteProfile.toBackupDto(): TasteProfileDto = TasteProfileDto(
        userLocked = userLocked,
        aiInferred = aiInferred,
        suppressedTags = suppressedTags,
    )

    private fun TasteProfileDto.toDomain(): TasteProfile = TasteProfile(
        userLocked = userLocked,
        aiInferred = aiInferred,
        suppressedTags = suppressedTags,
    )

    private fun MerchantSuspectedRuleEntity.toDto(): MerchantSuspectedRuleDto =
        MerchantSuspectedRuleDto(
            id = id,
            merchantId = merchantId,
            category = category,
            text = text,
            status = status,
            watermarkEpochMillis = watermarkEpochMillis,
            createdAtEpochMillis = createdAtEpochMillis,
            updatedAtEpochMillis = updatedAtEpochMillis,
        )

    private fun MerchantSuspectedRuleDto.toEntity(targetMerchantId: String): MerchantSuspectedRuleEntity =
        MerchantSuspectedRuleEntity(
            id = id,
            merchantId = targetMerchantId,
            category = category,
            text = text,
            status = status,
            watermarkEpochMillis = watermarkEpochMillis,
            createdAtEpochMillis = createdAtEpochMillis,
            updatedAtEpochMillis = updatedAtEpochMillis,
        )
}
