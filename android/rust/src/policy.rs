//! Policies shared by the service, notification, QS tile and Compose views.
//! The JVM owns each user's state. No process-wide selections or native pointers
//! survive a call, so disconnects and recreated activities stay independent.

use crate::bridge;
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jfloat, jint, jintArray, jlong, jstring};
use jni::JNIEnv;

const COOLDOWN_MS: i64 = 30_000;
const COMPLETION_MS: i64 = 10_000;
const UNKNOWN: i32 = -1;
const INACTIVE: i64 = -2;
const CONNECTING: i64 = -1;

fn matches_address(remembered: &str, candidate: &str) -> bool {
    remembered.len() == 17
        && remembered.bytes().enumerate().all(|(i, c)| {
            if i % 3 == 2 {
                c == b':'
            } else {
                c.is_ascii_hexdigit()
            }
        })
        && remembered.eq_ignore_ascii_case(candidate)
}

fn ready_to_connect(enabled: bool, paused: bool, busy: bool, now: i64, last: i64) -> bool {
    enabled && !paused && !busy && (last <= 0 || now < last || now - last >= COOLDOWN_MS)
}

fn valid(mode: i32) -> bool {
    (1..=4).contains(&mode)
}

fn next_mode(connected: bool, confirmed: i32, pending: bool) -> i32 {
    if !connected || pending {
        return UNKNOWN;
    }
    match confirmed {
        1 => 4,
        4 => 3,
        3 => 2,
        2 | 6 => 1,
        _ => UNKNOWN,
    }
}

fn reported(connected: bool, mode: i32, requested: i32) -> [i32; 2] {
    if !connected {
        return [UNKNOWN, UNKNOWN];
    }
    let confirmed = if valid(mode) || mode == 6 {
        mode
    } else {
        UNKNOWN
    };
    // A late report for an earlier request cannot clear a subsequent one.
    [
        confirmed,
        if confirmed == requested {
            UNKNOWN
        } else {
            requested
        },
    ]
}

fn mode_label(mode: i32) -> &'static str {
    match mode {
        1 => "降噪",
        2 => "普通",
        3 => "通透",
        4 => "风噪",
        6 => "极限降噪",
        _ => "未读取",
    }
}

fn level(connected: bool, noise: Option<i32>) -> &'static str {
    match (connected, noise) {
        (false, _) => "未连接",
        (true, None) => "未读取",
        (true, Some(1)) => "标准",
        (true, Some(6)) => "极限",
        _ => "未开启降噪",
    }
}

// ConnectionPopupWindow stores either a sentinel or the first connection
// timestamp in elapsedRealtime milliseconds. Later updates never extend it.
fn remaining(phase: i64, now: i64) -> i64 {
    if phase < 0 {
        return -1;
    }
    COMPLETION_MS
        .saturating_sub(now.saturating_sub(phase))
        .max(0)
}

fn advance(phase: i64, connected: bool, connecting: bool, now: i64) -> i64 {
    if phase < CONNECTING || (!connected && !connecting) {
        return INACTIVE;
    }
    if phase == CONNECTING && connected {
        return now.max(CONNECTING);
    }
    if remaining(phase, now) == 0 {
        INACTIVE
    } else {
        phase
    }
}

fn title(name: &str) -> &str {
    // Match String.trim() for paired names imported from the Java app.
    match name.trim_matches(|c| c <= ' ') {
        "" | "锆势" => "ROSE Zircon",
        other => other,
    }
}

fn battery(connected: bool, percent: i32) -> String {
    if connected && (0..=100).contains(&percent) {
        format!("{percent}%")
    } else {
        "—".to_owned()
    }
}

fn line(connected: bool, case: i32, left: i32, right: i32, pairing_hint: bool) -> String {
    let mut text = format!(
        "充电盒：{}  左：{}  右：{}",
        battery(connected, case),
        battery(connected, left),
        battery(connected, right)
    );
    if pairing_hint && !connected {
        text.push_str("\n正在连接耳机，请留意系统配对提示");
    }
    text
}

fn chip(connected: bool, case: i32, left: i32) -> String {
    match (connected, case, left) {
        (false, ..) => "连接中".to_owned(),
        (true, 0..=100, _) => format!("充电盒{case}%"),
        (true, _, 0..=100) => format!("左耳{left}%"),
        _ => "已连接".to_owned(),
    }
}

