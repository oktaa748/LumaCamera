package com.luma.camera

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Build
import android.util.Size

/**
 * Native Camera2 capability inventory.
 *
 * This is deliberately independent from CameraX so the migration can move camera
 * discovery and capture-session ownership to Camera2 without changing the UI layer
 * in one risky step.
 */
data class LumaCamera2Info(
    val cameraId: String,
    val facing: Int?,
    val hardwareLevel: Int?,
    val isLogicalMultiCamera: Boolean,
    val physicalCameraIds: Set<String>,
    val focalLengthsMm: List<Float>,
    val sensorWidthMm: Float?,
    val maxDigitalZoom: Float,
    val supportsVideoStabilization: Boolean,
    val previewSizes: List<Size>,
    val jpegSizes: List<Size>
) {
    val isBackCamera: Boolean
        get() = facing == CameraCharacteristics.LENS_FACING_BACK

    val isFrontCamera: Boolean
        get() = facing == CameraCharacteristics.LENS_FACING_FRONT
}

data class LumaPhysicalCameraInfo(
    val physicalCameraId: String,
    val parentLogicalCameraId: String,
    val focalLengthsMm: List<Float>,
    val sensorWidthMm: Float?,
    val maxDigitalZoom: Float,
    val jpegSizes: List<Size>
)

class Camera2CameraCatalog(context: Context) {
    private val manager =
        context.applicationContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    fun inspect(): List<LumaCamera2Info> {
        return manager.cameraIdList.mapNotNull { id ->
            runCatching {
                val c = manager.getCameraCharacteristics(id)
                val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val capabilities =
                    c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                        ?: intArrayOf()

                val logicalMulti = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    capabilities.contains(
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA
                    )

                val physicalIds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && logicalMulti) {
                    c.physicalCameraIds.toSet()
                } else {
                    emptySet()
                }

                LumaCamera2Info(
                    cameraId = id,
                    facing = c.get(CameraCharacteristics.LENS_FACING),
                    hardwareLevel = c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL),
                    isLogicalMultiCamera = logicalMulti,
                    physicalCameraIds = physicalIds,
                    focalLengthsMm = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                        ?.toList().orEmpty(),
                    sensorWidthMm = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width,
                    maxDigitalZoom = (c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)
                        ?: 1f).coerceAtLeast(1f),
                    supportsVideoStabilization = c.get(
                        CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES
                    )?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true,
                    previewSizes = map?.getOutputSizes(SurfaceTexture::class.java)
                        ?.toList().orEmpty(),
                    jpegSizes = map?.getOutputSizes(ImageFormat.JPEG)
                        ?.toList().orEmpty()
                )
            }.getOrNull()
        }
    }

    /**
     * Returns physical-camera metadata grouped under the logical camera that owns it.
     * Physical IDs are not assumed to be independently openable camera devices.
     */
    fun inspectPhysicalCameras(): List<LumaPhysicalCameraInfo> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return emptyList()

        return inspect()
            .filter { it.isLogicalMultiCamera }
            .flatMap { logical ->
                logical.physicalCameraIds.mapNotNull { physicalId ->
                    runCatching {
                        val c = manager.getCameraCharacteristics(physicalId)
                        val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                        LumaPhysicalCameraInfo(
                            physicalCameraId = physicalId,
                            parentLogicalCameraId = logical.cameraId,
                            focalLengthsMm = c.get(
                                CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS
                            )?.toList().orEmpty(),
                            sensorWidthMm = c.get(
                                CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE
                            )?.width,
                            maxDigitalZoom = (c.get(
                                CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM
                            ) ?: 1f).coerceAtLeast(1f),
                            jpegSizes = map?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
                        )
                    }.getOrNull()
                }
            }
    }
}
