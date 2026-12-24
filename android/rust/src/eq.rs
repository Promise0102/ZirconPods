//! Phone-side GraphicEQ import and DynamicsProcessing parameter generation.
//! Neither path reads files, follows references, or writes to a Bluetooth device.
use crate::bridge;
use jni::{
    errors::{Error, Result as JniResult},
    objects::{JClass, JDoubleArray, JIntArray, JObjectArray, JString},
    sys::{jdoubleArray, jfloatArray},
    JNIEnv,
};

pub(crate) const BAND_COUNT: usize = 10;
const FREQUENCIES: [f64; BAND_COUNT] = [
    20., 100., 300., 500., 1000., 2000., 3000., 5000., 8000., 15000.,
];
const MAX_POINTS: usize = 512;
const MAX_BYTES: usize = 128 * 1024;
type Gains = [i32; BAND_COUNT];
type Point = (f64, f64);

pub(crate) fn valid_gains(gains: &[i32]) -> bool {
    gains.len() == BAND_COUNT && gains.iter().all(|gain| (-6..=6).contains(gain))
}

// Points are always nonempty and sorted by positive frequency.
fn interpolate(points: &[Point], hz: f64) -> f64 {
    if hz <= points[0].0 {
        return points[0].1;
    }
    for pair in points.windows(2) {
        let (low, left) = pair[0];
        let (high, right) = pair[1];
        if hz <= high {
            let ratio = (hz / low).ln() / (high / low).ln();
            return left + ratio * (right - left);
        }
    }
    points[points.len() - 1].1
}

fn controls(gains: &Gains) -> [Point; BAND_COUNT] {
    std::array::from_fn(|i| (FREQUENCIES[i], gains[i] as f64))
}

fn headroom(gains: &Gains) -> f32 {
    -gains.iter().copied().fold(0, i32::max) as f32
}

fn valid_band(band: i32, count: i32) -> bool {
    (10..=128).contains(&count) && (0..count).contains(&band)
}

fn cutoff(band: i32, count: i32) -> f32 {
    (20.0 * 1000_f64.powf((band + 1) as f64 / count as f64)) as f32
}

// The center uses the same rounded f32 cutoff values that Android receives.
fn gain(points: &[Point], low: f32, high: f32) -> f32 {
    let hz = if low == 0.0 {
        20.0
    } else {
        (f64::from(low) * f64::from(high)).sqrt()
    };
    interpolate(points, hz) as f32
}

fn render(gains: &Gains, count: i32) -> Vec<f32> {
    let points = controls(gains);
    let mut plan = Vec::with_capacity(1 + 2 * count as usize);
    plan.push(headroom(gains));
    let mut low = 0.0;
    for band in 0..count {
        let high = cutoff(band, count);
        plan.push(high);
        plan.push(gain(&points, low, high));
        low = high;
    }
    plan
}

struct Curve {
    metadata: [String; 3],
    gains: Gains,
    points: usize,
    scale: f64,
    preamp: Option<f64>,
}

// Java's trim() removes U+0000 through U+0020. Metadata limits are in UTF-16
// code units; never leave half a surrogate pair at the cutoff.
fn trim(value: &str) -> &str {
    value.trim_matches(|c| c <= ' ')
}

fn clean(value: &str, limit: usize) -> String {
    let cleaned = value.replace(|c: char| c.is_ascii_control(), " ");
    let mut units = 0;
    trim(&cleaned)
        .chars()
        .take_while(|ch| {
            units += ch.len_utf16();
            units <= limit
        })
        .collect()
}

fn number(value: &str) -> Option<f64> {
    // The float parser also knows NaN and infinities. Only decimal/scientific
    // tokens are allowed here. Overflow is checked by the caller.
    if !value
        .bytes()
        .all(|b| matches!(b, b'0'..=b'9' | b'-' | b'+' | b'.' | b'e' | b'E'))
    {
        return None;
    }
    value.parse().ok()
}

fn space(c: char) -> bool {
    c.is_ascii_whitespace() || c == '\u{000b}'
}

fn parse_points(text: &str) -> Result<Vec<Point>, &'static str> {
    const INVALID: &str = "频率/增益数据格式错误";
    let mut points = Vec::new();
    for pair in text.strip_suffix(';').unwrap_or(text).split(';') {
        let mut parts = pair.split(space).filter(|s| !s.is_empty());
        let hz = parts.next().and_then(number).ok_or(INVALID)?;
        let db = parts.next().and_then(number).ok_or(INVALID)?;
        if parts.next().is_some() {
            return Err(INVALID);
        }
        if !(1.0..=48000.0).contains(&hz) || !db.is_finite() || db.abs() > 60.0 {
            return Err("频率或增益超出允许范围");
        }
        if points.last().is_some_and(|&(last, _)| hz <= last) {
            return Err("频率必须严格递增，不能重复");
        }
        if points.len() >= MAX_POINTS {
            return Err("最多支持512个曲线点");
        }
        points.push((hz, db));
    }
    if points.len() < 2 {
        return Err("曲线至少需要两个频率点");
    }
    Ok(points)
}

