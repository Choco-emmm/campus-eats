package com.campuseats.core

import android.content.Context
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
) {
    val merchantRepository: MerchantRepository by lazy {
        MerchantRepository(database, clock)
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
            )
        }
    }
}
