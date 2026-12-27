# RootlessViPER4Android DSP attribution

ZirconPods adapted selected effects from [RootlessViPER4Android v4.8.0](https://github.com/alienware377/RootlessViPER4Android/tree/2637f1b39ad63f12e0e1fa4aa44cceaeefd06577) on 2026-12-27. Source revision `2637f1b39ad63f12e0e1fa4aa44cceaeefd06577`. Credit to alienware377 and contributors, James Fung (JamesDSP), Tim Schneeberger (RootlessJamesDSP) and their contributors. The upstream project credits ViPER520 and zhuhang for the original effect designs. ViPER4Android is a trademark of its respective owners. This independent adaptation has no affiliation with the original ViPER4Android team.

The upstream project declares [GPL-3.0](https://github.com/alienware377/RootlessViPER4Android/blob/2637f1b39ad63f12e0e1fa4aa44cceaeefd06577/LICENSE). The full license is present in [the repository root](../../../LICENSE). The Rust port is distributed under GPL-3.0-only.

## Pinned inputs

Source directory [jdsp/Effects](https://github.com/alienware377/RootlessViPER4Android/tree/2637f1b39ad63f12e0e1fa4aa44cceaeefd06577/app/src/main/cpp/libjamesdsp/Main/libjamesdsp/jni/jamesdsp/jdsp/Effects). The checksums refer to the unmodified source bytes at the pinned revision.

| File | Adapted code | SHA-256 |
| --- | --- | --- |
| `viperextras.c` | ViperClarity Natural, FieldSurround | `97ff54114b4559cfba0e4f834a467eeb67b6e7a46fa0221bedf794d286d6b0d6` |
| `viperextras2.c` | ViperBass Natural, FetComp, VReverb classic | `3e23f96ab4442eaad8541da34b07fd2786ef48c77700e5441381562b4b3fe659` |
| `vacuumTube.c` | tubeSat curve, partial drive compensation | `4d363e8070d16a0e6e5e40cc8e0d4d485fdf898dc907bb802032f8583cf224a1` |
| `spectrumExtension.c` | high-pass pair, rectification, DC removal and harmonic shaping | `18cac9df26a3c3cfa88c6f0d7cdc9607b7a7a4f98585c8832ca1003c387c6e17` |

## Changes in ZirconPods

The Android playback route also references the per-session attenuation approach of `utils/MutedAudioEffectFactory.kt` and `service/RootlessAudioProcessorService.kt` under [the pinned Android sources](https://github.com/alienware377/RootlessViPER4Android/tree/2637f1b39ad63f12e0e1fa4aa44cceaeefd06577/app/src/main/java/me/timschneeberger/rootlessjamesdsp). ZirconPods implements a single consented, UID-filtered playback capture using public APIs, normal effect priority, a signal gate and session restoration.

[The Rust implementation](../../rust/src/viper.rs) operates on interleaved stereo PCM16 at 8–192 kHz. Seven controls set effect amounts. Fixed biquads, a fixed 120 Hz low shelf, stereo-linked compression, centered mid/side expansion and a compact classic room network replace the upstream multi-mode controls. The tube effect uses a lightweight two-times interpolated saturation path and DC removal. The exciter's high-pass frequencies respect the current sample rate. Changes ramp over 12 ms, except for explicit full bypass, which immediately clears state and passes input bit for bit. A linked sample-peak limiter guards active output. The port does not include the proprietary driver, the entire JamesDSP engine or its Android capture implementation.

The native layer accepts completed stereo pairs through [ViperDsp.java](../../app/src/main/java/local/roselink/lite/ViperDsp.java). Each stream owns its filters, delays and limiter. The caller must close the stream and create another one when changing sample rate. Signal tests are in the Rust module and the [JNI regression suite](../../tests/ViperDspTest.java). Android routing, latency, player capture eligibility and subjective sound quality require device testing.