fn parse(text: &str, fallback: &str) -> Result<Curve, &'static str> {
    const UNSUPPORTED: &str = "仅支持GraphicEQ文本；不支持Filter、Include或其他指令";
    if text.len() > MAX_BYTES {
        return Err("文件为空或超过128KiB");
    }
    let mut metadata = [
        clean(fallback, 40),
        "本地文件（来源未声明）".to_owned(),
        "未声明".to_owned(),
    ];
    let mut graphic = None;
    let mut preamp = None;
    for raw in text.strip_prefix('\u{feff}').unwrap_or(text).lines() {
        let line = trim(raw);
        if line.is_empty() {
            continue;
        }
        if let Some(comment) = line.strip_prefix('#') {
            if let Some((key, value)) = comment.split_once(':') {
                match trim(key).to_ascii_lowercase().as_str() {
                    "name" => metadata[0] = clean(value, 40),
                    "source" => metadata[1] = clean(value, 240),
                    "license" => metadata[2] = clean(value, 80),
                    _ => {}
                }
            }
            continue;
        }
        let content = line.split_once('#').map_or(line, |(content, _)| content);
        let (key, arg) = content.split_once(':').ok_or(UNSUPPORTED)?;
        let key = key.trim_end_matches(space);
        let arg = trim(arg);
        if key.eq_ignore_ascii_case("GraphicEQ") {
            if graphic.replace(arg).is_some() {
                return Err("一个文件只支持一条GraphicEQ曲线");
            }
        } else if key.eq_ignore_ascii_case("Preamp") && preamp.is_none() {
            let lower = arg.to_ascii_lowercase();
            let value = lower.strip_suffix("db").ok_or(UNSUPPORTED)?;
            let db = number(value.trim_end_matches(space)).ok_or(UNSUPPORTED)?;
            if !db.is_finite() || db.abs() > 60.0 {
                return Err("Preamp数值无效");
            }
            preamp = Some(db);
        } else {
            return Err(UNSUPPORTED);
        }
    }
    let raw = graphic
        .filter(|s| !s.is_empty())
        .ok_or("未找到GraphicEQ: 频率 增益; ...")?;
    let points = parse_points(raw)?;
    let sampled = FREQUENCIES.map(|hz| interpolate(&points, hz));
    let peak = sampled.iter().fold(0_f64, |peak, db| peak.max(db.abs()));
    let scale = if peak > 6.0 { 6.0 / peak } else { 1.0 };
    // Java Math.round rounds half ties towards +infinity, including negatives.
    let gains = sampled.map(|db| {
        let x = db * scale;
        let floor = x.floor();
        floor as i32 + i32::from(x - floor >= 0.5)
    });
    if metadata[0].is_empty() {
        metadata[0] = "导入音效".to_owned();
    }
    Ok(Curve {
        metadata,
        gains,
        points: points.len(),
        scale,
        preamp,
    })
}

fn invalid<T>(env: &mut JNIEnv, message: &str) -> JniResult<T> {
    env.throw_new("java/lang/IllegalArgumentException", message)?;
    Err(Error::JavaException)
}

