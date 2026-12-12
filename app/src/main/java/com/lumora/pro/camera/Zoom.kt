package com.lumora.pro.camera

/** Another rear camera the phone exposes. [factor] is its field of view relative to the main one. */
data class AuxLens(val cameraId: String, val factor: Float)

/**
 * One zoom button.
 * @param factor what the button shows, relative to the main camera
 * @param zoom zoom ratio to set on the camera
 * @param cameraId null for the main camera
 */
data class ZoomChoice(val factor: Float, val zoom: Float, val cameraId: String?)

private val STEPS = listOf(1f, 2f, 5f, 10f)

/** @param minZoom and [maxZoom] are the range of the camera that is bound now. */
fun zoomChoices(minZoom: Float, maxZoom: Float, lenses: List<AuxLens>, activeAux: String?): List<ZoomChoice> {
    val main = if (activeAux != null) {
        // The main camera's range is unknown while another one is bound.
        listOf(1f, 2f)
    } else {
        buildList {
            if (minZoom < 0.95f) add(minZoom)
            addAll(STEPS.filter { it >= minZoom - 0.01f && it <= maxZoom + 0.01f })
            if (maxZoom > 1.2f && maxZoom < 2f) add(maxZoom)
        }
    }.map { ZoomChoice(it, it, null) }

    // A lens the main camera already reaches by zoom ratio needs no second button.
    val extra = lenses
        .filter { lens -> lens.cameraId == activeAux || main.none { kotlin.math.abs(it.factor - lens.factor) < 0.15f } }
        .map { ZoomChoice(it.factor, 1f, it.cameraId) }
    return (main + extra).sortedBy { it.factor }
}
