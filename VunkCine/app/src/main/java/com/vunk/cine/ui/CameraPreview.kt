package com.vunk.cine.ui

import android.util.Size
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/** 16:9 SurfaceView that hands its surface to the render pipeline. */
@Composable
fun CameraPreview(size: Size, onSurface: (android.view.Surface?) -> Unit, modifier: Modifier = Modifier) {
    val callback = remember {
        object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
                onSurface(holder.surface)

            override fun surfaceDestroyed(holder: SurfaceHolder) = onSurface(null)
        }
    }
    AndroidView(
        modifier = modifier.aspectRatio(16f / 9f),
        factory = { context -> SurfaceView(context).apply { holder.addCallback(callback) } },
        update = { it.holder.setFixedSize(size.width, size.height) },
    )
}
