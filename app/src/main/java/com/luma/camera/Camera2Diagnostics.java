package com.luma.camera;

import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.util.Range;
import android.util.Size;
import android.util.SizeF;

import java.util.Locale;
import java.util.Set;

/**
 * Camera2 hardware inspection helpers.
 *
 * Kept independent from Compose so the camera diagnostics layer can be
 * maintained in Java while the presentation layer remains Kotlin.
 */
public final class Camera2Diagnostics {
    private Camera2Diagnostics() {}

    /** Converts focal length and sensor size to 35mm-equivalent focal length. */
    public static Float equivalentFocalLength(CameraCharacteristics characteristics) {
        if (characteristics == null) return null;
        float[] focalLengths = characteristics.get(
                CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        SizeF sensor = characteristics.get(
                CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        if (focalLengths == null || focalLengths.length == 0 || sensor == null) return null;

        double diagonal = Math.hypot(sensor.getWidth(), sensor.getHeight());
        if (diagonal <= 0d) return null;
        return (float) (focalLengths[0] * 43.27d / diagonal);
    }

    /** Returns sensor resolution in megapixels. */
    public static float megapixels(CameraCharacteristics characteristics) {
        if (characteristics == null) return 0f;
        Size pixels = characteristics.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
        if (pixels == null) return 0f;
        return (pixels.getWidth() * (float) pixels.getHeight()) / 1_000_000f;
    }

    /** Dumps public Camera2 camera IDs and the hardware characteristics exposed to this app. */
    public static String dumpCameras(Context context) {
        StringBuilder out = new StringBuilder();
        try {
            CameraManager manager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
            if (manager == null) return "Camera2 manager tidak tersedia";

            String[] ids = manager.getCameraIdList();
            out.append("DUMP ID RAW · Camera2 IDs: ").append(ids.length).append('\n');
            out.append("Daftar ID: ");
            if (ids.length == 0) out.append('-');
            else {
                for (int i = 0; i < ids.length; i++) {
                    if (i > 0) out.append(',');
                    out.append(ids[i]);
                }
            }
            out.append('\n');

            for (String id : ids) {
                CameraCharacteristics ch = manager.getCameraCharacteristics(id);
                Integer facingValue = ch.get(CameraCharacteristics.LENS_FACING);
                String facing;
                if (facingValue != null && facingValue == CameraCharacteristics.LENS_FACING_BACK) {
                    facing = "BACK";
                } else if (facingValue != null && facingValue == CameraCharacteristics.LENS_FACING_FRONT) {
                    facing = "FRONT";
                } else {
                    facing = "EXTERNAL/UNKNOWN";
                }

                Integer levelValue = ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL);
                String level = hardwareLevel(levelValue);

                Range<Float> zoom = null;
                if (Build.VERSION.SDK_INT >= 30) {
                    zoom = ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
                }

                Set<String> physicalIds = null;
                if (Build.VERSION.SDK_INT >= 28) physicalIds = ch.getPhysicalCameraIds();

                int[] capabilities = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
                boolean logical = false;
                if (Build.VERSION.SDK_INT >= 28 && capabilities != null) {
                    for (int capability : capabilities) {
                        if (capability == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) {
                            logical = true;
                            break;
                        }
                    }
                }

                float[] focal = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
                String focalText = "-";
                if (focal != null && focal.length > 0) {
                    StringBuilder values = new StringBuilder();
                    for (int i = 0; i < focal.length; i++) {
                        if (i > 0) values.append('/');
                        values.append(String.format(Locale.US, "%.2f", focal[i]));
                    }
                    focalText = values.toString();
                }

                SizeF sensor = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
                Size pixels = ch.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
                Float minFocus = ch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
                Float eq = equivalentFocalLength(ch);

                out.append("ID=").append(id).append(" · ").append(facing)
                        .append(" · ").append(level)
                        .append(" · eq=").append(eq == null ? "?" : String.format(Locale.US, "%.1fmm", eq))
                        .append(" · focal=").append(focalText).append('\n');
                out.append("  logicalMultiCamera=").append(logical)
                        .append(" · zoom=").append(zoom == null ? "-–-" :
                                String.valueOf(zoom.getLower()) + "–" + zoom.getUpper()).append('\n');
                out.append("  sensor=").append(sensor == null ? "-" : sensor.getWidth() + "x" + sensor.getHeight())
                        .append("mm · pixels=").append(pixels == null ? "-" : pixels.getWidth() + "x" + pixels.getHeight())
                        .append(" · minFocus=").append(minFocus == null ? 0f : minFocus).append('\n');

                if (physicalIds == null || physicalIds.isEmpty()) {
                    out.append("  physicalCameraIds=[]\n");
                } else {
                    out.append("  physicalCameraIds=[");
                    boolean first = true;
                    for (String physicalId : physicalIds) {
                        if (!first) out.append(", ");
                        first = false;
                        out.append(physicalId);
                    }
                    out.append("]\n");
                    for (String physicalId : physicalIds) {
                        try {
                            CameraCharacteristics physical = manager.getCameraCharacteristics(physicalId);
                            Float physicalEq = equivalentFocalLength(physical);
                            float[] physicalFocal = physical.get(
                                    CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
                            String physicalFocalText = "-";
                            if (physicalFocal != null && physicalFocal.length > 0) {
                                StringBuilder values = new StringBuilder();
                                for (int i = 0; i < physicalFocal.length; i++) {
                                    if (i > 0) values.append('/');
                                    values.append(String.format(Locale.US, "%.2f", physicalFocal[i]));
                                }
                                physicalFocalText = values.toString();
                            }
                            out.append("    PHYSICAL ID=").append(physicalId)
                                    .append(" · eq=").append(physicalEq == null ? "?" :
                                            String.format(Locale.US, "%.1fmm", physicalEq))
                                    .append(" · focal=").append(physicalFocalText)
                                    .append(" · ").append(String.format(Locale.US, "%.1f", megapixels(physical)))
                                    .append("MP\n");
                        } catch (Exception error) {
                            out.append("    PHYSICAL ID=").append(physicalId)
                                    .append(" · unreadable=").append(error.getClass().getSimpleName()).append('\n');
                        }
                    }
                }
            }
        } catch (Exception error) {
            out.append("DUMP ID gagal: ").append(error.getClass().getSimpleName())
                    .append(": ").append(error.getMessage());
        }
        return out.toString();
    }

    private static String hardwareLevel(Integer value) {
        if (value == null) return "UNKNOWN";
        if (value == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY) return "LEGACY";
        if (value == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED) return "LIMITED";
        if (value == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL) return "FULL";
        if (value == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3) return "LEVEL_3";
        if (Build.VERSION.SDK_INT >= 28 &&
                value == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL) return "EXTERNAL";
        return "UNKNOWN";
    }
}