package com.campuseats.testutil

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.db.CampusEatsDatabase
import kotlinx.coroutines.CoroutineScope
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File

/**
 * Shared test builders and Windows-safe storage factories.
 * Prefer reusing these helpers over duplicating `profile()` / DataStore setup in test classes.
 */
object TestFixtures {
    const val DEFAULT_NOW_EPOCH_MILLIS: Long = 1_760_000_000_000L

    fun merchantProfile(
        id: String = "m-1",
        name: String = "测试商家",
        aliases: List<String> = emptyList(),
        supplyMode: SupplyMode = SupplyMode.DELIVERY,
        stance: MerchantStance = MerchantStance.TO_EXPLORE,
        noteUrl: String? = null,
        isArchived: Boolean = false,
        deletedAtEpochMillis: Long? = null,
        platform: ChannelPlatform = ChannelPlatform.MEITUAN,
        channelLabel: String = platform.displayName,
        rawTarget: String = "campus-eats://merchant/$id",
        channels: List<ChannelEntry>? = null,
        groups: List<CustomGroup> = emptyList(),
        now: Long = DEFAULT_NOW_EPOCH_MILLIS,
    ): MerchantProfile = MerchantProfile(
        merchant = Merchant(
            id = id,
            name = name,
            aliases = aliases,
            supplyMode = supplyMode,
            stance = stance,
            noteUrl = noteUrl,
            isArchived = isArchived,
            deletedAtEpochMillis = deletedAtEpochMillis,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        ),
        channels = channels ?: listOf(
            ChannelEntry(
                id = "c-$id",
                merchantId = id,
                platform = platform,
                label = channelLabel,
                rawTarget = rawTarget,
                isPreferred = true,
                createdAtEpochMillis = now,
            ),
        ),
        groups = groups,
    )

    fun mealRecord(
        id: String = "r-1",
        merchantId: String? = "m-1",
        channelEntryId: String? = merchantId?.let { "c-$it" },
        eatenAtEpochMillis: Long? = DEFAULT_NOW_EPOCH_MILLIS,
        mealSlot: MealSlot? = null,
        itemNames: List<String> = listOf("招牌套餐"),
        paidPriceCents: Long? = 1850L,
        couponNote: String? = null,
        sentiment: MealSentiment? = MealSentiment.GOOD,
        reviewNote: String? = null,
        photoPaths: List<String> = emptyList(),
        excludeFromTasteProfile: Boolean = false,
        merchantNameSnapshot: String? = null,
        now: Long = DEFAULT_NOW_EPOCH_MILLIS,
    ): MealRecord = MealRecord(
        id = id,
        merchantId = merchantId,
        channelEntryId = channelEntryId,
        eatenAtEpochMillis = eatenAtEpochMillis,
        mealSlot = mealSlot,
        itemNames = itemNames,
        paidPriceCents = paidPriceCents,
        couponNote = couponNote,
        sentiment = sentiment,
        reviewNote = reviewNote,
        photoPaths = photoPaths,
        excludeFromTasteProfile = excludeFromTasteProfile,
        merchantNameSnapshot = merchantNameSnapshot,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    fun newInMemoryDb(context: Context): CampusEatsDatabase =
        Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    /**
     * Windows-safe DataStore factory using OkioStorage (avoids FileStorage atomic rename IOException).
     */
    fun newTestDataStore(
        directory: File,
        scope: CoroutineScope,
        fileName: String = "campus_eats.preferences_pb",
    ): DataStore<Preferences> = DataStoreFactory.create(
        storage = OkioStorage(
            fileSystem = FileSystem.SYSTEM,
            serializer = PreferencesSerializer,
            producePath = { File(directory, fileName).toOkioPath() },
        ),
        scope = scope,
    )
}
