package me.avinas.tempo.ui.desktop

import android.util.Log
import android.util.Size
import android.view.ViewGroup
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * CameraX QR scanner. Each decoded frame invokes [onQrDetected] (no hasDetected
 * guard), so the caller owns resets, and it must verify CAMERA permission before
 * placing this in composition.
 */
@Composable
fun QrScannerView(
    modifier: Modifier = Modifier,
    onQrDetected: (rawText: String) -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val disposed = remember(lifecycleOwner) { AtomicBoolean(false) }
    val cameraProviderRef = remember(lifecycleOwner) { arrayOfNulls<ProcessCameraProvider>(1) }

    DisposableEffect(lifecycleOwner) {
        disposed.set(false)
        onDispose {
            disposed.set(true)
            runCatching { cameraProviderRef[0]?.unbindAll() }
            cameraProviderRef[0] = null
            executor.shutdown()
        }
    }

    // key(lifecycleOwner) forces the factory to re-run if the LifecycleOwner changes
    // (e.g. after a back-stack change), preventing the camera from binding to a stale owner.
    key(lifecycleOwner) {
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
                val cameraProvider = runCatching { cameraProviderFuture.get() }.getOrNull() ?: return@addListener
                if (disposed.get()) return@addListener
                cameraProviderRef[0] = cameraProvider

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

                // Analyzer runs on a single-threaded executor, so these buffers/reader are safely reused across frames.
                var yPlaneBuffer = ByteArray(0)
                val qrReader = QRCodeReader()
                val decodeHints = mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.ALSO_INVERTED to true,
                )
                val resolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val imageAnalysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { analysis ->
                        analysis.setAnalyzer(executor) { imageProxy ->
                            if (disposed.get()) {
                                imageProxy.close()
                                return@setAnalyzer
                            }
                            try {
                                val yPlane = imageProxy.planes[0]
                                val planeBuffer = yPlane.buffer
                                val rowStride = yPlane.rowStride
                                val size = planeBuffer.remaining()
                                val requiredSize = maxOf(size, rowStride * imageProxy.height)
                                if (yPlaneBuffer.size < requiredSize) {
                                    yPlaneBuffer = ByteArray(requiredSize)
                                }
                                planeBuffer.get(yPlaneBuffer, 0, size)

                                val source = PlanarYUVLuminanceSource(
                                    yPlaneBuffer,
                                    rowStride,
                                    imageProxy.height,
                                    0, 0,
                                    imageProxy.width,
                                    imageProxy.height,
                                    false
                                )

                                val result = try {
                                    qrReader.decode(BinaryBitmap(HybridBinarizer(source)), decodeHints)
                                } catch (_: NotFoundException) {
                                    qrReader.reset()
                                    qrReader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), decodeHints)
                                }
                                onQrDetected(result.text)
                            } catch (_: NotFoundException) {
                                // No QR code in this frame — expected, keep scanning
                            } catch (e: Exception) {
                                Log.w("QrScannerView", "Decode error", e)
                            } finally {
                                qrReader.reset()
                                imageProxy.close()
                            }
                        }
                    }

                try {
                    if (disposed.get()) return@addListener
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        imageAnalysis
                    )
                } catch (e: Exception) {
                    Log.e("QrScannerView", "Failed to bind camera use cases", e)
                }
            }, ContextCompat.getMainExecutor(ctx))

            previewView
        },
        modifier = modifier
    )
    } // end key(lifecycleOwner)
}
