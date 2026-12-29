// SPDX-License-Identifier: GPL-3.0-only
//! Offline Bluetooth name recognition. Family names and identifiers follow the
//! concrete RoseLink 3.8.1 config directories and file stems. A name match does
//! not identify a firmware, confirm a chip or authorize control writes.
use crate::bridge;
use jni::{
    objects::{JByteArray, JClass, JObject, JString},
    sys::{jobjectArray, jstring},
    JNIEnv,
};

const UNKNOWN: &str = "unknown";
const V2: &str = "rs_common_v2";
const COMMON: &str = "rs_common";
const F8: &str = "f8";
const ZT: &str = "zt";

struct Model {
    id: &'static str,
    label: &'static str,
    family: &'static str,
    // Only the following aliases can be matched without a brand prefix.
    // A branded name may also use a compact ID or any branded-only alias.
    bare: &'static [&'static str],
    branded: &'static [&'static str],
}

macro_rules! model {
    ($family:ident, $id:literal, $label:literal, $bare:expr, $branded:expr) => {
        Model {
            id: $id,
            label: $label,
            family: $family,
            bare: $bare,
            branded: $branded,
        }
    };
}

// Keep popular products and their chip-specific configurations together. Names
// without a hardware marker never resolve to the more specific configuration.
#[rustfmt::skip]
static MODELS: &[Model] = &[
    model!(V2, "zircon", "ROSE Zircon", &["zircon", "锆势", "zircon锆势", "锆势zircon"], &[]),
    model!(V2, "earfeel_i7", "EarFeel i7", &["earfeeli7", "earfreei7"], &["i7"]),
    model!(ZT, "earfree_i5", "EarFeel i5", &["earfeeli5", "earfreei5"], &["i5"]),
    model!(ZT, "earfree_i3", "EarFree i3", &["earfreei3", "earfeeli3"], &["i3"]),
    model!(V2, "ceramics_u", "Ceramics Ultra", &["ceramicsultra", "ceramicsu", "琉璃ultra", "琉璃u"], &[]),
    model!(V2, "ceramics_u_hsc_2710", "Ceramics Ultra · HSC 2710", &["ceramicsuhsc2710", "ceramicsultrahsc2710", "琉璃uhsc2710", "琉璃ultrahsc2710"], &[]),
    model!(V2, "ceramics_mk2", "Ceramics MK2", &["ceramicsmk2", "ceramicsmkii", "琉璃mk2", "琉璃mkii"], &[]),
    model!(V2, "ceramics_mk2_5736", "Ceramics MK2 · 5736", &["ceramicsmk25736", "琉璃mk25736"], &[]),
    model!(V2, "ceramics_mk2_8912f", "Ceramics MK2 · 8912F", &["ceramicsmk28912f", "琉璃mk28912f"], &[]),
    model!(F8, "ceramics_x", "Ceramics X", &["ceramicsx", "琉璃x", "ceramicsxblack", "ceramicsxwhite", "ceramicsxgray", "ceramicsxgreen"], &[]),
    model!(F8, "ceramics_x_7034", "Ceramics X · 7034", &["ceramicsx7034", "琉璃x7034", "ceramicsx7034green", "ceramicsx7034black", "ceramicsx7034gray", "ceramicsx7034white"], &[]),
    model!(F8, "ceramics", "Ceramics", &["ceramics", "琉璃"], &[]),
    model!(V2, "astro_x", "Astro X", &["astrox"], &[]),
    model!(COMMON, "openfree", "OpenFeel", &["openfree", "openfeel"], &[]),
    model!(V2, "openfeel_l", "OpenFeel L", &["openfeell"], &[]),
    model!(V2, "openfeel_mk2", "OpenFeel MK2", &["openfeelmk2", "openfeelmkii"], &[]),
    // SportFeel is shared by two families. SpeakFeel is shared by two V2
    // models. Neither marketing name alone selects a concrete configuration.
    model!(COMMON, "sportfree", "SportFree", &["sportfree"], &[]),
    model!(V2, "sportfeel_8912f", "SportFeel · 8912F", &["sportfeel8912f"], &[]),
    model!(COMMON, "budsfree", "BudsFree i", &["budsfree", "budsfreei"], &[]),
    model!(V2, "budsfeel_mk2", "BudsFeel MK2", &["budsfeelmk2", "budsfeelmkii"], &[]),
    model!(ZT, "headfree", "HeadFree", &["headfree", "headfeel"], &[]),
    model!(V2, "speakfree", "SpeakFree", &["speakfree"], &[]),
    model!(V2, "speakfeel2", "SpeakFeel 2", &["speakfeel2"], &[]),
    model!(COMMON, "openfun", "OpenFun", &["openfun"], &[]),
    model!(COMMON, "openlink", "OpenLink", &["openlink"], &[]),
    model!(COMMON, "swift", "Swift", &[], &[]),
    model!(V2, "swift2", "Swift 2", &[], &[]),
    model!(COMMON, "cambrian", "Cambrian", &[], &[]),
    model!(F8, "agate", "Agate", &[], &[]),
    model!(F8, "agate_x", "Agate X", &["agatex"], &[]),
    model!(F8, "explorer", "Explorer", &["explorerblack", "explorerpink"], &[]),
    model!(V2, "moka", "Moka", &[], &[]),
    model!(V2, "auramic", "AuraMic", &["auramic", "auramic1"], &[]),
    model!(V2, "first_angel", "First Angel", &["firstangel"], &[]),
    model!(V2, "coral", "Coral", &[], &[]),
    model!(V2, "ky01", "KY01", &[], &[]),
    model!(V2, "mirror", "Mirror", &[], &[]),
    model!(V2, "opal", "Opal", &[], &[]),
    model!(V2, "jasmine", "Jasmine", &[], &[]),
    model!(V2, "hyacinth", "Hyacinth", &[], &[]),
    model!(V2, "furina", "Furina", &[], &[]),
    model!(V2, "magician", "Magician", &[], &[]),
    model!(V2, "luminous_agumon", "Luminous Agumon", &["luminousagumon"], &["agumon"]),
    model!(V2, "luminous_gabumon", "Luminous Gabumon", &["luminousgabumon"], &["gabumon"]),
    model!(V2, "luminous_tailmon", "Luminous Tailmon", &["luminoustailmon"], &["tailmon"]),
    model!(V2, "luminous_patamon", "Luminous Patamon", &["luminouspatamon"], &["patamon"]),
];

