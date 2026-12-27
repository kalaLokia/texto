//! Prepare a single swap on a detached draft. Line separators belong to
//! positions, so moving the unterminated final line never joins two lines.
use crate::{bookmarks::ReplacementMap, buffer::BufferUtils, document::Document};
use std::collections::HashSet;

// Budget the worker independently of the size of the open document. Sorting
// also needs indices, two bookmark maps and potentially folded keys.
const MAX_INDEXED_LINES: usize = 128 * 1024;
const MAX_INDEXED_BYTES: usize = 8 * 1024 * 1024;
const MAX_OUTPUT: usize = 32 * 1024 * 1024;
const MAX_LINE: usize = 2 * 1024 * 1024;
// JNI returns UTF-16 endpoints, an empty array for no change, or this sentinel.
const TOO_LARGE: Option<[i32; 2]> = Some([-1, -1]);

fn body(s: &str) -> &str {
    s.trim_end_matches([
        '\r', '\n', '\u{b}', '\u{c}', '\u{85}', '\u{2028}', '\u{2029}',
    ])
}

// Join identifier words only across internal separators. Keep punctuation,
// leading indentation and trailing whitespace intact.
fn word_case(s: &str, op: &str, out: &mut String, caret: usize) -> usize {
    // Resolve gaps and acronym boundaries with the full line available.
    // A separately transformed prefix would retain an internal gap as whitespace.
    static MARK: std::sync::LazyLock<regex::Regex> =
        std::sync::LazyLock::new(|| regex::Regex::new(r"\p{M}").unwrap());
    let mut units = 0;
    let mut mapped = None;
    let mut chars = s.char_indices().peekable();
    let mut previous: Option<char> = None;
    let mut gap: Option<usize> = None;
    while let Some((i, ch)) = chars.next() {
        if mapped.is_none() && caret < units + ch.len_utf16() {
            let mut offset = out.encode_utf16().count();
            if let Some(start) = gap {
                // Separators are ASCII. An internal run becomes one separator
                // (zero for camelCase), while a literal run keeps its length.
                let rest = s[i..].trim_start_matches([' ', '_', '-']);
                let internal = rest.starts_with(char::is_alphanumeric);
                offset += if internal {
                    usize::from(op != "CAMEL")
                } else {
                    i - start
                };
            }
            mapped = Some(offset);
        }
        units += ch.len_utf16();
        // Keep an internal apostrophe in the same title word, including
        // when the input is all caps. Quotation marks still delimit words.
        if op == "TITLE"
            && matches!(ch, '\'' | '’')
            && gap.is_none()
            && previous.is_some_and(char::is_alphabetic)
            && chars.peek().is_some_and(|(_, next)| next.is_alphabetic())
        {
            out.push(ch);
            previous = Some(ch);
            continue;
        }
        // Keep the base letter for case boundaries. Some Unicode marks are
        // also alphabetic, so check their category before is_alphanumeric.
        if previous.is_some()
            && gap.is_none()
            && !ch.is_ascii()
            && MARK.is_match(&s[i..i + ch.len_utf8()])
        {
            out.push(ch);
            continue;
        }
        if !ch.is_alphanumeric() {
            if previous.is_some() && matches!(ch, ' ' | '_' | '-') {
                gap.get_or_insert(i);
            } else {
                if let Some(start) = gap.take() {
                    out.push_str(&s[start..i]);
                }
                out.push(ch);
                previous = None;
            }
            continue;
        }
        let boundary = gap.take().is_some()
            || previous.is_some_and(|prev| {
                ch.is_uppercase()
                    && (prev.is_lowercase()
                        || prev.is_numeric()
                        || (prev.is_uppercase()
                            && chars.peek().is_some_and(|(_, next)| next.is_lowercase())))
            });
        if boundary && op != "CAMEL" {
            out.push(if op == "TITLE" { ' ' } else { '_' });
        }
        if (op == "TITLE" && (previous.is_none() || boundary)) || (op == "CAMEL" && boundary) {
            out.extend(ch.to_uppercase());
        } else {
            out.extend(ch.to_lowercase());
        }
        previous = Some(ch);
    }
    if let Some(start) = gap {
        out.push_str(&s[start..]);
    }
    mapped.unwrap_or_else(|| out.encode_utf16().count())
}

