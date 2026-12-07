package com.atian.modelshelf

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.VolumeAlignment
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.foundation.dsl.WorldScale
import com.pico.spatial.ui.foundation.dsl.launch
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.resize.CaptionBarType
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import com.pico.spatial.ui.platform.resize.VolumeBasePanelType
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import kotlinx.coroutines.flow.MutableStateFlow

internal class SharedModel(val uri: Uri, val placeOnOpen: Boolean)

internal val incomingModel = MutableStateFlow<SharedModel?>(null)

class LaunchActivity : SpatialLaunchActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receive(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent) {
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            else -> null
        }
        if (uri?.scheme == "content") {
            incomingModel.value = SharedModel(uri, placeOnOpen = intent.action == Intent.ACTION_VIEW)
        }
    }
}

class ShelfApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::shelfApp)
    }
}

private fun shelfApp(scope: SpatialAppScope) = with(scope) {
    DefaultWindowContainer {
        PicoTheme { ShelfStudio() }
    }
    WindowContainer(id = PLACED_MODEL_WINDOW, form = Form.Volumetric, properties = {
        defaultSize = WindowContainerSize(placedVolume.x, placedVolume.y, placedVolume.z, LengthUnit.Meters)
        resizeType = ContainerResizeType.ContentSize
        enableMaterialBackground = false
        volumeAlignment = VolumeAlignment.Gravity
        defaultVolumeBasePanelType = VolumeBasePanelType.None
        defaultCaptionBarType = CaptionBarType.AutomaticHide
        worldScale = WorldScale.Fixed
    }) {
        PicoTheme { PlacedModelWindow(bundle) }
    }
}
