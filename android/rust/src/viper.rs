// SPDX-License-Identifier: GPL-3.0-only
//! Rust adaptation of seven effects in RootlessViPER4Android v4.8.0, 2026-12-27.
//! Pinned files, contributors and port details: ../../third_party/RootlessViPER4Android/UPSTREAM.md.
//! Stereo PCM16 in and out. State and delays belong to one stream at one sample rate.

use crate::bridge;
use jni::objects::{JClass, JIntArray, JShortArray};
use jni::sys::{jint, jlong};
use jni::JNIEnv;
use std::sync::{Arc, Mutex};

const LEVELS: usize = 7;
type Levels = [f32; LEVELS];
const CEILING: f32 = 0.944; // -0.5 dBFS sample peak, not a true-peak guarantee.

fn time_step(rate: f32, seconds: f32) -> f32 {
    -(-1.0 / (rate * seconds)).exp_m1()
}

fn mix(a: f32, b: f32, amount: f32) -> f32 {
    a + amount * (b - a)
}

// Fixed, normalized biquads. Interpolate wet/dry instead of changing feedback
// coefficients mid-stream. Use f64 for the low shelf even at 192 kHz.
struct Filter {
    b: [f64; 3],
    a: [f64; 2],
    z: [f64; 2],
}

impl Filter {
    fn new(b: [f64; 3], a: [f64; 3]) -> Self {
        Self {
            b: b.map(|x| x / a[0]),
            a: [a[1] / a[0], a[2] / a[0]],
            z: [0.0; 2],
        }
    }

    // ViperBass Natural, maximum 6 dB at the bottom of the shelf.
    fn bass(rate: f64) -> Self {
        let (s, c) = (std::f64::consts::TAU * 120.0 / rate).sin_cos();
        let a = 10.0_f64.powf(6.0 / 40.0);
        let (sum, diff) = (a + 1.0, a - 1.0);
        let q = a.sqrt() * s / 0.707;
        Self::new(
            [
                a * (sum - diff * c + q),
                2.0 * a * (diff - sum * c),
                a * (sum - diff * c - q),
            ],
            [
                sum + diff * c + q,
                -2.0 * (diff + sum * c),
                sum + diff * c - q,
            ],
        )
    }

    fn highpass(rate: f64, cutoff: f64) -> Self {
        let (s, c) = (std::f64::consts::TAU * cutoff / rate).sin_cos();
        let q = s * std::f64::consts::FRAC_1_SQRT_2;
        let b = 0.5 * (1.0 + c);
        Self::new([b, -2.0 * b, b], [1.0 + q, -2.0 * c, 1.0 - q])
    }

    fn apply(&mut self, sample: f32) -> f32 {
        let x = f64::from(sample);
        let y = self.b[0] * x + self.z[0];
        self.z[0] = self.b[1] * x - self.a[0] * y + self.z[1];
        self.z[1] = self.b[2] * x - self.a[1] * y;
        if x == 0.0 && self.z[0].abs() + self.z[1].abs() < 1e-20 {
            self.z = [0.0; 2];
        }
        y as f32
    }
}

// A fixed-size delay. Pushing a sample never resizes the buffer.
struct Delay {
    samples: Box<[f32]>,
    position: usize,
    damped: f32,
}

impl Delay {
    fn new(rate: u32, right: bool, frames: u32) -> Self {
        let size = frames * rate / 44100 + if right { 23 } else { 0 };
        Self {
            samples: vec![0.0; size as usize].into_boxed_slice(),
            position: 0,
            damped: 0.0,
        }
    }

    fn push(&mut self, x: f32) {
        self.samples[self.position] = if x.abs() < 1e-20 { 0.0 } else { x };
        self.position += 1;
        if self.position == self.samples.len() {
            self.position = 0;
        }
    }

    fn clear(&mut self) {
        self.samples.fill(0.0);
        self.position = 0;
        self.damped = 0.0;
    }
}

// VReverb classic. Four parallel damped combs and two serial diffusers per side.
struct Room {
    combs: [Delay; 4],
    diffusers: [Delay; 2],
}