pub fn stage(
    doc: &mut Document,
    op: &str,
    low: usize,
    high: usize,
    width: i32,
) -> Option<[i32; 2]> {
    if high > doc.len_utf16() || low > high || !(1..=32).contains(&width.unsigned_abs()) {
        return None;
    }
    let (a, col) = doc.offset_to_line_col(low);
    let (b, end_col) = doc.offset_to_line_col(high);
    let last = b - usize::from(b > a && end_col == 0);
    let rope = doc.rope();
    let newline = doc.line_ending_str();
    let mut first = if op == "UP" { a.checked_sub(1)? } else { a };
    let stop = last + 1 + usize::from(op == "DOWN" || (op == "JOIN" && a == last));
    if stop > doc.len_lines() {
        return None;
    }
    let mut start = rope.line_to_char(first);
    let mut end = rope.line_to_char(stop);
    let mut base = rope.char_to_utf16_cu(start);
    let mut count = stop - first;
    let independent = matches!(
        op,
        "INDENT"
            | "OUTDENT"
            | "TRIM"
            | "UPPER"
            | "LOWER"
            | "TITLE"
            | "CAMEL"
            | "SNAKE"
            | "SPACES"
            | "TABS"
    ) || op.starts_with("COMMENT:");
    let mut preserves_endings = independent;
    if !independent
        && !matches!(op, "ABOVE" | "BELOW" | "DELETE")
        && (count > MAX_INDEXED_LINES || rope.slice(start..end).len_bytes() > MAX_INDEXED_BYTES)
    {
        return TOO_LARGE;
    }
    let mut origins = Vec::new();
    let mut out = String::new();
    let selection;
    let mut replacement = None;
    let width_abs = width.unsigned_abs() as usize;
    let spaces = " ".repeat(width_abs);
    let indent = if width < 0 { "\t" } else { &spaces };
    match op {
        "DUPLICATE" if low != high => {
            start = BufferUtils::utf16_offset_to_char_idx(rope, high);
            end = start;
            out = doc.get_text_slice_utf16(low, high - low);
            first = b + usize::from(end_col != 0);
            count = 0;
            origins = vec![-1; b - a];
            selection = (high, high + (high - low));
        }
        "ABOVE" | "BELOW" | "DUPLICATE" => {
            let above = op == "ABOVE";
            first = if above { a } else { stop };
            start = rope.line_to_char(first);
            end = start;
            count = 0;
            origins = vec![-1];
            let at_end = first == doc.len_lines();
            if at_end {
                out.push_str(newline);
            }
            let cursor =
                rope.char_to_utf16_cu(start) + out.len() + if op == "DUPLICATE" { col } else { 0 };
            if op == "DUPLICATE" {
                out.push_str(body(&rope.line(a).to_string()));
            }
            if !at_end {
                out.push_str(newline);
            }
            selection = (cursor, cursor);
        }
        "DELETE" => {
            if stop == doc.len_lines() && a > 0 {
                let prev = rope.line(a - 1);
                let n = prev.len_chars();
                start -= if n >= 2 && prev.slice(n - 2..) == "\r\n" {
                    2
                } else {
                    1
                };
                base = rope.char_to_utf16_cu(start);
            }
            if count > MAX_INDEXED_LINES {
                return TOO_LARGE;
            }
            selection = (base, base);
        }
        _ if independent => {
            // No per-line table or bookmark permutation for edits that
            // preserve line order. Reuse one buffer across chunk boundaries.
            let range = rope.slice(start..end);
            let comment = op.strip_prefix("COMMENT:");
            let mut scratch = String::new();
            let mut remove = comment.is_some();
            if let Some(prefix) = comment {
                for line in range.lines().take(count) {
                    if line.len_bytes() > MAX_LINE {
                        return TOO_LARGE;
                    }
                    scratch.clear();
                    scratch.extend(line.chunks());
                    if !body(&scratch).trim_start().starts_with(prefix) {
                        remove = false;
                        break;
                    }
                }
            }
            let mut moved_start = base;
            let mut moved_end = base;
            let mut changed = false;
            let mut trailing = 0;
            let mut rendered = String::new();
            let mut output = ropey::RopeBuilder::new();
            let mut output_bytes: usize = 0;
            for (idx, line) in range.lines().take(count).enumerate() {
                if line.len_bytes() > MAX_LINE {
                    return TOO_LARGE;
                }
                let raw = line.as_str().unwrap_or_else(|| {
                    scratch.clear();
                    scratch.extend(line.chunks());
                    &scratch
                });
                let s = body(raw);
                let sep = &raw[s.len()..];
                rendered.clear();
                let mut mapped_caret = None;
                match op {
                    "INDENT" => {
                        rendered.push_str(indent);
                        rendered.push_str(s);
                    }
                    "OUTDENT" => rendered.push_str(s.strip_prefix('\t').unwrap_or_else(|| {
                        &s[s.bytes().take(width_abs).take_while(|&c| c == b' ').count()..]
                    })),
                    "TRIM" => rendered.push_str(s.trim_end()),
                    "TITLE" | "CAMEL" | "SNAKE" => {
                        mapped_caret = Some(word_case(
                            s,
                            op,
                            &mut rendered,
                            if low == high { col } else { 0 },
                        ));
                    }
                    "UPPER" => rendered.push_str(&s.to_uppercase()),
                    "LOWER" => rendered.push_str(&s.to_lowercase()),
                    "SPACES" => {
                        let tabs = memchr::memchr_iter(b'\t', s.as_bytes()).count();
                        if tabs * (width_abs - 1) + s.len()
                            > MAX_OUTPUT - output_bytes.min(MAX_OUTPUT)
                        {
                            return TOO_LARGE;
                        }
                        rendered.push_str(&s.replace('\t', &spaces));
                    }
                    "TABS" => rendered.push_str(&s.replace(&spaces, "\t")),
                    _ => {
                        let prefix = comment?;
                        let t = s.trim_start();
                        rendered.push_str(&s[..s.len() - t.len()]);
                        if remove {
                            let rest = t.strip_prefix(prefix)?;
                            rendered.push_str(rest.strip_prefix(' ').unwrap_or(rest));
                        } else {
                            rendered.push_str(prefix);
                            rendered.push(' ');
                            rendered.push_str(t);
                        }
                    }
                }
                // Removing a whole line body can turn two separators into one CRLF.
                if rendered.is_empty() && !s.is_empty() && sep == "\n" {
                    let pos = rope.line_to_char(first + idx);
                    if pos > 0 && rope.char(pos - 1) == '\r' {
                        preserves_endings = false;
                    }
                }
                // Defer even the output allocation until the first edit.
                // Share the unchanged prefix with the original rope.
                if !changed && rendered != s {
                    changed = true;
                    start = rope.line_to_char(first + idx);
                }
                if changed {
                    output_bytes += rendered.len() + sep.len();
                    if output_bytes > MAX_OUTPUT {
                        return TOO_LARGE;
                    }
                    output.append(&rendered);
                    output.append(sep);
                }
                let len = rendered.encode_utf16().count();
                let adjust = |c: usize| {
                    if let Some(mapped) = mapped_caret.filter(|_| low == high) {
                        return mapped;
                    }
                    if low == high && matches!(op, "UPPER" | "LOWER" | "SPACES" | "TABS") {
                        let n = s
                            .chars()
                            .scan(0, |units, ch| {
                                *units += ch.len_utf16();
                                (*units <= c).then_some(ch.len_utf8())
                            })
                            .sum::<usize>();
                        let prefix = &s[..n];
                        let converted = match op {
                            "UPPER" => prefix.to_uppercase(),
                            "LOWER" => prefix.to_lowercase(),
                            "SPACES" => prefix.replace('\t', &spaces),
                            _ => prefix.replace(&spaces, "\t"),
                        };
                        converted.encode_utf16().count().min(len)
                    } else if matches!(op, "INDENT" | "OUTDENT") || comment.is_some() {
                        c.saturating_add_signed(rendered.len() as isize - s.len() as isize)
                            .min(len)
                    } else {
                        c.min(len)
                    }
                };
                if idx == 0 {
                    moved_start = base + adjust(col);
                }
                if idx + 1 == count && low != high {
                    moved_end = base + adjust(end_col);
                }
                trailing = sep.chars().count();
                base += len + trailing;
            }
            if !changed {
                return None;
            }
            selection = if low == high {
                (moved_start, moved_start)
            } else if matches!(op, "INDENT" | "OUTDENT") || comment.is_some() {
                (moved_start, if b > last { base } else { moved_end })
            } else {
                (
                    rope.char_to_utf16_cu(rope.line_to_char(first)),
                    base - if b == last { trailing } else { 0 },
                )
            };
            replacement = Some(output.finish());
            count = 0;
        }
        _ => {
            origins = (0..count as i32).collect();
            let raw = rope.slice(start..end).to_string();
            let mut offset = 0;
            let lines: Vec<_> = rope
                .slice(start..end)
                .lines()
                .take(count)
                .map(|line| {
                    let s = &raw[offset..offset + line.len_bytes()];
                    offset += s.len();
                    let text = body(s);
                    (text, &s[text.len()..])
                })
                .collect();
            let text = |i: i32| lines[i as usize].0;
            match op {
                "UP" => origins.rotate_left(1),
                "DOWN" => origins.rotate_right(1),
                "ASC" | "DESC" | "ASC_FOLD" | "DESC_FOLD" => {
                    let desc = op.starts_with("DESC");
                    if op.ends_with("FOLD") {
                        origins.sort_by_cached_key(|i| text(*i).to_lowercase());
                    } else {
                        origins.sort_by_key(|i| text(*i));
                    }
                    if desc {
                        origins.reverse();
                    }
                }
                "UNIQUE" => {
                    let mut seen = HashSet::new();
                    origins.retain(|i| seen.insert(text(*i)));
                }
                "UNIQUE_FOLD" => {
                    let mut seen = HashSet::new();
                    origins.retain(|i| seen.insert(text(*i).to_lowercase()));
                }
                "JOIN" => origins.truncate(1),
                _ => {}
            }
            let mut moved_start = base;
            let mut moved_end = base;
            for (idx, &src) in origins.iter().enumerate() {
                let s = text(src);
                let before = out.len();
                match op {
                    "JOIN" => {
                        for (j, (t, _)) in lines.iter().enumerate() {
                            if j > 0 {
                                out.push(' ');
                            }
                            out.push_str(if j == 0 { t.trim_end() } else { t.trim() });
                        }
                    }
                    _ => out.push_str(s),
                }
                let len = out[before..].encode_utf16().count();
                if src as usize + first == a {
                    moved_start = base + col.min(len);
                }
                if low != high && src as usize + first == last {
                    moved_end = base + end_col.min(len);
                }
                let sep = if idx + 1 == origins.len() {
                    lines.last()?.1
                } else {
                    lines[idx].1
                };
                base += len + sep.chars().count();
                out.push_str(sep);
                if src as usize + first == last && b > last {
                    moved_end = base;
                }
            }
            if raw == out && !matches!(op, "UP" | "DOWN") {
                return None;
            }
            selection = if low == high {
                (moved_start, moved_start)
            } else if matches!(op, "UP" | "DOWN") {
                (moved_start, moved_end)
            } else {
                (
                    rope.char_to_utf16_cu(start),
                    base - if b == last {
                        lines.last()?.1.chars().count()
                    } else {
                        0
                    },
                )
            };
        }
    }
    let (lo, hi) = selection;
    let map = ReplacementMap::lines(first, count, origins, [low, lo]);
    if !doc.stage_tool(
        start,
        end,
        replacement.unwrap_or_else(|| ropey::Rope::from_str(&out)),
        map,
        preserves_endings,
    ) {
        return None;
    }
    // Case expansion or a tab conversion can leave the old column in
    // the middle of a UTF-16 surrogate pair.
    let boundary = |offset: usize| {
        let chars = BufferUtils::utf16_offset_to_char_idx(doc.rope(), offset.min(doc.len_utf16()));
        doc.rope().char_to_utf16_cu(chars) as i32
    };
    Some([boundary(lo), boundary(hi)])
}

