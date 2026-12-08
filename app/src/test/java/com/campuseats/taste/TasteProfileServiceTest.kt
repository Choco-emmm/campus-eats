package com.campuseats.taste

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TasteProfileRepository
import com.campuseats.storage.UserLockedProfile
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.FakeSecretStore
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TasteProfileServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var secretStore: FakeSecretStore
    private lateinit var l2Client: FakeL2ParserClient
    private lateinit var prefsScope: CoroutineScope
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var profileRepository: TasteProfileRepository
    private lateinit var mealRecords: MealRecordRepository
    private lateinit var merchants: MerchantRepository
    private lateinit var service: TasteProfileService

    private val now = 1_760_000_000_000L
    private val minute = 60_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(now)
        secretStore = FakeSecretStore()
        l2Client = FakeL2ParserClient()
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("taste_prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "prefs.pb").toOkioPath() },
            ),
            scope = prefsScope,
        )
        preferences = UserPreferencesRepository(dataStore)
        profileRepository = TasteProfileRepository(database, clock)
        mealRecords = MealRecordRepository(database, clock)
        merchants = MerchantRepository(database, clock)
        service = TasteProfileService(
            profileRepository = profileRepository,
            mealRecordRepository = mealRecords,
            merchantRepository = merchants,
            preferences = preferences,
            secretStore = secretStore,
            l2Client = l2Client,
            clock = clock,
        )
    }

    @After
    fun tearDown() {
        prefsScope.cancel()
        database.close()
    }

    private suspend fun seedRecords(count: Int, exclude: Boolean = false) {
        val merchant = merchants.createQuickMerchant("家常小馆", SupplyMode.DELIVERY)
        repeat(count) { i ->
            mealRecords.upsert(
                MealRecordDraft(
                    merchantId = merchant.merchant.id,
                    mealSlot = MealSlot.LUNCH,
                    itemNames = listOf("米饭"),
                    paidPriceCents = 1500L,
                    sentiment = MealSentiment.GOOD,
                    eatenAtEpochMillis = now - i * minute,
                    excludeFromTasteProfile = exclude,
                ),
            )
        }
    }

    private suspend fun configure() {
        preferences.updateL2Config(baseUrl = "https://api.example.com/v1", modelName = "demo-model")
        secretStore.write("sk-test-key")
    }

    @Test
    fun coldStart_skipsDistillWithoutClientCall() = runTest {
        seedRecords(5)
        configure()

        val outcome = service.distill()

        assertThat(outcome).isEqualTo(DistillOutcome.SkippedColdStart)
        assertThat(l2Client.callCount).isEqualTo(0)
    }

    @Test
    fun notConfigured_doesNotCallClient() = runTest {
        seedRecords(10)

        val outcome = service.distill()

        assertThat(outcome).isEqualTo(DistillOutcome.NotConfigured)
        assertThat(l2Client.callCount).isEqualTo(0)
    }

    @Test
    fun success_mergesCandidateAndUpdatesWatermark() = runTest {
        seedRecords(10)
        configure()
        profileRepository.updateUserLocked(UserLockedProfile(hardTaboos = listOf("香菜")))
        l2Client.response = Result.success(
            """
            ```json
            {"inferredLikes":[{"tag":"清淡","evidenceCount":2}],"summary":"偏好清淡家常"}
            ```
            """.trimIndent(),
        )

        val outcome = service.distill()

        assertThat(outcome).isEqualTo(DistillOutcome.Success)
        val profile = profileRepository.profile()
        assertThat(profile.aiInferred.inferredLikes.map { it.tag }).containsExactly("清淡")
        assertThat(profile.aiInferred.distilledRecordCount).isEqualTo(10)
        assertThat(profile.aiInferred.lastDistilledAtEpochMillis).isNotNull()
        assertThat(profile.userLocked.hardTaboos).containsExactly("香菜")

        val sent = l2Client.calls.single()
        assertThat(sent.systemPrompt).isNotNull()
        assertThat(sent.text).contains("家常小馆")
        assertThat(sent.text).contains("香菜")
    }

    @Test
    fun clientFailure_keepsExistingProfile() = runTest {
        seedRecords(10)
        configure()
        profileRepository.replaceAiInferred(
            com.campuseats.storage.AiInferredProfile(summary = "旧画像"),
        )
        l2Client.response = Result.failure(IllegalStateException("网关 500"))

        val outcome = service.distill()

        assertThat(outcome).isInstanceOf(DistillOutcome.Failed::class.java)
        assertThat(profileRepository.profile().aiInferred.summary).isEqualTo("旧画像")
    }

    @Test
    fun unparseableResponse_keepsExistingProfile() = runTest {
        seedRecords(10)
        configure()
        profileRepository.replaceAiInferred(
            com.campuseats.storage.AiInferredProfile(summary = "旧画像"),
        )
        l2Client.response = Result.success("抱歉，我无法分析这段内容")

        val outcome = service.distill()

        assertThat(outcome).isInstanceOf(DistillOutcome.Failed::class.java)
        assertThat(profileRepository.profile().aiInferred.summary).isEqualTo("旧画像")
    }

    @Test
    fun suppressedTag_isNotResurrectedByCandidate() = runTest {
        seedRecords(10)
        configure()
        profileRepository.dismissAiTag("油腻")
        l2Client.response = Result.success(
            """{"softDislikes":[{"tag":"油腻","evidenceCount":3}],"summary":"无"}""",
        )

        service.distill()

        val profile = profileRepository.profile()
        assertThat(profile.aiInferred.softDislikes.map { it.tag }).doesNotContain("油腻")
        assertThat(profile.suppressedTags).contains("油腻")
    }
}
