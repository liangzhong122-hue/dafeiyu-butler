package com.picospace.cleaner

import android.content.res.Configuration
import android.os.Bundle
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

class SpatialMainActivity : SpatialLaunchActivity() {
    private var panel: CleanerPanel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        panel = CleanerPanel(this)
    }

    override fun onResume() {
        super.onResume()
        panel?.onHostResume()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        panel?.rebuildForHost()
    }

    override fun onDestroy() {
        panel?.dispose()
        panel = null
        super.onDestroy()
    }
}
