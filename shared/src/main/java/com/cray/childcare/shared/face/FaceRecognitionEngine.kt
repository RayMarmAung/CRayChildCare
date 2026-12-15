package com.cray.childcare.shared.face

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.util.Log
import com.cray.childcare.shared.model.ChildProfile
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import kotlinx.coroutines.tasks.await
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

data class FaceMatchResult(
    val faceDetected: Boolean,
    val matchedChild: ChildProfile? = null,
    val confidence: Float = 0f,
    val embedding: List<Float>? = null,
    val boundingBox: Rect? = null,
    val isCameraCovered: Boolean = false
)

/**
 * On-device face detection, recognition, and camera-tamper engine.
 *
 * Recognition backend:
 * 1. If `assets/mobilefacenet.tflite` is bundled, runs MobileFaceNet (112x112 RGB -> 192-D embedding)
 *    via TensorFlow Lite for deep-learning sibling-grade accuracy.
 * 2. Otherwise automatically uses an enhanced 192-D aligned HOG + Illumination-Normalized Patch +
 *    ML Kit Geometric Landmark descriptor so it works out of the box with zero extra downloads.
 */
class FaceRecognitionEngine(context: Context? = null) {

    companion object {
        private const val TAG = "FaceRecognitionEngine"
        private const val MODEL_ASSET_NAME = "mobilefacenet.tflite"
        private const val INPUT_SIZE = 112
        private const val EMBEDDING_DIM = 192
    }

    private val detectorOptions = FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
        .setLandmarkMode(FaceLandmark.LEFT_EYE.let { FaceDetectorOptions.LANDMARK_MODE_ALL })
        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
        .setMinFaceSize(0.15f)
        .build()

    private val detector = FaceDetection.getClient(detectorOptions)
    private var tfliteInterpreter: Interpreter? = null

    val isUsingDeepLearningModel: Boolean
        get() = tfliteInterpreter != null

    init {
        if (context != null) {
            tfliteInterpreter = tryLoadTfliteModel(context)
        }
    }

    private fun tryLoadTfliteModel(context: Context): Interpreter? {
        return try {
            val afd = context.assets.openFd(MODEL_ASSET_NAME)
            val inputStream = FileInputStream(afd.fileDescriptor)
            val channel = inputStream.channel
            val mapped: MappedByteBuffer = channel.map(
                FileChannel.MapMode.READ_ONLY,
                afd.startOffset,
                afd.declaredLength
            )
            val options = Interpreter.Options().apply { setNumThreads(2) }
            Log.i(TAG, "Loaded MobileFaceNet TFLite model from assets!")
            Interpreter(mapped, options)
        } catch (_: Exception) {
            Log.i(TAG, "No $MODEL_ASSET_NAME in assets; using built-in 192-D aligned face descriptor.")
            null
        }
    }

    /**
     * Detects if the front camera lens is covered by a finger, tape, or placed face-down
     * by checking average brightness and pixel variance across a sampled grid.
     */
    fun isCameraCovered(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 16 || h < 16) return false

        val samples = FloatArray(64)
        var idx = 0
        var sum = 0f
        for (gy in 0 until 8) {
            val y = ((gy + 0.5f) * h / 8f).toInt().coerceIn(0, h - 1)
            for (gx in 0 until 8) {
                val x = ((gx + 0.5f) * w / 8f).toInt().coerceIn(0, w - 1)
                val px = bitmap.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val lum = 0.299f * r + 0.587f * g + 0.114f * b
                samples[idx++] = lum
                sum += lum
            }
        }
        val mean = sum / 64f
        var variance = 0f
        for (v in samples) variance += (v - mean) * (v - mean)
        val std = sqrt(variance / 64f)

