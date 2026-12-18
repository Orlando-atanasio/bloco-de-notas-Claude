package com.example.ui.components

import android.view.ViewGroup
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.AnoteColors
import com.example.utils.ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun CameraCaptureModal(
    title: String = "Escanear Documento",
    useFrontCamera: Boolean = false,
    maxEdgePx: Int = 1600,
    subdir: String = "scan",
    onDismiss: () -> Unit,
    onCaptured: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var capturedPath by remember { mutableStateOf<String?>(null) }
    var isCameraReady by remember { mutableStateOf(false) }
    var isProcessingPhoto by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf("") }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var activeTempFile by remember { mutableStateOf<File?>(null) }

    var capturedBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(capturedPath) {
        val path = capturedPath
        capturedBitmap = if (path == null) {
            null
        } else {
            withContext(Dispatchers.IO) { ImageUtils.decodeSampledBitmap(path, maxEdgePx) }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cameraProviderRef?.unbindAll()
            activeTempFile?.let { tmp ->
                if (tmp.exists()) runCatching { tmp.delete() }
            }
            activeTempFile = null
        }
    }

    fun dismissWithCleanup() {
        val unaccepted = capturedPath
        capturedPath = null
        if (!unaccepted.isNullOrBlank()) {
            scope.launch(Dispatchers.IO) {
                ImageUtils.deleteInternalMediaFile(context, unaccepted)
            }
        }
        onDismiss()
    }

    Dialog(
        onDismissRequest = ::dismissWithCleanup,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .statusBarsPadding()
                    .height(52.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(
                    onClick = ::dismissWithCleanup,
                    modifier = Modifier.testTag("camera_cancel_button")
                ) {
                    Text("Cancelar", color = AnoteColors.Amber, fontSize = 17.sp)
                }
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (capturedPath != null) {
                    TextButton(
                        onClick = { capturedPath?.let(onCaptured) },
                        modifier = Modifier.testTag("camera_save_button")
                    ) {
                        Text("Salvar", color = AnoteColors.Amber, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Spacer(modifier = Modifier.width(68.dp))
                }
            }

            // Camera Preview / Captured Image
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                val previewBitmap = capturedBitmap
                if (previewBitmap != null) {
                    Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = "Documento capturado",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AndroidView(
                        factory = { ctx ->
                            val previewView = PreviewView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                            }
                            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                            cameraProviderFuture.addListener({
                                try {
                                    val provider = cameraProviderFuture.get()
                                    cameraProviderRef = provider
                                    val preview = Preview.Builder().build().apply {
                                        surfaceProvider = previewView.surfaceProvider
                                    }
                                    val capture = ImageCapture.Builder()
                                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                        .build()
                                    imageCapture = capture
                                    val selector = if (useFrontCamera) {
                                        CameraSelector.DEFAULT_FRONT_CAMERA
                                    } else {
                                        CameraSelector.DEFAULT_BACK_CAMERA
                                    }
                                    provider.unbindAll()
                                    provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                                    isCameraReady = true
                                } catch (_: Exception) {
                                    cameraError = "Não foi possível abrir a câmera. Verifique a permissão nas Configurações do aparelho."
                                }
                            }, ContextCompat.getMainExecutor(ctx))
                            previewView
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    if (!isCameraReady && cameraError.isEmpty()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = AnoteColors.Amber)
                            Spacer(modifier = Modifier.height(14.dp))
                            Text("Abrindo câmera…", color = Color.LightGray, fontSize = 14.sp)
                        }
                    }

                    if (cameraError.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White.copy(alpha = 0.96f),
                            modifier = Modifier.padding(horizontal = 24.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = cameraError,
                                    fontSize = 14.sp,
                                    color = AnoteColors.TextPrimary,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                TextButton(onClick = ::dismissWithCleanup) {
                                    Text("Fechar", color = AnoteColors.AmberDark, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Shutter Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .navigationBarsPadding()
                    .height(100.dp)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                if (capturedPath != null) {
                    TextButton(
                        onClick = {
                            val discarded = capturedPath
                            capturedPath = null
                            isCameraReady = false
                            cameraError = ""
                            if (!discarded.isNullOrBlank()) {
                                scope.launch(Dispatchers.IO) {
                                    ImageUtils.deleteInternalMediaFile(context, discarded)
                                }
                            }
                        },
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        Text("Repetir", color = Color.White, fontSize = 17.sp)
                    }
                } else if (isCameraReady) {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .border(4.dp, Color.White, CircleShape)
                            .clickable(enabled = !isProcessingPhoto) {
                                val capture = imageCapture ?: return@clickable
                                isProcessingPhoto = true
                                val tempFile = File(context.cacheDir, "cam_tmp_${System.currentTimeMillis()}.jpg")
                                activeTempFile = tempFile
                                val opts = ImageCapture.OutputFileOptions.Builder(tempFile).build()
                                capture.takePicture(
                                    opts,
                                    ContextCompat.getMainExecutor(context),
                                    object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                            scope.launch {
                                                val savedPath = withContext(Dispatchers.IO) {
                                                    try {
                                                        ImageUtils.saveResizedFileToInternalFile(
                                                            context,
                                                            tempFile,
                                                            subdir,
                                                            maxEdgePx,
                                                            82
                                                        )
                                                    } finally {
                                                        tempFile.delete()
                                                        if (activeTempFile === tempFile) activeTempFile = null
                                                    }
                                                }
                                                isProcessingPhoto = false
                                                if (savedPath != null) {
                                                    capturedPath = savedPath
                                                } else {
                                                    cameraError = "Não foi possível capturar a foto."
                                                }
                                            }
                                        }

                                        override fun onError(exception: ImageCaptureException) {
                                            tempFile.delete()
                                            if (activeTempFile === tempFile) activeTempFile = null
                                            isProcessingPhoto = false
                                            cameraError = "Não foi possível capturar a foto."
                                        }
                                    }
                                )
                            }
                            .testTag("camera_shutter_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isProcessingPhoto) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 3.dp,
                                modifier = Modifier
                                    .size(30.dp)
                                    .testTag("camera_processing_spinner")
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                            )
                        }
                    }
                }
            }
        }
    }
}