#[cfg(test)]
mod tests {
    use super::*;

    fn edit(text: &str, op: &str, low: usize, high: usize, expected: &str) -> [i32; 2] {
        let mut doc = Document::new_empty();
        doc.insert_utf16(0, text);
        let offsets = stage(&mut doc, op, low, high, 2).unwrap();
        assert_eq!(doc.rope(), expected);
        doc.undo().unwrap();
        assert_eq!(doc.rope(), text);
        doc.redo().unwrap();
        assert_eq!(doc.rope(), expected);
        offsets
    }

    #[test]
    fn dense_lines_stream_without_a_per_line_map_and_reordering_is_bounded() {
        let mut doc = Document::new_empty();
        let prefix = "a\n".repeat(MAX_INDEXED_LINES + 1);
        doc.insert_utf16(0, &prefix);
        let n = doc.len_utf16();
        assert_eq!(stage(&mut doc, "TRIM", 0, n, 4), None);
        for op in ["ASC", "UNIQUE_FOLD", "DOWN"] {
            assert_eq!(stage(&mut doc, op, 0, n, 4), TOO_LARGE);
        }
        assert_eq!(doc.rope(), prefix.as_str());
        doc.insert_utf16(n, "b  \r\nc\rd");
        doc.toggle_bookmark(MAX_INDEXED_LINES);
        let ends = doc.ending_summary();
        let high = doc.len_utf16();
        assert_eq!(
            stage(&mut doc, "TRIM", 0, high, 4),
            Some([0, (high - 2) as i32])
        );
        assert_eq!(doc.get_text_slice_utf16(n, 8), "b\r\nc\rd");
        assert_eq!(doc.ending_summary(), ends);
        assert_eq!(doc.bookmarks(), [MAX_INDEXED_LINES as i32]);
        doc.undo();
        assert_eq!(doc.get_text_slice_utf16(n, 8), "b  \r\nc\rd");
    }

