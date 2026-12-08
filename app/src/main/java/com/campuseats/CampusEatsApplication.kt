package com.campuseats

import android.app.Application
import com.campuseats.core.AppContainer

class CampusEatsApplication : Application() {
    val container: AppContainer by lazy {
        AppContainer.createDefault(this)
    }
}
