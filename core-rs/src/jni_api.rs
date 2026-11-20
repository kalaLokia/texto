use jni::objects::JClass;
use jni::sys::jstring;
use jni::JNIEnv;
use std::panic::catch_unwind;

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_stringFromJNI(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let result = catch_unwind(|| "Hello from Texto Rust Core!");

    match result {
        Ok(msg) => match env.new_string(msg) {
            Ok(output) => output.into_raw(),
            Err(e) => {
                let _ = env.throw_new("java/lang/RuntimeException", format!("{e:?}"));
                std::ptr::null_mut()
            }
        },
        Err(_) => {
            let _ = env.throw_new("java/lang/RuntimeException", "Rust panic in stringFromJNI");
            std::ptr::null_mut()
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_coreVersion(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let result = catch_unwind(crate::get_core_version);

    match result {
        Ok(version) => match env.new_string(version) {
            Ok(output) => output.into_raw(),
            Err(e) => {
                let _ = env.throw_new("java/lang/RuntimeException", format!("{e:?}"));
                std::ptr::null_mut()
            }
        },
        Err(_) => {
            let _ = env.throw_new("java/lang/RuntimeException", "Rust panic in coreVersion");
            std::ptr::null_mut()
        }
    }
}
