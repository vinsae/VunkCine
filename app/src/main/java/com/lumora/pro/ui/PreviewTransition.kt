package com.lumora.pro.ui

import android.graphics.Bitmap
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.lumora.pro.ui.theme.Lumora
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Holds the last preview frame on screen while the camera is being rebound. */
@Stable
class PreviewTransition {
    var frame by mutableStateOf<Bitmap?>(null)
        private set
    var covering by mutableStateOf(false)
        private set

    /** Call before rebinding. A cover that is already up keeps its frame. */
    fun cover(previewView: PreviewView) {
        if (covering) return
        val current = previewView.bitmap ?: return // Nothing on screen yet.
        frame = current
        covering = true
    }

    /** Call after rebinding; lifts the cover once new frames are showing. */
    suspend fun reveal(previewView: PreviewView) {
        if (!covering) return
        // The stream state still reads "streaming" for a moment after unbinding.
        delay(SETTLE_MS)
        withTimeoutOrNull(TIMEOUT_MS) {
            while (previewView.previewStreamState.value != PreviewView.StreamState.STREAMING) delay(POLL_MS)
        }
        covering = false
    }

    private companion object {
        const val SETTLE_MS = 200L
        const val POLL_MS = 30L
        const val TIMEOUT_MS = 2_500L
    }
}

@Composable
fun rememberPreviewTransition() = remember { PreviewTransition() }

/** The frozen frame, blurred on Android 12+, fading out to the live preview. */
@Composable
fun TransitionCover(transition: PreviewTransition, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = transition.covering,
        modifier = modifier,
        enter = EnterTransition.None,
        exit = fadeOut(tween(350)),
    ) {
        Box(Modifier.fillMaxSize().background(Lumora.Background)) {
            transition.frame?.let {
                Image(
                    it.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().blur(18.dp),
                )
            }
        }
    }
}