impl Room {
    fn new(rate: u32, right: bool) -> Self {
        let line = |frames| Delay::new(rate, right, frames);
        Self {
            combs: [1116, 1188, 1277, 1356].map(line),
            diffusers: [556, 441].map(line),
        }
    }

    fn wet(&mut self, x: f32) -> f32 {
        let mut out = 0.0;
        for line in &mut self.combs {
            let delayed = line.samples[line.position];
            line.damped = mix(delayed, line.damped, 0.38);
            if line.damped.abs() < 1e-20 {
                line.damped = 0.0;
            }
            line.push(x + line.damped * 0.79);
            out += delayed;
        }
        for line in &mut self.diffusers {
            let delayed = line.samples[line.position];
            line.push(out + delayed * 0.5);
            out = delayed - out;
        }
        out
    }

    fn clear(&mut self) {
        for line in self.combs.iter_mut().chain(&mut self.diffusers) {
            line.clear();
        }
    }
}

struct Channel {
    bass: Filter,
    clarity_prev: f32,
    pre: Filter,
    post: Filter,
    rect_dc: f32,
    tube_prev: f32,
    tube_out: f32,
    tube_dc: f32,
    dc_step: f32,
    room: Room,
}

impl Channel {
    fn new(rate: u32, right: bool) -> Self {
        let fs = f64::from(rate);
        let bark = (fs * 0.4).min(7500.0);
        Self {
            bass: Filter::bass(fs),
            clarity_prev: 0.0,
            pre: Filter::highpass(fs, bark * 0.5),
            post: Filter::highpass(fs, bark),
            rect_dc: 0.0,
            tube_prev: 0.0,
            tube_out: 0.0,
            tube_dc: 0.0,
            dc_step: time_step(rate as f32, 0.02),
            room: Room::new(rate, right),
        }
    }

    fn clear(&mut self) {
        self.bass.z = [0.0; 2];
        self.pre.z = [0.0; 2];
        self.post.z = [0.0; 2];
        self.clarity_prev = 0.0;
        self.rect_dc = 0.0;
        self.tube_prev = 0.0;
        self.tube_out = 0.0;
        self.tube_dc = 0.0;
        self.room.clear();
    }

    fn color(&mut self, sample: f32, levels: &Levels) -> f32 {
        // Natural clarity sharpens transitions before the harmonic exciter.
        let mut x = mix(sample, self.bass.apply(sample), levels[0]);
        let delta = x - self.clarity_prev;
        self.clarity_prev = x;
        x += levels[1] * 0.36 * delta;

        // SpectrumExtension: isolate upper mids, rectify, remove the DC
        // component, shape harmonics and filter again before mixing back.
        let h = self.pre.apply(x).abs() - self.rect_dc;
        self.rect_dc += self.dc_step * h;
        let h = h.clamp(-2.0, 2.0);
        x += levels[6] * 0.48 * self.post.apply(h * (2.0 - h.abs()));

        // Asymmetric tubeSat with 2x linear interpolation, a three-tap
        // downsampling filter and DC servo instead of the six-band crossover.
        let sat = |v: f32| {
            let y = 2.5 * v;
            0.577 * y / (1.0 + if y >= 0.0 { 0.85 * y } else { -0.55 * y })
        };
        let shaped = sat(x);
        let half = sat((self.tube_prev + x) * 0.5);
        let wet = (self.tube_out + 2.0 * half + shaped) * 0.25;
        self.tube_prev = x;
        self.tube_out = shaped;
        self.tube_dc += self.dc_step * (wet - self.tube_dc);
        mix(x, wet - self.tube_dc, levels[4])
    }
}

struct Engine {
    channels: [Channel; 2],
    target: Levels,
    current: Levels,
    increment: Levels,
    ramp_frames: u32,
    remaining: u32,
    envelope: f32,
    attack: f32,
    release: f32,
    limiter: f32,
    recovery: f32,
}

