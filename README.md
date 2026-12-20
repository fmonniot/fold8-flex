# Fold8 Flex

Sideloaded Android app that brings a Flex Mode style experience back to the Galaxy Z Fold 8: when
the phone is half open, put the current app (YouTube first) in the top half and show media controls
and a trackpad in the bottom half.

## Status

Step 1: hinge detection and a debug screen.

- `HingeAngleService`: foreground service reading `Sensor.TYPE_HINGE_ANGLE` and deciding, with
  hysteresis, whether the phone is in Flex posture.
- `DebugActivity` (the launcher screen): live angle, Flex decision, Jetpack WindowManager
  `FoldingFeature` (state, orientation, bounds) and window metrics.

### Flex detection

On the Fold 8, `TYPE_HINGE_ANGLE` is quantized to 0 / 90 / 180 (resolution 90), and Samsung's
fine-grained folding-angle and second-half IMU sensors refuse third-party listeners. So Flex is:

- **hinge half open**: hinge sensor in the band below (in practice, the 90 bucket), and
- **hinge horizontal**: while half open, the gravity sensor shows little gravity along the hinge
  axis (`TabletopDetector`, enter < 0.35 g, exit > 0.55 g). This separates laptop / tabletop
  posture from book posture.

The hinge band (kept for devices with a real angle):

| | Angle |
|---|---|
| Enter Flex | 75° to 125°, held for 300 ms |
| Stay in Flex | 60° to 135° |
| Exit Flex | below 60° or above 135° |

They live in `FlexThresholds` / `TabletopDetector` and are unit-tested in `FlexDetectorTest` and `PostureTest`.

The debug screen's **Sensor explorer** lists every sensor live and copies a report.

## Install from a phone

Every push builds a debug APK in GitHub Actions and publishes it as a pre-release named
`dev-<branch>` on the [Releases page](../../releases). Open it on the phone, download the APK and
install it (allow your browser to install unknown apps). Builds share a signing key, so a new one
installs over the old one.

## Build locally

```
./gradlew testDebugUnitTest assembleDebug
```

Needs JDK 17+ and the Android SDK (platform 36).
