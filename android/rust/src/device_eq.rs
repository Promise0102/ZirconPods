//! Shared V2 hardware EQ. Kept separate from phone EQ. An ordinary ACK cannot
//! confirm a curve or trigger a request to select the custom mode.
use crate::bridge;
use crate::eq::{valid_gains, BAND_COUNT};
use jni::errors::Result as JniResult;
use jni::objects::{JByteArray, JClass, JIntArray};
use jni::sys::{jboolean, jbyteArray, jint, jintArray};
use jni::JNIEnv;

const CUSTOM_MODE: u8 = 4;
type Gains = [i32; BAND_COUNT];

/// EqData.fromFormat 0xbb95a4. Reject unknown layouts and out-of-range data.
pub(crate) fn parse(block: &[u8]) -> Option<Gains> {
    if block.len() != BAND_COUNT + 1 || block[0] != 0x3e {
        return None;
    }
    let gains = std::array::from_fn(|index| {
        let byte = block[index + 1];
        let magnitude = i32::from(byte & 0x7f);
        if byte & 0x80 == 0 {
            magnitude
        } else {
            -magnitude
        }
    });
    valid_gains(&gains).then_some(gains)
}

// intToEqList 0xd56930 uses sign-magnitude bytes with 1 dB steps.
fn encode(gains: &Gains) -> Option<[u8; BAND_COUNT + 1]> {
    if !valid_gains(gains) {
        return None;
    }
    let mut bytes = [0x3e; BAND_COUNT + 1];
    for (byte, &gain) in bytes[1..].iter_mut().zip(gains) {
        *byte = gain.unsigned_abs() as u8 | if gain < 0 { 0x80 } else { 0 };
    }
    Some(bytes)
}

// Stable codes for the Java Phase enum. The application retains this snapshot
// per connection, never a native pointer or a process-wide transaction.
const IDLE: i32 = 0;
const READING: i32 = 1;
const READY: i32 = 2;
const VERIFYING: i32 = 3;
const SELECTING: i32 = 4;
const CONFIRMED: i32 = 5;
const MISMATCH: i32 = 6;
const TIMEOUT: i32 = 7;
type Snapshot = [i32; BAND_COUNT + 1];

fn busy(phase: i32) -> bool {
    matches!(phase, READING | VERIFYING | SELECTING)
}

enum Event {
    Read(bool),
    Apply(bool, Option<Gains>, Option<Gains>),
    Bands(Option<Gains>),
    Mode(i32),
    Timeout,
    Reset,
}

/// Read/apply return whether the operation started. A bands event returns
/// true only once, when a matching readback authorizes mode selection.
fn step(state: &mut Snapshot, event: Event) -> bool {
    let phase = state[0];
    match event {
        Event::Reset => state.fill(IDLE),
        Event::Read(true) if !busy(phase) => {
            state.fill(0);
            state[0] = READING;
            return true;
        }
        Event::Apply(true, Some(reported), Some(desired))
            if !busy(phase) && valid_gains(&reported) && valid_gains(&desired) =>
        {
            state[1..].copy_from_slice(&desired);
            state[0] = VERIFYING;
            return true;
        }
        Event::Bands(Some(reported)) if valid_gains(&reported) => match phase {
            READING => state[0] = READY,
            VERIFYING | SELECTING | CONFIRMED if state[1..] != reported => state[0] = MISMATCH,
            VERIFYING => {
                state[0] = SELECTING;
                return true;
            }
            _ => {}
        },
        Event::Mode(value) if phase == SELECTING && value == i32::from(CUSTOM_MODE) => {
            state[0] = CONFIRMED
        }
        Event::Mode(value) if phase == CONFIRMED && value != i32::from(CUSTOM_MODE) => {
            state.fill(0);
            state[0] = READY;
        }
        Event::Timeout if busy(phase) => state[0] = TIMEOUT,
        _ => {}
    }
    false
}