// Return [left, top, width, height] in window pixels. Keep a separating
// zero-thickness fold, and ignore out-of-window features in split screen.
fn pane(
    width: i32,
    height: i32,
    separating: bool,
    vertical: bool,
    start: i32,
    end: i32,
    clearance: i32,
) -> [i32; 4] {
    let (width, height) = (width.max(0), height.max(0));
    let length = if vertical { width } else { height };
    if !separating || end < start || end <= 0 || start >= length {
        return [0, 0, width, height];
    }
    let margin = clearance.max(0);
    let before = start.saturating_sub(margin).clamp(0, length);
    let after = end.saturating_add(margin).clamp(0, length);
    if before == 0 && after == length {
        return [0; 4];
    }
    let (offset, span) = if before >= length - after {
        (0, before)
    } else {
        (after, length - after)
    };
    if vertical {
        [offset, 0, span, height]
    } else {
        [0, offset, width, span]
    }
}

fn two_columns(width_dp: f32, scale: f32) -> bool {
    !scale.is_nan() && width_dp >= 680.0_f32.max(600.0 * scale.max(1.0))
}

fn eq_width(available_dp: f32, scale: f32) -> f32 {
    if available_dp.is_nan() || scale.is_nan() {
        return f32::NAN;
    }
    available_dp.max(24.0 + 10.0 * 48.0_f32.max(36.0 * scale.max(1.0)))
}

// JNI boundary. Only primitive values, strings and fixed-size arrays cross it.
fn read_string(env: &mut JNIEnv, value: &JString) -> jni::errors::Result<String> {
    if value.is_null() {
        Ok(String::new())
    } else {
        Ok(env.get_string(value)?.into())
    }
}

fn addresses_match(env: JNIEnv, remembered: JString, candidate: JString) -> jboolean {
    bridge(env, |env| {
        let remembered = read_string(env, &remembered)?;
        let candidate = read_string(env, &candidate)?;
        Ok(matches_address(&remembered, &candidate).into())
    })
}

fn int_array(env: JNIEnv, values: &[i32]) -> jintArray {
    bridge(env, |env| {
        let array = env.new_int_array(values.len() as jint)?;
        env.set_int_array_region(&array, 0, values)?;
        Ok(array.into_raw())
    })
}

