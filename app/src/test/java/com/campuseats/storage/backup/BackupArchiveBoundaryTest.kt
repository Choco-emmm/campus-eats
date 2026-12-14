package com.campuseats.storage.backup

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.GroupBuyOrderRepository
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.MerchantSuspectedRuleRepository
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryRepository
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.PickupPointDraft
import com.campuseats.storage.PickupPointRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.SuspectedRuleCandidate
import com.campuseats.storage.SuspectedRuleCategory
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupArchiveBoundaryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var meals: MealRecordRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var orders: GroupBuyOrderRepository
    private lateinit var pickupPoints: PickupPointRepository
    private lateinit var snapshotStore: DirectoryBackupFileStore

    @Before
    fun setUp() {
        database = newInMemoryDb()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        meals = MealRecordRepository(database, clock)
        groupBuys = GroupBuyRepository(database, clock)
        orders = GroupBuyOrderRepository(database, clock)
        pickupPoints = PickupPointRepository(database, clock)
        snapshotStore = DirectoryBackupFileStore(File(tempFolder.root, "snapshots"))
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun newInMemoryDb(): CampusEatsDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    private fun buildRawZip(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    // ---------------------------------------------------------------------
    // 1. Zip-slip / path traversal / empty zip / duplicate entries
    // ---------------------------------------------------------------------

    @Test
    fun decodeAndImportArchive_blocksZipSlipAndConfinesRestoredPhotosToPhotoDir() = runTest {
        val photoDir = File(tempFolder.root, "safe-photos").apply { mkdirs() }
        val photoPort = DirectoryBackupPhotoStore(photoDir)
        val service = BackupService(database, clock, merchants, photoPort = photoPort)

        val evilOutsideTarget = File(tempFolder.root, "evil.jpg")
        assertThat(evilOutsideTarget.exists()).isFalse()

        val validJson = """
            {
              "schemaVersion": $BACKUP_SCHEMA_VERSION,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [{"id": "m-slip", "name": "边界测试店", "aliases": [], "supplyMode": "DELIVERY"}],
              "meals": [{
                "id": "meal-slip",
                "merchantId": "m-slip",
                "itemNames": ["拌面"],
                "photoEntries": ["../../evil.jpg", "../secret", "photos/../../win.jpg", "/etc/passwd"]
              }]
            }
        """.trimIndent()

        val zipBytes = buildRawZip(
            listOf(
                "backup.json" to validJson.toByteArray(StandardCharsets.UTF_8),
                "../../evil.jpg" to byteArrayOf(0x01, 0x02),
                "photos/../../win.jpg" to byteArrayOf(0x03, 0x04),
                "..\\..\\win2.jpg" to byteArrayOf(0x05, 0x06),
                "../secret" to byteArrayOf(0x07, 0x08),
                "/etc/passwd" to byteArrayOf(0x09, 0x0A),
            ),
        )

        val decoded = BackupArchiveCodec.decodeArchive(zipBytes, service::decode)
        assertThat(decoded.images.keys).doesNotContain("../../evil.jpg")
        assertThat(decoded.images.keys).doesNotContain("photos/../../win.jpg")
        assertThat(decoded.images.keys).doesNotContain("../secret")

        service.importFullArchive(zipBytes, FullImportMode.RESTORE, snapshotStore)

        assertThat(evilOutsideTarget.exists()).isFalse()
        assertThat(meals.allRecords().single().photoPaths).isEmpty()
        assertThat(photoDir.listFiles().orEmpty()).isEmpty()

        // Even if writeRestoredImage is invoked directly with traversal entry names, files stay inside photoDir.
        val directPaths = listOf(
            photoPort.writeRestoredImage("../../evil.jpg", byteArrayOf(1, 2)),
            photoPort.writeRestoredImage("C:\\Windows\\System32\\secret.png", byteArrayOf(3, 4)),
            photoPort.writeRestoredImage("../secret", byteArrayOf(5, 6)),
        )
        directPaths.forEach { rawPath ->
            val f = File(requireNotNull(rawPath))
            assertThat(f.isFile).isTrue()
            assertThat(f.parentFile!!.canonicalFile).isEqualTo(photoDir.canonicalFile)
        }
    }

    @Test
    fun decodeAndImportArchive_rejectsEmptyZipAndZipWithoutBackupJson() = runTest {
        merchants.createMerchant(
            MerchantDraft(id = "m-keep", name = "本地保留店", supplyMode = SupplyMode.DELIVERY, channels = emptyList()),
        )
        val service = BackupService(database, clock, merchants)

        val emptyZip = buildRawZip(emptyList())
        val noJsonZip = buildRawZip(
            listOf(
                "photos/meals/a_0.jpg" to byteArrayOf(0x11, 0x22),
                "nested/backup.json" to "{}".toByteArray(StandardCharsets.UTF_8),
            ),
        )

        assertThrows(IllegalArgumentException::class.java) {
            BackupArchiveCodec.decodeArchive(emptyZip, service::decode)
        }
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                service.importFullArchive(noJsonZip, FullImportMode.RESTORE, snapshotStore)
            }
        }
        // DB must remain untouched on failure.
        assertThat(merchants.observeMerchants().first().map { it.merchant.id }).containsExactly("m-keep")
    }

    private fun localEntriesPrefix(zipBytes: ByteArray): ByteArray {
        for (i in 0..(zipBytes.size - 4)) {
            if (zipBytes[i] == 0x50.toByte() &&
                zipBytes[i + 1] == 0x4B.toByte() &&
                zipBytes[i + 2] == 0x01.toByte() &&
                zipBytes[i + 3] == 0x02.toByte()
            ) {
                return zipBytes.copyOf(i)
            }
        }
        error("Central directory header not found")
    }

    @Test
    fun decodeAndImportArchive_handlesDuplicateEntryNamesWithoutCrashing() = runTest {
        val photoDir = File(tempFolder.root, "dup-entry-photos").apply { mkdirs() }
        val service = BackupService(database, clock, merchants, photoPort = DirectoryBackupPhotoStore(photoDir))

        val firstJson = """
            {"schemaVersion": $BACKUP_SCHEMA_VERSION, "mode": "FULL", "exportedAtEpochMillis": 1}
        """.trimIndent()
        val secondJson = """
            {
              "schemaVersion": $BACKUP_SCHEMA_VERSION,
              "mode": "FULL",
              "exportedAtEpochMillis": 2,
              "merchants": [{"id": "m-dup", "name": "重复条目店", "aliases": [], "supplyMode": "DELIVERY"}],
              "meals": [{"id": "meal-dup", "merchantId": "m-dup", "itemNames": ["粉"], "photoEntries": ["photos/meals/meal-dup_0.jpg", "photos/meals/meal-dup_0.jpg"]}]
            }
        """.trimIndent()

        val zip1 = buildRawZip(
            listOf(
                "backup.json" to firstJson.toByteArray(StandardCharsets.UTF_8),
                "photos/meals/meal-dup_0.jpg" to byteArrayOf(0x01),
            ),
        )
        val zip2 = buildRawZip(
            listOf(
                "backup.json" to secondJson.toByteArray(StandardCharsets.UTF_8),
                "photos/meals/meal-dup_0.jpg" to byteArrayOf(0x02, 0x03),
            ),
        )
        val zipWithDuplicates = localEntriesPrefix(zip1) + zip2

        service.importFullArchive(zipWithDuplicates, FullImportMode.RESTORE, snapshotStore)
        val restored = meals.allRecords().single()
        assertThat(restored.photoPaths).hasSize(2)
        restored.photoPaths.forEach { path ->
            assertThat(File(path).readBytes()).isEqualTo(byteArrayOf(0x02, 0x03))
        }
    }

    // ---------------------------------------------------------------------
    // 2. Untrusted local path injection across RESTORE / template / zip
    // ---------------------------------------------------------------------

    @Test
    fun externalImports_stripUntrustedLocalPathsInZipRestoreFullRestoreAndTemplate() = runTest {
        val photoDir = File(tempFolder.root, "untrusted-photos").apply { mkdirs() }
        val service = BackupService(database, clock, merchants, photoPort = DirectoryBackupPhotoStore(photoDir))

        val maliciousJson = """
            {
              "schemaVersion": $BACKUP_SCHEMA_VERSION,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [{"id": "m-evil", "name": "注入测试店", "aliases": [], "supplyMode": "ONLINE_BAKERY"}],
              "meals": [{
                "id": "meal-evil",
                "merchantId": "m-evil",
                "itemNames": ["面包"],
                "localPhotoPaths": ["/data/data/com.campuseats/files/meal_photos/secret.jpg"]
              }],
              "groupBuyActivities": [{
                "id": "act-evil",
                "merchantId": "m-evil",
                "activityMode": "ONLINE_GROUP_BUY",
                "summary": "团",
                "isClosed": false,
                "disposition": "PENDING",
                "createdAtEpochMillis": 1,
                "updatedAtEpochMillis": 1
              }],
              "groupBuyOrders": [{
                "id": "ord-evil",
                "activityId": "act-evil",
                "items": [{"name": "面包", "quantity": 1, "unitPriceCents": 1200}],
                "localOrderImagePaths": ["/data/data/com.campuseats/files/meal_photos/order_secret.jpg"],
                "createdAtEpochMillis": 1,
                "updatedAtEpochMillis": 1
              }]
            }
        """.trimIndent()

        // 2a. External .zip with RESTORE mode
        val maliciousZip = BackupArchiveCodec.encodeArchive(maliciousJson, emptyMap())
        service.importFullArchive(maliciousZip, FullImportMode.RESTORE, snapshotStore)
        assertThat(meals.allRecords().single().photoPaths).isEmpty()
        assertThat(orders.getAllOrders().single().orderImagePaths).isEmpty()

        // 2b. External pure JSON BackupFile with importFull(RESTORE)
        val decoded = service.decode(maliciousJson)
        service.importFull(decoded, FullImportMode.RESTORE, snapshotStore)
        assertThat(meals.allRecords().single().photoPaths).isEmpty()
        assertThat(orders.getAllOrders().single().orderImagePaths).isEmpty()

        // 2c. External template import with crafted local paths
        service.importTemplate(decoded.copy(mode = BackupMode.TEMPLATE))
        assertThat(meals.allRecords().single().photoPaths).isEmpty()
    }

    // ---------------------------------------------------------------------
    // 3. Export purity, unreadable/missing paths, duplicate photo paths
    // ---------------------------------------------------------------------

    @Test
    fun exportFull_omitsBothMealPhotoPathsAndOrderImagePaths() = runTest {
        val photoDir = File(tempFolder.root, "purity-photos").apply { mkdirs() }
        val mealFile = File(photoDir, "meal.jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        val orderFile = File(photoDir, "order.png").apply { writeBytes(byteArrayOf(3, 4)) }

        val m = merchants.createMerchant(
            MerchantDraft(id = "m-pure", name = "纯文本导出店", supplyMode = SupplyMode.ONLINE_BAKERY, channels = emptyList()),
        ).merchant
        meals.upsert(
            MealRecordDraft(merchantId = m.id, itemNames = listOf("吐司"), photoPaths = listOf(mealFile.absolutePath)),
        )
        val act = groupBuys.upsert(
            GroupBuyActivityDraft(merchantId = m.id, activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY, summary = "团"),
        )
        orders.upsert(
            GroupBuyOrderDraft(
                activityId = act.id,
                items = listOf(GroupBuyOrderItem("吐司", 1, 1500)),
                orderImagePaths = listOf(orderFile.absolutePath),
            ),
        )

        val service = BackupService(database, clock, merchants, photoPort = DirectoryBackupPhotoStore(photoDir))
        val encoded = service.encode(service.exportFull())

        listOf(
            "photoPaths",
            "orderImagePaths",
            "localPhotoPaths",
            "localOrderImagePaths",
            "photoEntries",
            "orderImageEntries",
            ".jpg",
            ".png",
            mealFile.name,
            orderFile.name,
        ).forEach { forbidden ->
            assertThat(encoded).doesNotContain(forbidden)
        }
    }

    @Test
    fun exportFullArchive_skipsDirectoryOrBlankPathsAndPacksSharedPhotoAcrossMultipleRecords() = runTest {
        val photoDir = File(tempFolder.root, "shared-photos").apply { mkdirs() }
        val subDir = File(photoDir, "not_a_file.jpg").apply { mkdirs() }
        val sharedBytes = byteArrayOf(0x4A, 0x4B, 0x4C)
        val sharedFile = File(photoDir, "shared.jpg").apply { writeBytes(sharedBytes) }
        val missingFile = File(photoDir, "missing.jpg")

        val m = merchants.createMerchant(
            MerchantDraft(id = "m-shared-img", name = "共享图片店", supplyMode = SupplyMode.ONLINE_BAKERY, channels = emptyList()),
        ).merchant
        val meal1 = meals.upsert(
            MealRecordDraft(
                merchantId = m.id,
                itemNames = listOf("一"),
                photoPaths = listOf("", subDir.absolutePath, missingFile.absolutePath, sharedFile.absolutePath),
            ),
        )
        val meal2 = meals.upsert(
            MealRecordDraft(
                merchantId = m.id,
                itemNames = listOf("二"),
                photoPaths = listOf(sharedFile.absolutePath, sharedFile.absolutePath),
            ),
        )
        val act = groupBuys.upsert(
            GroupBuyActivityDraft(merchantId = m.id, activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY, summary = "共享团"),
        )
        orders.upsert(
            GroupBuyOrderDraft(
                activityId = act.id,
                items = listOf(GroupBuyOrderItem("三", 1, 1000)),
                orderImagePaths = listOf(sharedFile.absolutePath),
            ),
        )

        val service = BackupService(database, clock, merchants, photoPort = DirectoryBackupPhotoStore(photoDir))
        val exported = service.exportFullArchive()
        assertThat(exported.summary.images).isEqualTo(4)

        val targetDb = newInMemoryDb()
        val targetPhotoDir = File(tempFolder.root, "shared-target-photos").apply { mkdirs() }
        val targetService = BackupService(
            targetDb,
            clock,
            MerchantRepository(targetDb, clock),
            photoPort = DirectoryBackupPhotoStore(targetPhotoDir),
        )
        targetService.importFullArchive(exported.bytes, FullImportMode.RESTORE, snapshotStore)

        val restoredMeals = MealRecordRepository(targetDb, clock).allRecords().associateBy { it.id }
        assertThat(restoredMeals[meal1.id]!!.photoPaths).hasSize(1)
        assertThat(restoredMeals[meal2.id]!!.photoPaths).hasSize(2)
        assertThat(File(restoredMeals[meal1.id]!!.photoPaths.single()).readBytes()).isEqualTo(sharedBytes)
        val restoredOrder = GroupBuyOrderRepository(targetDb, clock).getAllOrders().single()
        assertThat(restoredOrder.orderImagePaths).hasSize(1)
        assertThat(File(restoredOrder.orderImagePaths.single()).readBytes()).isEqualTo(sharedBytes)
        targetDb.close()
    }

    // ---------------------------------------------------------------------
    // 4. MERGE cross-ID preservation & multi-hop RESTORE + restoreSnapshot
    // ---------------------------------------------------------------------

    @Test
    fun mergeFullArchive_crossIdMerchantMatchPreservesDefaultsTombstonesAndLocalPhotos() = runTest {
        val localPhotoDir = File(tempFolder.root, "merge-cross-photos").apply { mkdirs() }
        val localBytes = byteArrayOf(0x01, 0x05)
        val localPhoto = File(localPhotoDir, "local.jpg").apply { writeBytes(localBytes) }

        pickupPoints.upsert(PickupPointDraft(id = "pp-local", name = "本地南门"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-remote", name = "远端北门"))
        val localMerchant = merchants.createMerchant(
            MerchantDraft(
                id = "m-local",
                name = "同校面包坊",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WECHAT_GROUP,
                        label = "群A",
                        rawTarget = "group://a",
                        isPreferred = true,
                    ),
                ),
            ),
        ).merchant
        merchants.replaceDefaultPickupPointIds(localMerchant.id, listOf("pp-local"))

        val rulesRepo = MerchantSuspectedRuleRepository(database, clock)
        rulesRepo.mergeCandidates(localMerchant.id, listOf(SuspectedRuleCandidate(SuspectedRuleCategory.WEEKDAY, "周三出摊")))
        rulesRepo.ignore(localMerchant.id, rulesRepo.listActive(localMerchant.id).single().id)

        val existingMeal = meals.upsert(
            MealRecordDraft(merchantId = localMerchant.id, itemNames = listOf("吐司"), photoPaths = listOf(localPhoto.absolutePath)),
        )

        val incomingJson = BackupService(database, clock, merchants).encode(
            BackupFile(
                schemaVersion = BACKUP_SCHEMA_VERSION,
                mode = BackupMode.FULL,
                exportedAtEpochMillis = clock.nowEpochMillis(),
                pickupPoints = listOf(
                    PickupPointDto(
                        id = "pp-remote",
                        name = "远端北门",
                        aliases = emptyList(),
                        sortOrder = 1,
                        createdAtEpochMillis = 1,
                        updatedAtEpochMillis = 1,
                    ),
                ),
                merchants = listOf(
                    MerchantDto(
                        id = "m-remote-different-id",
                        name = "同校面包坊",
                        aliases = emptyList(),
                        supplyMode = SupplyMode.CAMPUS_GROUP_MEAL.code,
                        defaultPickupPointIds = listOf("pp-remote"),
                    ),
                ),
                channels = listOf(
                    ChannelDto(
                        id = "ch-remote",
                        merchantId = "m-remote-different-id",
                        platform = ChannelPlatform.WECHAT_GROUP.name,
                        label = "群A",
                        rawTarget = "group://a",
                        isPreferred = true,
                    ),
                ),
                merchantSuspectedRules = listOf(
                    MerchantSuspectedRuleDto(
                        id = "rule-remote",
                        merchantId = "m-remote-different-id",
                        category = SuspectedRuleCategory.WEEKDAY.code,
                        text = "周三出摊",
                        status = "ACTIVE",
                        createdAtEpochMillis = 1,
                        updatedAtEpochMillis = 1,
                    ),
                ),
                meals = listOf(
                    MealDto(
                        id = existingMeal.id,
                        merchantId = "m-remote-different-id",
                        itemNames = listOf("外部覆写"),
                        photoEntries = listOf("photos/meals/${existingMeal.id}_0.jpg"),
                    ),
                    MealDto(
                        id = "meal-new-remote",
                        merchantId = "m-remote-different-id",
                        itemNames = listOf("新餐"),
                        photoEntries = listOf("photos/meals/meal-new-remote_0.jpg"),
                    ),
                ),
            ),
        )
        val zipBytes = BackupArchiveCodec.encodeArchive(
            incomingJson,
            mapOf(
                "photos/meals/${existingMeal.id}_0.jpg" to byteArrayOf(0x7F),
                "photos/meals/meal-new-remote_0.jpg" to byteArrayOf(0x66, 0x77),
            ),
        )

        val service = BackupService(database, clock, merchants, photoPort = DirectoryBackupPhotoStore(localPhotoDir))
        service.importFullArchive(zipBytes, FullImportMode.MERGE, snapshotStore)

        assertThat(merchants.getMerchant("m-local")!!.merchant.defaultPickupPointIds).containsExactly("pp-local")
        val allRules = rulesRepo.listAll("m-local")
        assertThat(allRules).hasSize(1)
        assertThat(allRules.single().status.name).isEqualTo("IGNORED")
        val allMeals = meals.allRecords().associateBy { it.id }
        assertThat(allMeals[existingMeal.id]!!.photoPaths).containsExactly(localPhoto.absolutePath)
        assertThat(localPhoto.readBytes()).isEqualTo(localBytes)
        assertThat(File(allMeals["meal-new-remote"]!!.photoPaths.single()).readBytes())
            .isEqualTo(byteArrayOf(0x66, 0x77))
    }

    @Test
    fun multipleRestoresAndRollbacks_preserveOldDiskPhotosAcrossSequentialRollbacks() = runTest {
        val localPhotoDir = File(tempFolder.root, "multi-restore-photos").apply { mkdirs() }
        val localService = BackupService(database, clock, merchants, photoPort = DirectoryBackupPhotoStore(localPhotoDir))

        suspend fun buildZipForState(idSuffix: String, photoBytes: ByteArray): Pair<String, ByteArray> {
            val tmpDb = newInMemoryDb()
            val tmpDir = File(tempFolder.root, "tmp-state-$idSuffix").apply { mkdirs() }
            val tmpMerchants = MerchantRepository(tmpDb, clock)
            val tmpMeals = MealRecordRepository(tmpDb, clock)
            val tmpFile = File(tmpDir, "photo_$idSuffix.jpg").apply { writeBytes(photoBytes) }
            tmpMerchants.createMerchant(
                MerchantDraft(id = "m-$idSuffix", name = "店-$idSuffix", supplyMode = SupplyMode.DELIVERY, channels = emptyList()),
            )
            val createdMeal = tmpMeals.upsert(
                MealRecordDraft(merchantId = "m-$idSuffix", itemNames = listOf("菜-$idSuffix"), photoPaths = listOf(tmpFile.absolutePath)),
            )
            val bytes = BackupService(tmpDb, clock, tmpMerchants, photoPort = DirectoryBackupPhotoStore(tmpDir))
                .exportFullArchive().bytes
            tmpDb.close()
            return createdMeal.id to bytes
        }

        // State 1
        val state1Photo = File(localPhotoDir, "s1.jpg").apply { writeBytes(byteArrayOf(0x10, 0x11)) }
        merchants.createMerchant(
            MerchantDraft(id = "m-s1", name = "店-s1", supplyMode = SupplyMode.DELIVERY, channels = emptyList()),
        )
        val meal1 = meals.upsert(
            MealRecordDraft(merchantId = "m-s1", itemNames = listOf("菜-s1"), photoPaths = listOf(state1Photo.absolutePath)),
        )

        val (meal2Id, zip2) = buildZipForState("s2", byteArrayOf(0x20, 0x21))
        val (meal3Id, zip3) = buildZipForState("s3", byteArrayOf(0x30, 0x31))

        clock.advanceByMillis(1_000L)
        val snap1 = requireNotNull(localService.importFullArchive(zip2, FullImportMode.RESTORE, snapshotStore).snapshotName)
        assertThat(meals.allRecords().single().id).isEqualTo(meal2Id)

        clock.advanceByMillis(1_000L)
        val snap2 = requireNotNull(localService.importFullArchive(zip3, FullImportMode.RESTORE, snapshotStore).snapshotName)
        assertThat(meals.allRecords().single().id).isEqualTo(meal3Id)

        // Rollback 1: back to State 2
        clock.advanceByMillis(1_000L)
        localService.restoreSnapshot(snap2, snapshotStore)
        val restored2 = meals.allRecords().single()
        assertThat(restored2.id).isEqualTo(meal2Id)
        assertThat(File(restored2.photoPaths.single()).readBytes()).isEqualTo(byteArrayOf(0x20, 0x21))

        // Rollback 2: back to State 1
        clock.advanceByMillis(1_000L)
        localService.restoreSnapshot(snap1, snapshotStore)
        val restored1 = meals.allRecords().single()
        assertThat(restored1.id).isEqualTo(meal1.id)
        assertThat(restored1.photoPaths).containsExactly(state1Photo.absolutePath)
        assertThat(state1Photo.readBytes()).isEqualTo(byteArrayOf(0x10, 0x11))
    }

    // ---------------------------------------------------------------------
    // 5. Template privacy stripping
    // ---------------------------------------------------------------------

    @Test
    fun exportTemplate_stripsPhotosRulesDefaultsNotesMealsActivitiesAndOrders() = runTest {
        val photoDir = File(tempFolder.root, "template-privacy-photos").apply { mkdirs() }
        val mealPhoto = File(photoDir, "private_meal.jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        val orderPhoto = File(photoDir, "private_order.png").apply { writeBytes(byteArrayOf(3, 4)) }

        pickupPoints.upsert(PickupPointDraft(id = "pp-private", name = "三饭私密点"))
        val m = merchants.createMerchant(
            MerchantDraft(
                id = "m-priv",
                name = "共享模版店",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                stance = MerchantStance.AVOID,
                noteUrl = "https://private.example/note",
                notes = "私人商家备注内容",
                ruleNote = "锁定发团规律",
                bookingWindowRules = listOf(
                    BookingWindowRule(id = "r1", slot = CampusMealSlot.LUNCH, pickupMinuteOfDay = 720),
                ),
                channels = listOf(
                    ChannelEntryDraft(platform = ChannelPlatform.WECHAT_GROUP, label = "群", rawTarget = "wx://g", isPreferred = true),
                ),
            ),
        ).merchant
        merchants.replaceDefaultPickupPointIds(m.id, listOf("pp-private"))
        merchants.setArchived(m.id, archived = true)

        val rules = MerchantSuspectedRuleRepository(database, clock)
        rules.mergeCandidates(m.id, listOf(SuspectedRuleCandidate(SuspectedRuleCategory.WEEKDAY, "周二截单")))
        rules.ignore(m.id, rules.listActive(m.id).single().id)

        WatchSourceRepository(database, clock).save(
            merchantId = m.id,
            sourceName = "私人微信群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = listOf("pp-private"),
        )
        meals.upsert(
            MealRecordDraft(
                merchantId = m.id,
                itemNames = listOf("私人餐"),
                reviewNote = "私人评价",
                photoPaths = listOf(mealPhoto.absolutePath),
            ),
        )
        val act = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = m.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                summary = "私人开团活动",
                actualPickupPointId = "pp-private",
                pickupNote = "私人取餐速记",
            ),
        )
        orders.upsert(
            GroupBuyOrderDraft(
                activityId = act.id,
                items = listOf(GroupBuyOrderItem("私人商品", 1, 1900)),
                notes = "私人订单备注",
                orderImagePaths = listOf(orderPhoto.absolutePath),
            ),
        )
        PantryRepository(database, clock).upsert(
            PantryItemDraft(merchantId = m.id, itemName = "私人囤货", quantity = 2, unit = "袋", storageType = PantryStorageType.FREEZER),
        )

        val service = BackupService(database, clock, merchants, photoPort = DirectoryBackupPhotoStore(photoDir))
        val template = service.exportTemplate()
        val encoded = service.encode(template)

        assertThat(template.meals).isEmpty()
        assertThat(template.groupBuyActivities).isEmpty()
        assertThat(template.groupBuyOrders).isEmpty()
        assertThat(template.merchantSuspectedRules).isEmpty()
        assertThat(template.pickupPoints).isEmpty()
        assertThat(template.watchSources).isEmpty()
        assertThat(template.pantryItems).isEmpty()
        assertThat(template.merchants.single().defaultPickupPointIds).isEmpty()
        assertThat(template.merchants.single().notes).isNull()
        assertThat(template.merchants.single().ruleNote).isNull()

        listOf(
            "photoEntries",
            "orderImageEntries",
            "localPhotoPaths",
            "localOrderImagePaths",
            "photoPaths",
            "orderImagePaths",
            "merchantSuspectedRules",
            "defaultPickupPointIds",
            "\"notes\"",
            "\"meals\"",
            "\"groupBuyActivities\"",
            "\"groupBuyOrders\"",
            ".jpg",
            ".png",
            "私人商家备注内容",
            "锁定发团规律",
            "周二截单",
            "私人微信群",
            "私人评价",
            "私人开团活动",
            "私人取餐速记",
            "私人订单备注",
            "私人囤货",
            "pp-private",
        ).forEach { stripped ->
            assertThat(encoded).doesNotContain(stripped)
        }
    }
}