impl Engine {
    fn new(rate: u32) -> Self {
        let fs = rate as f32;
        Self {
            channels: [Channel::new(rate, false), Channel::new(rate, true)],
            target: [0.0; LEVELS],
            current: [0.0; LEVELS],
            increment: [0.0; LEVELS],
            ramp_frames: rate * 12 / 1000,
            remaining: 0,
            envelope: 0.0,
            attack: time_step(fs, 0.008),
            release: time_step(fs, 0.120),
            limiter: 1.0,
            recovery: time_step(fs, 0.08),
        }
    }

    fn bypass(&self) -> bool {
        self.target == [0.0; LEVELS]
    }

    fn configure(&mut self, levels: [i32; LEVELS]) {
        let target = levels.map(|x| x as f32 / 100.0);
        if self.target == target {
            return;
        }
        self.target = target;
        if self.bypass() {
            // Explicit bypass must be bit exact starting at the next block,
            // with no stale reverb or gain reduction after re-enabling.
            self.current = target;
            self.remaining = 0;
            self.envelope = 0.0;
            self.limiter = 1.0;
            for ch in &mut self.channels {
                ch.clear();
            }
        } else {
            self.remaining = self.ramp_frames;
            self.increment =
                std::array::from_fn(|i| (target[i] - self.current[i]) / self.ramp_frames as f32);
        }
    }

    fn step(&mut self) {
        if self.remaining > 0 {
            self.remaining -= 1;
            if self.remaining == 0 {
                if self.current[5] > 0.0 && self.target[5] == 0.0 {
                    for ch in &mut self.channels {
                        ch.room.clear();
                    }
                }
                self.current = self.target;
            } else {
                for (x, delta) in self.current.iter_mut().zip(self.increment) {
                    *x += delta;
                }
            }
        }
    }

    fn process(&mut self, samples: &mut [i16]) {
        if self.bypass() {
            return;
        }
        for frame in samples.chunks_exact_mut(2) {
            self.step();
            let [left, right] = &mut self.channels;
            let l = left.color(f32::from(frame[0]) / 32768.0, &self.current);
            let r = right.color(f32::from(frame[1]) / 32768.0, &self.current);

            // FET: shared peak follower and 2:1 compression above -18 dBFS.
            let peak = l.abs().max(r.abs());
            let step = if peak > self.envelope {
                self.attack
            } else {
                self.release
            };
            self.envelope = mix(self.envelope, peak, step);
            let reduction = (0.1259 / self.envelope.max(0.1259)).sqrt();
            let gain = mix(1.0, 1.35 * reduction, self.current[2]);

            // Field Surround keeps center-panned sounds in place.
            let mid = (l + r) * 0.5 * gain;
            let side = (l - r) * 0.5 * gain * (1.0 + self.current[3]);
            let mut out = [mid + side, mid - side];
            let room = self.current[5];
            if room > 0.0 {
                let a = left.room.wet(mid * 0.03);
                let b = right.room.wet(mid * 0.03);
                out[0] += room * (a * 0.81 + b * 0.09);
                out[1] += room * (b * 0.81 + a * 0.09);
            }

            // Instant attack, slow recovery and a single gain for both ears.
            let peak = out[0].abs().max(out[1].abs());
            let bound = CEILING / peak.max(CEILING);
            self.limiter = mix(self.limiter, 1.0, self.recovery).min(bound);
            for (s, v) in frame.iter_mut().zip(out) {
                *s = (v * self.limiter * 32768.0).round() as i16;
            }
        }
    }
}

// Never expose pointers to Java. Each stream has its own lock, so unrelated
// audio threads only share the registry for a lookup, never for rendering.
type Stream = Arc<Mutex<Engine>>;
struct Registry {
    next: i64,
    open: Vec<(i64, Stream)>,
}

static STREAMS: Mutex<Registry> = Mutex::new(Registry {
    next: 1,
    open: Vec::new(),
});