fn read_gains(env: &mut JNIEnv, array: &JIntArray) -> JniResult<Gains> {
    let mut gains = [0; BAND_COUNT];
    if array.is_null() || env.get_array_length(array)? != BAND_COUNT as i32 {
        return invalid(env, "invalid EQ curve");
    }
    env.get_int_array_region(array, 0, &mut gains)?;
    if !valid_gains(&gains) {
        return invalid(env, "invalid EQ curve");
    }
    Ok(gains)
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_PhoneEqCurve_frequencies(
    env: JNIEnv,
    _: JClass,
) -> jdoubleArray {
    bridge(env, |env| {
        let result = env.new_double_array(BAND_COUNT as i32)?;
        env.set_double_array_region(&result, 0, &FREQUENCIES)?;
        Ok(result.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_PhoneEqCurve_interpolate(
    env: JNIEnv,
    _: JClass,
    gains: JIntArray,
    hz: f64,
) -> f32 {
    bridge(env, |env| {
        if !hz.is_finite() || hz <= 0.0 {
            return invalid(env, "invalid EQ curve/frequency");
        }
        Ok(interpolate(&controls(&read_gains(env, &gains)?), hz) as f32)
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_PhoneEqCurve_cutoff(
    env: JNIEnv,
    _: JClass,
    band: i32,
    count: i32,
) -> f32 {
    bridge(env, |env| {
        if !valid_band(band, count) {
            return invalid(env, "invalid band");
        }
        Ok(cutoff(band, count))
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_PhoneEqCurve_gain(
    env: JNIEnv,
    _: JClass,
    gains: JIntArray,
    band: i32,
    count: i32,
) -> f32 {
    bridge(env, |env| {
        if !valid_band(band, count) {
            return invalid(env, "invalid band");
        }
        let low = if band == 0 {
            0.0
        } else {
            cutoff(band - 1, count)
        };
        Ok(gain(
            &controls(&read_gains(env, &gains)?),
            low,
            cutoff(band, count),
        ))
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_PhoneEqCurve_headroom(
    env: JNIEnv,
    _: JClass,
    gains: JIntArray,
) -> f32 {
    bridge(env, |env| Ok(headroom(&read_gains(env, &gains)?)))
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_PhoneEqCurve_render(
    env: JNIEnv,
    _: JClass,
    gains: JIntArray,
    count: i32,
) -> jfloatArray {
    bridge(env, |env| {
        if !valid_band(0, count) {
            return invalid(env, "invalid band");
        }
        let plan = render(&read_gains(env, &gains)?, count);
        let result = env.new_float_array(plan.len() as i32)?;
        env.set_float_array_region(&result, 0, &plan)?;
        Ok(result.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_GraphicEqFile_read(
    env: JNIEnv,
    _: JClass,
    text: JString,
    fallback: JString,
    metadata: JObjectArray,
    gains: JIntArray,
    details: JDoubleArray,
) {
    bridge(env, |env| {
        let text: String = env.get_string(&text)?.into();
        let fallback: String = env.get_string(&fallback)?.into();
        let curve = match parse(&text, &fallback) {
            Ok(curve) => curve,
            Err(message) => return invalid(env, message),
        };
        for (index, value) in curve.metadata.iter().enumerate() {
            let item = env.new_string(value)?;
            env.set_object_array_element(&metadata, index as i32, item)?;
        }
        env.set_int_array_region(&gains, 0, &curve.gains)?;
        env.set_double_array_region(
            &details,
            0,
            &[
                curve.points as f64,
                curve.scale,
                curve.preamp.unwrap_or(f64::NAN),
            ],
        )
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn scales_after_mapping_and_keeps_preamp_as_metadata() {
        let c = parse(
            "\u{feff}# Name: 人声\r\nPreamp: -4.5 dB\r\nGraphicEQ: 20 -12; 500 +6.; 1.5e4 12;",
            "",
        )
        .unwrap();
        assert_eq!(c.metadata[0], "人声");
        assert_eq!(c.preamp, Some(-4.5));
        assert_eq!(c.scale, 0.5);
        assert_eq!([c.gains[0], c.gains[3], c.gains[9]], [-6, 3, 6]);
    }

    #[test]
    fn negative_ties_round_toward_positive_infinity() {
        let c = parse("GraphicEQ: 20 -1.5; 100 -.5; 300 .5; 500 1.5", "").unwrap();
        assert_eq!(&c.gains[..4], &[-1, 0, 1, 2]);
    }

    #[test]
    fn plan_covers_all_android_band_counts_without_clipping() {
        let gains = [-6, 0, 2, 6, 1, 0, -2, 1, 1, -5];
        for count in 10..=128 {
            let plan = render(&gains, count);
            assert_eq!(plan.len(), 1 + 2 * count as usize);
            assert_eq!(plan[0], -6.0);
            let mut previous = 0.0;
            for pair in plan[1..].chunks_exact(2) {
                assert!(pair[0] > previous);
                assert!(pair[1] + plan[0] <= 0.0);
                previous = pair[0];
            }
            assert_eq!(previous, 20000.0);
        }
    }

    #[test]
    fn parser_rejects_invalid_input_without_following_directives() {
        for text in [
            "GraphicEQ: 20 3; 100 1\nInclude: other.txt",
            "GraphicEQ: 20 0; 100 1e9999",
            "GraphicEQ: 20 0; 100 NaN",
            "GraphicEQ: 20 0; 20 1",
            "GraphicEQ: 20 0; 100 1;;",
            "Preamp: 61 dB\nGraphicEQ: 20 0; 100 1",
            "Preamp: 字\nGraphicEQ: 20 0; 100 1",
        ] {
            assert!(parse(text, "").is_err());
        }
    }
}
