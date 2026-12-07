# SmoothCam Preset LUT

A small creative LUT pack for SDR Rec.709 / sRGB-like images and video.

## Included
- `SmoothCam_Leica_Inspired_Rec709.cube` — restrained contrast, natural saturation, subtly warm highlights and cooler shadows.
- `SmoothCam_Hasselblad_Inspired_Rec709.cube` — clean neutral color, gentle tonal separation and controlled saturation.

These are original creative looks inspired by broad photographic characteristics. They are not official Leica or Hasselblad profiles and do not reproduce proprietary color science.

## How to use
1. Correct exposure and white balance first.
2. Apply the LUT to standard SDR Rec.709 footage or sRGB-like images.
3. Adjust LUT intensity to taste.
4. For Log footage (Apple Log, S-Log, C-Log, etc.), convert to Rec.709 with the correct technical transform before applying this creative LUT.

## Sharpness and HD enhancement
A .cube LUT changes color and tone only. It cannot sharpen an image, remove blur, increase resolution, or create real detail. Those need separate image-processing tools:
- Sharpening / clarity: apply conservatively after denoising; watch for halos and noise.
- Upscaling: use a dedicated super-resolution algorithm for enlargement. It may estimate detail, but cannot guarantee recovery of detail absent from the original.

## Compatibility
LUT interpolation and color management vary by app. Test on a copy of the original image/video.