    #[test]
    fn removing_line_body_joins_crlf_through_history_and_subsequent_edits() {
        for (op, body) in [("TRIM", "  "), ("OUTDENT", "  "), ("COMMENT://", "// ")] {
            let mut doc = Document::from_text(&format!("a\r{body}\nb"));
            let before = doc.ending_summary();
            stage(&mut doc, op, 2, 2, 2).unwrap();
            assert_eq!(doc.rope(), "a\r\nb");
            assert_eq!(doc.ending_summary(), [0, 1, 0, 0]);
            doc.undo().unwrap();
            assert_eq!(doc.ending_summary(), before);
            doc.redo().unwrap();
            assert_eq!(doc.ending_summary(), [0, 1, 0, 0]);
            doc.insert_utf16(2, "x");
            assert_eq!(doc.ending_summary(), before);
        }
    }

    #[test]
    fn mixed_counts_follow_line_removal_and_undo() {
        let mut doc = Document::new_empty();
        doc.insert_utf16(0, "a\r\nb\nc\rd");
        let before = doc.ending_summary();
        stage(&mut doc, "DELETE", 3, 3, 4).unwrap();
        assert_eq!(doc.ending_summary(), [0, 1, 1, 0]);
        doc.undo();
        assert_eq!(doc.ending_summary(), before);
    }

