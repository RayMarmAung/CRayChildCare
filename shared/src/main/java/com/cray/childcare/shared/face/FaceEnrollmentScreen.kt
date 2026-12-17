package com.cray.childcare.shared.face

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * Reusable CameraX face enrollment screen shared by Admin APK and Child APK.
 * Captures 5 face angle samples of a child and returns the extracted embeddings.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaceEnrollmentScreen(
    childName: String,
    targetSamples: Int = 5,
    onCompleted: (List<List<Float>>) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val engine = remember { FaceRecognitionEngine(context) }
    val executor = remember { Executors.newSingleThreadExecutor() }

    val collectedEmbeddings = remember { mutableStateListOf<List<Float>>() }
    var latestFrame by remember { mutableStateOf<Bitmap?>(null) }
    var statusText by remember { mutableStateOf("Position $childName's face inside the oval") }
    var isCapturing by remember { mutableStateOf(false) }

    val prompts = remember {
        listOf(
            "Look straight at the camera",
            "Tilt head slightly left",
            "Tilt head slightly right",
            "Smile at the camera!",
            "One last look straight ahead"
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            engine.close()
            executor.shutdown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Enroll Face: $childName") },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Compact Step + Status header strip
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (collectedEmbeddings.size < targetSamples) {
                            "Step ${collectedEmbeddings.size + 1}/$targetSamples: ${prompts[collectedEmbeddings.size.coerceAtMost(prompts.lastIndex)]}"
                        } else {
                            "All $targetSamples samples captured!"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                }
                LinearProgressIndicator(
                    progress = { collectedEmbeddings.size.toFloat() / targetSamples.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Camera Preview with Oval Guide
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color.Black, RoundedCornerShape(20.dp))
            ) {
                AndroidView(
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                        cameraProviderFuture.addListener({
                            val cameraProvider = cameraProviderFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                                .build()

                            analysis.setAnalyzer(executor) { imageProxy ->
                                try {
                                    val bmp = imageProxy.toBitmap()
                                    val rotation = imageProxy.imageInfo.rotationDegrees
                                    val rotated = if (rotation != 0) {
                                        val m = Matrix().apply { postRotate(rotation.toFloat()) }
                                        Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                                    } else bmp
                                    latestFrame = rotated
                                } catch (_: Exception) {
                                } finally {
                                    imageProxy.close()
                                }
                            }

                            try {
                                cameraProvider.unbindAll()
                                cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_FRONT_CAMERA,
                                    preview,
                                    analysis
                                )
                            } catch (e: Exception) {
                                statusText = "Front camera unavailable: ${e.message}"
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Face alignment oval overlay
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val ovalW = size.width * 0.68f
                    val ovalH = size.height * 0.62f
                    drawOval(
                        color = if (collectedEmbeddings.size >= targetSamples) Color(0xFF4CAF50) else Color.White,
                        topLeft = Offset((size.width - ovalW) / 2f, (size.height - ovalH) / 2f),
                        size = Size(ovalW, ovalH),
                        style = Stroke(width = 6f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (collectedEmbeddings.size < targetSamples) {
                    Button(
                        onClick = {
                            val frame = latestFrame
                            if (frame == null) {
                                statusText = "Waiting for camera frame..."
                                return@Button
                            }
                            isCapturing = true
                            scope.launch {
                                val result = withContext(Dispatchers.Default) {
                                    engine.extractEmbedding(frame)
                                }
                                isCapturing = false
                                if (result != null) {
                                    collectedEmbeddings.add(result.first)
                                    statusText = "Captured sample ${collectedEmbeddings.size}/$targetSamples!"
                                } else {
                                    statusText = "No face detected — please center $childName's face in good lighting"
                                }
                            }
                        },
                        enabled = !isCapturing,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null)
                        Spacer(Modifier.padding(4.dp))
                        Text(if (isCapturing) "Analyzing..." else "Capture Sample (${collectedEmbeddings.size}/$targetSamples)")
                    }
                } else {
                    Button(
                        onClick = { onCompleted(collectedEmbeddings.toList()) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null)
                        Spacer(Modifier.padding(4.dp))
                        Text("Save Face Profile")
                    }
                }
            }
        }
    }
}
