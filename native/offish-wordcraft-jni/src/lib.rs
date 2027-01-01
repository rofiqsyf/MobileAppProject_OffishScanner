//! JNI bridge: `WordcraftNative.nativeConvert(input, output)` runs WordCraft's own
//! `convert` command in-process and returns an empty string on success, or the
//! error text on failure. It never panics across the FFI boundary.

use std::panic::{AssertUnwindSafe, catch_unwind};

use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::jstring;

fn convert(input: &str, output: &str) -> String {
    let mut out: Vec<u8> = Vec::new();
    let mut err: Vec<u8> = Vec::new();
    let code = wordcraft_cli::run(["convert", input, output], &mut out, &mut err);
    if code == 0 {
        return String::new();
    }
    let text = String::from_utf8_lossy(&err).trim().to_string();
    if text.is_empty() { format!("wordcraft convert failed with exit code {code}") } else { text }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_offish_app_engine_word_WordcraftNative_nativeConvert<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    input: JString<'l>,
    output: JString<'l>,
) -> jstring {
    let result = catch_unwind(AssertUnwindSafe(|| {
        let input: String = match env.get_string(&input) {
            Ok(s) => s.into(),
            Err(e) => return format!("invalid input path: {e}"),
        };
        let output: String = match env.get_string(&output) {
            Ok(s) => s.into(),
            Err(e) => return format!("invalid output path: {e}"),
        };
        convert(&input, &output)
    }))
    .unwrap_or_else(|_| "wordcraft native conversion panicked".to_string());

    match env.new_string(result) {
        Ok(s) => s.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}
