use crate::document::Document;
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jlong, jobjectArray, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use std::panic::catch_unwind;
use std::sync::RwLock;

fn throw_exception(env: &mut JNIEnv, msg: &str) {
    let _ = env.throw_new("java/lang/RuntimeException", msg);
}

fn with_doc_read<F, R>(env: &mut JNIEnv, handle: jlong, default: R, f: F) -> R
where
    F: FnOnce(&Document) -> Result<R, String> + std::panic::UnwindSafe,
{
    let result = catch_unwind(move || {
        if handle == 0 {
            return Err("Null Document handle".to_string());
        }
        let lock_ptr = handle as *const RwLock<Document>;
        let lock = match unsafe { lock_ptr.as_ref() } {
            Some(l) => l,
            None => return Err("Invalid Document pointer".to_string()),
        };
        let guard = match lock.read() {
            Ok(g) => g,
            Err(_) => return Err("Document lock poisoned".to_string()),
        };
        f(&guard)
    });

    match result {
        Ok(Ok(val)) => val,
        Ok(Err(err)) => {
            throw_exception(env, &err);
            default
        }
        Err(_) => {
            throw_exception(env, "Panic in Rust Document read operation");
            default
        }
    }
}

fn with_doc_write<F, R>(env: &mut JNIEnv, handle: jlong, default: R, f: F) -> R
where
    F: FnOnce(&mut Document) -> Result<R, String> + std::panic::UnwindSafe,
{
    let result = catch_unwind(move || {
        if handle == 0 {
            return Err("Null Document handle".to_string());
        }
        let lock_ptr = handle as *mut RwLock<Document>;
        let lock = match unsafe { lock_ptr.as_ref() } {
            Some(l) => l,
            None => return Err("Invalid Document pointer".to_string()),
        };
        let mut guard = match lock.write() {
            Ok(g) => g,
            Err(_) => return Err("Document lock poisoned".to_string()),
        };
        f(&mut guard)
    });

    match result {
        Ok(Ok(val)) => val,
        Ok(Err(err)) => {
            throw_exception(env, &err);
            default
        }
        Err(_) => {
            throw_exception(env, "Panic in Rust Document write operation");
            default
        }
    }
}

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
                throw_exception(&mut env, &format!("{e:?}"));
                std::ptr::null_mut()
            }
        },
        Err(_) => {
            throw_exception(&mut env, "Rust panic in stringFromJNI");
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
                throw_exception(&mut env, &format!("{e:?}"));
                std::ptr::null_mut()
            }
        },
        Err(_) => {
            throw_exception(&mut env, "Rust panic in coreVersion");
            std::ptr::null_mut()
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_createDocument(
    mut env: JNIEnv,
    _class: JClass,
    initial_text: JString,
) -> jlong {
    let initial_text_opt: Option<String> = if initial_text.is_null() {
        None
    } else {
        match env.get_string(&initial_text) {
            Ok(s) => Some(s.into()),
            Err(e) => {
                throw_exception(&mut env, &format!("{e:?}"));
                return 0;
            }
        }
    };

    let result = catch_unwind(|| {
        let doc = match initial_text_opt {
            Some(s) => Document::from_text(&s),
            None => Document::new_empty(),
        };
        let boxed = Box::new(RwLock::new(doc));
        Box::into_raw(boxed) as jlong
    });

    match result {
        Ok(handle) => handle,
        Err(_) => {
            throw_exception(&mut env, "Rust panic in createDocument");
            0
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_openDocument(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jlong {
    if path.is_null() {
        throw_exception(&mut env, "File path cannot be null");
        return 0;
    }

    let path_str: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("{e:?}"));
            return 0;
        }
    };

    let result = catch_unwind(|| {
        let doc = Document::open_file(&path_str).map_err(|e| format!("{e:?}"))?;
        let boxed = Box::new(RwLock::new(doc));
        Ok::<jlong, String>(Box::into_raw(boxed) as jlong)
    });

    match result {
        Ok(Ok(handle)) => handle,
        Ok(Err(e)) => {
            throw_exception(&mut env, &e);
            0
        }
        Err(_) => {
            throw_exception(&mut env, "Rust panic in openDocument");
            0
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_saveDocument(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    path: JString,
) -> jboolean {
    let path_opt: Option<String> = if path.is_null() {
        None
    } else {
        match env.get_string(&path) {
            Ok(s) => Some(s.into()),
            Err(_) => None,
        }
    };

    with_doc_write(&mut env, handle, JNI_FALSE, move |doc| {
        doc.save(path_opt.as_deref())
            .map(|_| JNI_TRUE)
            .map_err(|e| format!("{e:?}"))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_destroyDocument(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        let _ = catch_unwind(|| {
            let ptr = handle as *mut RwLock<Document>;
            unsafe {
                let _ = Box::from_raw(ptr);
            }
        });
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_insertText(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    utf16_offset: jint,
    text: JString,
) -> jint {
    if text.is_null() {
        return utf16_offset;
    }
    let text_str: String = match env.get_string(&text) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("{e:?}"));
            return utf16_offset;
        }
    };

    with_doc_write(&mut env, handle, utf16_offset, move |doc| {
        let offset = utf16_offset.max(0) as usize;
        let new_offset = doc.insert_utf16(offset, &text_str);
        Ok(new_offset as jint)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_deleteText(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    utf16_offset: jint,
    length_utf16: jint,
) -> jint {
    with_doc_write(&mut env, handle, utf16_offset, move |doc| {
        let offset = utf16_offset.max(0) as usize;
        let len = length_utf16.max(0) as usize;
        let new_offset = doc.delete_utf16(offset, len);
        Ok(new_offset as jint)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_undo(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    with_doc_write(&mut env, handle, -1, |doc| {
        Ok(doc.undo().map(|cur| cur as jint).unwrap_or(-1))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_redo(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    with_doc_write(&mut env, handle, -1, |doc| {
        Ok(doc.redo().map(|cur| cur as jint).unwrap_or(-1))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_canUndo(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    with_doc_read(&mut env, handle, JNI_FALSE, |doc| {
        Ok(if doc.can_undo() { JNI_TRUE } else { JNI_FALSE })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_canRedo(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    with_doc_read(&mut env, handle, JNI_FALSE, |doc| {
        Ok(if doc.can_redo() { JNI_TRUE } else { JNI_FALSE })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_getLineCount(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    with_doc_read(&mut env, handle, 0, |doc| Ok(doc.len_lines() as jint))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_getUtf16Length(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    with_doc_read(&mut env, handle, 0, |doc| Ok(doc.len_utf16() as jint))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_getLine(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    line_index: jint,
    trim_newline: jboolean,
) -> jstring {
    let line_opt = with_doc_read(&mut env, handle, None, move |doc| {
        if line_index < 0 {
            return Ok(None);
        }
        Ok(doc.get_line(line_index as usize, trim_newline == JNI_TRUE))
    });

    match line_opt {
        Some(s) => match env.new_string(s) {
            Ok(output) => output.into_raw(),
            Err(_) => std::ptr::null_mut(),
        },
        None => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_getLines(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    start_line: jint,
    end_line: jint,
    trim_newline: jboolean,
) -> jobjectArray {
    let lines = with_doc_read(&mut env, handle, Vec::new(), move |doc| {
        let start = start_line.max(0) as usize;
        let end = end_line.max(0) as usize;
        Ok(doc.get_lines(start, end, trim_newline == JNI_TRUE))
    });

    let string_class = match env.find_class("java/lang/String") {
        Ok(c) => c,
        Err(_) => return std::ptr::null_mut(),
    };

    let empty_string = match env.new_string("") {
        Ok(s) => s,
        Err(_) => return std::ptr::null_mut(),
    };

    let array = match env.new_object_array(lines.len() as jint, &string_class, &empty_string) {
        Ok(arr) => arr,
        Err(_) => return std::ptr::null_mut(),
    };

    for (i, line) in lines.iter().enumerate() {
        if let Ok(js) = env.new_string(line) {
            let _ = env.set_object_array_element(&array, i as jint, &js);
        }
    }

    array.into_raw()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_isModified(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    with_doc_read(&mut env, handle, JNI_FALSE, |doc| {
        Ok(if doc.is_modified() {
            JNI_TRUE
        } else {
            JNI_FALSE
        })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_isReadOnly(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    with_doc_read(&mut env, handle, JNI_FALSE, |doc| {
        Ok(if doc.is_read_only() {
            JNI_TRUE
        } else {
            JNI_FALSE
        })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_setReadOnly(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    read_only: jboolean,
) {
    with_doc_write(&mut env, handle, (), move |doc| {
        doc.set_read_only(read_only == JNI_TRUE);
        Ok(())
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_getEncoding(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let name = with_doc_read(&mut env, handle, "UTF-8", |doc| Ok(doc.encoding_name()));
    match env.new_string(name) {
        Ok(output) => output.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_getLineEnding(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let le = with_doc_read(&mut env, handle, "\n", |doc| Ok(doc.line_ending_str()));
    match env.new_string(le) {
        Ok(output) => output.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_createDocument(
    mut env: JNIEnv,
    _class: JClass,
    initial_text: JString,
) -> jlong {
    let initial_text_opt: Option<String> = if initial_text.is_null() {
        None
    } else {
        match env.get_string(&initial_text) {
            Ok(s) => Some(s.into()),
            Err(e) => {
                throw_exception(&mut env, &format!("{e:?}"));
                return 0;
            }
        }
    };

    let result = catch_unwind(|| {
        let doc = match initial_text_opt {
            Some(s) => Document::from_text(&s),
            None => Document::new_empty(),
        };
        let boxed = Box::new(RwLock::new(doc));
        Box::into_raw(boxed) as jlong
    });

    match result {
        Ok(handle) => handle,
        Err(_) => {
            throw_exception(&mut env, "Rust panic in createDocument");
            0
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_openDocument(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jlong {
    if path.is_null() {
        throw_exception(&mut env, "File path cannot be null");
        return 0;
    }

    let path_str: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("{e:?}"));
            return 0;
        }
    };

    let result = catch_unwind(|| {
        let doc = Document::open_file(&path_str).map_err(|e| format!("{e:?}"))?;
        let boxed = Box::new(RwLock::new(doc));
        Ok::<jlong, String>(Box::into_raw(boxed) as jlong)
    });

    match result {
        Ok(Ok(handle)) => handle,
        Ok(Err(e)) => {
            throw_exception(&mut env, &e);
            0
        }
        Err(_) => {
            throw_exception(&mut env, "Rust panic in openDocument");
            0
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_saveDocument(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    path: JString,
) -> jboolean {
    let path_opt: Option<String> = if path.is_null() {
        None
    } else {
        match env.get_string(&path) {
            Ok(s) => Some(s.into()),
            Err(_) => None,
        }
    };

    with_doc_write(&mut env, handle, JNI_FALSE, move |doc| {
        doc.save(path_opt.as_deref())
            .map(|_| JNI_TRUE)
            .map_err(|e| format!("{e:?}"))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_destroyDocument(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        let _ = catch_unwind(|| {
            let ptr = handle as *mut RwLock<Document>;
            unsafe {
                let _ = Box::from_raw(ptr);
            }
        });
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_insertText(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    utf16_offset: jint,
    text: JString,
) -> jint {
    if text.is_null() {
        return utf16_offset;
    }
    let text_str: String = match env.get_string(&text) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("{e:?}"));
            return utf16_offset;
        }
    };

    with_doc_write(&mut env, handle, utf16_offset, move |doc| {
        let offset = utf16_offset.max(0) as usize;
        let new_offset = doc.insert_utf16(offset, &text_str);
        Ok(new_offset as jint)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_deleteText(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    utf16_offset: jint,
    length_utf16: jint,
) -> jint {
    with_doc_write(&mut env, handle, utf16_offset, move |doc| {
        let offset = utf16_offset.max(0) as usize;
        let len = length_utf16.max(0) as usize;
        let new_offset = doc.delete_utf16(offset, len);
        Ok(new_offset as jint)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_undo(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    with_doc_write(&mut env, handle, -1, |doc| {
        Ok(doc.undo().map(|cur| cur as jint).unwrap_or(-1))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_redo(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    with_doc_write(&mut env, handle, -1, |doc| {
        Ok(doc.redo().map(|cur| cur as jint).unwrap_or(-1))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_canUndo(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    with_doc_read(&mut env, handle, JNI_FALSE, |doc| {
        Ok(if doc.can_undo() { JNI_TRUE } else { JNI_FALSE })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_canRedo(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    with_doc_read(&mut env, handle, JNI_FALSE, |doc| {
        Ok(if doc.can_redo() { JNI_TRUE } else { JNI_FALSE })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_getLineCount(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    with_doc_read(&mut env, handle, 0, |doc| Ok(doc.len_lines() as jint))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_getUtf16Length(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    with_doc_read(&mut env, handle, 0, |doc| Ok(doc.len_utf16() as jint))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_getLine(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    line_index: jint,
    trim_newline: jboolean,
) -> jstring {
    let line_opt = with_doc_read(&mut env, handle, None, move |doc| {
        if line_index < 0 {
            return Ok(None);
        }
        Ok(doc.get_line(line_index as usize, trim_newline == JNI_TRUE))
    });

    match line_opt {
        Some(s) => match env.new_string(s) {
            Ok(output) => output.into_raw(),
            Err(_) => std::ptr::null_mut(),
        },
        None => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_getLines(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    start_line: jint,
    end_line: jint,
    trim_newline: jboolean,
) -> jobjectArray {
    let lines = with_doc_read(&mut env, handle, Vec::new(), move |doc| {
        let start = start_line.max(0) as usize;
        let end = end_line.max(0) as usize;
        Ok(doc.get_lines(start, end, trim_newline == JNI_TRUE))
    });

    let string_class = match env.find_class("java/lang/String") {
        Ok(c) => c,
        Err(_) => return std::ptr::null_mut(),
    };

    let empty_string = match env.new_string("") {
        Ok(s) => s,
        Err(_) => return std::ptr::null_mut(),
    };

    let array = match env.new_object_array(lines.len() as jint, &string_class, &empty_string) {
        Ok(arr) => arr,
        Err(_) => return std::ptr::null_mut(),
    };

    for (i, line) in lines.iter().enumerate() {
        if let Ok(js) = env.new_string(line) {
            let _ = env.set_object_array_element(&array, i as jint, &js);
        }
    }

    array.into_raw()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_isModified(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    with_doc_read(&mut env, handle, JNI_FALSE, |doc| {
        Ok(if doc.is_modified() { JNI_TRUE } else { JNI_FALSE })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_isReadOnly(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    with_doc_read(&mut env, handle, JNI_FALSE, |doc| {
        Ok(if doc.is_read_only() { JNI_TRUE } else { JNI_FALSE })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_setReadOnly(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    read_only: jboolean,
) {
    with_doc_write(&mut env, handle, (), move |doc| {
        doc.set_read_only(read_only == JNI_TRUE);
        Ok(())
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_getEncoding(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let name = with_doc_read(&mut env, handle, "UTF-8", |doc| Ok(doc.encoding_name()));
    match env.new_string(name) {
        Ok(output) => output.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_texto_core_NativeLib_getLineEnding(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let le = with_doc_read(&mut env, handle, "\n", |doc| Ok(doc.line_ending_str()));
    match env.new_string(le) {
        Ok(output) => output.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}
