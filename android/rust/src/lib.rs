//! RosePods core. Android owns framework objects. No JVM pointers survive a call.
use jni::{errors::Result, JNIEnv};
use std::panic::{catch_unwind, AssertUnwindSafe};

mod device_eq;
mod eq;
mod models;
mod policy;
mod presets;
mod protocol;
mod session;
mod sound;
mod viper;

/// Keep Rust unwinding on the native side and preserve an existing Java exception.
/// A default primitive or null return is ignored by the VM when an exception is pending.
pub(crate) fn bridge<'local, T: Default>(
    mut env: JNIEnv<'local>,
    f: impl FnOnce(&mut JNIEnv<'local>) -> Result<T>,
) -> T {
    let message = match catch_unwind(AssertUnwindSafe(|| f(&mut env))) {
        Ok(Ok(value)) => return value,
        Ok(Err(_)) => "RosePods JNI operation failed",
        Err(_) => "RosePods native operation failed",
    };
    if matches!(env.exception_check(), Ok(false)) {
        let _ = env.throw_new("java/lang/IllegalStateException", message);
    }
    T::default()
}