fn java_text(env: JNIEnv, text: &str) -> jstring {
    bridge(env, |env| Ok(env.new_string(text)?.into_raw()))
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_AutoConnectPolicy_cooldownMillis(
    _: JNIEnv,
    _: JClass,
) -> jlong {
    COOLDOWN_MS
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_AutoConnectPolicy_matches(
    env: JNIEnv,
    _: JClass,
    remembered: JString,
    candidate: JString,
) -> jboolean {
    addresses_match(env, remembered, candidate)
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_AutoConnectPolicy_allow(
    env: JNIEnv,
    _: JClass,
    enabled: jboolean,
    paused: jboolean,
    remembered: JString,
    candidate: JString,
    busy: jboolean,
    now: jlong,
    last: jlong,
) -> jboolean {
    if !ready_to_connect(enabled != 0, paused != 0, busy != 0, now, last) {
        return 0;
    }
    addresses_match(env, remembered, candidate)
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_NoiseModeCycle_nextMode(
    _: JNIEnv,
    _: JClass,
    connected: jboolean,
    confirmed: jint,
    pending: jboolean,
) -> jint {
    next_mode(connected != 0, confirmed, pending != 0)
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_NoiseModeSelection_valid(
    _: JNIEnv,
    _: JClass,
    mode: jint,
) -> jboolean {
    valid(mode).into()
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_NoiseModeSelection_canRequest(
    _: JNIEnv,
    _: JClass,
    connected: jboolean,
    mode: jint,
) -> jboolean {
    (connected != 0 && valid(mode)).into()
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_NoiseModeSelection_reported(
    env: JNIEnv,
    _: JClass,
    connected: jboolean,
    mode: jint,
    requested: jint,
) -> jintArray {
    int_array(env, &reported(connected != 0, mode, requested))
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_NoiseModeSelection_label(
    env: JNIEnv,
    _: JClass,
    mode: jint,
) -> jstring {
    java_text(env, mode_label(mode))
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ConnectionPopupWindow_completionMillis(
    _: JNIEnv,
    _: JClass,
) -> jlong {
    COMPLETION_MS
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ConnectionPopupWindow_advance(
    _: JNIEnv,
    _: JClass,
    phase: jlong,
    connected: jboolean,
    connecting: jboolean,
    now: jlong,
) -> jlong {
    advance(phase, connected != 0, connecting != 0, now)
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ConnectionPopupWindow_timeLeft(
    _: JNIEnv,
    _: JClass,
    phase: jlong,
    now: jlong,
) -> jlong {
    remaining(phase, now)
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ConnectionPopupWindow_chipText(
    env: JNIEnv,
    _: JClass,
    connected: jboolean,
    case: jint,
    left: jint,
) -> jstring {
    java_text(env, &chip(connected != 0, case, left))
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_EarphoneCardContent_deviceTitle(
    env: JNIEnv,
    _: JClass,
    name: JString,
) -> jstring {
    bridge(env, |env| {
        let name = read_string(env, &name)?;
        Ok(env.new_string(title(&name))?.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_EarphoneCardContent_battery(
    env: JNIEnv,
    _: JClass,
    connected: jboolean,
    value: jint,
) -> jstring {
    java_text(env, &battery(connected != 0, value))
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_EarphoneCardContent_line(
    env: JNIEnv,
    _: JClass,
    connected: jboolean,
    case: jint,
    left: jint,
    right: jint,
    pairing: jboolean,
) -> jstring {
    java_text(env, &line(connected != 0, case, left, right, pairing != 0))
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_EarphoneCardContent_level(
    env: JNIEnv,
    _: JClass,
    connected: jboolean,
    known: jboolean,
    noise: jint,
) -> jstring {
    java_text(env, level(connected != 0, (known != 0).then_some(noise)))
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_EarphoneCardContent_canSetLevel(
    _: JNIEnv,
    _: JClass,
    connected: jboolean,
    noise: jint,
) -> jboolean {
    (connected != 0 && matches!(noise, 1 | 6)).into()
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_AdaptiveLayoutPolicy_pane(
    env: JNIEnv,
    _: JClass,
    width: jint,
    height: jint,
    separating: jboolean,
    vertical: jboolean,
    start: jint,
    end: jint,
    clearance: jint,
) -> jintArray {
    int_array(
        env,
        &pane(
            width,
            height,
            separating != 0,
            vertical != 0,
            start,
            end,
            clearance,
        ),
    )
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_AdaptiveLayoutPolicy_twoColumns(
    _: JNIEnv,
    _: JClass,
    width: jfloat,
    scale: jfloat,
) -> jboolean {
    two_columns(width, scale).into()
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_AdaptiveLayoutPolicy_eqWidth(
    _: JNIEnv,
    _: JClass,
    available: jfloat,
    scale: jfloat,
) -> jfloat {
    eq_width(available, scale)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_exact_bluetooth_addresses_reconnect() {
        let address = "01:23:45:67:89:ab";
        assert!(matches_address(address, &address.to_uppercase()));
        for bad in [
            "",
            "01-23-45-67-89-ab",
            "01:23:45:67:89:ag",
            "01:23:45:67:89:ab\n",
        ] {
            assert!(!matches_address(bad, bad));
        }
        assert!(ready_to_connect(true, false, false, 1, i64::MAX));
        assert!(!ready_to_connect(true, false, false, 30_000, 1));
        assert!(ready_to_connect(true, false, false, 30_001, 1));
    }

    #[test]
    fn stale_modes_never_acknowledge_new_requests() {
        assert_eq!(reported(true, 4, 3), [4, 3]);
        assert_eq!(reported(true, 3, 3), [3, UNKNOWN]);
        assert_eq!(reported(false, 3, 3), [UNKNOWN, UNKNOWN]);
        assert_eq!(next_mode(true, 4, true), UNKNOWN);
        assert_eq!(next_mode(true, 6, false), 1);
    }

    #[test]
    fn popup_deadline_is_fixed_and_does_not_restart() {
        let phase = advance(CONNECTING, true, false, 0);
        assert_eq!(advance(phase, true, false, 9_999), 0);
        assert_eq!(advance(phase, true, false, 10_000), INACTIVE);
        assert_eq!(advance(INACTIVE, true, false, 10_001), INACTIVE);
        assert_eq!(remaining(i64::MAX - 1, i64::MAX), 9_999);
    }

    #[test]
    fn stale_battery_values_are_hidden() {
        assert_eq!(line(false, 85, 90, 90, false), "充电盒：—  左：—  右：—");
        assert_eq!(chip(true, 101, 0), "左耳0%");
        assert_eq!(level(true, None), "未读取");
        assert_eq!(title("  耳机 🎧 "), "耳机 🎧");
    }

    #[test]
    fn large_vendor_hinge_bounds_cannot_overflow() {
        assert_eq!(
            pane(720, 420, true, true, i32::MIN, 8, 8),
            [16, 0, 704, 420]
        );
        assert_eq!(pane(720, 420, true, false, 16, i32::MAX, 8), [0, 0, 720, 8]);
        assert_eq!(pane(720, 420, true, false, 16, 20, i32::MAX), [0; 4]);
        assert!(!two_columns(720.0, f32::NAN));
        assert_eq!(eq_width(320.0, 2.0), 744.0);
    }
}
