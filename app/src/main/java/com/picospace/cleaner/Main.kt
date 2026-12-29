package com.picospace.cleaner

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope

fun mainApp(scope: SpatialAppScope) = with(scope) {
    DefaultWindowContainer {
        CleanerSpatialHost(Modifier.fillMaxSize().windowConstraints(minWidth = 880.dp, minHeight = 520.dp))
    }
}

@Composable
private fun CleanerSpatialHost(modifier: Modifier = Modifier) {
    val holder = remember { arrayOfNulls<CleanerPanel>(1) }
    AndroidView(
        modifier = modifier,
        factory = { context -> CleanerPanel(context.findActivity()).also { holder[0] = it } },
    )
    DisposableEffect(Unit) {
        onDispose {
            holder[0]?.dispose()
            holder[0] = null
        }
    }
}

private tailrec fun Context.findActivity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> error("PICO Spatial host activity unavailable")
}
