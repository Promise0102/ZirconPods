//! ROSE Zircon RFCOMM protocol. Frame parsing and settings conversion are
//! independent of Android. The JNI adapter below transfers only owned values.
//! Addresses refer to the ARM64 RoseLink libapp.so used to recover the format.

use jni::objects::{JByteArray, JClass, JObject, JString, JValue};
use jni::sys::{jboolean, jbyteArray, jint, jobjectArray};
use jni::JNIEnv;

const MAX_FRAME: usize = 4096;
const GESTURES: [&str; 8] = [
    "left_single",
    "left_double",
    "left_triple",
    "left_long",
    "right_single",
    "right_double",
    "right_triple",
    "right_long",
];

// getInfo 0xee6194. In particular, do not add experimental EQ probing here.
const QUERY: &[u8] = &[
    0xfa, 0x01, 0x07, 0x08, 0x09, 0x0c, 0x0d, 0x0e, 0x12, 0x2a, 0x2b, 0x2c, 0x2d, 0x2e, 0x2f, 0x31,
    0x32, 0x33, 0x36, 0x37, 0x38, 0x39, 0x3a, 0x3b, 0x3c, 0x3d, 0x3f, 0x45, 0x46, 0x49,
];

fn checksum(bytes: &[u8]) -> u8 {
    bytes.iter().copied().fold(0, u8::wrapping_add)
}

// Sender.transform 0xef9ee0, checksum 0x7d1554.
fn frame(sequence: i32, payload: &[u8]) -> Option<Vec<u8>> {
    let sequence = u8::try_from(sequence).ok()?;
    let length = u8::try_from(payload.len()).ok()?;
    if length == 0 {
        return None;
    }
    let mut bytes = Vec::with_capacity(payload.len() + 5);
    bytes.extend_from_slice(&[0xff, sequence, length]);
    bytes.extend_from_slice(payload);
    bytes.push(checksum(&bytes));
    bytes.push(0xaa);
    Some(bytes)
}

fn command(key: &str, value: i32) -> Option<Vec<u8>> {
    let value = u8::try_from(value).ok()?;
    Some(match (key, value) {
        ("noise", 1..=4) => vec![0x09, value],
        // DeviceDeepAncIntent 0x78e89c, off returns to ordinary mode.
        ("deep_anc", 0..=1) => vec![0x09, if value == 1 { 6 } else { 2 }],
        // setAncLine 0x7d0ff8: ANC / wind / ordinary / transparency.
        ("anc_cycle", 0..=15) if value.count_ones() >= 2 => {
            vec![
                0x36,
                value & 1,
                (value >> 1) & 1,
                (value >> 2) & 1,
                value >> 3,
            ]
        }
        ("eq", 0..=2) => vec![0x2a, value],
        ("codec", 0..=3) => vec![0x2b, value],
        ("volume_limit", 0..=6) => vec![0x46, value],
        ("prompt_volume", 0..=5) => vec![0x2e, value],
        ("find", 1..=4) => vec![0x2f, value],
        ("game", 0..=1) => vec![0x0e, value],
        ("wear", 0..=1) => vec![0x08, 1 - value],
        ("touch", 0..=1) => vec![0x07, 1 - value],
        ("multipoint", 0..=1) => vec![0x32, value],
        // setTouchKey 0xc30eec: one-based gesture number followed by action.
        (_, 0..=8) => {
            let index = GESTURES.iter().position(|&name| name == key)?;
            vec![0x01, index as u8 + 1, value]
        }
        _ => return None,
    })
}

