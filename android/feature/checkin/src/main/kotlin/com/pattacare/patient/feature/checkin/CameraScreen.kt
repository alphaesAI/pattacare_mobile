package com.pattacare.patient.feature.checkin

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import androidx.annotation.VisibleForTesting
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutionException

/**
 * Our own camera, so the photo goes only to this app and never to the gallery. [onTaken] gets null
 * when the camera does not work.
 */
@Composable
internal fun CameraScreen(onTaken: (ByteArray?) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val taken by rememberUpdatedState(onTaken)
    var light by remember { mutableStateOf(false) }
    var hasLight by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val camera =
        remember {
            LifecycleCameraController(context).apply {
                setEnabledUseCases(CameraController.IMAGE_CAPTURE)
                imageCaptureResolutionSelector = PHOTO_SIZE
                cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            }
        }
    DisposableEffect(owner) {
        val main = ContextCompat.getMainExecutor(context)
        var open = true
        camera.initializationFuture.addListener({
            if (open) {
                // No camera in this phone, or another app does not give it free.
                try {
                    camera.initializationFuture.get()
                    if (!camera.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                        camera.cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
                    }
                    camera.bindToLifecycle(owner)
                    hasLight = camera.cameraInfo?.hasFlashUnit() == true
                } catch (_: ExecutionException) {
                    taken(null)
                } catch (_: RuntimeException) {
                    taken(null)
                }
            }
        }, main)
        onDispose {
            open = false
            camera.unbind()
        }
    }
    CameraFrame(
        light,
        hasLight,
        busy,
        onLight = {
            light = it
            camera.enableTorch(it)
        },
        onClose = onClose,
        onShutter = {
            busy = true
            camera.takePicture(
                Dispatchers.Default.asExecutor(),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) = taken(
                        image.use {
                            runCatching { photoToSend(it.toBitmap(), it.cropRect, it.imageInfo.rotationDegrees) }
                                .getOrNull()
                        },
                    )

                    override fun onError(exception: ImageCaptureException) = taken(null)
                },
            )
        },
    ) {
        AndroidView(
            { PreviewView(it).apply { controller = camera } },
            Modifier.fillMaxSize(),
            onRelease = { it.controller = null },
        )
    }
}

/** Dark like every camera, in the light and in the dark theme. */
@Composable
internal fun CameraFrame(
    light: Boolean,
    hasLight: Boolean,
    busy: Boolean,
    onLight: (Boolean) -> Unit,
    onClose: () -> Unit,
    onShutter: () -> Unit,
    preview: @Composable () -> Unit,
) = Column(
    Modifier.fillMaxSize().background(Color(0xFF0B1D23)).padding(horizontal = 22.dp, vertical = 20.dp),
    Arrangement.spacedBy(18.dp),
) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        val close = stringResource(R.string.checkin_camera_close)
        RoundIcon(
            PattacareIcons.Close,
            Modifier.clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = close },
            on = false,
        )
        if (hasLight) {
            val lamp = stringResource(R.string.checkin_camera_light)
            RoundIcon(
                PattacareIcons.Light,
                Modifier
                    .toggleable(light, role = Role.Switch, onValueChange = onLight)
                    .semantics { contentDescription = lamp },
                on = light,
            )
        } else {
            Spacer(Modifier.size(56.dp))
        }
    }
    Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF35525C))) {
        preview()
        Canvas(Modifier.fillMaxSize().padding(horizontal = 46.dp, vertical = 80.dp)) {
            drawFrame(5.dp.toPx(), 42.dp.toPx())
        }
    }
    Text(
        stringResource(R.string.checkin_photo_frame),
        Modifier.fillMaxWidth(),
        color = Color.White,
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
    )
    val shutter = stringResource(R.string.checkin_camera_shutter)
    Box(
        Modifier
            .align(Alignment.CenterHorizontally)
            .size(84.dp)
            .clip(CircleShape)
            .border(5.dp, Color.White, CircleShape)
            .clickable(!busy, role = Role.Button, onClick = onShutter)
            .semantics { contentDescription = shutter },
        Alignment.Center,
    ) {
        if (busy) {
            CircularProgressIndicator(color = Color.White)
        } else {
            Box(Modifier.size(62.dp).background(Color.White, CircleShape))
        }
    }
}

@Composable
private fun RoundIcon(icon: Int, modifier: Modifier, on: Boolean) = Box(
    Modifier
        .size(56.dp)
        .clip(CircleShape)
        .background(if (on) Color.White else Color(0xFF2B4A55))
        .then(modifier),
    Alignment.Center,
) {
    Icon(painterResource(icon), null, Modifier.size(26.dp), tint = if (on) DrawingInk else Color.White)
}

/** Enough to see a wound well, and small enough for a slow connection. */
private val PHOTO_SIZE =
    ResolutionSelector
        .Builder()
        .setResolutionStrategy(
            ResolutionStrategy(
                android.util.Size(2048, 1536),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
            ),
        ).build()

private const val LONGEST_SIDE = 1600
private const val QUALITY = 85

/**
 * A new JPEG of exactly what was on the screen, the right way up. Because it is drawn again, the
 * place, the time and the phone's name, which cameras write into a photo, are not in it.
 */
@VisibleForTesting
internal fun photoToSend(photo: Bitmap, visible: Rect, turn: Int): ByteArray {
    val area = Rect(visible).apply {
        if (!intersect(0, 0, photo.width, photo.height)) set(0, 0, photo.width, photo.height)
    }
    val size = minOf(1f, LONGEST_SIDE.toFloat() / maxOf(area.width(), area.height()))
    val change =
        Matrix().apply {
            postScale(size, size)
            postRotate(turn.toFloat())
        }
    val upright = Bitmap.createBitmap(photo, area.left, area.top, area.width(), area.height(), change, true)
    return ByteArrayOutputStream().use {
        check(upright.compress(Bitmap.CompressFormat.JPEG, QUALITY, it)) { "The photo could not be made" }
        it.toByteArray()
    }
}
