package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.capture.LocalMealPhotoFileStore
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MealPhotoCleanupRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var repository: MealRecordRepository
    private lateinit var merchant: MerchantProfile
    private lateinit var photoDir: File

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        photoDir = File(context.filesDir, "test_meal_photos").apply { mkdirs() }
        val filePort = LocalMealPhotoFileStore(photoDir)
        repository = MealRecordRepository(database, clock, filePort)
        merchant = kotlinx.coroutines.runBlocking { createMerchant("甜品商家A") }
    }

    @After
    fun tearDown() {
        database.close()
        photoDir.deleteRecursively()
    }

    private suspend fun createMerchant(name: String): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = SupplyMode.DELIVERY,
            stance = MerchantStance.TO_EXPLORE,
            channels = emptyList(),
        )
    )

    private fun writePhoto(name: String): File =
        File(photoDir, name).apply { writeText("bytes-$name") }

    @Test
    fun deleteRecord_removesItsOwnPhotoButKeepsSharedPhotoReferencedElsewhere() = runTest {
        val own = writePhoto("own.jpg").absolutePath
        val shared = writePhoto("shared.jpg").absolutePath
        val other = writePhoto("other.jpg").absolutePath

        val first = repository.upsert(
            MealRecordDraft(merchantId = merchant.merchant.id, itemNames = listOf("套餐"), photoPaths = listOf(own, shared))
        )
        repository.upsert(
            MealRecordDraft(merchantId = merchant.merchant.id, itemNames = listOf("套餐二"), photoPaths = listOf(shared, other))
        )

        repository.delete(first.id)

        assertThat(File(own).exists()).isFalse()
        // 仍被另一条记录引用，不能误删
        assertThat(File(shared).exists()).isTrue()
        assertThat(File(other).exists()).isTrue()
        assertThat(repository.observeRecords(merchant.merchant.id).first()).hasSize(1)
    }

    @Test
    fun upsert_removingPhoto_deletesOnlyUnreferencedFile() = runTest {
        val dropped = writePhoto("dropped.jpg").absolutePath
        val kept = writePhoto("kept.jpg").absolutePath

        val record = repository.upsert(
            MealRecordDraft(merchantId = merchant.merchant.id, itemNames = listOf("套餐"), photoPaths = listOf(dropped, kept))
        )

        repository.upsert(
            MealRecordDraft(
                id = record.id,
                merchantId = merchant.merchant.id,
                itemNames = listOf("套餐"),
                photoPaths = listOf(kept),
            )
        )

        assertThat(File(dropped).exists()).isFalse()
        assertThat(File(kept).exists()).isTrue()
    }

    @Test
    fun deleteRecord_doesNotTouchFilesOutsidePrivatePhotoDir() = runTest {
        val outside = File(photoDir.parentFile, "escape.jpg").apply { writeText("x") }
        val record = repository.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                itemNames = listOf("套餐"),
                photoPaths = listOf(outside.absolutePath),
            )
        )

        repository.delete(record.id)

        assertThat(outside.exists()).isTrue()
    }
}
