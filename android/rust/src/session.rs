// SPDX-License-Identifier: GPL-3.0-only
//! State and routing for the RFCOMM and audio sessions. Player routing is
//! adapted from Equalizer314 (see third_party/Equalizer314/UPSTREAM.md).
use crate::bridge;
use crate::eq::{valid_gains, BAND_COUNT};
use jni::objects::{JByteArray, JClass, JIntArray, JString};
use jni::sys::{jboolean, jint, jintArray, jstring};
use jni::JNIEnv;
use std::fmt::Write;

// The Android main thread owns this scalar. The session generation changes
// before releasing a socket, so a late callback never reaches its successor.
const IDLE: i32 = 0;
const CONNECTING: i32 = 1;
const CONNECTED: i32 = 2;
const RESPONDING: i32 = 3;
const OPEN: i32 = 1;
const ESTABLISHED: i32 = 2;
const RECEIVED: i32 = 3;
const TIMEOUT: i32 = 4;
const DISCONNECT: i32 = 5;

fn link(phase: i32, event: i32, current: bool) -> i32 {
    if !current {
        return phase;
    }
    match (phase, event) {
        (_, DISCONNECT) | (CONNECTING, TIMEOUT) => IDLE,
        (IDLE, OPEN) => CONNECTING,
        (CONNECTING, ESTABLISHED) => CONNECTED,
        (CONNECTED, RECEIVED) => RESPONDING,
        _ => phase,
    }
}

const MAX_PLAYERS: usize = 16;

fn accepts_player(
    id: i32,
    count: i32,
    known: Option<&str>,
    owner: &str,
    opening: bool,
    content: i32,
) -> bool {
    if id <= 0 || count < 0 {
        return false;
    }
    if opening {
        (0..=2).contains(&content)
            && known != Some(owner)
            && (known.is_some() || (count as usize) < MAX_PLAYERS)
    } else {
        known.is_some() && (owner.is_empty() || known == Some(owner))
    }
}

fn routes(enabled: bool, global: bool, external: bool, ids: &[i32]) -> Vec<i32> {
    if !enabled || !external {
        return Vec::new();
    }
    if global {
        return vec![0];
    }
    let mut selected = Vec::new();
    for id in ids.iter().copied().take(MAX_PLAYERS) {
        if id > 0 && !selected.contains(&id) {
            selected.push(id);
        }
    }
    selected
}

fn status(global: bool, external: bool, players: i32, attached: i32, controlled: i32) -> String {
    match () {
        _ if !external => "等待蓝牙或有线耳机连接，音效已暂停".into(),
        _ if attached > 0 && controlled == 0 => {
            "音效控制权已丢失或被停用，请关闭其他均衡器后重试".into()
        }
        _ if global && controlled > 0 => "全局音效参数已配置，该播放器是否经过音效链需试听".into(),
        _ if controlled > 0 => format!("已配置 {controlled} 个播放器会话，效果需试听确认"),
        _ if !global && players == 0 => {
            "等待播放器会话，请重新开始播放或打开播放器的系统均衡器".into()
        }
        _ => "系统拒绝创建音效，请复制手机 EQ 诊断".into(),
    }
}

