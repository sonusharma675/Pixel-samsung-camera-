# Camera (Apple-Style for Pixel & Samsung)

A native Android camera app built with **Kotlin**, **Jetpack Compose**, and **CameraX** inspired by the modern iOS Camera design — featuring the frosted glass lens icon, Portrait Lighting with Focus & Depth Control, interactive Photographic Styles 2D Tone × Color pad, Panorama stitching, and a built-in Gallery viewer.

## Features

- **Core Camera Modes**: `VIDEO`, `PHOTO`, `SELFIE`, `PORTRAIT`, and `PANO` in a smooth Apple Yellow mode carousel.
- **Pixel & Samsung Multi-Lens Zoom**: Dynamic zoom pill selector (`0.5` | `1×` | `2` | `5`) automatically adapted to your device's ultrawide, main, and telephoto lenses, plus pinch-to-zoom.
- **Portrait Mode — Focus & Depth Control**:
  - Uses **CameraX Extensions (`ExtensionMode.BOKEH`)** on supported Pixel/Samsung devices with smart fallback bokeh blur.
  - Apple-inspired **Lighting Wheel** (`Natural Light`, `Studio Light`, `Contour Light`, `Stage Light`, `Stage Light Mono`, `High-Key Light Mono`) with live preview & baked JPEG lighting.
  - Interactive **Depth Control** ruler slider (`f/1.4` – `f/16`).
  - Yellow corner focus reticle and lighting badge overlay.
- **Photographic Styles — 2D Tone × Color Pad**:
  - Presets: `Standard`, `Amber`, `Gold`, `Rose Gold`, `Neutral`, `Cool Rose`, `Vibrant`, `Luminous`, `Dramatic`, `Stark B&W`.
  - Interactive 2D dot-matrix pad with real-time glowing orb and one-tap reset.
  - Shared `ColorMatrix` pipeline applies live preview (`RenderEffect` on Android 12+) and bakes the exact style into saved JPEGs.
- **Video Recording**: `HD 30/60` and `4K 30/60` selector, red shutter morph animation, live timer pill, and torch toggle.
- **Panorama (`PANO`)**: Guided horizontal capture track with multi-frame stitching saved straight to Gallery.
- **Composition & Pro Controls**: Flash (`Off`/`Auto`/`On`), Timer (`Off`/`3s`/`10s`), Aspect Ratio (`4:3`/`16:9`/`1:1`), Rule-of-Thirds grid, accelerometer Horizon Level indicator, and tap-to-focus yellow reticle with Exposure (EV) slider.
- **Built-in Gallery Viewer & Settings**: Swipeable recent media viewer (`DCIM/AppleStyleCamera`) with pinch-zoom, share, details, delete, and persistent DataStore settings.
- **Custom Glass-Lens App Icon**: Adaptive Android launcher icon modeled after the metallic glass lens design.

## Requirements

- Android 8.0+ (API 26+), Android 12+ (API 31+) recommended for live GPU `RenderEffect` preview filters.
- JDK 17+, Android SDK 35, Gradle 8.8+.

## Build

```bash
gradle assembleDebug
```

The installable APK is generated at:
`app/build/outputs/apk/debug/app-debug.apk`
