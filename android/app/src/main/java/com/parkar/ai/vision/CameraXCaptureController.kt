package com.parkar.ai.vision

import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.File

/**
 * Standalone CameraX controller (`CameraXCaptureController.kt`) — NO AI / NO ImageAnalysis.
 * Used exclusively for non-AR camera background and Shopkeeper evidence photo capture.
 */
class CameraXCaptureController(private val context: Context) {
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null

    fun bindPreview(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        enableCapture: Boolean = false,
        onError: (String) -> Unit,
    ) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                provider.unbindAll()
                if (enableCapture) {
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    imageCapture = capture
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                } else {
                    imageCapture = null
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
                }
            } catch (e: Exception) {
                onError(e.message ?: "CameraX preview unavailable")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun captureEvidencePhoto(outputFile: File, onResult: (File?) -> Unit) {
        val cap = imageCapture ?: run {
            onResult(null)
            return
        }
        val opts = ImageCapture.OutputFileOptions.Builder(outputFile).build()
        cap.takePicture(
            opts,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    onResult(outputFile)
                }

                override fun onError(exception: ImageCaptureException) {
                    onResult(null)
                }
            },
        )
    }

    fun unbindAll() {
        try {
            cameraProvider?.unbindAll()
        } catch (_: Exception) {
        }
        imageCapture = null
    }
}