fn restore_gains(raw: &str) -> [i32; BAND_COUNT] {
    serde_json::from_str::<[i32; BAND_COUNT]>(raw)
        .ok()
        .filter(|g| valid_gains(g))
        .unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_SessionCore_link(
    _: JNIEnv,
    _: JClass,
    phase: jint,
    event: jint,
    current: jboolean,
) -> jint {
    link(phase, event, current != 0)
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_SessionCore_timeoutMillis(
    _: JNIEnv,
    _: JClass,
    paired: jboolean,
) -> jint {
    if paired != 0 {
        20_000
    } else {
        90_000
    }
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_SessionCore_isZircon(
    env: JNIEnv,
    _: JClass,
    name: JString,
) -> jboolean {
    bridge(env, |env| {
        if name.is_null() {
            return Ok(0);
        }
        let name: String = env.get_string(&name)?.into();
        Ok((name.contains("锆势") || name.to_ascii_lowercase().contains("zircon")).into())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_SessionCore_hex(
    env: JNIEnv,
    _: JClass,
    bytes: JByteArray,
) -> jstring {
    bridge(env, |env| {
        // The Android log truncates lines to 1200 characters. Bound formatting
        // before constructing either the Rust string or the Java String.
        let length = env.get_array_length(&bytes)? as usize;
        let mut data = [0i8; 400];
        let part = &mut data[..length.min(400)];
        env.get_byte_array_region(&bytes, 0, part)?;
        let mut line = String::with_capacity(part.len() * 3);
        for (i, &byte) in part.iter().enumerate() {
            if i != 0 {
                line.push(' ');
            }
            let _ = write!(line, "{:02X}", byte as u8);
        }
        if length > 400 {
            line.push('…');
        }
        Ok(env.new_string(line)?.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_SessionCore_acceptConnection(
    _: JNIEnv,
    _: JClass,
    automatic: jboolean,
    busy: jboolean,
    same: jboolean,
) -> jboolean {
    (busy == 0 || (automatic == 0 && same == 0)).into()
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_SessionCore_keepService(
    _: JNIEnv,
    _: JClass,
    launching: jboolean,
    connecting: jboolean,
    connected: jboolean,
    eq: jboolean,
) -> jboolean {
    (launching | connecting | connected | eq != 0).into()
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_SessionCore_acceptPlayer(
    env: JNIEnv,
    _: JClass,
    id: jint,
    count: jint,
    known: JString,
    owner: JString,
    opening: jboolean,
    content: jint,
) -> jboolean {
    bridge(env, |env| {
        let known: Option<String> = if known.is_null() {
            None
        } else {
            Some(env.get_string(&known)?.into())
        };
        let owner: String = env.get_string(&owner)?.into();
        Ok(accepts_player(id, count, known.as_deref(), &owner, opening != 0, content).into())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_SessionCore_routes(
    env: JNIEnv,
    _: JClass,
    enabled: jboolean,
    global: jboolean,
    external: jboolean,
    announced: JIntArray,
) -> jintArray {
    bridge(env, |env| {
        let count = (env.get_array_length(&announced)? as usize).min(MAX_PLAYERS);
        let mut ids = [0; MAX_PLAYERS];
        env.get_int_array_region(&announced, 0, &mut ids[..count])?;
        let plan = routes(enabled != 0, global != 0, external != 0, &ids[..count]);
        let result = env.new_int_array(plan.len() as jint)?;
        env.set_int_array_region(&result, 0, &plan)?;
        Ok(result.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_SessionCore_status(
    env: JNIEnv,
    _: JClass,
    global: jboolean,
    external: jboolean,
    players: jint,
    attached: jint,
    controlled: jint,
) -> jstring {
    bridge(env, |env| {
        let text = status(global != 0, external != 0, players, attached, controlled);
        Ok(env.new_string(text)?.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_SessionCore_restoreGains(
    env: JNIEnv,
    _: JClass,
    json: JString,
) -> jintArray {
    bridge(env, |env| {
        let gains = if json.is_null() {
            [0; BAND_COUNT]
        } else {
            restore_gains(&String::from(env.get_string(&json)?))
        };
        let result = env.new_int_array(BAND_COUNT as i32)?;
        env.set_int_array_region(&result, 0, &gains)?;
        Ok(result.into_raw())
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn link_ignores_old_sockets_and_late_timeout() {
        assert_eq!(link(IDLE, RECEIVED, true), IDLE);
        assert_eq!(link(CONNECTING, TIMEOUT, true), IDLE);
        assert_eq!(link(CONNECTED, TIMEOUT, true), CONNECTED);
        for event in [ESTABLISHED, RECEIVED, TIMEOUT, DISCONNECT] {
            assert_eq!(link(CONNECTING, event, false), CONNECTING);
        }
    }
    #[test]
    fn never_attach_without_output_or_user_opt_in() {
        for global in [true, false] {
            assert!(routes(true, global, false, &[3, 5]).is_empty());
            assert!(routes(false, global, true, &[3, 5]).is_empty());
        }
        assert_eq!(routes(true, true, true, &[3]), [0]);
        assert_eq!(routes(true, false, true, &[-1, 0, 3, 3, 7]), [3, 7]);
        assert_eq!(
            routes(true, false, true, &(1..50).collect::<Vec<_>>()).len(),
            MAX_PLAYERS
        );
    }
    #[test]
    fn preserve_only_valid_curves() {
        assert_eq!(restore_gains("[1,0,0,0,0,0,0,0,0,-6]")[9], -6);
        for bad in ["[1,2]", "invalid", "[1,0,0,0,0,0,0,0,0,-7]"] {
            assert_eq!(restore_gains(bad), [0; BAND_COUNT]);
        }
    }
}
