package com.campuseats.core

import android.content.Context
import com.campuseats.capture.AndroidMealPhotoPort
import com.campuseats.capture.MealPhotoPort
import com.campuseats.recommend.NoUrgentGroupMeals
import com.campuseats.recommend.RecommendationEngine
import com.campuseats.recommend.RecommendationService
import com.campuseats.recommend.UrgentGroupMealProvider
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase

/**
 * Manual dependency container for the single `:app` module.
 * All outer seams (Clock, ExternalLaunchPort) are injectable for deterministic testing.
 */
open class AppContainer(
    val clock: Clock,
    val database: CampusEatsDatabase,
    val preferencesRepository: UserPreferencesRepository,
    val externalLaunchPort: ExternalLaunchPort,
    val urgentGroupMealProvider: UrgentGroupMealProvider = NoUrgentGroupMeals,
    val mealPhotoPort: MealPhotoPort? = null,
) {
    val merchantRepository: MerchantRepository by lazy {
        MerchantRepository(database, clock)
    }

    val mealRecordRepository: MealRecordRepository by lazy {
        MealRecordRepository(database, clock)
    }

    val recommendationService: RecommendationService by lazy {
        RecommendationService(
            merchantRepository = merchantRepository,
            mealRecordRepository = mealRecordRepository,
            urgentProvider = urgentGroupMealProvider,
            clock = clock,
            engine = RecommendationEngine(),
        )
    }

    val channelLauncher: ChannelLauncher by lazy {
        ChannelLauncher(externalLaunchPort)
    }

    companion object {
        fun createDefault(context: Context): AppContainer {
            val appContext = context.applicationContext
            return AppContainer(
                clock = SystemClock(),
                database = CampusEatsDatabase.create(appContext),
                preferencesRepository = UserPreferencesRepository.create(appContext),
                externalLaunchPort = AndroidExternalLaunchPort(appContext),
                mealPhotoPort = AndroidMealPhotoPort(appContext),
            )
        }
    }
}
