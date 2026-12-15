package com.campuseats.storage

import androidx.room.withTransaction
import com.campuseats.parser.ParseMode
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.TriggerAttachmentKind
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.SourcePickupPointEntity
import com.campuseats.storage.db.WatchSourceEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 发团来源：把某个微信群 / 商家私聊名称绑定到商家，命中后放宽动作信号要求。
 * [keywordList] 为绑定时复制自全局词表的群词表；此后全局改动不跟随，可显式「恢复为当前全局词表」。
 * [ignoredKeywords] 为 25→26 之前的历史屏蔽词列，保留数据不丢词，见 [effectiveKeywordList]。
 * [pickupPointIds] 为该来源支持的常用取餐点集合；空集合表示来源未指定取餐点。
 * [signalCreatesActivity] 为来源级「信号即开团」开关：默认关，打开后该来源任何通知都自动成场。
 */
data class WatchSource(
    val id: String,
    val merchantId: String,
    val sourceName: String,
    val sourceType: WatchSourceType,
    val enabled: Boolean,
    /** 25→26 之前的历史屏蔽词列；保留只为不丢词，解析时并入群词表屏蔽词。 */
    val ignoredKeywords: List<String> = emptyList(),
    val keywordList: StoredKeywordList = StoredKeywordList(),
    /** 信号即开团：打开后该来源任何通知都自动成场；默认关，仅影响本来源的自动路径。 */
    val signalCreatesActivity: Boolean = false,
    /** 触发闸门：收到即触发 / 按条件触发；迁移旧来源默认按条件触发。 */
    val triggerMode: TriggerMode = TriggerMode.CONDITIONAL,
    /** 按条件触发时是否勾选「@所有人」。 */
    val triggerAtAll: Boolean = false,
    /** 按条件触发时放行的发送人昵称列表。 */
    val triggerSenders: List<String> = emptyList(),
    /** 按条件触发时放行的附件载体类型。 */
    val triggerAttachments: List<TriggerAttachmentKind> = emptyList(),
    /** 按条件触发时放行的自定义触发词列表。 */
    val triggerKeywords: List<String> = emptyList(),
    /** 解析方式：纯本地识别 / AI 托管；迁移旧来源默认纯本地，零外发。 */
    val parseMode: ParseMode = ParseMode.LOCAL_ONLY,
    val pickupPointIds: List<String> = emptyList(),
    /** 该来源上次选择的取餐点 id；预选时需仍在支持集合内才采用。 */
    val lastPickupPointId: String? = null,
    val createdAtEpochMillis: Long,
) {
    /** 统一后的开团/触发词：优先来源开团词，兼容旧库仅有 triggerKeywords 的记录。 */
    val unifiedTriggerKeywords: List<String>
        get() = keywordList.open.ifEmpty { triggerKeywords }

    /** CONDITIONAL 且未勾选任何条件：该来源显式关闭，暂不解析（不解析、不建活动、不调 AI）。 */
    val hasEmptyCondition: Boolean
        get() = triggerMode == TriggerMode.CONDITIONAL &&
            !triggerAtAll && triggerSenders.isEmpty() && triggerAttachments.isEmpty() &&
            unifiedTriggerKeywords.isEmpty()
}