fn stream(id: i64) -> Option<Stream> {
    let registry = STREAMS.lock().ok()?;
    registry
        .open
        .iter()
        .find(|s| s.0 == id)
        .map(|s| s.1.clone())
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ViperDsp_createEngine(
    env: JNIEnv,
    _: JClass,
    rate: jint,
) -> jlong {
    bridge(env, |env| {
        if !(8000..=192000).contains(&rate) {
            env.throw_new("java/lang/IllegalArgumentException", "Invalid sample rate")?;
            return Ok(0);
        }
        let engine = Arc::new(Mutex::new(Engine::new(rate as u32)));
        let mut registry = STREAMS.lock().expect("stream registry");
        if registry.open.len() >= 16 || registry.next == i64::MAX {
            return Ok(0);
        }
        let id = registry.next;
        registry.next += 1;
        registry.open.push((id, engine));
        Ok(id)
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ViperDsp_setLevels(
    env: JNIEnv,
    _: JClass,
    id: jlong,
    levels: JIntArray,
) {
    bridge(env, |env| {
        let Some(engine) = stream(id) else {
            return env.throw_new("java/lang/IllegalStateException", "Closed DSP stream");
        };
        if levels.is_null() || env.get_array_length(&levels)? != LEVELS as i32 {
            return env.throw_new(
                "java/lang/IllegalArgumentException",
                "Expected seven levels",
            );
        }
        let mut values = [0; LEVELS];
        env.get_int_array_region(&levels, 0, &mut values)?;
        if values.iter().any(|v| !(0..=100).contains(v)) {
            return env.throw_new("java/lang/IllegalArgumentException", "Invalid DSP level");
        }
        engine.lock().expect("stream").configure(values);
        Ok(())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ViperDsp_render(
    env: JNIEnv,
    _: JClass,
    id: jlong,
    samples: JShortArray,
    count: jint,
) {
    bridge(env, |env| {
        let Some(engine) = stream(id) else {
            return env.throw_new("java/lang/IllegalStateException", "Closed DSP stream");
        };
        if samples.is_null()
            || count < 0
            || count & 1 != 0
            || count > env.get_array_length(&samples)?
        {
            return env.throw_new("java/lang/IllegalArgumentException", "Invalid PCM region");
        }
        let mut engine = engine.lock().expect("stream");
        if engine.bypass() {
            return Ok(());
        }
        // Bounded stack space and no long-lived pinning of the JVM audio buffer.
        let mut block = [0_i16; 2048];
        let mut start = 0;
        while start < count {
            let n = (count - start).min(block.len() as i32);
            let region = &mut block[..n as usize];
            env.get_short_array_region(&samples, start, region)?;
            engine.process(region);
            env.set_short_array_region(&samples, start, region)?;
            start += n;
        }
        Ok(())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ViperDsp_releaseEngine(
    env: JNIEnv,
    _: JClass,
    id: jlong,
) {
    bridge(env, |_| {
        let mut registry = STREAMS.lock().expect("stream registry");
        if let Some(i) = registry.open.iter().position(|s| s.0 == id) {
            let stream = registry.open.swap_remove(i);
            drop(registry);
            drop(stream);
        }
        Ok(())
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    const RATE: u32 = 48_000;

    fn tone(rate: u32, hz: f32, peak: f32, anti: bool) -> Vec<i16> {
        (0..rate / 4)
            .flat_map(|i| {
                let t = i as f32 / rate as f32;
                let v = ((std::f32::consts::TAU * hz * t).sin() * peak) as i16;
                [v, if anti { -v } else { v }]
            })
            .collect()
    }

    fn rms(samples: &[i16]) -> f64 {
        let tail = &samples[samples.len() / 2..];
        (tail.iter().map(|&x| f64::from(x).powi(2)).sum::<f64>() / tail.len() as f64).sqrt()
    }

    fn response(effect: usize, hz: f32, peak: f32, anti: bool) -> f64 {
        let mut dsp = Engine::new(RATE);
        let mut values = [0; LEVELS];
        values[effect] = 100;
        dsp.configure(values);
        let mut pcm = tone(RATE, hz, peak, anti);
        let input = rms(&pcm);
        dsp.process(&mut pcm);
        rms(&pcm) / input
    }

    #[test]
    fn bass_clarity_and_compression_follow_signal() {
        assert!(response(0, 42.0, 8000., false) > 1.8);
        assert!((response(0, 2000.0, 8000., false) - 1.0).abs() < 0.01);
        assert!(response(1, 12000.0, 8000., false) > 1.3);
        assert!((response(1, 100.0, 8000., false) - 1.0).abs() < 0.01);
        assert!(response(2, 500.0, 1500., false) > 1.2);
        assert!(response(2, 500.0, 25500., false) < 0.8);
    }

    #[test]
    fn surround_preserves_center_and_expands_sides() {
        assert!((response(3, 300.0, 5000., false) - 1.0).abs() < 0.001);
        assert!((response(3, 300.0, 5000., true) - 2.0).abs() < 0.001);
    }

    #[test]
    fn tube_and_spectrum_generate_harmonics() {
        for (index, hz) in [(4, 1000.), (6, 5000.)] {
            let mut dsp = Engine::new(RATE);
            let mut values = [0; LEVELS];
            values[index] = 100;
            dsp.configure(values);
            let mut pcm = tone(RATE, hz, 16000., false);
            dsp.process(&mut pcm);
            let mut bins = [0.0; 2];
            let mut dc = 0.0;
            let tail = &pcm[pcm.len() / 2..];
            for (i, x) in tail.iter().step_by(2).enumerate() {
                let t = i as f64 / f64::from(RATE);
                let (s, c) = (2.0 * std::f64::consts::TAU * f64::from(hz) * t).sin_cos();
                bins[0] += f64::from(*x) * s;
                bins[1] += f64::from(*x) * c;
                dc += f64::from(*x);
            }
            let frames = (tail.len() / 2) as f64;
            assert!(bins[0].hypot(bins[1]) / frames > 30.0);
            assert!((dc / frames).abs() < 4.0);
        }
    }

    #[test]
    fn delay_tail_is_stereo_and_clears_on_bypass() {
        let mut dsp = Engine::new(RATE);
        dsp.configure([0, 0, 0, 0, 0, 100, 0]);
        let mut impulse = [0_i16; 2000];
        impulse[0] = 20000;
        impulse[1] = 20000;
        dsp.process(&mut impulse);
        let mut tail = [0_i16; 16384];
        dsp.process(&mut tail);
        assert!(tail.chunks_exact(2).any(|p| p[0] != p[1]));
        dsp.configure([0; LEVELS]);
        let mut dry = [i16::MIN, i16::MAX, 0, -1];
        let original = dry;
        dsp.process(&mut dry);
        assert_eq!(dry, original);
        dsp.configure([100; LEVELS]);
        tail.fill(0);
        dsp.process(&mut tail);
        assert!(tail.iter().all(|&s| s == 0));
    }

    #[test]
    fn ramp_and_delays_are_independent_of_block_size() {
        let mut a = Engine::new(44100);
        let mut b = Engine::new(44100);
        a.configure([80; LEVELS]);
        b.configure([80; LEVELS]);
        let mut samples = tone(44100, 350.0, 14000., false);
        let mut split = samples.clone();
        a.process(&mut samples);
        for block in split.chunks_mut(166) {
            b.configure([80; LEVELS]);
            b.process(block);
        }
        assert_eq!(split, samples);
        assert_eq!(b.current, [0.8; LEVELS]);
        b.configure([25; LEVELS]);
        b.process(&mut samples[..2]);
        assert!((b.current[0] - 0.8).abs() < 0.002);
    }

    #[test]
    fn sustained_full_scale_and_rapid_changes_stay_bounded() {
        for rate in [8000, 16000, 32000, 44100, RATE, 96000, 192000] {
            let mut dsp = Engine::new(rate);
            let mut input = tone(rate, 70.0, 32767., false);
            for (i, frame) in input.chunks_exact_mut(2).enumerate() {
                if i % 101 == 0 {
                    frame.copy_from_slice(&[i16::MIN, i16::MAX]);
                }
            }
            let mut samples = input.clone();
            for level in [100, 93, 1, 100] {
                dsp.configure([level; LEVELS]);
                samples.copy_from_slice(&input);
                dsp.process(&mut samples);
                assert!(samples.iter().all(|&x| x.unsigned_abs() <= 30934));
                assert!((2000.0..=31000.0).contains(&rms(&samples)));
            }
        }
    }
}
