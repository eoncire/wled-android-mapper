package com.example.wled2dmapper.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.camera2.CaptureRequest
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.wled2dmapper.model.CameraLockStatus
import com.example.wled2dmapper.vision.LedDetector
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * Manages CameraX lifecycle, Camera2 Interop hardware exposure/focus/AWB lock,
 * wake lock, real-time Y-plane brightness frame extraction, and scene snapshot capture.
 */
class CameraScannerController(private val appContext: Context) {

    data class SequencedFrame(
        val seq: Long,
        val frame: LedDetector.BrightnessFrame,
    )

    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var previewUseCase: Preview? = null
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val frameCounter = AtomicLong(0L)
    private val latestFrame = AtomicReference<SequencedFrame?>(null)

    private var wakeLock: PowerManager.WakeLock? = null
    private var currentLensFacing: Int = CameraSelector.LENS_FACING_BACK

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _lensFacing = MutableStateFlow(CameraSelector.LENS_FACING_BACK)
    val lensFacing: StateFlow<Int> = _lensFacing.asStateFlow()

    private val _frameAspect = MutableStateFlow(9f / 16f)
    val frameAspect: StateFlow<Float> = _frameAspect.asStateFlow()

    private val _resolutionText = MutableStateFlow("")
    val resolutionText: StateFlow<String> = _resolutionText.asStateFlow()

    private val _lockStatus = MutableStateFlow(CameraLockStatus())
    val lockStatus: StateFlow<CameraLockStatus> = _lockStatus.asStateFlow()

    fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        lensFacing: Int = currentLensFacing,
        onError: (String) -> Unit = {},
    ) {
        currentLensFacing = lensFacing
        _lensFacing.value = lensFacing
        val future = ProcessCameraProvider.getInstance(appContext)
        future.addListener(
            {
                try {
                    val provider = future.get()
                    cameraProvider = provider
                    provider.unbindAll()

                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                        .build()

                    val preview = Preview.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .build()
                        .also { it.surfaceProvider = previewView.surfaceProvider }
                    previewUseCase = preview

                    val analysis = ImageAnalysis.Builder()
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                        processImageProxy(imageProxy)
                    }

                    val selector = CameraSelector.Builder()
                        .requireLensFacing(lensFacing)
                        .build()

                    val effectiveSelector = if (provider.hasCamera(selector)) {
                        selector
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }

                    boundCamera = provider.bindToLifecycle(
                        lifecycleOwner,
                        effectiveSelector,
                        preview,
                        analysis,
                    )
                    _isRunning.value = true
                    _lockStatus.value = CameraLockStatus(locked = false)
                } catch (e: Exception) {
                    _isRunning.value = false
                    onError(e.message ?: "Failed to start CameraX")
                }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    private fun processImageProxy(imageProxy: ImageProxy) {
        try {
            val yPlane = imageProxy.planes[0]
            val rotation = imageProxy.imageInfo.rotationDegrees
            val mirror = currentLensFacing == CameraSelector.LENS_FACING_FRONT

            val frame = LedDetector.extractYPlaneBrightness(
                yBuffer = yPlane.buffer,
                srcWidth = imageProxy.width,
                srcHeight = imageProxy.height,
                rowStride = yPlane.rowStride,
                pixelStride = yPlane.pixelStride,
                rotationDegrees = rotation,
                mirrorHorizontal = mirror,
                maxDim = 640,
            )

            val seq = frameCounter.incrementAndGet()
            latestFrame.set(SequencedFrame(seq, frame))

            val aspect = frame.width.toFloat() / frame.height.toFloat()
            if (kotlin.math.abs(_frameAspect.value - aspect) > 0.01f) {
                _frameAspect.value = aspect
            }
            val resLabel = "${frame.width}×${frame.height}"
            if (_resolutionText.value != resLabel) {
                _resolutionText.value = resLabel
            }
        } catch (_: Exception) {
            // Skip malformed frame
        } finally {
            imageProxy.close()
        }
    }

    /**
     * Re-attaches an active CameraX Preview use case to a recreated PreviewView
     * (e.g., when returning from another tab while the camera is still running).
     */
    fun attachPreviewView(previewView: PreviewView) {
        if (_isRunning.value) {
            previewUseCase?.surfaceProvider = previewView.surfaceProvider
        }
    }

    fun stopCamera() {
        runCatching { cameraProvider?.unbindAll() }
        previewUseCase = null
        boundCamera = null
        _isRunning.value = false
        _lockStatus.value = CameraLockStatus(locked = false)
        latestFrame.set(null)
        releaseWakeLock()
    }

    /**
     * Hardware-locks Auto-Exposure (AE), Auto-White-Balance (AWB), and pauses Continuous Auto-Focus (AF)
     * via Camera2 Interop so the camera never hunts or adjusts exposure between dark & lit LED frames.
     */
    @OptIn(ExperimentalCamera2Interop::class)
    fun setHardwareLock(lock: Boolean): CameraLockStatus {
        val cam = boundCamera ?: return CameraLockStatus(
            locked = false,
            message = "Start camera first to lock exposure/focus.",
        )

        return try {
            val c2Control = Camera2CameraControl.from(cam.cameraControl)
            if (lock) {
                val options = CaptureRequestOptions.Builder()
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, true)
                    .setCaptureRequestOption(
                        CaptureRequest.CONTROL_AF_MODE,
                        CaptureRequest.CONTROL_AF_MODE_AUTO,
                    )
                    .build()
                c2Control.setCaptureRequestOptions(options)
                val status = CameraLockStatus(
                    locked = true,
                    aeLocked = true,
                    afLocked = true,
                    awbLocked = true,
                    message = "Hardware AE, AF, and AWB locked via Camera2.",
                )
                _lockStatus.value = status
                status
            } else {
                c2Control.clearCaptureRequestOptions()
                val status = CameraLockStatus(
                    locked = false,
                    message = "Camera exposure and focus unlocked.",
                )
                _lockStatus.value = status
                status
            }
        } catch (e: Exception) {
            val status = CameraLockStatus(
                locked = false,
                message = "Camera2 lock unsupported: ${e.message}",
            )
            _lockStatus.value = status
            status
        }
    }

    /**
     * Awaits N distinct fresh Y-plane frames spaced by spacingMs and averages them to suppress noise.
     */
    suspend fun captureAveragedYFrame(
        frameCount: Int = 3,
        spacingMs: Long = 35L,
        maxWaitPerFrameMs: Long = 1500L,
    ): LedDetector.BrightnessFrame {
        if (!_isRunning.value) {
            throw IllegalStateException("Camera is not running")
        }
        val maps = mutableListOf<FloatArray>()
        var width = 0
        var height = 0
        var lastSeq = latestFrame.get()?.seq ?: 0L

        for (i in 0 until frameCount) {
            if (i > 0 && spacingMs > 0L) {
                delay(spacingMs)
            }
            val deadline = System.currentTimeMillis() + maxWaitPerFrameMs
            var grabbed = latestFrame.get()
            while ((grabbed == null || grabbed.seq <= lastSeq) && System.currentTimeMillis() < deadline) {
                delay(15L)
                grabbed = latestFrame.get()
            }
            val finalFrame = grabbed ?: latestFrame.get()
                ?: throw IllegalStateException("No camera frame available yet")
            lastSeq = finalFrame.seq
            if (width == 0) {
                width = finalFrame.frame.width
                height = finalFrame.frame.height
            }
            if (finalFrame.frame.width == width && finalFrame.frame.height == height) {
                maps += finalFrame.frame.map
            }
        }

        if (maps.isEmpty()) {
            throw IllegalStateException("Could not capture camera frames")
        }
        return LedDetector.BrightnessFrame(
            map = LedDetector.averageBrightnessMaps(maps),
            width = width,
            height = height,
        )
    }

    /**
     * Captures a grayscale scene snapshot Bitmap + JPEG bytes from the latest upright Y-plane frame
     * for post-scan review overlay.
     */
    fun captureSnapshotJpeg(quality: Int = 78): Pair<Bitmap, ByteArray>? {
        val current = latestFrame.get()?.frame ?: return null
        val w = current.width
        val h = current.height
        val pixels = IntArray(w * h)
        for (i in pixels.indices) {
            val v = current.map[i].roundToInt().coerceIn(0, 255)
            pixels[i] = Color.argb(255, v, v, v)
        }
        val bitmap = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        return bitmap to baos.toByteArray()
    }

    @SuppressLint("WakelockTimeout")
    fun acquireWakeLock() {
        try {
            if (wakeLock == null) {
                val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "WLED2DMapper::ScannerWakeLock",
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(60 * 60 * 1000L) // up to 1 hour safety cap
            }
        } catch (_: Exception) {
        }
    }

    fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        stopCamera()
        analysisExecutor.shutdownNow()
    }
}
