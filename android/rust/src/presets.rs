//! Local EQ library. Keep the original Android JSON array and the separate
//! string set of stable keys so an installed app can upgrade without migration.
use crate::bridge;
use crate::eq::{valid_gains, BAND_COUNT};
use jni::{
    errors::Result,
    objects::{JClass, JIntArray, JObject, JObjectArray, JString, JValue},
    sys::{jboolean, jint, jintArray, jobject, jobjectArray},
    JNIEnv,
};
use serde_json::{json, Value};
use std::collections::{BTreeSet, HashSet};

const LIMIT: usize = 20;
const ROW_CLASS: &str = "local/roselink/lite/PresetCore$Row";
type Gains = [i32; BAND_COUNT];

#[derive(Debug, PartialEq)]
struct Preset {
    id: String,
    name: String,
    gains: Gains,
}

// Match the editor's UTF-16 length limit without splitting surrogate pairs.
fn clipped(value: &str, mut remaining: usize) -> String {
    value
        .chars()
        .take_while(|c| {
            if c.len_utf16() > remaining {
                return false;
            }
            remaining -= c.len_utf16();
            true
        })
        .collect()
}

fn from_json(row: &Value) -> Option<Preset> {
    let id = clipped(row.get("id")?.as_str()?, 80);
    let name = clipped(row.get("name")?.as_str()?.trim(), 40);
    let values = row.get("gains")?.as_array()?;
    if id.is_empty() || name.is_empty() || values.len() != BAND_COUNT {
        return None;
    }
    let mut gains = [0; BAND_COUNT];
    for (target, value) in gains.iter_mut().zip(values) {
        *target = match value {
            Value::String(s) => s.parse().ok()?,
            _ => i32::try_from(value.as_i64()?).ok()?,
        };
    }
    valid_gains(&gains).then_some(Preset { id, name, gains })
}

fn decode(raw: Option<&str>) -> Vec<Preset> {
    let Some(raw) = raw else {
        return vec![
            Preset {
                id: "reference-bass".into(),
                name: "土嗨（不盖人声）".into(),
                gains: [2, 3, 1, 0, 1, 0, 0, 0, 1, 0],
            },
            Preset {
                id: "reference-vocal".into(),
                name: "极致人声".into(),
                gains: [0, -1, 2, 3, 4, 2, 0, -1, 0, 1],
            },
        ];
    };
    let Ok(Value::Array(rows)) = serde_json::from_str(raw) else {
        return Vec::new();
    };
    let mut seen = HashSet::new();
    rows.iter()
        .take(LIMIT)
        .filter_map(from_json)
        .filter(|row| seen.insert(row.id.clone()))
        .collect()
}

/// Validate before producing either part of an atomic SharedPreferences edit.
fn encode(rows: &[Preset], mut favorites: BTreeSet<String>) -> Option<(String, BTreeSet<String>)> {
    let mut ids = HashSet::new();
    if rows.len() > LIMIT
        || rows.iter().any(|row| {
            row.id.is_empty()
                || row.id.encode_utf16().count() > 80
                || !ids.insert(row.id.as_str())
                || row.name.trim().is_empty()
                || row.name.encode_utf16().count() > 40
                || !valid_gains(&row.gains)
        })
    {
        return None;
    }
    favorites.retain(|key| key.strip_prefix("local:").is_none_or(|id| ids.contains(id)));
    let json = Value::Array(
        rows.iter()
            .map(|row| json!({"id": row.id, "name": row.name, "gains": row.gains}))
            .collect(),
    );
    Some((json.to_string(), favorites))
}

fn toggle(mut favorites: BTreeSet<String>, key: String, enabled: bool) -> Option<BTreeSet<String>> {
    if !matches!(key.split_once(':'), Some(("local" | "style", id)) if !id.is_empty()) {
        return None;
    }
    if enabled {
        favorites.insert(key);
    } else {
        favorites.remove(&key);
    }
    Some(favorites)
}

fn visible(keys: &[String], favorites: &BTreeSet<String>, only_favorites: bool) -> Vec<i32> {
    // Maintain local/style order within each group independent of set iteration order.
    let (mut first, rest): (Vec<_>, Vec<_>) =
        (0..keys.len() as i32).partition(|&i| favorites.contains(&keys[i as usize]));
    if !only_favorites {
        first.extend(rest);
    }
    first
}

fn strings(env: &mut JNIEnv, array: &JObjectArray) -> Result<Vec<String>> {
    (0..env.get_array_length(array)?)
        .map(|i| {
            env.with_local_frame(4, |env| {
                let s = JString::from(env.get_object_array_element(array, i)?);
                let value: String = env.get_string(&s)?.into();
                Ok(value)
            })
        })
        .collect()
}

fn keys_to_java<'a>(env: &mut JNIEnv<'a>, keys: &BTreeSet<String>) -> Result<JObjectArray<'a>> {
    let array = env.new_object_array(keys.len() as i32, "java/lang/String", JObject::null())?;
    for (i, key) in keys.iter().enumerate() {
        let value = env.auto_local(env.new_string(key)?);
        env.set_object_array_element(&array, i as i32, &*value)?;
    }
    Ok(array)
}

fn read_gains(env: &mut JNIEnv, values: &JIntArray) -> Result<Option<Gains>> {
    if values.is_null() || env.get_array_length(values)? != BAND_COUNT as i32 {
        return Ok(None);
    }
    let mut gains = [0; BAND_COUNT];
    env.get_int_array_region(values, 0, &mut gains)?;
    Ok(valid_gains(&gains).then_some(gains))
}

