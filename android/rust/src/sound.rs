//! New ZirconPods listening profiles. The compatibility path drives Android's
//! pre-EQ + compressor only. PCM paths feed all seven levels to the ViPER port.
use crate::bridge;
use jni::{
    objects::{JClass, JIntArray},
    sys::jintArray,
    JNIEnv,
};

type Levels = [i32; 7];
const PROFILES: [Levels; 6] = [
    [0; 7],                       // bypass
    [30, 26, 20, 18, 6, 0, 8],    // balanced
    [10, 58, 30, 8, 12, 5, 12],   // vocal
    [76, 22, 32, 16, 15, 0, 6],   // bass
    [52, 32, 45, 65, 4, 22, 10],  // cinema
    [24, 36, 16, 45, 12, 36, 14], // stage
];

fn levels(id: i32, custom: Option<&[i32]>) -> Option<Levels> {
    if id == PROFILES.len() as i32 {
        let raw = custom?;
        return raw
            .iter()
            .all(|v| (0..=100).contains(v))
            .then(|| raw.try_into().ok())
            .flatten();
    }
    PROFILES.get(id as usize).copied()
}

// A pair of shallow shelves and a presence peak for Android's ten control points.
// All gains stay within the existing headroom policy. Compression is configured
// separately, never approximated with a static gain change.
fn compatible(l: Levels) -> [i32; 10] {
    let bass = [6, 5, 1, 0, 0, 0, 0, 0, 0, 0];
    let clarity = [0, 0, -1, 0, 1, 3, 5, 3, 2, 1];
    std::array::from_fn(|i| {
        let g = bass[i] * l[0] + clarity[i] * l[1];
        (g as f32 / 100.0).round() as i32
    })
}

#[no_mangle]
pub extern "system" fn Java_local_roselink_lite_SoundProfile_values(
    env: JNIEnv,
    _: JClass,
    id: i32,
    custom: JIntArray,
    compat: u8,
) -> jintArray {
    bridge(env, |env| {
        let mut data = [0; 7];
        let supplied = if !custom.is_null() && env.get_array_length(&custom)? == 7 {
            env.get_int_array_region(&custom, 0, &mut data)?;
            Some(data.as_slice())
        } else {
            None
        };
        let Some(params) = levels(id, supplied) else {
            env.throw_new(
                "java/lang/IllegalArgumentException",
                "Invalid listening profile",
            )?;
            return Ok(std::ptr::null_mut());
        };
        let curve;
        let result = if compat != 0 {
            curve = compatible(params);
            curve.as_slice()
        } else {
            params.as_slice()
        };
        let array = env.new_int_array(result.len() as i32)?;
        env.set_int_array_region(&array, 0, result)?;
        Ok(array.into_raw())
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn bounded_settings_and_dry_bypass() {
        assert_eq!(compatible(levels(0, None).unwrap()), [0; 10]);
        assert_eq!(levels(6, Some(&[100; 7])), Some([100; 7]));
        for invalid in [None, Some(&[-1; 7][..]), Some(&[101; 7]), Some(&[0; 8])] {
            assert!(levels(6, invalid).is_none());
        }
        for id in [-1, 7, 100] {
            assert!(levels(id, None).is_none());
        }
    }
    #[test]
    fn compatible_modes_do_not_claim_unsupported_effects() {
        for b in 0..=100 {
            for c in 0..=100 {
                let curve = compatible([b, c, 0, 0, 0, 0, 0]);
                assert!(crate::eq::valid_gains(&curve));
                assert_eq!(curve, compatible([b, c, 0, 100, 100, 100, 100]));
            }
        }
    }
}