fn separator(c: char) -> bool {
    c.is_whitespace() || "-_.·‐‑–—﹣()（）[]【】".contains(c)
}

fn fold(c: char) -> char {
    match c {
        '\u{ff01}'..='\u{ff5e}' => char::from_u32(c as u32 - 0xfee0).unwrap(),
        _ => c,
    }
    .to_ascii_lowercase()
}

// Accept BLE/LE transport decorations only as separate words at the edges.
// Every designator or digit left over is significant (i7 != i70 != i7 Pro).
fn identify(input: &str) -> &'static str {
    if input.is_empty() || input.len() > 1024 {
        return UNKNOWN;
    }
    let normalized: String = input.chars().map(fold).collect();
    let parts: Vec<_> = normalized
        .split(separator)
        .filter(|s| !s.is_empty())
        .collect();
    let tokens = match parts.as_slice() {
        ["le" | "ble", "audio", tail @ ..] | ["le" | "ble", tail @ ..] => tail,
        all => all,
    };
    let tokens = match tokens {
        [head @ .., "le" | "ble", "audio"] | [head @ .., "le" | "ble"] => head,
        all => all,
    };
    let compact = tokens.concat();
    let branded = [
        "roseselsa",
        "rosetechnics",
        "rose",
        "弱水时砂",
        "弱水时沙",
        "若水时砂",
    ]
    .iter()
    .find_map(|prefix| compact.strip_prefix(prefix));
    let key = branded.unwrap_or(&compact);
    let mut candidates = MODELS.iter().filter(|item| {
        item.bare.contains(&key)
            || (branded.is_some()
                && (item.branded.contains(&key)
                    || item.id.bytes().filter(|b| *b != b'_').eq(key.bytes())))
    });
    match (candidates.next(), candidates.next()) {
        (Some(model), None) => model.id,
        _ => UNKNOWN,
    }
}