    #[test]
    fn move_mixed_block_tracks_old_and_new_marks() {
        let mut doc = Document::new_empty();
        doc.insert_utf16(0, "a\r\n😀\nb\rc");
        doc.toggle_bookmark(1);
        let mut draft = doc.fork_draft();
        assert_eq!(stage(&mut draft, "DOWN", 3, 8, 4), Some([5, 9]));
        doc.toggle_bookmark(3);
        let (rope, endings, map) = draft.prepared_buffer();
        assert!(doc.publish_buffer(doc.revision(), rope, endings, map));
        assert_eq!(doc.rope(), "a\r\nc\n😀\rb");
        assert_eq!(doc.bookmarks(), [1, 2]);
        doc.toggle_bookmark(3);
        assert_eq!(doc.undo(), Some(3));
        assert_eq!(doc.bookmarks(), [1, 2, 3]);
        assert_eq!(doc.redo(), Some(5));
        assert_eq!(doc.bookmarks(), [1, 2, 3]);
    }

    #[test]
    fn logical_range_and_caret_commands() {
        assert_eq!(edit("a\nb\nc", "INDENT", 0, 4, "  a\n  b\nc"), [2, 8]);
        assert_eq!(edit("a\n  b", "OUTDENT", 3, 3, "a\nb"), [2, 2]);
        edit("a\nb", "DUPLICATE", 2, 2, "a\nb\nb");
        edit("a😀b", "DUPLICATE", 1, 3, "a😀😀b");
        edit("a\r\nb", "DELETE", 3, 3, "a");
        edit("a\nb", "JOIN", 0, 0, "a b");
        edit("a\nb", "ABOVE", 2, 2, "a\n\nb");
        edit("a\nb", "BELOW", 2, 2, "a\nb\n");
        edit("a\nb", "COMMENT://", 0, 3, "// a\n// b");
        edit("  // a", "COMMENT://", 0, 0, "  a");
        edit("a\n", "UP", 2, 2, "\na");
    }

