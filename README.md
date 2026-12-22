# Lumière Camera

A native Android computational camera app designed for **iPhone-like natural photo quality, color science, and minimalist UX**, specifically calibrated for the **Motorola Signature 5G** (Snapdragon 8 Gen 5 · Android 16 · Quad 50MP Sony LYTIA camera system) with automatic Camera2 fallback compatibility for **Google Pixel**, **Samsung Galaxy**, and other Android 10–16+ devices.

## Motorola Signature 5G Hardware Tuning

| Lens | Sensor / Optics | App Mapping | Tuning |
| --- | --- | --- | --- |
| **Ultra-Wide** | 50MP 12mm equiv, f/2.0, Macro AF | `0.5` | Balanced edge contrast & natural sky roll-off |
| **Main Wide** | 50MP Sony LYT-828, 24mm equiv, f/1.6, OIS | `1x` & `2x` crop | Warm-neutral skin tone bias + soft highlight shoulder |
| **Periscope Telephoto** | 50MP Sony LYT-600, 71mm equiv (85mm portrait), f/2.4, OIS | `3x` & `6x` crop | Default lens for Portrait Mode optical bokeh |
| **Front Selfie** | 50MP Sony LYT-500, AF | `Front` | Mirrored WYSIWYG preview + natural skin protection |
| **Video** | Up to 8K@30, 4K@60/120, 10-bit HLG/HDR10+ | `VIDEO` | Hardware HEVC + OIS/EIS + 48kHz stereo AAC audio |

## Key Features

- **Real-Time OpenGL ES 3.0 Viewfinder**: Applies the exact Photographic Style tone curve, shadow lift, highlight roll-off, vibrance, and skin-tone protection live at high refresh rate (matching saved photos WYSIWYG).
- **Photographic Styles**: `Standard`, `Rich Contrast`, `Vibrant`, `Warm`, and `Cool` presets with live **Tone** (`-100..+100`) and **Warmth** (`-100..+100`) sliders.
- **Smart HDR Multi-Frame Fusion**: 3-frame bracketed burst (`-2 EV`, `0 EV`, `+1.5 EV`) aligned and fused with Mertens-inspired well-exposedness weights.
- **Night Mode Stacking**: Adaptive 3–7 frame burst based on scene brightness with block-matching alignment, ghost rejection, chroma denoising, and a golden progress ring on the shutter button.
- **Portrait Mode Bokeh**: Uses hardware face detection + soft edge-aware subject matte with virtual aperture (`f/1.4` to `f/16`) and background specular highlight bloom.
- **Pro Mode & RAW/DNG**: Manual `ISO`, Shutter Speed (`S`), White Balance (`WB`), Manual Focus (`MF`), live luminance histogram, and dual `RAW/DNG` + JPEG capture via `DngCreator`.
- **iPhone-Style UI**: Pure OLED black interface, `#FFD60A` active accents, tap-to-focus reticle with vertical EV sun slider, long-press `AE/AF LOCK`, rule-of-thirds grid, live horizon bubble level, haptic mode carousel, in-app gallery viewer with EXIF/Share/Delete, and a **Device Compatibility & Camera2 Diagnostics** sheet (`Chevron` → `i`).

## Architecture

```text
app/src/main/java/com/lumiere/camera/
├── MainActivity.kt                        # Edge-to-edge OLED entry, permissions, lifecycle
├── camera/
│   ├── device/
│   │   ├── DeviceProfile.kt               # Motorola Signature 5G, Pixel, Samsung, Generic profiles
│   │   └── CameraCapabilityProbe.kt       # Runtime Camera2 multi-lens, RAW, OIS, HDR, FPS probe
│   └── engine/
│       ├── CameraEngine.kt                # Direct Camera2 session, bursts, video, manual controls
│       ├── MediaSaver.kt                  # Scoped Storage MediaStore writer (JPEG/EXIF, DNG, MP4)
│       └── OrientationLevelSensor.kt      # Horizon bubble level & EXIF orientation sensor
├── gl/
│   └── CameraPreviewView.kt               # OpenGL ES 3.0 live Photographic Style + Portrait shader
├── processing/
│   ├── PhotographicStyle.kt               # Style presets & Tone/Warmth resolver
│   ├── ColorPipelineMath.kt               # Pure-Kotlin Smart HDR curve, skin protection, fusion math
│   └── ImageProcessor.kt                  # Parallel Smart HDR, Night Mode stacking & Bokeh engine
└── ui/
    ├── CameraIcons.kt                     # Custom vector camera icons & OLED palette
    ├── CameraComponents.kt                # Shutter, Zoom Pill, Focus/EV, Styles, Portrait, Pro dials
    ├── CameraScreen.kt                    # Main viewfinder & deck layout
    ├── MediaSheets.kt                     # Full-screen gallery viewer & Camera2 diagnostics sheet
    └── CameraViewModel.kt                 # StateFlow orchestration between UI and Camera2
```

## Build & Install

Requires **JDK 17+** and **Android SDK 35** (`build-tools 35.0.0`).

```bash
# Run unit tests and build the debug APK
gradle testDebugUnitTest assembleDebug

# APK output location:
# app/build/outputs/apk/debug/app-debug.apk

# Install onto a connected Motorola Signature 5G (USB debugging enabled)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

After pushing to GitHub, the included **Android CI** workflow (`.github/workflows/android-build.yml`) automatically runs unit tests and uploads `LumiereCamera-debug-apk` as a downloadable build artifact.

> **Note on Camera2 Vendor Tuning**: On Android devices, third-party apps access Camera2/RAW APIs without OEM private ISP extensions. On the **Motorola Signature 5G**, this app maximizes hardware capability by probing physical multi-camera IDs, OIS/EIS, 10-bit HLG video profiles, RAW_SENSOR DNG capture, and applying its own multi-frame Smart HDR, Night stacking, and skin-protected color science pipeline.