// Manufacturer data at offset zero, including the two-byte LE company ID.
// Static per-config prefixes only; shared base classes are deliberately absent.
// RoseLink 3.8.1 ARM64: DeviceConfig.identifyDevice 0x7b00ac, manufacturer
// serialization RBleScanner._advertisementDataToHexString 0xa8b370.
const MAX_PREFIX: usize = 6;
type Fingerprint = (&'static [u8], &'static str);
const PREFIXES: &[Fingerprint] = &[
    (b"\x18\x84\x05\x05", "agate"),
    (b"\x18\x84\x05\x06", "agate_x"),
    (b"\x0b\x0e\x0a\x0b", "astro_x"),
    (b"\x0b\x15\x0a\x0b", "budsfeel_mk2"),
    (b"\x12\xcc\x3e\x4c", "budsfree"),
    (b"\x0b\x0c\x0a\x0c", "cambrian"),
    (b"\x18\x84\x01\x00", "ceramics"),
    (b"\x18\x84\x01\x03", "ceramics"),
    (b"\x0b\x0e\x0a\x0c", "ceramics_mk2"),
    (b"\x45\xd7\xb2\x86", "ceramics_mk2_5736"),
    (b"\x0b\x0e\x20\x8b", "ceramics_mk2_8912f"),
    (b"\x0b\x0d\x0a\x0b", "ceramics_u"),
    (b"\x0b\x13\x79\x57", "ceramics_u_hsc_2710"),
    (b"\x18\x84\x01\x09", "ceramics_x"),
    (b"\x18\x84\x01\x12", "ceramics_x_7034"),
    (b"\x0b\x0e\x0a\x0e", "coral"),
    (b"\xb8\xe5\x29\x0f", "earfeel_i7"),
    (b"\x01\x02\x03", "earfree_i3"),
    (b"\xf1\x02\x03", "earfree_i3"),
    (b"\x52\x53\x00\x01\x00\x01", "earfree_i5"),
    (b"\x18\x84\x01\x07", "explorer"),
    (b"\x0b\x0e\x64\xbe", "first_angel"),
    (b"\x0b\x11\x0a\x0c", "furina"),
    (b"\x52\x53\x00\x02\x00\x02", "headfree"),
    (b"\x0b\x12\x0a\x0b", "hyacinth"),
    (b"\x0b\x0a\x0a\x11", "jasmine"),
    (b"\x0a\x0b\x0a\x0d", "ky01"),
    (b"\x0b\x0a\x34\xfd", "luminous_agumon"),
    (b"\x0b\x0a\x2a\xed", "luminous_gabumon"),
    (b"\x0b\x0a\xe9\x16", "luminous_patamon"),
    (b"\x0b\x0a\x94\x1f", "luminous_tailmon"),
    (b"\x0b\x0e\x0a\x0d", "magician"),
    (b"\x0b\x0a\x0a\x13", "mirror"),
    (b"\x68\xf5\xb8\xeb", "moka"),
    (b"\x0b\x0a\x0a\x12", "opal"),
    (b"\x45\xd7\xcb\xed", "openfeel_l"),
    (b"\x0b\x0e\xb6\x57", "openfeel_mk2"),
    (b"\x0b\x0a\x0a\x0b", "openfree"),
    (b"\x0b\x0a\x0a\x0c", "openfree"),
    (b"\x0b\x0a\x0a\x0d", "openfree"),
    (b"\x0b\x0a\x0a\x0e", "openfun"),
    (b"\x0b\x0a\x0a\x10", "openfun"),
    (b"\x0b\x0a\x5b\x9d", "openlink"),
    (b"\x0b\x0e\x3c\xe6", "speakfeel2"),
    (b"\x0b\x0f\x0a\x0b", "speakfree"),
    (b"\x5d\x2f\x61\xf0", "sportfeel_8912f"),
    (b"\x0b\x0a\x0a\x0f", "sportfree"),
    (b"\x0b\x0b\x0a\x0b", "swift"),
    (b"\x59\x99\x06\x4c", "swift2"),
    (b"\x0b\x11\x0a\x0b", "zircon"),
];