    #[test]
    fn case_preserves_contractions_and_combining_marks() {
        edit("don't stop", "TITLE", 0, 0, "Don't Stop");
        edit("DON'T STOP", "TITLE", 0, 0, "Don't Stop");
        edit("IT’S READY", "TITLE", 0, 0, "It’s Ready");
        edit("'hello' world", "TITLE", 0, 0, "'Hello' World");
        assert_eq!(
            edit("cafe\u{301} world", "CAMEL", 6, 6, "cafe\u{301}World"),
            [5, 5]
        );
        edit("a\u{308}pple pie", "TITLE", 0, 0, "A\u{308}pple Pie");
        edit("cafe\u{301}Menu", "SNAKE", 0, 0, "cafe\u{301}_menu");
    }

    #[test]
    fn case_caret_follows_full_word_boundaries() {
        assert_eq!(edit("a   b😀", "CAMEL", 3, 3, "aB😀"), [1, 1]);
        assert_eq!(edit("hello world", "CAMEL", 6, 6, "helloWorld"), [5, 5]);
        assert_eq!(edit("HTTPServer", "SNAKE", 5, 5, "http_server"), [6, 6]);
        assert_eq!(edit("a   b", "TITLE", 4, 4, "A B"), [2, 2]);
        assert_eq!(edit("a   ", "TITLE", 3, 3, "A   "), [3, 3]);
    }

    #[test]
    fn range_transforms_preserve_untouched_lines() {
        edit("z\nb\na\nb\nd", "ASC", 2, 8, "z\na\nb\nb\nd");
        edit("z\nb\nA\nB\nd", "UNIQUE_FOLD", 2, 8, "z\nb\nA\nd");
        edit("a  \nb  ", "TRIM", 1, 1, "a\nb  ");
        edit("\ta", "SPACES", 0, 0, "  a");
        edit("  a", "TABS", 0, 0, "\ta");
        edit("  HTTPServer_name  ", "TITLE", 0, 0, "  Http Server Name  ");
        edit(
            "first-name here\r\nlast_name",
            "CAMEL",
            0,
            26,
            "firstNameHere\r\nlastName",
        );
        assert_eq!(
            edit("helloWorld 😀", "SNAKE", 13, 13, "hello_world 😀"),
            [14, 14]
        );
        edit("ß", "UPPER", 0, 0, "SS");
        assert_eq!(edit("ß😀", "UPPER", 3, 3, "SS😀"), [4, 4]);
    }
}
