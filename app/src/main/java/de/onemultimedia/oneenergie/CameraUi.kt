package de.onemultimedia.oneenergie

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/** Lage des Rahmens in einer Fläche. Vorschau und Foto haben dasselbe Seitenverhältnis, deshalb gilt sie für beide. */
internal fun frameIn(w: Float, h: Float): Rect {
    val fw = w * .9f; val fh = minOf(fw * .3f, h * .4f)
    return Rect(Offset((w - fw) / 2, h * .4f - fh / 2), Size(fw, fh))
}

/** Dreht das Foto richtig herum und schneidet den Rahmen mit etwas Rand aus. */
internal fun cutFrame(full: Bitmap, seen: android.graphics.Rect, rotation: Int): Bitmap {
    val up = Bitmap.createBitmap(full, seen.left, seen.top, seen.width(), seen.height(), Matrix().apply { postRotate(rotation.toFloat()) }, true)
    val f = frameIn(up.width.toFloat(), up.height.toFloat()); val edge = f.height * .08f
    val x = maxOf(0, (f.left - edge).toInt()); val y = maxOf(0, (f.top - edge).toInt())
    return Bitmap.createBitmap(up, x, y, minOf(up.width - x, (f.width + 2 * edge).toInt()), minOf(up.height - y, (f.height + 2 * edge).toInt()))
}

/** Eigene Kamera mit Licht. Das Foto bleibt im Arbeitsspeicher und wird nicht gespeichert. */
@Composable
fun CameraPage(onClose: () -> Unit, onPhoto: (Bitmap) -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    val ctx = LocalContext.current; val owner = LocalLifecycleOwner.current
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var problem by remember { mutableStateOf<String?>(null) }
    var light by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        if (!it) problem = "Ohne Erlaubnis für die Kamera geht es nicht. Du kannst sie in den Android-Einstellungen der App einschalten oder den Stand eintippen."
    }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (allowed && problem == null) {
            val camera = remember {
                LifecycleCameraController(ctx).apply {
                    setEnabledUseCases(CameraController.IMAGE_CAPTURE)
                    imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                }
            }
            DisposableEffect(camera) {
                val main = ContextCompat.getMainExecutor(ctx)
                camera.initializationFuture.addListener({
                    val ok = try { camera.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) } catch (e: Exception) { false }
                    if (!ok) problem = "Die Kamera lässt sich nicht öffnen. Bitte den Stand eintippen."
                }, main)
                camera.bindToLifecycle(owner)
                onDispose { camera.unbind() }
            }
            AndroidView({ PreviewView(it).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; controller = camera } }, Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) {
                val f = RoundRect(frameIn(size.width, size.height), CornerRadius(16.dp.toPx()))
                drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRect(Rect(Offset.Zero, size)); addRoundRect(f) }, Color.Black.copy(alpha = .55f))
                drawPath(Path().apply { addRoundRect(f) }, Color.White, style = Stroke(3.dp.toPx()))
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(20.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                Text("Halte nur den Zählerstand in den Rahmen, ohne die Zählernummer. Spiegelt das Licht, halte das Handy etwas schräg.", color = Color.White, fontSize = 15.sp, textAlign = TextAlign.Center)
                Button({
                    if (!light && camera.cameraInfo?.hasFlashUnit() == false) problem = "Diese Kamera hat kein Licht."
                    else { light = !light; camera.enableTorch(light) }
                }, colors = ButtonDefaults.buttonColors(if (light) Color(0xFFFFC72C) else Color(0xFF3A4744), if (light) Color.Black else Color.White)) {
                    Icon(painterResource(R.drawable.i_flashlight), null, Modifier.size(20.dp)); Text(if (light) " Licht ausschalten" else " Licht einschalten")
                }
                Button({
                    busy = true
                    camera.takePicture(Dispatchers.Default.asExecutor(), object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            val cut = try { image.use { cutFrame(it.toBitmap(), it.cropRect, it.imageInfo.rotationDegrees) } } catch (e: Exception) { null }
                            if (cut != null) onPhoto(cut) else { busy = false; problem = "Das Foto hat nicht geklappt. Bitte noch einmal versuchen." }
                        }
                        override fun onError(e: ImageCaptureException) { busy = false; problem = "Das Foto hat nicht geklappt. Bitte noch einmal versuchen." }
                    })
                }, Modifier.fillMaxWidth().height(56.dp), enabled = !busy, colors = ButtonDefaults.buttonColors(Color.White, Color.Black, Color.Gray, Color.Black)) {
                    Icon(painterResource(R.drawable.i_photo_camera), null, Modifier.size(22.dp)); Text(if (busy) " Wird gelesen …" else " Ablesen", fontSize = 17.sp)
                }
            }
        }
        problem?.let {
            Column(Modifier.align(Alignment.Center).padding(32.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                Text(it, color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center)
                if (allowed) Button({ problem = null; light = false }, colors = ButtonDefaults.buttonColors(Color.White, Color.Black)) { Text("Weiter") }
            }
        }
        IconButton(onClose, Modifier.safeDrawingPadding().padding(8.dp)) { Icon(painterResource(R.drawable.i_arrow_back), "Kamera schließen", tint = Color.White) }
    }
}
