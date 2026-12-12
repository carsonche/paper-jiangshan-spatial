package com.paperzhan.zjs.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.paperzhan.zjs.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
