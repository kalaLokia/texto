use crate::document::{Document, DocumentSnapshot};
use crate::handles;
use crate::io::{DetectedEncoding, LineEnding};
use crate::search::{SearchEngine, SearchOptions};
use crate::syntax::Language;
use jni::objects::{JClass, JString};
use jni::sys::{
    jboolean, jint, jintArray, jlong, jobjectArray, jsize, jstring, JNI_FALSE, JNI_TRUE,
};
use jni::JNIEnv;
use std::panic::catch_unwind;

fn throw_exception(env: &mut JNIEnv, msg: &str) {
    let _ = env.throw_new("java/lang/RuntimeException", msg);
}

fn with_document<F, R>(env: &mut JNIEnv, handle: jlong, default: R, f: F) -> R
where
    F: FnOnce(&handles::Entry) -> Result<R, String> + std::panic::UnwindSafe,
{
    match catch_unwind(move || {
        let owned = handles::acquire(handle)?;
        f(&owned)
    }) {
        Ok(Ok(val)) => val,
        Ok(Err(err)) => {
            throw_exception(env, &err);
            default
        }
        Err(_) => {
            throw_exception(env, "Panic in Rust document operation");
            default
        }
    }
}

fn with_doc_read<F, R>(env: &mut JNIEnv, handle: jlong, default: R, f: F) -> R
where
    F: FnOnce(&Document) -> Result<R, String> + std::panic::UnwindSafe,
{
    with_document(env, handle, default, move |entry| {
        let doc = entry
            .document
            .read()
            .map_err(|_| "Document lock poisoned")?;
        f(&doc)
    })
}

fn with_doc_write<F, R>(env: &mut JNIEnv, handle: jlong, default: R, f: F) -> R
where
    F: FnOnce(&mut Document) -> Result<R, String> + std::panic::UnwindSafe,
{
    with_document(env, handle, default, move |entry| {
        let mut doc = entry
            .document
            .write()
            .map_err(|_| "Document lock poisoned")?;
        f(&mut doc)
    })
}