#[derive(Debug, PartialEq, Eq)]
enum Reading {
    Setting(&'static str, i32),
    Batteries(i32, i32, i32),
    Firmware(String),
    Curve([i32; 10]),
}

fn battery(byte: u8) -> i32 {
    // handleBatteryData 0xf095e8: high bit indicates an earbud in its case.
    match byte & 0x7f {
        n @ 0..=100 => n.into(),
        _ => -1,
    }
}

/// Interpret exactly one verified TV block. The valid receive and transmit
/// ranges differ, e.g. the device can report additional find and codec values.
fn readings(block: &[u8]) -> Vec<Reading> {
    use Reading::*;
    let reading = match *block {
        [0x01, ref pairs @ ..] if pairs.len() % 2 == 0 => {
            // handleKeyData 0xf09490 ignores unsupported pairs individually.
            return pairs
                .chunks_exact(2)
                .filter_map(|pair| match pair {
                    [gesture @ 1..=8, action @ 0..=8] => {
                        Some(Setting(GESTURES[*gesture as usize - 1], i32::from(*action)))
                    }
                    _ => None,
                })
                .collect();
        }
        [0x0c, left, right, case, ..] => Batteries(battery(left), battery(right), battery(case)),
        [0x0d, major, minor, patch, ..] => Firmware(format!("{major}.{minor}.{patch}")),
        [0x09, mode @ 1..=7] => {
            return vec![
                Setting("noise", mode.into()),
                Setting("deep_anc", i32::from(mode == 6)),
            ]
        }
        [0x2a, preset] => Setting("eq", preset.into()),
        [0x2a, hi, lo] => Setting("eq", u16::from_be_bytes([hi, lo]).into()),
        [0x2b, n @ 0..=6] => Setting("codec", n.into()),
        [0x46, n @ 0..=6] => Setting("volume_limit", n.into()),
        [0x2e, n @ 0..=5] => Setting("prompt_volume", n.into()),
        [0x2f, n @ 1..=6] => Setting("find", n.into()),
        [0x0e, n @ 0..=1] => Setting("game", n.into()),
        [0x32, n @ 0..=1] => Setting("multipoint", n.into()),
        [0x08, n @ 0..=1] => Setting("wear", (1 - n).into()),
        [0x07, n @ 0..=1] => Setting("touch", (1 - n).into()),
        [0x36, a @ 0..=1, b @ 0..=1, c @ 0..=1, d @ 0..=1] if a + b + c + d >= 2 => {
            Setting("anc_cycle", (a | (b << 1) | (c << 2) | (d << 3)).into())
        }
        [0x3e, ..] => {
            return crate::device_eq::parse(block)
                .map(Curve)
                .into_iter()
                .collect()
        }
        _ => return Vec::new(), // Includes FE 00 ACK. Never infer a setting from it.
    };
    vec![reading]
}

#[derive(Debug, PartialEq, Eq)]
enum Packet {
    Partial,
    Invalid,
    Verified(usize),
}

// FrameDecoder.frameLength 0xf0d038, isValidPacket 0xf0cc34. An AA within
// a value is data. Only inspect the trailer at a complete LTV boundary.
fn packet(bytes: &[u8]) -> Packet {
    let mut pos = 2;
    while pos <= MAX_FRAME - 2 {
        let Some(&len) = bytes.get(pos) else {
            return Packet::Partial;
        };
        pos += 1 + usize::from(len);
        if len == 0 || pos > MAX_FRAME - 2 {
            return Packet::Invalid;
        }
        if pos + 1 >= bytes.len() {
            return Packet::Partial;
        }
        if bytes[pos + 1] == 0xaa {
            let sum = checksum(&bytes[2..pos]);
            let full = sum.wrapping_add(bytes[0]).wrapping_add(bytes[1]);
            return if bytes[pos] == sum || bytes[pos] == full {
                Packet::Verified(pos + 2)
            } else {
                Packet::Invalid
            };
        }
    }
    Packet::Invalid
}

/// The caller supplies one bounded pending tail plus a fresh bounded chunk.
/// Search beyond incomplete headers to recover after noise. A later verified
/// frame supersedes every earlier partial candidate.
fn decode(bytes: &[u8]) -> (&[u8], Vec<&[u8]>) {
    let mut blocks = Vec::new();
    let mut start = 0;
    let mut tail = &bytes[bytes.len()..];
    while start < bytes.len() {
        if matches!(bytes[start], 0xdd | 0xff) {
            let candidate = &bytes[start..];
            match packet(candidate) {
                Packet::Partial if tail.is_empty() => tail = candidate,
                Packet::Verified(end) => {
                    let mut pos = 2;
                    while pos < end - 2 {
                        let next = pos + 1 + usize::from(candidate[pos]);
                        blocks.push(&candidate[pos + 1..next]);
                        pos = next;
                    }
                    start += end;
                    tail = &[];
                    continue;
                }
                _ => {}
            }
        }
        start += 1;
    }
    (tail, blocks)
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ZirconProtocol_query(
    env: JNIEnv,
    _: JClass,
) -> jbyteArray {
    crate::bridge(env, |env| Ok(env.byte_array_from_slice(QUERY)?.into_raw()))
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ZirconProtocol_frame(
    env: JNIEnv,
    _: JClass,
    sequence: jint,
    payload: JByteArray,
) -> jbyteArray {
    crate::bridge(env, |env| {
        if !payload.is_null() && env.get_array_length(&payload)? <= 255 {
            if let Some(bytes) = frame(sequence, &env.convert_byte_array(&payload)?) {
                return Ok(env.byte_array_from_slice(&bytes)?.into_raw());
            }
        }
        env.throw_new(
            "java/lang/IllegalArgumentException",
            "sequence must be 0..255 and payload length 1..255",
        )?;
        Ok(std::ptr::null_mut())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ZirconProtocol_payload(
    env: JNIEnv,
    _: JClass,
    key: JString,
    value: jint,
) -> jbyteArray {
    crate::bridge(env, |env| {
        if !key.is_null() {
            let key: String = env.get_string(&key)?.into();
            if let Some(bytes) = command(&key, value) {
                return Ok(env.byte_array_from_slice(&bytes)?.into_raw());
            }
        }
        env.throw_new(
            "java/lang/IllegalArgumentException",
            "unsupported Zircon setting or value",
        )?;
        Ok(std::ptr::null_mut())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ZirconProtocol_decode(
    env: JNIEnv,
    _: JClass,
    pending: JByteArray,
    chunk: JByteArray,
) -> jobjectArray {
    crate::bridge(env, |env| {
        if env.get_array_length(&pending)? as usize > MAX_FRAME
            || env.get_array_length(&chunk)? as usize > MAX_FRAME
        {
            env.throw_new(
                "java/lang/IllegalArgumentException",
                "decoder chunk too large",
            )?;
            return Ok(std::ptr::null_mut());
        }
        let mut bytes = env.convert_byte_array(&pending)?;
        bytes.extend(env.convert_byte_array(&chunk)?);
        let (tail, blocks) = decode(&bytes);
        let result = env.new_object_array((blocks.len() + 1) as jint, "[B", JObject::null())?;
        for (index, block) in std::iter::once(tail).chain(blocks).enumerate() {
            let array = env.auto_local(env.byte_array_from_slice(block)?);
            env.set_object_array_element(&result, index as jint, &*array)?;
        }
        Ok(result.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ZirconProtocol_apply(
    env: JNIEnv,
    class: JClass,
    block: JByteArray,
    state: JObject,
) -> jboolean {
    crate::bridge(env, |env| {
        if state.is_null() || block.is_null() || env.get_array_length(&block)? > 255 {
            return Ok(0);
        }
        // These Java callbacks update the app's DeviceState on its existing
        // main thread. No object references survive the JNI call.
        let mut changed = false;
        let target = JValue::Object(&state);
        for reading in readings(&env.convert_byte_array(&block)?) {
            let update = match reading {
                Reading::Setting(key, value) => {
                    let key = env.auto_local(env.new_string(key)?);
                    env.call_static_method(
                        &class,
                        "put",
                        "(Llocal/roselink/lite/DeviceState;Ljava/lang/String;I)Z",
                        &[target, JValue::Object(&key), JValue::Int(value)],
                    )?
                }
                Reading::Batteries(l, r, c) => env.call_static_method(
                    &class,
                    "batteries",
                    "(Llocal/roselink/lite/DeviceState;III)Z",
                    &[target, JValue::Int(l), JValue::Int(r), JValue::Int(c)],
                )?,
                Reading::Firmware(version) => {
                    let text = env.new_string(version)?;
                    env.call_static_method(
                        &class,
                        "firmware",
                        "(Llocal/roselink/lite/DeviceState;Ljava/lang/String;)Z",
                        &[target, JValue::Object(&text)],
                    )?
                }
                Reading::Curve(gains) => {
                    let array = env.new_int_array(gains.len() as jint)?;
                    env.set_int_array_region(&array, 0, &gains)?;
                    env.call_static_method(
                        &class,
                        "curve",
                        "(Llocal/roselink/lite/DeviceState;[I)Z",
                        &[target, JValue::Object(&array)],
                    )?
                }
            };
            changed |= update.z()?;
        }
        Ok(jboolean::from(changed))
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn real_session_replay_at_every_split() {
        // Firmware 0.3.1: ACK, preset and battery responses. Reported FE 00
        // must never count as a successful custom EQ readback.
        let stream = [
            0xdd, 0x04, 0x02, 0xfe, 0x00, 0xe1, 0xaa, 0xdd, 0x14, 0x02, 0x2a, 0x00, 0x1d, 0xaa,
            0xdd, 0x15, 0x04, 0x0c, 0x63, 0x63, 0x50, 0x18, 0xaa,
        ];
        for split in 0..=stream.len() {
            let (tail, first) = decode(&stream[..split]);
            let next = [tail, &stream[split..]].concat();
            let (tail, second) = decode(&next);
            assert!(tail.is_empty());
            let updates: Vec<_> = first.into_iter().chain(second).flat_map(readings).collect();
            assert_eq!(
                updates,
                vec![Reading::Setting("eq", 0), Reading::Batteries(99, 99, 80)]
            );
        }
    }

    #[test]
    fn frame_size_and_single_byte_length_bounds() {
        for n in 1..=255 {
            let payload = vec![0xaa; n];
            let bytes = frame(255, &payload).unwrap();
            let (tail, blocks) = decode(&bytes);
            assert!(tail.is_empty());
            assert_eq!(blocks, vec![&payload[..]]);
        }
        assert!(frame(0, &[0; 256]).is_none());
        assert!(frame(-1, &[0]).is_none());
        assert!(frame(0, &[]).is_none());
        // Fill one maximum-sized packet with LTVs up to its final checksum.
        let mut largest = vec![0xdd, 0x42];
        for _ in 0..(MAX_FRAME - 4) / 2 {
            largest.extend_from_slice(&[1, 5]);
        }
        largest.extend_from_slice(&[checksum(&largest), 0xaa]);
        assert_eq!(packet(&largest), Packet::Verified(MAX_FRAME));
        assert_eq!(decode(&largest).1.len(), (MAX_FRAME - 4) / 2);
        largest[MAX_FRAME - 2] = 1;
        largest[MAX_FRAME - 1] = 5;
        assert_eq!(packet(&largest), Packet::Invalid);
    }

    #[test]
    fn invalid_traffic_never_leaks_partial_updates() {
        let corrupt = [0xdd, 0x22, 2, 9, 1, 2, 14, 1, 0, 0xaa];
        let (tail, blocks) = decode(&corrupt);
        assert!(tail.is_empty() && blocks.is_empty());
        let flood = [0xff; 2 * MAX_FRAME];
        let (tail, blocks) = decode(&flood);
        assert!(tail.len() < MAX_FRAME && blocks.is_empty());
        let frame = frame(1, &[9, 1]).unwrap();
        let recovered = [tail, &frame].concat();
        let (tail, blocks) = decode(&recovered);
        assert!(tail.is_empty());
        // A run of 256 FFs sums to zero and can form an extra checksummed
        // but unknown type. Only the genuine mode report can update state.
        assert_eq!(blocks.last(), Some(&&[9, 1][..]));
        assert_eq!(
            blocks.into_iter().flat_map(readings).collect::<Vec<_>>(),
            vec![
                Reading::Setting("noise", 1),
                Reading::Setting("deep_anc", 0)
            ]
        );
    }

    #[test]
    fn confirmed_values_and_send_limits() {
        assert_eq!(
            readings(&[12, 0xe4, 255, 101]),
            vec![Reading::Batteries(100, -1, -1)]
        );
        assert_eq!(
            readings(&[0x2a, 0xff, 0xfe]),
            vec![Reading::Setting("eq", 65534)]
        );
        for mode in 1..=7 {
            assert_eq!(command("noise", mode).is_some(), mode <= 4);
            assert_eq!(
                readings(&[9, mode as u8]),
                vec![
                    Reading::Setting("noise", mode),
                    Reading::Setting("deep_anc", i32::from(mode == 6))
                ]
            );
        }
        for n in -1i32..=256 {
            let valid = (0..16).contains(&n) && n.count_ones() >= 2;
            let cycle = command("anc_cycle", n);
            assert_eq!(cycle.is_some(), valid);
            if let Some(block) = cycle {
                assert_eq!(readings(&block), vec![Reading::Setting("anc_cycle", n)]);
            }
        }
    }
}