fn read_ints<const N: usize>(env: &JNIEnv, array: &JIntArray) -> JniResult<Option<[i32; N]>> {
    if array.is_null() || env.get_array_length(array)? != N as jint {
        return Ok(None);
    }
    let mut result = [0; N];
    env.get_int_array_region(array, 0, &mut result)?;
    Ok(Some(result))
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_CustomEqProtocol_query(
    env: JNIEnv,
    _: JClass,
) -> jbyteArray {
    bridge(env, |env| {
        Ok(env.byte_array_from_slice(&[0xfa, 0x3e])?.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_CustomEqProtocol_queryMode(
    env: JNIEnv,
    _: JClass,
) -> jbyteArray {
    bridge(env, |env| {
        Ok(env.byte_array_from_slice(&[0xfa, 0x2a])?.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_CustomEqProtocol_select(
    env: JNIEnv,
    _: JClass,
) -> jbyteArray {
    bridge(env, |env| {
        Ok(env.byte_array_from_slice(&[0x2a, CUSTOM_MODE])?.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_CustomEqProtocol_valid(
    env: JNIEnv,
    _: JClass,
    input: JIntArray,
) -> jboolean {
    bridge(env, |env| {
        let gains: Option<Gains> = read_ints(env, &input)?;
        Ok(gains.is_some_and(|gains| valid_gains(&gains)).into())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_CustomEqProtocol_parse(
    env: JNIEnv,
    _: JClass,
    input: JByteArray,
) -> jintArray {
    bridge(env, |env| {
        if !input.is_null() && env.get_array_length(&input)? == (BAND_COUNT + 1) as jint {
            if let Some(gains) = parse(&env.convert_byte_array(&input)?) {
                let array = env.new_int_array(BAND_COUNT as jint)?;
                env.set_int_array_region(&array, 0, &gains)?;
                return Ok(array.into_raw());
            }
        }
        Ok(std::ptr::null_mut())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_CustomEqProtocol_write(
    env: JNIEnv,
    _: JClass,
    input: JIntArray,
) -> jbyteArray {
    bridge(env, |env| {
        if let Some(bytes) = read_ints(env, &input)?.as_ref().and_then(encode) {
            return Ok(env.byte_array_from_slice(&bytes)?.into_raw());
        }
        env.throw_new(
            "java/lang/IllegalArgumentException",
            "EQ requires ten integer gains from -6 to +6 dB",
        )?;
        Ok(std::ptr::null_mut())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_CustomEqTransaction_isBusy(
    _: JNIEnv,
    _: JClass,
    phase: jint,
) -> jboolean {
    busy(phase).into()
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_CustomEqTransaction_transition(
    env: JNIEnv,
    _: JClass,
    state: JIntArray,
    event: jint,
    arg: jint,
    reported: JIntArray,
    desired: JIntArray,
) -> jboolean {
    bridge(env, |env| {
        let Some(mut snapshot) = read_ints(env, &state)? else {
            env.throw_new(
                "java/lang/IllegalArgumentException",
                "bad EQ transaction state",
            )?;
            return Ok(0);
        };
        let event = match event {
            0 => Event::Read(arg == 1),
            1 => Event::Apply(
                arg == 1,
                read_ints(env, &reported)?,
                read_ints(env, &desired)?,
            ),
            2 => Event::Bands(read_ints(env, &reported)?),
            3 => Event::Mode(arg),
            4 => Event::Timeout,
            5 => Event::Reset,
            _ => return Ok(0),
        };
        let signal = step(&mut snapshot, event);
        env.set_int_array_region(&state, 0, &snapshot)?;
        Ok(signal.into())
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn signed_curve_range_and_invalid_frames() {
        for n in -6..=6 {
            let gains = [n; BAND_COUNT];
            assert_eq!(parse(&encode(&gains).unwrap()), Some(gains));
        }
        assert!(encode(&[i32::MIN; BAND_COUNT]).is_none());
        assert!(parse(&[0xfe, 0]).is_none());
        assert!(parse(&[0x3e; BAND_COUNT + 1]).is_none());
        assert!(parse(&[0; BAND_COUNT + 1]).is_none());
    }

    #[test]
    fn readback_must_match_until_mode_confirmation() {
        let mut state = [IDLE; BAND_COUNT + 1];
        let baseline = Some([0; BAND_COUNT]);
        let desired = Some([3; BAND_COUNT]);
        assert!(!step(&mut state, Event::Apply(true, None, desired)));
        assert!(!step(
            &mut state,
            Event::Apply(true, baseline, Some([10; BAND_COUNT]))
        ));
        assert!(step(&mut state, Event::Apply(true, baseline, desired)));
        assert!(!step(&mut state, Event::Bands(None)));
        assert!(step(&mut state, Event::Bands(desired)));
        assert!(!step(&mut state, Event::Bands(desired)));
        assert!(!step(&mut state, Event::Bands(baseline)));
        step(&mut state, Event::Mode(4));
        assert_eq!(state[0], MISMATCH);
    }

    #[test]
    fn late_replies_cannot_resurrect_old_request() {
        let mut state = [IDLE; BAND_COUNT + 1];
        let curve = Some([-2; BAND_COUNT]);
        for end in [Event::Timeout, Event::Reset] {
            assert!(step(&mut state, Event::Apply(true, curve, curve)));
            step(&mut state, end);
            assert!(!step(&mut state, Event::Bands(curve)));
            step(&mut state, Event::Mode(4));
            assert!(matches!(state[0], TIMEOUT | IDLE));
        }
    }
}