fn with_snapshot<F, R>(env: &mut JNIEnv, handle: jlong, default: R, f: F) -> R
where
    F: FnOnce(DocumentSnapshot) -> Result<R, String> + std::panic::UnwindSafe,
{
    with_document(env, handle, default, move |entry| {
        let snapshot = entry
            .document
            .read()
            .map_err(|_| "Document lock poisoned")?
            .snapshot();
        f(snapshot)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_stringFromJNI(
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
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_coreVersion(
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
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_createDocument(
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
        handles::register(doc)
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
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_openDocument(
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
        Ok::<jlong, String>(handles::register(doc))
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
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_openDocumentWithEncoding(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    encoding: JString,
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

    let enc_str: Option<String> = if encoding.is_null() {
        None
    } else {
        env.get_string(&encoding).ok().map(|s| s.into())
    };

    let result = catch_unwind(|| {
        let doc = Document::open_file_with_encoding(&path_str, enc_str.as_deref())
            .map_err(|e| format!("{e:?}"))?;
        Ok::<jlong, String>(handles::register(doc))
    });

    match result {
        Ok(Ok(handle)) => handle,
        Ok(Err(e)) => {
            throw_exception(&mut env, &e);
            0
        }
        Err(_) => {
            throw_exception(&mut env, "Rust panic in openDocumentWithEncoding");
            0
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_forkDraft(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jlong {
    with_doc_read(&mut env, handle, 0, |doc| {
        Ok(handles::register(doc.fork_draft()))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_writeDraft(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    path: JString,
) {
    let path: String = match env.get_string(&path) {
        Ok(value) => value.into(),
        Err(error) => return throw_exception(&mut env, &error.to_string()),
    };
    with_snapshot(&mut env, handle, (), move |snapshot| {
        snapshot
            .write_draft(path.as_ref())
            .map_err(|e| e.to_string())
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_openDraft(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jlong {
    let path: String = match env.get_string(&path) {
        Ok(value) => value.into(),
        Err(error) => {
            throw_exception(&mut env, &error.to_string());
            return 0;
        }
    };
    match catch_unwind(|| Document::open_draft(path.as_ref()).map(handles::register)) {
        Ok(Ok(handle)) => handle,
        _ => {
            throw_exception(&mut env, "Unable to read UTF-8 draft");
            0
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_saveDocument(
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

    with_document(&mut env, handle, JNI_FALSE, move |entry| {
        entry
            .save(path_opt.as_deref().map(std::path::Path::new))
            .map(|saved| saved as jboolean)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_destroyDocument(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    let _ = catch_unwind(|| handles::close(handle));
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_insertText(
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
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_deleteText(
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
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_undo(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    with_doc_write(&mut env, handle, -1, |doc| {
        Ok(doc.undo().map(|cur| cur as jint).unwrap_or(-1))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_beginUndoGroup(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    with_doc_write(&mut env, handle, (), |doc| {
        doc.begin_undo_group();
        Ok(())
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_endUndoGroup(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    with_doc_write(&mut env, handle, (), |doc| {
        doc.end_undo_group();
        Ok(())
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_redo(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    with_doc_write(&mut env, handle, -1, |doc| {
        Ok(doc.redo().map(|cur| cur as jint).unwrap_or(-1))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_canUndo(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    with_doc_read(&mut env, handle, JNI_FALSE, |doc| {
        Ok(if doc.can_undo() { JNI_TRUE } else { JNI_FALSE })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_canRedo(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    with_doc_read(&mut env, handle, JNI_FALSE, |doc| {
        Ok(if doc.can_redo() { JNI_TRUE } else { JNI_FALSE })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_bookmarkExcerpts(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lines: jni::objects::JIntArray,
) -> jobjectArray {
    let mut indices = vec![0; env.get_array_length(&lines).unwrap_or(0) as usize];
    if env.get_int_array_region(&lines, 0, &mut indices).is_err() {
        return std::ptr::null_mut();
    }
    let excerpts: Vec<String> = with_snapshot(&mut env, handle, Vec::new(), |snapshot| {
        Ok(indices
            .into_iter()
            .map(|index| {
                let Some(line) = snapshot.rope.get_line(index as usize) else {
                    return String::new();
                };
                let mut chars = line.chars().take_while(|c| !matches!(c, '\r' | '\n'));
                let mut excerpt: String = chars.by_ref().take(100).collect();
                if chars.next().is_some() {
                    excerpt.push('…');
                }
                excerpt
            })
            .collect())
    });
    string_array(&mut env, &excerpts)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_bookmarks(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jintArray {
    let lines = with_doc_read(&mut env, handle, Vec::new(), |doc| Ok(doc.bookmarks()));
    int_array(&mut env, &lines)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_toggleBookmark(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    line: jint,
) {
    with_doc_write(&mut env, handle, (), |doc| {
        doc.toggle_bookmark(line as usize);
        Ok(())
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_restoreBookmarks(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lines: jni::objects::JIntArray,
) {
    let mut data = vec![0; env.get_array_length(&lines).unwrap_or(0) as usize];
    if env.get_int_array_region(&lines, 0, &mut data).is_err() {
        return;
    }
    with_doc_write(&mut env, handle, (), |doc| {
        doc.restore_bookmarks(&data);
        Ok(())
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_sameText(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    other: jlong,
) -> jboolean {
    let Some(left) = with_snapshot(&mut env, handle, None, |s| Ok(Some(s.rope))) else {
        return JNI_FALSE;
    };
    with_snapshot(&mut env, other, JNI_FALSE, |s| {
        Ok((left == s.rope) as jboolean)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_getLineCount(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    with_doc_read(&mut env, handle, 0, |doc| Ok(doc.len_lines() as jint))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_getUtf16Length(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    with_doc_read(&mut env, handle, 0, |doc| Ok(doc.len_utf16() as jint))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_getLine(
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
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_getLines(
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

    string_array(&mut env, &lines)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_lineWindows(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    first: jint,
    column: jint,
    width: jint,
    metrics: jni::objects::JIntArray,
) -> jobjectArray {
    let count = env.get_array_length(&metrics).unwrap_or(0) as usize / 2;
    let (lines, data) = with_snapshot(&mut env, handle, (Vec::new(), Vec::new()), |snapshot| {
        Ok(crate::buffer::BufferUtils::line_windows(
            &snapshot.rope,
            first.max(0) as usize,
            count,
            column.max(0) as usize,
            width.max(0) as usize,
        ))
    });
    if env.exception_check().unwrap_or(true)
        || env.set_int_array_region(&metrics, 0, &data).is_err()
    {
        return std::ptr::null_mut();
    }
    string_array(&mut env, &lines)
}

fn string_array(env: &mut JNIEnv, lines: &[String]) -> jobjectArray {
    if env.exception_check().unwrap_or(true) {
        return std::ptr::null_mut();
    }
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
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_getWrappedLineCounts(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    max_cols: jint,
    previous: jlong,
    old_count: jint,
) -> jintArray {
    let cols = max_cols.max(1) as usize;
    let counts = if previous < 0 {
        with_snapshot(&mut env, handle, Vec::new(), |snapshot| {
            Ok(crate::buffer::BufferUtils::get_wrapped_line_counts(
                &snapshot.rope,
                cols,
            ))
        })
    } else {
        with_doc_read(&mut env, handle, Vec::new(), |doc| {
            Ok(doc.wrap_patch(previous as u64, old_count as usize, cols))
        })
    };

    if env.exception_check().unwrap_or(true) {
        return std::ptr::null_mut();
    }
    let array = match env.new_int_array(counts.len() as jsize) {
        Ok(arr) => arr,
        Err(_) => return std::ptr::null_mut(),
    };

    if env.set_int_array_region(&array, 0, &counts).is_err() {
        return std::ptr::null_mut();
    }

    array.into_raw()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_isModified(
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
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_setModified(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    modified: jboolean,
) {
    with_doc_write(&mut env, handle, (), move |doc| {
        doc.set_modified(modified == JNI_TRUE);
        Ok(())
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_isReadOnly(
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
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_setReadOnly(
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
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_getEncoding(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let name = with_doc_read(&mut env, handle, "UTF-8", |doc| Ok(doc.encoding_name()));
    if env.exception_check().unwrap_or(true) {
        return std::ptr::null_mut();
    }
    match env.new_string(name) {
        Ok(output) => output.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_getLineEnding(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let le = with_doc_read(&mut env, handle, "\n", |doc| Ok(doc.line_ending_str()));
    if env.exception_check().unwrap_or(true) {
        return std::ptr::null_mut();
    }
    match env.new_string(le) {
        Ok(output) => output.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_offsetToLineCol(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    utf16_offset: jint,
) -> jni::sys::jintArray {
    let (line, col) = with_doc_read(&mut env, handle, (0usize, 0usize), move |doc| {
        Ok(doc.offset_to_line_col(utf16_offset.max(0) as usize))
    });

    int_array(&mut env, &[line as jint, col as jint])
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_offsetByCodePoints(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    cursor: jint,
    delta: jint,
) -> jint {
    with_doc_read(&mut env, handle, -1, |doc| {
        let rope = doc.rope();
        let offset = cursor as usize;
        if offset > rope.len_utf16_cu() {
            return Ok(-1);
        }
        let index = rope.utf16_cu_to_char(offset);
        if rope.char_to_utf16_cu(index) != offset {
            return Ok(-1); // The cursor bisects a surrogate pair.
        }
        let target = index
            .saturating_add_signed(delta as isize)
            .min(rope.len_chars());
        Ok(rope.char_to_utf16_cu(target) as jint)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_displayRange(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    start: jint,
    end: jint,
) -> jintArray {
    let range = with_snapshot(&mut env, handle, (0, 0), |doc| {
        Ok(crate::buffer::BufferUtils::display_range(
            &doc.rope,
            start.max(0) as usize,
            end.max(0) as usize,
        ))
    });
    int_array(&mut env, &[range.0 as jint, range.1 as jint])
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_displayOffset(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    line: jint,
    column: jint,
) -> jint {
    if line < 0 || column < 0 {
        return -1;
    }
    with_snapshot(&mut env, handle, -1, |doc| {
        Ok(
            crate::buffer::BufferUtils::display_offset(&doc.rope, line as usize, column as usize)
                .map_or(-1, |offset| offset as jint),
        )
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_bracketPair(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    caret: jint,
) -> jintArray {
    let pair = with_snapshot(&mut env, handle, None, |snapshot| {
        Ok(crate::buffer::BufferUtils::bracket_pair(
            &snapshot.rope,
            caret.max(0) as usize,
        ))
    });
    int_array(&mut env, pair.as_slice().as_flattened())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_textStatistics(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jintArray {
    let (words, characters) = with_snapshot(&mut env, handle, (0, 0), |snapshot| {
        Ok(crate::buffer::BufferUtils::statistics(&snapshot.rope))
    });
    int_array(&mut env, &[words as jint, characters as jint])
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_endingSummary(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jintArray {
    let counts = with_doc_read(&mut env, handle, [0; 4], |doc| Ok(doc.ending_summary()));
    int_array(&mut env, &counts.map(|n| n as jint))
}

fn int_array(env: &mut JNIEnv, output: &[jint]) -> jintArray {
    if env.exception_check().unwrap_or(true) {
        return std::ptr::null_mut();
    }
    let result = env.new_int_array(output.len() as jint);
    if let Ok(arr) = result {
        let _ = env.set_int_array_region(&arr, 0, output);
        arr.into_raw()
    } else {
        std::ptr::null_mut()
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_lineColToOffset(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    line_index: jint,
    col_utf16: jint,
) -> jint {
    with_doc_read(&mut env, handle, 0, move |doc| {
        let line = line_index.max(0) as usize;
        let col = col_utf16.max(0) as usize;
        Ok(doc.line_col_to_offset(line, col) as jint)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_getTextSlice(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    utf16_offset: jint,
    length_utf16: jint,
) -> jstring {
    let slice = with_doc_read(&mut env, handle, String::new(), move |doc| {
        let offset = utf16_offset.max(0) as usize;
        let len = length_utf16.max(0) as usize;
        Ok(doc.get_text_slice_utf16(offset, len))
    });

    if env.exception_check().unwrap_or(true) {
        return std::ptr::null_mut();
    }
    match env.new_string(slice) {
        Ok(s) => s.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_isEmptyOrWhitespace(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    let result = with_doc_read(&mut env, handle, true, move |doc| {
        Ok(doc.is_empty_or_whitespace())
    });
    if result {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_exportSnapshot(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    path: JString,
) -> jboolean {
    let path_str: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("Invalid path string: {e:?}"));
            return JNI_FALSE;
        }
    };

    let result = with_snapshot(&mut env, handle, false, move |doc| {
        doc.export(path_str.as_ref()).map_err(|e| e.to_string())?;
        Ok(true)
    });

    if result {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_validateSearchRegex(
    mut env: JNIEnv,
    _class: JClass,
    pattern: JString,
    match_case: jboolean,
) -> jstring {
    let pattern_str: String = match env.get_string(&pattern) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("Invalid pattern string: {e:?}"));
            return std::ptr::null_mut();
        }
    };

    let options = SearchOptions {
        match_case: match_case == JNI_TRUE,
        whole_word: false,
        is_regex: true,
        ..Default::default()
    };

    match SearchEngine::validate_query(&pattern_str, &options) {
        Ok(()) => std::ptr::null_mut(),
        Err(err_msg) => match env.new_string(err_msg) {
            Ok(js) => js.into_raw(),
            Err(_) => std::ptr::null_mut(),
        },
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_cancelSearch(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    with_document(&mut env, handle, (), |entry| {
        entry
            .cancelled
            .store(true, std::sync::atomic::Ordering::Relaxed);
        Ok(())
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_publishReplacement(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    revision: jlong,
    prepared: jlong,
) -> jboolean {
    let Some((next, endings, mapping)) = with_doc_read(&mut env, prepared, None, |doc| {
        Ok(Some(doc.prepared_buffer()))
    }) else {
        return JNI_FALSE;
    };
    with_doc_write(&mut env, handle, JNI_FALSE, move |doc| {
        Ok(doc.publish_buffer(revision as u64, next, endings, mapping) as jboolean)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_searchFindMatches(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    query: JString,
    match_case: jboolean,
    whole_word: jboolean,
    is_regex: jboolean,
    max_matches: jint,
    scope_start: jint,
    scope_end: jint,
) -> jintArray {
    let query_str: String = match env.get_string(&query) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("Invalid query string: {e:?}"));
            return std::ptr::null_mut();
        }
    };

    let options = SearchOptions {
        match_case: match_case == JNI_TRUE,
        whole_word: whole_word == JNI_TRUE,
        is_regex: is_regex == JNI_TRUE,
        scope_utf16: match (scope_start, scope_end) {
            (-1, -1) => None,
            (a, b) => Some((a as usize, b as usize)),
        },
    };

    let limit = if max_matches <= 0 {
        1000
    } else {
        max_matches as usize
    };

    let flat_ranges = with_document(&mut env, handle, Vec::new(), move |entry| {
        let doc = entry
            .document
            .read()
            .map_err(|_| "Document lock poisoned")?
            .snapshot();
        let matches = SearchEngine::find_matches(
            &doc.rope,
            &query_str,
            &options,
            limit,
            Some(&entry.cancelled),
        )?;
        let mut flat = Vec::with_capacity(matches.len() * 2);
        for m in matches {
            flat.push(m.start_utf16 as i32);
            flat.push(m.end_utf16 as i32);
        }
        Ok(flat)
    });

    if env.exception_check().unwrap_or(true) {
        return std::ptr::null_mut();
    }
    match env.new_int_array(flat_ranges.len() as jint) {
        Ok(arr) => {
            let _ = env.set_int_array_region(&arr, 0, &flat_ranges);
            arr.into_raw()
        }
        Err(_) => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_searchReplaceMatch(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    start_utf16: jint,
    end_utf16: jint,
    replacement: JString,
    query: JString,
    match_case: jboolean,
    is_regex: jboolean,
) -> jstring {
    let rep_str: String = match env.get_string(&replacement) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("Invalid replacement string: {e:?}"));
            return std::ptr::null_mut();
        }
    };
    let query_str: String = match env.get_string(&query) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("Invalid query string: {e:?}"));
            return std::ptr::null_mut();
        }
    };

    let options = SearchOptions {
        match_case: match_case == JNI_TRUE,
        whole_word: false,
        is_regex: is_regex == JNI_TRUE,
        ..Default::default()
    };

    let result = with_doc_write(&mut env, handle, String::new(), move |doc| {
        SearchEngine::replace_single(
            doc,
            start_utf16 as usize,
            end_utf16 as usize,
            &rep_str,
            &options,
            &query_str,
        )
    });

    // An empty replacement is a successful deletion.
    if env.exception_check().unwrap_or(true) {
        return std::ptr::null_mut();
    }
    env.new_string(result)
        .map_or(std::ptr::null_mut(), |s| s.into_raw())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_searchReplaceAll(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    query: JString,
    replacement: JString,
    match_case: jboolean,
    whole_word: jboolean,
    is_regex: jboolean,
    scope_start: jint,
    scope_end: jint,
) -> jobjectArray {
    let query_str: String = match env.get_string(&query) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("Invalid query string: {e:?}"));
            return std::ptr::null_mut();
        }
    };
    let rep_str: String = match env.get_string(&replacement) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("Invalid replacement string: {e:?}"));
            return std::ptr::null_mut();
        }
    };

    let options = SearchOptions {
        match_case: match_case == JNI_TRUE,
        whole_word: whole_word == JNI_TRUE,
        is_regex: is_regex == JNI_TRUE,
        scope_utf16: match (scope_start, scope_end) {
            (-1, -1) => None,
            (a, b) => Some((a as usize, b as usize)),
        },
    };

    let preview = with_document(&mut env, handle, Default::default(), move |entry| {
        let mut doc = entry
            .document
            .write()
            .map_err(|_| "Document lock poisoned")?;
        SearchEngine::prepare_all(
            &mut doc,
            &query_str,
            &rep_str,
            &options,
            Some(&entry.cancelled),
        )
    });

    // Count followed by at most three (one-based line, original, expanded) triples.
    let mut fields = vec![preview.count.to_string()];
    for (line, before, after) in preview.examples {
        fields.extend([line.to_string(), before, after]);
    }
    string_array(&mut env, &fields)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_documentGetLanguage(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let name = with_doc_read(
        &mut env,
        handle,
        "Plain Text",
        |doc| Ok(doc.language_name()),
    );

    if env.exception_check().unwrap_or(true) {
        return std::ptr::null_mut();
    }
    match env.new_string(name) {
        Ok(s) => s.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_documentSetLanguage(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_name: JString,
) {
    let name_str: String = match env.get_string(&lang_name) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("Invalid language string: {e:?}"));
            return;
        }
    };

    let language = Language::from_name(&name_str);
    with_doc_write(&mut env, handle, (), move |doc| {
        doc.set_language(language);
        Ok(())
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_documentAutoDetectLanguage(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    file_name: JString,
) -> jstring {
    let name_str: String = match env.get_string(&file_name) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("Invalid file name string: {e:?}"));
            return std::ptr::null_mut();
        }
    };

    let language = Language::from_file_name_or_ext(&name_str);
    let lang_name = with_doc_write(&mut env, handle, "Plain Text", move |doc| {
        doc.set_language(language);
        Ok(language.name())
    });

    if env.exception_check().unwrap_or(true) {
        return std::ptr::null_mut();
    }
    match env.new_string(lang_name) {
        Ok(s) => s.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_nextSyntaxRequest(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jlong {
    with_document(&mut env, handle, 0, |entry| {
        Ok(entry
            .syntax_epoch
            .fetch_add(1, std::sync::atomic::Ordering::Relaxed)
            + 1)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_documentGetVisibleTokens(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    start_line: jint,
    end_line: jint,
    epoch: jlong,
) -> jintArray {
    let packed = with_document(&mut env, handle, Vec::new(), move |entry| {
        let mut job = entry
            .document
            .read()
            .map_err(|_| "Document lock poisoned")?
            .syntax_job();
        let cancelled = || {
            epoch != 0
                && entry
                    .syntax_epoch
                    .load(std::sync::atomic::Ordering::Relaxed)
                    != epoch
        };
        let packed = job.packed(start_line as usize, end_line as usize, cancelled);
        entry
            .document
            .write()
            .map_err(|_| "Document lock poisoned")?
            .finish_syntax(&job);
        Ok(packed)
    });

    if env.exception_check().unwrap_or(true) {
        return std::ptr::null_mut();
    }
    match env.new_int_array(packed.len() as jint) {
        Ok(arr) => {
            if let Err(e) = env.set_int_array_region(&arr, 0, &packed) {
                throw_exception(&mut env, &format!("Failed to copy packed tokens: {e:?}"));
                std::ptr::null_mut()
            } else {
                arr.into_raw()
            }
        }
        Err(_) => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_fitsWindows1252(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    with_snapshot(&mut env, handle, JNI_FALSE, |snapshot| {
        Ok(snapshot
            .rope
            .chunks()
            .all(|chunk| !encoding_rs::WINDOWS_1252.encode(chunk).2) as jboolean)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_documentSetEncoding(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    encoding_name: JString,
) -> jboolean {
    let enc_str: String = match env.get_string(&encoding_name) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("Invalid encoding string: {e:?}"));
            return JNI_FALSE;
        }
    };

    let enc = match DetectedEncoding::from_name(&enc_str) {
        Some(e) => e,
        None => return JNI_FALSE,
    };

    with_doc_write(&mut env, handle, JNI_FALSE, move |doc| {
        if doc.is_read_only() {
            return Ok(JNI_FALSE);
        }
        doc.set_encoding(enc);
        Ok(JNI_TRUE)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_documentSetLineEnding(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    line_ending_name: JString,
) -> jboolean {
    let le_str: String = match env.get_string(&line_ending_name) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("Invalid line ending string: {e:?}"));
            return JNI_FALSE;
        }
    };

    let le = match LineEnding::from_name(&le_str) {
        Some(l) => l,
        None => return JNI_FALSE,
    };

    with_doc_write(&mut env, handle, JNI_FALSE, move |doc| {
        if doc.is_read_only() {
            return Ok(JNI_FALSE);
        }
        doc.set_line_ending(le);
        Ok(JNI_TRUE)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_documentConvertLineEndings(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    line_ending_name: JString,
) -> jboolean {
    let le_str: String = match env.get_string(&line_ending_name) {
        Ok(s) => s.into(),
        Err(e) => {
            throw_exception(&mut env, &format!("Invalid line ending string: {e:?}"));
            return JNI_FALSE;
        }
    };

    let le = match LineEnding::from_name(&le_str) {
        Some(l) => l,
        None => return JNI_FALSE,
    };

    with_doc_write(&mut env, handle, JNI_FALSE, move |doc| {
        if doc.is_read_only() {
            return Ok(JNI_FALSE);
        }
        doc.convert_line_endings(le);
        Ok(JNI_TRUE)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_markdownToHtml(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let html = with_snapshot(&mut env, handle, String::new(), |doc| {
        Ok(crate::markdown::markdown_to_html(&doc.rope))
    });
    if env.exception_check().unwrap_or(true) {
        return std::ptr::null_mut();
    }
    match env.new_string(html) {
        Ok(s) => s.into_raw(),
        Err(e) => {
            throw_exception(
                &mut env,
                &format!("Failed to create markdown HTML string: {e:?}"),
            );
            std::ptr::null_mut()
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_documentGetRevision(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jlong {
    with_doc_read(&mut env, handle, 0i64, |doc| Ok(doc.revision() as jlong))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_documentGetByteLength(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jlong {
    with_doc_read(&mut env, handle, 0i64, |doc| {
        Ok(doc.rope().len_bytes() as jlong)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_fileStyle(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jint {
    with_doc_read(&mut env, handle, 0, |doc| {
        Ok(doc.style.bom as jint | ((doc.style.mixed as jint) << 1))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_restoreFileStyle(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    flags: jint,
) {
    with_doc_write(&mut env, handle, (), |doc| {
        doc.style.bom = flags & 1 != 0;
        // Mixed is derived from the recovered text, including legacy drafts.
        Ok(())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_xyz_kalalokia_texto_core_NativeLib_stageTool(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    command: JString,
    low: jint,
    high: jint,
    width: jint,
) -> jintArray {
    let Ok(command) = env.get_string(&command) else {
        return std::ptr::null_mut();
    };
    let name: String = command.into();
    let result = with_doc_write(&mut env, handle, None, |doc| {
        Ok(crate::tools::stage(
            doc,
            &name,
            low as usize,
            high as usize,
            width,
        ))
    });
    int_array(&mut env, result.as_slice().as_flattened())
}