        // Covered lens = very dark AND almost completely uniform (flat)
        return mean < 20f && std < 11f
    }

    suspend fun extractEmbedding(bitmap: Bitmap): Pair<List<Float>, Rect>? {
        val image = InputImage.fromBitmap(bitmap, 0)
        val faces = detector.process(image).await()
        val primaryFace = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
            ?: return null

        val embedding = computeFaceEmbedding(bitmap, primaryFace) ?: return null
        return embedding to primaryFace.boundingBox
    }

    suspend fun recognize(
        bitmap: Bitmap,
        profiles: List<ChildProfile>,
        threshold: Float = 0.72f
    ): FaceMatchResult {
        val covered = isCameraCovered(bitmap)
        if (covered) {
            return FaceMatchResult(faceDetected = false, isCameraCovered = true)
        }

        val image = InputImage.fromBitmap(bitmap, 0)
        val faces = detector.process(image).await()
        if (faces.isEmpty()) {
            return FaceMatchResult(faceDetected = false, isCameraCovered = false)
        }

        var bestChild: ChildProfile? = null
        var bestScore = -1f
        var bestEmbedding: List<Float>? = null
        var bestBox: Rect? = faces.first().boundingBox

        for (face in faces) {
            val emb = computeFaceEmbedding(bitmap, face) ?: continue
            if (bestEmbedding == null) {
                bestEmbedding = emb
                bestBox = face.boundingBox
            }
            for (profile in profiles) {
                if (profile.faceEmbeddings.isEmpty()) continue
                val scores = profile.faceEmbeddings
                    .filter { it.size == emb.size }
                    .map { cosineSimilarity(emb, it) }
                    .sortedDescending()
                if (scores.isEmpty()) continue
                val childScore = if (scores.size >= 2) {
                    (scores[0] * 0.65f + scores[1] * 0.35f)
                } else {
                    scores[0]
                }
                if (childScore > bestScore) {
                    bestScore = childScore
                    bestChild = profile
                    bestEmbedding = emb
                    bestBox = face.boundingBox
                }
            }
        }

        return if (bestChild != null && bestScore >= threshold) {
            FaceMatchResult(
                faceDetected = true,
                matchedChild = bestChild,
                confidence = bestScore,
                embedding = bestEmbedding,
                boundingBox = bestBox,
                isCameraCovered = false
            )
        } else {
            FaceMatchResult(
                faceDetected = true,
                matchedChild = null,
                confidence = bestScore.coerceAtLeast(0f),
                embedding = bestEmbedding,
                boundingBox = bestBox,
                isCameraCovered = false
            )
        }
    }

    private fun computeFaceEmbedding(bitmap: Bitmap, face: Face): List<Float>? {
        val box = face.boundingBox
        val left = box.left.coerceIn(0, bitmap.width - 1)
        val top = box.top.coerceIn(0, bitmap.height - 1)
        val right = box.right.coerceIn(left + 1, bitmap.width)
        val bottom = box.bottom.coerceIn(top + 1, bitmap.height)
        val w = right - left
        val h = bottom - top
        if (w < 24 || h < 24) return null

        val cropped = Bitmap.createBitmap(bitmap, left, top, w, h)
        val aligned = if (abs(face.headEulerAngleZ) > 3f) {
            val matrix = Matrix().apply { postRotate(-face.headEulerAngleZ) }
            Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, matrix, true)
        } else {
            cropped
        }

        // Tier 1: MobileFaceNet TFLite deep-learning embedding if model is bundled
        val interpreter = tfliteInterpreter
        if (interpreter != null) {
            return runMobileFaceNet(interpreter, aligned)
        }

        // Tier 2: Enhanced 192-D aligned HOG + Luminance + Geometric Landmark descriptor
        return computeEnhanced192Descriptor(aligned, face, box)
    }

    private fun runMobileFaceNet(interpreter: Interpreter, alignedFace: Bitmap): List<Float> {
        val scaled = Bitmap.createScaledBitmap(alignedFace, INPUT_SIZE, INPUT_SIZE, true)
        val inputBuffer = ByteBuffer.allocateDirect(4 * INPUT_SIZE * INPUT_SIZE * 3).apply {
            order(ByteOrder.nativeOrder())
        }
        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        scaled.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        for (px in pixels) {
            val r = ((px shr 16) and 0xFF)
            val g = ((px shr 8) and 0xFF)
            val b = (px and 0xFF)
            inputBuffer.putFloat((r - 127.5f) / 128f)
            inputBuffer.putFloat((g - 127.5f) / 128f)
            inputBuffer.putFloat((b - 127.5f) / 128f)
        }
        val output = Array(1) { FloatArray(EMBEDDING_DIM) }
        interpreter.run(inputBuffer, output)
        val vec = output[0]
        val norm = sqrt(vec.fold(0f) { acc, v -> acc + v * v }).coerceAtLeast(1e-6f)
        return vec.map { it / norm }
    }

    private fun computeEnhanced192Descriptor(aligned: Bitmap, face: Face, box: Rect): List<Float> {
        // 1. 10x10 illumination-normalized luminance grid (100 dims)
        val grid10 = Bitmap.createScaledBitmap(aligned, 10, 10, true)
        val lum = FloatArray(100)
        var sum = 0f
        for (y in 0 until 10) {
            for (x in 0 until 10) {
                val px = grid10.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val l = 0.299f * r + 0.587f * g + 0.114f * b
                lum[y * 10 + x] = l
                sum += l
            }
        }
        val mean = sum / 100f
        var variance = 0f
        for (v in lum) variance += (v - mean) * (v - mean)
        val std = sqrt(variance / 100f).coerceAtLeast(1f)
        for (i in lum.indices) lum[i] = (lum[i] - mean) / std

        // 2. 4x4 cell 4-bin HOG orientation histograms (64 dims) — strong edge/feature discrimination
        val hog = FloatArray(64)
        for (y in 1 until 9) {
            for (x in 1 until 9) {
                val dx = lum[y * 10 + (x + 1)] - lum[y * 10 + (x - 1)]
                val dy = lum[(y + 1) * 10 + x] - lum[(y - 1) * 10 + x]
                val mag = hypot(dx, dy)
                val angle = (atan2(dy.toDouble(), dx.toDouble()) + Math.PI) % Math.PI
                val bin = ((angle / Math.PI) * 4.0).toInt().coerceIn(0, 3)
                val cellX = ((x - 1) / 2).coerceIn(0, 3)
                val cellY = ((y - 1) / 2).coerceIn(0, 3)
                hog[(cellY * 4 + cellX) * 4 + bin] += mag
            }
        }

        // 3. 28-dim geometric landmark ratios (scale & translation invariant)
        val geo = extractGeometricFeatures(face, box)

        // Combine into 192-D L2-normalized vector (100 + 64 + 28 = 192)
        val combined = FloatArray(EMBEDDING_DIM)
        for (i in 0 until 100) combined[i] = lum[i] * 0.65f
        for (i in 0 until 64) combined[100 + i] = hog[i] * 0.90f
        for (i in 0 until 28) combined[164 + i] = geo[i] * 1.45f

        val norm = sqrt(combined.fold(0f) { acc, v -> acc + v * v }).coerceAtLeast(1e-6f)
        return combined.map { it / norm }
    }

    private fun extractGeometricFeatures(face: Face, box: Rect): FloatArray {
        val out = FloatArray(28)
        val w = box.width().toFloat().coerceAtLeast(1f)
        val h = box.height().toFloat().coerceAtLeast(1f)
        val cx = box.exactCenterX()
        val cy = box.exactCenterY()

        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position
        val mouthBottom = face.getLandmark(FaceLandmark.MOUTH_BOTTOM)?.position
        val leftCheek = face.getLandmark(FaceLandmark.LEFT_CHEEK)?.position
        val rightCheek = face.getLandmark(FaceLandmark.RIGHT_CHEEK)?.position
        val leftEar = face.getLandmark(FaceLandmark.LEFT_EAR)?.position
        val rightEar = face.getLandmark(FaceLandmark.RIGHT_EAR)?.position

        val eyeDist = if (leftEye != null && rightEye != null) {
            hypot(leftEye.x - rightEye.x, leftEye.y - rightEye.y).coerceAtLeast(1f)
        } else w * 0.4f

        out[0] = w / h
        out[1] = eyeDist / w
        out[2] = if (leftEye != null) (leftEye.y - cy) / h else -0.15f
        out[3] = if (rightEye != null) (rightEye.y - cy) / h else -0.15f
        out[4] = if (nose != null) (nose.x - cx) / eyeDist else 0f
        out[5] = if (nose != null) (nose.y - cy) / eyeDist else 0.1f
        out[6] = if (leftEye != null && nose != null) hypot(leftEye.x - nose.x, leftEye.y - nose.y) / eyeDist else 0.8f
        out[7] = if (rightEye != null && nose != null) hypot(rightEye.x - nose.x, rightEye.y - nose.y) / eyeDist else 0.8f
        out[8] = if (mouthLeft != null && mouthRight != null) hypot(mouthLeft.x - mouthRight.x, mouthLeft.y - mouthRight.y) / eyeDist else 0.7f
        out[9] = if (nose != null && mouthBottom != null) hypot(nose.x - mouthBottom.x, nose.y - mouthBottom.y) / eyeDist else 0.55f
        out[10] = if (leftCheek != null && rightCheek != null) hypot(leftCheek.x - rightCheek.x, leftCheek.y - rightCheek.y) / eyeDist else 1.2f
        out[11] = if (leftCheek != null && nose != null) (leftCheek.y - nose.y) / eyeDist else 0.1f
        out[12] = if (rightCheek != null && nose != null) (rightCheek.y - nose.y) / eyeDist else 0.1f
        out[13] = if (mouthBottom != null) (mouthBottom.y - cy) / h else 0.3f
        out[14] = if (leftEye != null && mouthLeft != null) hypot(leftEye.x - mouthLeft.x, leftEye.y - mouthLeft.y) / eyeDist else 1.1f
        out[15] = if (rightEye != null && mouthRight != null) hypot(rightEye.x - mouthRight.x, rightEye.y - mouthRight.y) / eyeDist else 1.1f
        out[16] = if (leftEye != null && leftCheek != null) hypot(leftEye.x - leftCheek.x, leftEye.y - leftCheek.y) / eyeDist else 0.6f
        out[17] = if (rightEye != null && rightCheek != null) hypot(rightEye.x - rightCheek.x, rightEye.y - rightCheek.y) / eyeDist else 0.6f
        out[18] = if (leftCheek != null && mouthLeft != null) hypot(leftCheek.x - mouthLeft.x, leftCheek.y - mouthLeft.y) / eyeDist else 0.55f
        out[19] = if (rightCheek != null && mouthRight != null) hypot(rightCheek.x - mouthRight.x, rightCheek.y - mouthRight.y) / eyeDist else 0.55f
        out[20] = if (leftEar != null && rightEar != null) hypot(leftEar.x - rightEar.x, leftEar.y - rightEar.y) / eyeDist else 1.9f
        out[21] = if (leftEar != null && nose != null) hypot(leftEar.x - nose.x, leftEar.y - nose.y) / eyeDist else 1.1f
        out[22] = if (rightEar != null && nose != null) hypot(rightEar.x - nose.x, rightEar.y - nose.y) / eyeDist else 1.1f
        out[23] = if (mouthLeft != null && nose != null) (mouthLeft.y - nose.y) / eyeDist else 0.4f
        out[24] = if (mouthRight != null && nose != null) (mouthRight.y - nose.y) / eyeDist else 0.4f
        out[25] = if (leftEye != null && mouthBottom != null) hypot(leftEye.x - mouthBottom.x, leftEye.y - mouthBottom.y) / eyeDist else 1.3f
        out[26] = if (rightEye != null && mouthBottom != null) hypot(rightEye.x - mouthBottom.x, rightEye.y - mouthBottom.y) / eyeDist else 1.3f
        out[27] = (face.smilingProbability ?: 0.5f) * 0.2f

        return out
    }

    fun cosineSimilarity(a: List<Float>, b: List<Float>): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0f
        var normA = 0f
        var normB = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom > 1e-6f) dot / denom else 0f
    }

    fun close() {
        detector.close()
        tfliteInterpreter?.close()
    }
}
