package org.headfi.app.ui.native

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class ImagePoseTest {
    private val portrait = IntSize(720, 1440)
    private val landscape = IntSize(1440, 720)

    @Test fun zoomKeepsTheTouchedDetailUnderTheFingers() {
        val focus = Offset(80f, -60f)
        val delta = Offset(10f, 20f)
        val pose = ImagePose().transform(focus, delta, 2.5f).bounded(portrait, portrait)
        assertEquals(focus + delta, focus * pose.scale + pose.pan)
        val next = pose.transform(focus + delta, Offset.Zero, 1.5f)
        assertEquals(focus + delta, focus * next.scale + next.pan)
    }

    @Test fun widePhotoInPortraitCanOnlyPanAcrossVisibleContent() {
        val pose = ImagePose(2.5f, Offset(-2000f, 2000f)).bounded(portrait, landscape)
        assertEquals(Offset(-540f, 0f), pose.pan)
        val filled = ImagePose(6f, Offset(2000f, -2000f)).bounded(portrait, landscape)
        assertEquals(Offset(1800f, -360f), filled.pan)
    }

    @Test fun tallPhotoInLandscapeCannotRevealNewBlankSpace() {
        val pose = ImagePose(2f, Offset(900f, -1800f)).bounded(landscape, portrait)
        assertEquals(Offset(0f, -360f), pose.pan)
        assertEquals(Offset(0f, -360f), pose.bounded(portrait, portrait).pan)
    }

    @Test fun zoomLimitsAreStableAndReturningToFitResetsPan() {
        val pose = ImagePose(5f, Offset(10f, 50f)).transform(Offset.Zero, Offset.Zero, 20f)
        assertEquals(6f, pose.scale, 0f)
        assertEquals(12f, pose.pan.x, .001f)
        assertEquals(60f, pose.pan.y, .001f)
        assertEquals(ImagePose(), pose.transform(Offset(20f, 80f), Offset(-5f, 40f), .1f))
        assertEquals(ImagePose(), pose.bounded(IntSize.Zero, portrait))
    }
}