class WatchSourceRepository(
    private val database: CampusEatsDatabase,
    private val clock: com.campuseats.core.Clock,
) {
    private val dao = database.watchSourceDao()
    private val linkDao = database.sourcePickupPointDao()
    private val pickupDao = database.pickupPointDao()
    private val merchantPickupPointDao = database.merchantPickupPointDao()

    /**
     * 先读整行再回写的写操作（改名 + 词表、启停、信号开关、触发配置）共用同一把锁：
     * 界面上「保存来源」与「保存触发条件」是两次独立调用，并发时后写的一方若带着旧快照回写，
     * 会把手改的字段冲掉（表现为改名没保存）。加锁后每次读-改-写串行，后执行的一方一定读到最新行。
     */
    private val writeLock = Mutex()

    /** 与手工编辑保持相同加锁顺序。商家锁定规则和来源配置一同提交或回滚。 */
    internal suspend fun applySmartConfig(
        sourceId: String,
        update: suspend (WatchSource) -> WatchSource,
    ) = writeLock.withLock {
        database.withTransaction {
            val row = checkNotNull(dao.get(sourceId)) { "发团来源已解绑" }
            val current = row.toDomain(linkDao.listPointIdsForSource(sourceId))
            val next = update(current)
            if (next != current) {
                dao.upsert(
                    row.copy(
                        triggerMode = next.triggerMode,
                        triggerAtAll = next.triggerAtAll,
                        parseMode = next.parseMode,
                        keywordList = next.keywordList,
                        triggerKeywords = next.triggerKeywords,
                    ),
                )
            }
        }
    }

    fun observeAll(): Flow<List<WatchSource>> = dao.observeAll().map { entities ->
        entities.map { it.toDomain(linkDao.listPointIdsForSource(it.id)) }
    }

    suspend fun listEnabled(): List<WatchSource> = dao.listEnabled()
        .map { it.toDomain(linkDao.listPointIdsForSource(it.id)) }

    /** 某商家绑定的全部发团来源（含未启用），用于商家运行画像读取常用取餐点。 */
    suspend fun listForMerchant(merchantId: String): List<WatchSource> =
        dao.listForMerchant(merchantId).map { it.toDomain(linkDao.listPointIdsForSource(it.id)) }

    suspend fun save(
        merchantId: String,
        sourceName: String,
        sourceType: WatchSourceType,
        keywordList: StoredKeywordList = StoredKeywordList(),
        pickupPointIds: List<String> = emptyList(),
        signalCreatesActivity: Boolean = false,
        triggerMode: TriggerMode = TriggerMode.ANY_NOTIFICATION,
        triggerAtAll: Boolean = false,
        triggerSenders: List<String> = emptyList(),
        triggerAttachments: List<TriggerAttachmentKind> = emptyList(),
        triggerKeywords: List<String> = emptyList(),
        parseMode: ParseMode = ParseMode.LOCAL_ONLY,
    ): WatchSource {
        val normalized = sourceName.trim()
        val existing = dao.getAll().firstOrNull {
            it.merchantId == merchantId && BoundSourceMatcher.normalizeName(it.sourceName) ==
                BoundSourceMatcher.normalizeName(normalized)
        }
        val normalizedKeywords = keywordList.normalized()
        val cleanedTriggerKw = triggerKeywords.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val unifiedOpen = normalizedKeywords.open.ifEmpty { cleanedTriggerKw }
        val resolvedKeywordList = if (normalizedKeywords.open.isEmpty() && unifiedOpen.isNotEmpty()) {
            normalizedKeywords.copy(open = unifiedOpen)
        } else {
            normalizedKeywords
        }
        val resolvedTriggerMode = if (signalCreatesActivity) TriggerMode.ANY_NOTIFICATION else triggerMode
        val entity = WatchSourceEntity(
            id = existing?.id ?: "ws-${clock.nowEpochMillis()}-${normalized.hashCode()}",
            merchantId = merchantId,
            sourceName = normalized,
            sourceType = sourceType,
            enabled = existing?.enabled ?: true,
            ignoredKeywords = existing?.ignoredKeywords ?: emptyList(),
            keywordList = existing?.keywordList ?: resolvedKeywordList,
            signalCreatesActivity = false,
            triggerMode = existing?.triggerMode ?: resolvedTriggerMode,
            triggerAtAll = existing?.triggerAtAll ?: triggerAtAll,
            triggerSenders = existing?.triggerSenders ?: triggerSenders.map { it.trim() }.filter { it.isNotEmpty() },
            triggerAttachments = existing?.triggerAttachments
                ?: triggerAttachments.map { it.name }.distinct(),
            triggerKeywords = existing?.triggerKeywords ?: unifiedOpen,
            parseMode = existing?.parseMode ?: parseMode,
            lastPickupPointId = existing?.lastPickupPointId,
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: clock.nowEpochMillis(),
        )
        dao.upsert(entity)
        replaceSupportedPointIds(entity.id, pickupPointIds)
        return entity.toDomain(linkDao.listPointIdsForSource(entity.id))
    }

    /**
     * 群列表截图批量绑定：整批在单个事务内写入；校验由调用方在事务外完成。
     * 同名同商家已存在时复用既有行，启停态、群词表、信号开关与取餐点记忆全部保留，
     * 重复导入同一会话归属不产生重复来源；本方法不改动商家资料与印象。
     */
    suspend fun bindGroupListSources(
        drafts: List<GroupListSourceDraft>,
        globalKeywords: StoredKeywordList,
    ): List<WatchSource> {
        require(drafts.isNotEmpty()) { "请至少保留一个绑定的发团来源" }
        return database.withTransaction {
            drafts.map { draft ->
                val normalized = draft.sourceName.trim()
                require(normalized.isNotEmpty()) { "会话名不能为空" }
                val existing = dao.getAll().firstOrNull {
                    it.merchantId == draft.merchantId &&
                        BoundSourceMatcher.normalizeName(it.sourceName) ==
                            BoundSourceMatcher.normalizeName(normalized)
                }
                val now = clock.nowEpochMillis()
                val entity = WatchSourceEntity(
                    id = existing?.id ?: "ws-$now-${normalized.hashCode()}",
                    merchantId = draft.merchantId,
                    sourceName = normalized,
                    sourceType = WatchSourceType.GROUP_CHAT,
                    enabled = existing?.enabled ?: true,
                    ignoredKeywords = existing?.ignoredKeywords ?: emptyList(),
                    keywordList = existing?.keywordList ?: globalKeywords.normalized(),
                    signalCreatesActivity = existing?.signalCreatesActivity ?: false,
                    triggerMode = existing?.triggerMode ?: TriggerMode.CONDITIONAL,
                    triggerAtAll = existing?.triggerAtAll ?: false,
                    triggerSenders = existing?.triggerSenders ?: emptyList(),
                    triggerAttachments = existing?.triggerAttachments ?: emptyList(),
                    triggerKeywords = existing?.triggerKeywords ?: globalKeywords.normalized().open,
                    parseMode = existing?.parseMode ?: ParseMode.LOCAL_ONLY,
                    lastPickupPointId = existing?.lastPickupPointId,
                    createdAtEpochMillis = existing?.createdAtEpochMillis ?: now,
                )
                dao.upsert(entity)
                entity.toDomain(linkDao.listPointIdsForSource(entity.id))
            }
        }
    }

    suspend fun updateSource(
        id: String,
        sourceName: String,
        keywordList: StoredKeywordList,
        pickupPointIds: List<String> = emptyList(),
    ) = writeLock.withLock {
        val existing = dao.get(id) ?: return@withLock
        val normalized = keywordList.normalized()
        dao.upsert(
            existing.copy(
                sourceName = sourceName.trim(),
                keywordList = normalized,
                triggerKeywords = normalized.open,
            ),
        )
        replaceSupportedPointIds(id, pickupPointIds)
    }

    suspend fun setEnabled(id: String, enabled: Boolean) = writeLock.withLock {
        val existing = dao.get(id) ?: return@withLock
        dao.upsert(existing.copy(enabled = enabled))
    }

    /** #262：单来源按需切换解析方式（例如从纯本地识别升级为 AI 托管），不改动其余触发条件。 */
    suspend fun setParseMode(id: String, parseMode: ParseMode) = writeLock.withLock {
        val existing = dao.get(id) ?: return@withLock
        dao.upsert(existing.copy(parseMode = parseMode))
    }

    /** 切换来源级「信号即开团」开关（兼容旧调用：语义已统一并入收到即触发）。 */
    suspend fun setSignalCreatesActivity(id: String, enabled: Boolean) = writeLock.withLock {
        val existing = dao.get(id) ?: return@withLock
        dao.upsert(
            existing.copy(
                signalCreatesActivity = false,
                triggerMode = if (enabled) TriggerMode.ANY_NOTIFICATION else TriggerMode.CONDITIONAL,
            ),
        )
    }

    /** 整体更新来源级触发闸门与解析方式配置；触发词与来源开团词保持单一词表同步。 */
    suspend fun updateTriggerConfig(
        id: String,
        triggerMode: TriggerMode,
        parseMode: ParseMode,
        triggerAtAll: Boolean,
        triggerSenders: List<String>,
        triggerAttachments: List<TriggerAttachmentKind>,
        triggerKeywords: List<String>,
    ) = writeLock.withLock {
        val existing = dao.get(id) ?: return@withLock
        val cleanedKeywords = triggerKeywords.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        dao.upsert(
            existing.copy(
                triggerMode = triggerMode,
                parseMode = parseMode,
                triggerAtAll = triggerAtAll,
                triggerSenders = triggerSenders.map { it.trim() }.filter { it.isNotEmpty() },
                triggerAttachments = triggerAttachments.map { it.name }.distinct(),
                triggerKeywords = cleanedKeywords,
                keywordList = existing.keywordList.copy(open = cleanedKeywords).normalized(),
            ),
        )
    }

    /** 读取该来源上次选择的取餐点 id（未选择或已清除时为 null）。 */
    suspend fun getLastPickupPointId(sourceId: String): String? =
        dao.get(sourceId)?.lastPickupPointId

    /** 记录该来源上次选择的取餐点；传 null 清除记忆。 */
    suspend fun setLastPickupPointId(sourceId: String, pointId: String?) {
        val existing = dao.get(sourceId) ?: return
        dao.upsert(existing.copy(lastPickupPointId = pointId?.takeIf { it.isNotBlank() }))
    }

    /** 整体替换该来源的群词表，并同步开团词至触发词保持单一词表。 */
    suspend fun updateKeywordList(id: String, keywordList: StoredKeywordList) = writeLock.withLock {
        val existing = dao.get(id) ?: return@withLock
        val normalized = keywordList.normalized()
        dao.upsert(
            existing.copy(
                keywordList = normalized,
                triggerKeywords = normalized.open,
            ),
        )
    }

    /** 显式「恢复为当前全局词表」：把群词表整体覆盖为全局词表快照。 */
    suspend fun restoreGlobalKeywords(id: String, global: StoredKeywordList) {
        updateKeywordList(id, global)
    }

    suspend fun delete(id: String) = dao.delete(id)

    /** 仅读取本来源自身配置的取餐点 id（不含继承的商家默认），供界面判断是否使用群级覆盖。 */
    suspend fun listOwnPointIds(sourceId: String): List<String> =
        linkDao.listPointIdsForSource(sourceId)

    /** 该来源当前是否正在继承所属商家的默认取餐点（未配置群级覆盖）。 */
    suspend fun isUsingMerchantDefaultPoints(sourceId: String): Boolean =
        listOwnPointIds(sourceId).isEmpty()

    /** 该来源当前生效的取餐点 id 集合：优先群级覆盖，为空时继承所属商家默认常用取餐点。 */
    suspend fun listSupportedPointIds(sourceId: String): List<String> {
        val own = linkDao.listPointIdsForSource(sourceId)
        if (own.isNotEmpty()) return own
        val source = dao.get(sourceId) ?: return emptyList()
        return merchantPickupPointDao.listPointIdsForMerchant(source.merchantId)
    }

    /** 该来源当前支持的取餐点（领域对象，按常用点排序顺序返回；群未指定时继承商家默认）。 */
    suspend fun listSupportedPoints(sourceId: String): List<PickupPoint> {
        val ids = listSupportedPointIds(sourceId).toSet()
        if (ids.isEmpty()) return emptyList()
        return pickupDao.getAll().filter { it.id in ids }.map { it.toDomain() }
    }

    /**
     * 用 [pointIds] 整体替换来源支持的取餐点集合（集合语义、幂等）；
     * 删除旧关联与写入新关联在同一事务内完成，避免半更新。空集合即清空。
     */
    suspend fun replaceSupportedPointIds(sourceId: String, pointIds: List<String>) {
        val cleaned = pointIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        database.withTransaction {
            linkDao.deleteForSource(sourceId)
            if (cleaned.isNotEmpty()) {
                linkDao.insertAll(cleaned.map { SourcePickupPointEntity(sourceId, it) })
            }
        }
    }

    /**
     * 只读建议候选：群改名时给其它已绑来源名；精确相等与包含相似都返回，多命中全部保留。
     * 不进入自动成场路径——自动判定只走 [resolveBound] 的归一化精确相等。
     */
    suspend fun suggestSimilar(groupKey: String): List<WatchSource> {
        val normalizedKey = BoundSourceMatcher.normalizeName(groupKey)
        if (normalizedKey.isEmpty()) return emptyList()
        return listEnabled().filter { source ->
            val name = BoundSourceMatcher.normalizeName(source.sourceName)
            name == normalizedKey || normalizedKey.contains(name) || name.contains(normalizedKey)
        }
    }

    /**
     * 自动路径的绑定判定入口：只取启用中来源，归一化后精确相等；
     * 重复登记返回 [BoundSourceMatch.Ambiguous]，绝不静默取第一条。
     */
    suspend fun resolveBound(groupKey: String): BoundSourceMatch =
        BoundSourceMatcher.resolve(groupKey, listEnabled())

    private fun WatchSourceEntity.toDomain(pickupPointIds: List<String>): WatchSource = WatchSource(
        id = id,
        merchantId = merchantId,
        sourceName = sourceName,
        sourceType = sourceType,
        enabled = enabled,
        ignoredKeywords = ignoredKeywords,
        keywordList = keywordList,
        signalCreatesActivity = signalCreatesActivity,
        triggerMode = triggerMode,
        triggerAtAll = triggerAtAll,
        triggerSenders = triggerSenders,
        triggerAttachments = triggerAttachments.mapNotNull { kindName ->
            runCatching { TriggerAttachmentKind.valueOf(kindName) }.getOrNull()
        },
        triggerKeywords = triggerKeywords,
        parseMode = parseMode,
        pickupPointIds = pickupPointIds,
        lastPickupPointId = lastPickupPointId,
        createdAtEpochMillis = createdAtEpochMillis,
    )
}

/**
 * 该来源实际生效的群词表：群词表 + 历史 `ignoredKeywords`（并入屏蔽词）。
 * 仅为兼容 25→26 之前的数据，后续回收该列后可退化为直接返回 [WatchSource.keywordList]。
 */
fun WatchSource.effectiveKeywordList(): StoredKeywordList =
    if (ignoredKeywords.isEmpty()) {
        keywordList
    } else {
        keywordList.copy(block = (keywordList.block + ignoredKeywords).distinct())
    }