fn identify_prefix(raw: &[u8], candidates: &[Fingerprint]) -> &'static str {
    let mut longest = 0;
    let mut matched = UNKNOWN;
    for &(prefix, id) in candidates {
        if prefix.len() < longest || !raw.starts_with(prefix) {
            continue;
        }
        if prefix.len() > longest {
            longest = prefix.len();
            matched = id;
        } else if matched != id {
            matched = UNKNOWN;
        }
    }
    matched
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ModelCatalog_identifyManufacturer(
    env: JNIEnv,
    _: JClass,
    raw: JByteArray,
) -> jstring {
    bridge(env, |env| {
        let mut buf = [0i8; MAX_PREFIX];
        let n = if raw.is_null() {
            0
        } else {
            (env.get_array_length(&raw)? as usize).min(MAX_PREFIX)
        };
        if n > 0 {
            env.get_byte_array_region(&raw, 0, &mut buf[..n])?;
        }
        let data = buf.map(|v| v as u8);
        let result = identify_prefix(&data[..n], PREFIXES);
        Ok(env.new_string(result)?.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ModelCatalog_identify(
    env: JNIEnv,
    _: JClass,
    name: JString,
) -> jstring {
    bridge(env, |env| {
        let result = if name.is_null() {
            UNKNOWN
        } else {
            identify(&String::from(env.get_string(&name)?))
        };
        Ok(env.new_string(result)?.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_ModelCatalog_catalog(
    env: JNIEnv,
    _: JClass,
) -> jobjectArray {
    bridge(env, |env| {
        let out = env.new_object_array(
            (MODELS.len() * 3) as i32,
            "java/lang/String",
            JObject::null(),
        )?;
        for (i, row) in MODELS.iter().enumerate() {
            for (col, text) in [row.id, row.label, row.family].into_iter().enumerate() {
                let value = env.auto_local(env.new_string(text)?);
                env.set_object_array_element(&out, (i * 3 + col) as i32, &*value)?;
            }
        }
        Ok(out.into_raw())
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashSet;

    #[test]
    fn ble_prefixes_cover_real_configs_and_only_match_at_offset_zero() {
        let mut distinct = HashSet::new();
        let mut covered = HashSet::new();
        assert_eq!(PREFIXES.len(), 50);
        for &(prefix, id) in PREFIXES {
            assert!(matches!(prefix.len(), 3 | 4 | 6) && prefix.len() <= MAX_PREFIX);
            assert!(distinct.insert(prefix));
            assert!(MODELS.iter().any(|m| m.id == id));
            covered.insert(id);
            assert_eq!(identify_prefix(prefix, PREFIXES), id);
            assert_eq!(
                identify_prefix(&[prefix, &[0x99; 28]].concat(), PREFIXES),
                id
            );
            assert_eq!(
                identify_prefix(&[&[0xff], prefix].concat(), PREFIXES),
                UNKNOWN
            );
            for n in 0..prefix.len() {
                assert_eq!(identify_prefix(&prefix[..n], PREFIXES), UNKNOWN);
            }
        }
        assert_eq!(covered.len(), 45);
        assert!(!covered.contains("auramic"));
    }

    #[test]
    fn longest_ble_match_must_be_unique_in_any_order() {
        let mut rows: [Fingerprint; 4] = [
            (b"abc", "one"),
            (b"abcd", "two"),
            (b"abcd", "three"),
            (b"abcdef", "four"),
        ];
        for _ in 0..2 {
            assert_eq!(identify_prefix(b"abc", &rows), "one");
            assert_eq!(identify_prefix(b"abcde", &rows), UNKNOWN);
            assert_eq!(identify_prefix(b"abcdef-extra", &rows), "four");
            rows.reverse();
        }
    }

    #[test]
    fn catalog_covers_unique_configs_without_alias_collisions() {
        assert_eq!(MODELS.len(), 46);
        for (family, n) in [(V2, 30), (COMMON, 7), (F8, 6), (ZT, 3)] {
            assert_eq!(MODELS.iter().filter(|m| m.family == family).count(), n);
        }
        let mut ids = HashSet::new();
        for m in MODELS {
            assert!(ids.insert(m.id));
            assert_eq!(identify(&format!("ROSE {}", m.id)), m.id);
            for &alias in m.bare {
                assert_eq!(identify(alias), m.id);
            }
            for &alias in m.bare.iter().chain(m.branded) {
                assert_eq!(identify(&format!("ROSESELSA {alias}")), m.id);
            }
        }
    }

    #[test]
    fn preserves_variants_and_historical_names() {
        for (name, id) in [
            ("LE_ROSE-Zircon", "zircon"),
            ("弱水时砂 锆势", "zircon"),
            (" ROSESELSA EarFeel-ｉ７ (LE) ", "earfeel_i7"),
            ("Rose Technics EarFree-i5", "earfree_i5"),
            ("EARFEEL i5", "earfree_i5"),
            ("OpenFeel", "openfree"),
            ("SportFree", "sportfree"),
            ("SportFeel 8912F", "sportfeel_8912f"),
            ("琉璃 Ultra", "ceramics_u"),
            ("CERAMICS-U-HSC-2710", "ceramics_u_hsc_2710"),
            ("Ceramics MK2", "ceramics_mk2"),
            ("CERAMICS-MK2-8912F", "ceramics_mk2_8912f"),
            ("Ceramics_X", "ceramics_x"),
            ("琉璃X 7034", "ceramics_x_7034"),
        ] {
            assert_eq!(identify(name), id, "{name}");
        }
    }

    #[test]
    fn never_default_to_zircon_or_less_specific_sibling() {
        for invalid in [
            "",
            "ROSE",
            "EarFeel i70",
            "i7",
            "i5",
            "Mirror",
            "ROSE Swift 23",
            "ROSE 4i",
            "i7 Pro",
            "My Zircon",
            "ROSE Zircon 2",
            "nonZircon",
            "Ceramics X 8912F",
            "Ceramics MK2 1234",
            "Ceramics U 2",
            "Zircon/EarFeel i7",
            "Zircon\0",
            "Zircon🎧",
            "Zircon LE Pro",
            "LE Audio",
            "ROSE SportFeel",
            "SportFeel",
            "ROSESELSA SPEAKFEEL",
            "SpeakFeel",
            "BHE-0002",
        ] {
            assert_eq!(identify(invalid), UNKNOWN, "{invalid}");
        }
        assert_eq!(identify(&" ".repeat(2048)), UNKNOWN);
    }
}