fn read_row(env: &mut JNIEnv, rows: &JObjectArray, i: i32) -> Result<Option<Preset>> {
    let row = env.get_object_array_element(rows, i)?;
    if row.is_null() {
        return Ok(None);
    }
    let id = JString::from(env.get_field(&row, "id", "Ljava/lang/String;")?.l()?);
    let name = JString::from(env.get_field(&row, "name", "Ljava/lang/String;")?.l()?);
    if id.is_null() || name.is_null() {
        return Ok(None);
    }
    let id = env.get_string(&id)?.into();
    let name = env.get_string(&name)?.into();
    let values = JIntArray::from(env.get_field(&row, "gains", "[I")?.l()?);
    Ok(read_gains(env, &values)?.map(|gains| Preset { id, name, gains }))
}

fn invalid<T: Default>(env: &mut JNIEnv) -> Result<T> {
    env.throw_new(
        "java/lang/IllegalArgumentException",
        "Invalid preset or favorite key",
    )?;
    Ok(T::default())
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_PresetCore_decode(
    env: JNIEnv,
    _: JClass,
    raw: JString,
) -> jobjectArray {
    bridge(env, |env| {
        let json: Option<String> = if raw.is_null() {
            None
        } else {
            Some(env.get_string(&raw)?.into())
        };
        let rows = decode(json.as_deref());
        let class = env.find_class(ROW_CLASS)?;
        let array = env.new_object_array(rows.len() as i32, &class, JObject::null())?;
        for (i, row) in rows.iter().enumerate() {
            env.with_local_frame(12, |env| -> Result<()> {
                let id = env.new_string(&row.id)?;
                let name = env.new_string(&row.name)?;
                let gains = env.new_int_array(BAND_COUNT as i32)?;
                env.set_int_array_region(&gains, 0, &row.gains)?;
                let item = env.new_object(
                    &class,
                    "(Ljava/lang/String;Ljava/lang/String;[I)V",
                    &[
                        JValue::Object(&id),
                        JValue::Object(&name),
                        JValue::Object(&gains),
                    ],
                )?;
                env.set_object_array_element(&array, i as i32, item)
            })?;
        }
        Ok(array.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_PresetCore_encode(
    env: JNIEnv,
    _: JClass,
    rows: JObjectArray,
    favorites: JObjectArray,
) -> jobject {
    bridge(env, |env| {
        let length = env.get_array_length(&rows)?;
        if length > LIMIT as i32 {
            return invalid(env);
        }
        let mut presets = Vec::with_capacity(length as usize);
        for i in 0..length {
            let Some(row) = env.with_local_frame(12, |env| read_row(env, &rows, i))? else {
                return invalid(env);
            };
            presets.push(row);
        }
        let keys = strings(env, &favorites)?.into_iter().collect();
        let Some((json, next)) = encode(&presets, keys) else {
            return invalid(env);
        };
        let json = env.new_string(json)?;
        let keys = keys_to_java(env, &next)?;
        Ok(env
            .new_object(
                "local/roselink/lite/PresetCore$Snapshot",
                "(Ljava/lang/String;[Ljava/lang/String;)V",
                &[JValue::Object(&json), JValue::Object(&keys)],
            )?
            .into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_PresetCore_toggle(
    env: JNIEnv,
    _: JClass,
    favorites: JObjectArray,
    key: JString,
    enabled: jboolean,
) -> jobjectArray {
    bridge(env, |env| {
        let keys = strings(env, &favorites)?.into_iter().collect();
        let key = env.get_string(&key)?.into();
        let Some(next) = toggle(keys, key, enabled != 0) else {
            return invalid(env);
        };
        Ok(keys_to_java(env, &next)?.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_PresetCore_visible(
    env: JNIEnv,
    _: JClass,
    keys: JObjectArray,
    favorites: JObjectArray,
    only: jboolean,
) -> jintArray {
    bridge(env, |env| {
        let keys = strings(env, &keys)?;
        let favorites = strings(env, &favorites)?.into_iter().collect();
        let order = visible(&keys, &favorites, only != 0);
        let result = env.new_int_array(order.len() as i32)?;
        env.set_int_array_region(&result, 0, &order)?;
        Ok(result.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_PresetCore_matching(
    env: JNIEnv,
    _: JClass,
    visible: JObjectArray,
    active: JIntArray,
) -> jint {
    bridge(env, |env| {
        let Some(target) = read_gains(env, &active)? else {
            return Ok(-1);
        };
        for i in 0..env.get_array_length(&visible)? {
            let element = env.get_object_array_element(&visible, i)?;
            let candidate = env.auto_local(JIntArray::from(element));
            if read_gains(env, &candidate)? == Some(target) {
                return Ok(i);
            }
        }
        Ok(-1)
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn previously_deleted_library_stays_empty() {
        assert_eq!(decode(None).len(), 2);
        for bad in ["[]", "{}", "not JSON", "[null]"] {
            assert!(decode(Some(bad)).is_empty());
        }
    }

    #[test]
    fn round_trip_keeps_styles_and_only_existing_local_keys() {
        let original = decode(None);
        let keys = ["local:reference-vocal", "local:gone", "style:bass.txt"].map(String::from);
        let (json, kept) = encode(&original, keys.into()).unwrap();
        assert_eq!(decode(Some(&json)), original);
        assert_eq!(
            kept,
            ["local:reference-vocal", "style:bass.txt"]
                .map(String::from)
                .into()
        );
    }

    #[test]
    fn stable_order_and_utf16_boundary() {
        let keys = ["local:b", "local:a", "style:a", "style:b"].map(String::from);
        let favorites = [keys[3].clone(), keys[1].clone()].into();
        assert_eq!(visible(&keys, &favorites, false), [1, 3, 0, 2]);
        assert_eq!(visible(&keys, &favorites, true), [1, 3]);
        assert_eq!(clipped("人声🎵风格", 3), "人声");
    }
}
