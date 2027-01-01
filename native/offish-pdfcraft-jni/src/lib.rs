//! JNI bridge: `PdfcraftNative.nativeConvert(input, output)` opens the PDF with
//! `pdfcraft_engine::Session` and exports it to DOCX via `OfficeFormat::Docx`.
//! Returns an empty string on success, or an error description on failure.
//! Never panics across the FFI boundary.

use std::panic::{AssertUnwindSafe, catch_unwind};
use std::path::Path;
use std::sync::Arc;

use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::jstring;
use pdfcraft_engine::Session;
use pdfcraft_engine::compare::OfficeFormat;

fn convert(input: &str, output: &str) -> String {
    let bytes = match std::fs::read(input) {
        Ok(b) if !b.is_empty() => b,
        Ok(_) => return "input PDF is empty".to_string(),
        Err(e) => return format!("failed to read PDF: {e}"),
    };

    let name = Path::new(input)
        .file_name()
        .and_then(|s| s.to_str())
        .unwrap_or("document.pdf");

    let mut session = Session::new();
    let doc_id = match session.open(name, None, Arc::new(bytes), None) {
        Ok(id) => id,
        Err(e) => return format!("failed to open PDF: {e:?}"),
    };

    let doc = match session.get(doc_id) {
        Some(d) => d,
        None => return "opened PDF document handle was missing".to_string(),
    };

    let exported = doc.export_office_checked(OfficeFormat::Docx);
    if exported.bytes.len() < 100 {
        return "pdfcraft produced empty DOCX output".to_string();
    }

    if let Some(parent) = Path::new(output).parent()
        && !parent.as_os_str().is_empty()
        && let Err(e) = std::fs::create_dir_all(parent)
    {
        return format!("failed to create output directory: {e}");
    }

    match std::fs::write(output, &exported.bytes) {
        Ok(()) => String::new(),
        Err(e) => format!("failed to write DOCX: {e}"),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_offish_app_engine_word_PdfcraftNative_nativeConvert<'l>(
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
    .unwrap_or_else(|_| "pdfcraft native conversion panicked".to_string());

    match env.new_string(result) {
        Ok(s) => s.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}
