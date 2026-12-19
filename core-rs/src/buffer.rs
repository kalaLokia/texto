use ropey::Rope;

/// Helper functions for converting between UTF-16 code unit offsets (used by Android IME / Java String)
/// and char/line offsets in `ropey::Rope`.
pub struct BufferUtils;

impl BufferUtils {
    /// Bounded literal matching for a caret cue. No whole-line allocation.
    pub fn bracket_pair(rope: &Rope, caret: usize) -> Option<[i32; 2]> {
        let pos = rope.utf16_cu_to_char(caret.min(rope.len_utf16_cu()));
        let partner = |c| match c {
            '(' => ')',
            '[' => ']',
            '{' => '}',
            ')' => '(',
            ']' => '[',
            '}' => '{',
            _ => ' ',
        };
        for start in [pos.checked_sub(1), Some(pos)].into_iter().flatten() {
            let Some(c) = rope.get_char(start) else {
                continue;
            };
            if partner(c) == ' ' {
                continue;
            }
            let forward = "([{".contains(c);
            let mut chars = rope.chars_at(if forward { start } else { start + 1 });
            let mut stack = Vec::new();
            for step in 0..8192 {
                let Some(ch) = (if forward { chars.next() } else { chars.prev() }) else {
                    break;
                };
                if partner(ch) == ' ' {
                    continue;
                }
                if "([{".contains(ch) == forward {
                    stack.push(partner(ch));
                } else if stack.pop() != Some(ch) {
                    break;
                } else if stack.is_empty() {
                    let end = if forward { start + step } else { start - step };
                    return Some(
                        [start.min(end), start.max(end)].map(|i| rope.char_to_utf16_cu(i) as i32),
                    );
                }
            }
        }
        None
    }

    /// Count on a detached snapshot. Keep word state across chunks, including
    /// marks in Indic scripts, without treating standalone joiners as words.
    pub fn statistics(rope: &Rope) -> (usize, usize) {
        let mut words = 0;
        let mut inside = false;
        for chunk in rope.chunks() {
            for c in chunk.chars() {
                let word = c == '_'
                    || c.is_alphanumeric()
                    || (inside && !c.is_ascii() && regex_syntax::is_word_character(c));
                words += (word && !inside) as usize;
                inside = word;
            }
        }
        (words, Self::clusters(rope.slice(..), usize::MAX).0)
    }

    // Zero-based logical position for a caret, or touched lines and clusters
    // for a half-open selection. Android and layout offsets stay in UTF-16.
    pub fn display_range(rope: &Rope, a: usize, b: usize) -> (usize, usize) {
        let idx = |n: usize| rope.utf16_cu_to_char(n.min(rope.len_utf16_cu()));
        let start = idx(a.min(b));
        let end = idx(a.max(b));
        let line = rope.char_to_line(start);
        if a == b {
            let mut stop = start;
            if stop > rope.line_to_char(line) && rope.char(stop - 1) == '\r' {
                stop -= 1;
            }
            (
                line,
                Self::clusters(rope.slice(rope.line_to_char(line)..stop), usize::MAX).0,
            )
        } else {
            let last = rope.char_to_line(end.saturating_sub(1).max(start));
            (
                last - line + 1,
                Self::clusters(rope.slice(start..end), usize::MAX).0,
            )
        }
    }

    pub fn display_offset(rope: &Rope, line: usize, column: usize) -> Option<usize> {
        let row = rope.get_line(line)?;
        let content = row.slice(..Self::content_len(row));
        let (count, bytes) = Self::clusters(content, column);
        (count == column)
            .then(|| rope.char_to_utf16_cu(rope.line_to_char(line) + content.byte_to_char(bytes)))
    }

    // Stop at the requested insertion boundary. Supply context from adjacent
    // rope chunks without flattening a long line or a whole selection.
    fn clusters(text: ropey::RopeSlice<'_>, limit: usize) -> (usize, usize) {
        use unicode_segmentation::{GraphemeCursor, GraphemeIncomplete};
        // Rope metadata makes an ASCII line constant-time even across chunks.
        if text.len_bytes() == text.len_chars() {
            if text.len_lines() == 1 {
                let n = limit.min(text.len_bytes());
                return (n, n);
            }
            if limit == usize::MAX {
                // Ropey never splits CRLF between chunks.
                let pairs = text
                    .chunks()
                    .map(|s| s.matches("\r\n").count())
                    .sum::<usize>();
                return (text.len_bytes() - pairs, text.len_bytes());
            }
        }
        let mut cursor = GraphemeCursor::new(0, text.len_bytes(), true);
        let mut count = 0;
        for (chunk, start) in text.chunks().scan(0, |offset, chunk| {
            let start = *offset;
            *offset += chunk.len();
            Some((chunk, start))
        }) {
            while count < limit {
                match cursor.next_boundary(chunk, start) {
                    Ok(Some(_)) => count += 1,
                    Ok(None) => return (count, cursor.cur_cursor()),
                    Err(GraphemeIncomplete::NextChunk) => break,
                    Err(GraphemeIncomplete::PreContext(end)) => {
                        let (prev, base, ..) = text.chunk_at_byte(end - 1);
                        cursor.provide_context(&prev[..end - base], base);
                    }
                    Err(_) => unreachable!("forward traversal with contiguous chunks"),
                }
            }
            if count == limit {
                break;
            }
        }
        (count, cursor.cur_cursor())
    }

    /// Convert a UTF-16 code unit offset to a char index in the rope.
    pub fn utf16_offset_to_char_idx(rope: &Rope, utf16_offset: usize) -> usize {
        rope.utf16_cu_to_char(utf16_offset)
    }

    /// Convert a char index in the rope to a UTF-16 code unit offset.
    pub fn char_idx_to_utf16_offset(rope: &Rope, char_idx: usize) -> usize {
        rope.char_to_utf16_cu(char_idx)
    }

    /// Convert a UTF-16 code unit offset to (line_index, col_utf16_offset).
    pub fn offset_to_line_col(rope: &Rope, utf16_offset: usize) -> (usize, usize) {
        if rope.len_chars() == 0 {
            return (0, 0);
        }
        let clamped_offset = utf16_offset.min(rope.len_utf16_cu());
        let char_idx = rope.utf16_cu_to_char(clamped_offset);
        let line_idx = rope.char_to_line(char_idx);
        let line_start_char = rope.line_to_char(line_idx);
        let line_start_utf16 = rope.char_to_utf16_cu(line_start_char);
        let col = clamped_offset.saturating_sub(line_start_utf16);
        (line_idx, col)
    }

    /// Convert (line_index, col_utf16_offset) to a UTF-16 code unit offset in the rope.
    pub fn line_col_to_offset(rope: &Rope, line_idx: usize, col_utf16: usize) -> usize {
        let total_lines = rope.len_lines();
        if total_lines == 0 {
            return 0;
        }
        let clamped_line = line_idx.min(total_lines - 1);
        let line_start_char = rope.line_to_char(clamped_line);
        let line_start_utf16 = rope.char_to_utf16_cu(line_start_char);
        let line_slice = rope.line(clamped_line);
        let line_utf16_len = line_slice.len_utf16_cu();

        // Read only the delimiter, even when restoring a selection on a very long line.
        let max_col = line_utf16_len - (line_slice.len_chars() - Self::content_len(line_slice));
        line_start_utf16 + col_utf16.min(max_col)
    }

    /// Total length of the rope in UTF-16 code units.
    pub fn total_utf16_len(rope: &Rope) -> usize {
        rope.len_utf16_cu()
    }

    /// Get a line by 0-based index as a String, without trailing line break if `trim_newline` is true.
    pub fn get_line(rope: &Rope, line_idx: usize, trim_newline: bool) -> Option<String> {
        if line_idx >= rope.len_lines() {
            return None;
        }
        let line_slice = rope.line(line_idx);
        let mut s = line_slice.to_string();
        if trim_newline {
            if s.ends_with("\r\n") {
                s.pop();
                s.pop();
            } else if s.ends_with('\n') || s.ends_with('\r') {
                s.pop();
            }
        }
        Some(s)
    }

    /// Get visible lines in range [start_line, end_line] inclusive.
    pub fn get_lines(
        rope: &Rope,
        start_line: usize,
        end_line: usize,
        trim_newline: bool,
    ) -> Vec<String> {
        let total_lines = rope.len_lines();
        if total_lines == 0 || start_line >= total_lines {
            return Vec::new();
        }
        let actual_end = end_line.min(total_lines.saturating_sub(1));
        (start_line..=actual_end)
            .filter_map(|idx| Self::get_line(rope, idx, trim_newline))
            .collect()
    }

    /// Interleaved UTF-16 origin and full content length accompany each slice.
    pub fn line_windows(
        rope: &Rope,
        start: usize,
        count: usize,
        column: usize,
        width: usize,
    ) -> (Vec<String>, Vec<i32>) {
        let mut metrics = Vec::new();
        let lines = (start..start.saturating_add(count).min(rope.len_lines()))
            .map(|idx| {
                let line = rope.line(idx);
                let len = line.len_utf16_cu() - (line.len_chars() - Self::content_len(line));
                let from = line.utf16_cu_to_char(column.min(len));
                let to = line.utf16_cu_to_char(column.saturating_add(width).min(len));
                metrics.extend([line.char_to_utf16_cu(from) as i32, len as i32]);
                line.slice(from..to).to_string()
            })
            .collect();
        (lines, metrics)
    }

    /// Check if the rope is empty or contains only whitespace characters.
    pub fn is_empty_or_whitespace(rope: &Rope) -> bool {
        if rope.len_chars() == 0 {
            return true;
        }
        for chunk in rope.chunks() {
            if chunk.chars().any(|c| !c.is_whitespace()) {
                return false;
            }
        }
        true
    }

    /// Calculate the visual row count for each logical line given a column wrap limit.
    pub fn get_wrapped_line_counts(rope: &Rope, max_cols: usize) -> Vec<i32> {
        let total = rope.len_lines();
        if total == 0 {
            return Vec::new();
        }
        if max_cols == 0 {
            return vec![1; total];
        }
        // For ASCII, byte offsets equal UTF-16 columns. Walk chunks once
        // instead of constructing and inspecting a slice per logical line.
        if rope.len_bytes() == rope.len_chars() {
            let mut rows = Vec::with_capacity(total);
            let mut base = 0;
            let mut start = 0;
            let mut trailing_cr = false;
            for chunk in rope.chunks() {
                for (i, _) in chunk.match_indices('\n') {
                    let cr = if i == 0 {
                        trailing_cr
                    } else {
                        chunk.as_bytes()[i - 1] == b'\r'
                    };
                    let len = base + i - start - usize::from(cr);
                    rows.push(len.div_ceil(max_cols).max(1) as i32);
                    start = base + i + 1;
                }
                base += chunk.len();
                trailing_cr = chunk.ends_with('\r');
            }
            // Ropey also recognizes standalone CR, VT and FF. If any occur,
            // the LF count differs and the general path supplies exact rows.
            if rows.len() + 1 == total {
                rows.push((base - start).div_ceil(max_cols).max(1) as i32);
                return rows;
            }
        }
        rope.lines()
            .map(|line| Self::wrapped_rows(line, max_cols))
            .collect()
    }

    fn content_len(line: ropey::RopeSlice<'_>) -> usize {
        let n = line.len_chars();
        let trim = match n.checked_sub(1).map(|last| line.char(last)) {
            Some('\n') if n >= 2 && line.char(n - 2) == '\r' => 2,
            Some('\n' | '\r') => 1,
            _ => 0,
        };
        n - trim
    }

    pub(crate) fn wrapped_rows(line: ropey::RopeSlice<'_>, cols: usize) -> i32 {
        let trim = line.len_chars() - Self::content_len(line);
        (line.len_utf16_cu() - trim).div_ceil(cols).max(1) as i32
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn nested_brackets_use_utf16_and_stop_at_mismatches_or_limit() {
        let rope = Rope::from_str("😀(a[{}]\r\n)");
        assert_eq!(BufferUtils::bracket_pair(&rope, 2), Some([2, 10]));
        assert_eq!(BufferUtils::bracket_pair(&rope, 11), Some([2, 10]));
        assert_eq!(BufferUtils::bracket_pair(&rope, 4), Some([4, 7]));
        assert_eq!(BufferUtils::bracket_pair(&rope, 9), None);
        assert_eq!(BufferUtils::bracket_pair(&Rope::from_str("([)]"), 0), None);
        let long = Rope::from_str(&format!("({})", "x".repeat(8192)));
        assert_eq!(BufferUtils::bracket_pair(&long, 0), None);
    }

    #[test]
    fn windows_preserve_utf16_origins_and_trim_endings() {
        let rope = Rope::from_str("ab😀cd\r\nx\r\n");
        let (lines, metrics) = BufferUtils::line_windows(&rope, 0, 5, 3, 2);
        assert_eq!(lines, ["😀c", "", ""]);
        assert_eq!(metrics, [2, 6, 1, 1, 0, 0]);
        assert_eq!(BufferUtils::line_windows(&rope, 0, 1, 0, 3).0, ["ab"]);
    }

    #[test]
    fn statistics_across_chunks() {
        for (text, words, characters) in [
            ("", 0, 0),
            ("a\r\nb\rc\n", 3, 6),
            ("e\u{301}\t👩🏽‍💻 क्ष ക്ഷ אב", 4, 10),
            ("one_two,3", 2, 9),
        ] {
            assert_eq!(
                BufferUtils::statistics(&Rope::from_str(text)),
                (words, characters),
                "{text:?}"
            );
        }
        let text = "a".repeat(5000) + &"👩🏽‍💻e\u{301}\r\n".repeat(300);
        assert_eq!(BufferUtils::statistics(&Rope::from_str(&text)), (301, 5900));
    }

    #[test]
    fn logical_positions_and_selections() {
        for text in ["", "a\n", "a\r", "a\r\n"] {
            let rope = Rope::from_str(text);
            let end = rope.len_utf16_cu();
            assert_eq!(
                BufferUtils::display_range(&rope, end, end),
                (rope.len_lines() - 1, 0)
            );
            assert_eq!(
                BufferUtils::display_offset(&rope, rope.len_lines() - 1, 0),
                Some(end)
            );
            assert_eq!(
                BufferUtils::display_offset(&rope, rope.len_lines() - 1, 1),
                None
            );
            assert_eq!(
                BufferUtils::display_offset(&rope, rope.len_lines(), 0),
                None
            );
            if end > 0 {
                assert_eq!(BufferUtils::display_range(&rope, end, 0), (1, 2));
                assert_eq!(BufferUtils::display_offset(&rope, 0, 2), None);
            }
        }
    }

    #[test]
    fn clusters_across_chunks() {
        let unit = "👩🏽‍💻e\u{301}क्षക്ഷא\t";
        let text = unit.repeat(400);
        let rope = Rope::from_str(&text);
        assert!(rope.chunks().count() > 1);
        let end = rope.len_utf16_cu();
        assert_eq!(BufferUtils::display_range(&rope, end, end), (0, 2400));
        assert_eq!(BufferUtils::display_range(&rope, 0, end), (1, 2400));
        assert_eq!(BufferUtils::display_offset(&rope, 0, 2400), Some(end));
        assert_eq!(BufferUtils::display_offset(&rope, 0, 1), Some(7));
    }

    #[test]
    fn wrap_counts_match_slices_at_chunk_and_line_boundaries() {
        for separator in ["\n", "\r\n", "\r", "\u{b}", "\u{c}", "\u{2028}"] {
            for body in ["", "x", "😀x", &"a".repeat(4097)] {
                let text = format!("{body}{separator}{separator}{body}{separator}tail");
                for cols in [1, 2, 17, 4096] {
                    let rope = Rope::from_str(&text);
                    let expected: Vec<_> = rope
                        .lines()
                        .map(|l| BufferUtils::wrapped_rows(l, cols))
                        .collect();
                    assert_eq!(BufferUtils::get_wrapped_line_counts(&rope, cols), expected);
                }
            }
        }
    }

    #[test]
    fn test_utf16_ascii_conversion() {
        let rope = Rope::from_str("Hello World\nLine 2");
        assert_eq!(BufferUtils::utf16_offset_to_char_idx(&rope, 0), 0);
        assert_eq!(BufferUtils::utf16_offset_to_char_idx(&rope, 5), 5);
        assert_eq!(BufferUtils::char_idx_to_utf16_offset(&rope, 5), 5);
        assert_eq!(BufferUtils::total_utf16_len(&rope), 18);
    }

    #[test]
    fn test_utf16_emoji_surrogate_pairs() {
        // "A" (1 cu), "😀" (2 cu, 1 char), "B" (1 cu)
        let text = "A😀B";
        let rope = Rope::from_str(text);
        assert_eq!(rope.len_chars(), 3);
        assert_eq!(BufferUtils::total_utf16_len(&rope), 4);

        // At UTF-16 offset 0: 'A' -> char 0
        assert_eq!(BufferUtils::utf16_offset_to_char_idx(&rope, 0), 0);
        // At UTF-16 offset 1: '😀' -> char 1
        assert_eq!(BufferUtils::utf16_offset_to_char_idx(&rope, 1), 1);
        // At UTF-16 offset 3: 'B' -> char 2
        assert_eq!(BufferUtils::utf16_offset_to_char_idx(&rope, 3), 2);

        assert_eq!(BufferUtils::char_idx_to_utf16_offset(&rope, 0), 0);
        assert_eq!(BufferUtils::char_idx_to_utf16_offset(&rope, 1), 1);
        assert_eq!(BufferUtils::char_idx_to_utf16_offset(&rope, 2), 3);
    }

    #[test]
    fn test_line_extraction() {
        let text = "Line 1\nLine 2\r\nLine 3";
        let rope = Rope::from_str(text);

        assert_eq!(BufferUtils::get_line(&rope, 0, true).unwrap(), "Line 1");
        assert_eq!(BufferUtils::get_line(&rope, 1, true).unwrap(), "Line 2");
        assert_eq!(BufferUtils::get_line(&rope, 2, true).unwrap(), "Line 3");
        assert_eq!(BufferUtils::get_line(&rope, 3, true), None);

        let lines = BufferUtils::get_lines(&rope, 0, 1, true);
        assert_eq!(lines, vec!["Line 1", "Line 2"]);
    }

    #[test]
    fn test_offset_and_line_col_conversions() {
        let text = "Hello\nWorld 🌍\nThird line";
        let rope = Rope::from_str(text);

        // "Hello\n" is 6 UTF-16 code units (0..5 is "Hello", 5 is '\n', 6 is 'W')
        assert_eq!(BufferUtils::offset_to_line_col(&rope, 0), (0, 0));
        assert_eq!(BufferUtils::offset_to_line_col(&rope, 3), (0, 3));
        assert_eq!(BufferUtils::offset_to_line_col(&rope, 6), (1, 0)); // Start of "World 🌍"
        assert_eq!(BufferUtils::offset_to_line_col(&rope, 12), (1, 6)); // '🌍' starts at col 6

        // Reverse conversions
        assert_eq!(BufferUtils::line_col_to_offset(&rope, 0, 0), 0);
        assert_eq!(BufferUtils::line_col_to_offset(&rope, 0, 3), 3);
        assert_eq!(BufferUtils::line_col_to_offset(&rope, 1, 0), 6);
        assert_eq!(BufferUtils::line_col_to_offset(&rope, 1, 6), 12);
    }

    #[test]
    fn test_is_empty_or_whitespace() {
        let empty = Rope::new();
        assert!(BufferUtils::is_empty_or_whitespace(&empty));

        let spaces = Rope::from_str("   \t  \n  \r\n  ");
        assert!(BufferUtils::is_empty_or_whitespace(&spaces));

        let content = Rope::from_str("   \n  a  \n");
        assert!(!BufferUtils::is_empty_or_whitespace(&content));

        let single_char = Rope::from_str(".");
        assert!(!BufferUtils::is_empty_or_whitespace(&single_char));
    }

    #[test]
    fn test_wrapped_line_counts() {
        // Line 0: "0123456789" (10 chars)
        // Line 1: "abcdef" (6 chars)
        // Line 2: "" (empty, 0 chars)
        // Line 3: "hello world wrap" (16 chars)
        let text = "0123456789\nabcdef\n\r\nhello world wrap";
        let rope = Rope::from_str(text);

        // With max_cols = 5:
        // Line 0: 10 chars -> 2 rows
        // Line 1: 6 chars -> 2 rows
        // Line 2: 0 chars -> 1 row
        // Line 3: 16 chars -> 4 rows (5+5+5+1)
        let counts = BufferUtils::get_wrapped_line_counts(&rope, 5);
        assert_eq!(counts, vec![2, 2, 1, 4]);

        // With max_cols = 10:
        // Line 0: 1 row
        // Line 1: 1 row
        // Line 2: 1 row
        // Line 3: 2 rows
        let counts10 = BufferUtils::get_wrapped_line_counts(&rope, 10);
        assert_eq!(counts10, vec![1, 1, 1, 2]);
    }

    #[test]
    fn test_wrapped_line_counts_with_surrogate_pairs() {
        // "😀" is 1 char in Rust, but 2 code units in UTF-16!
        // 6 emojis = 12 UTF-16 code units.
        // With max_cols = 4, 12 UTF-16 cu -> 3 visual rows.
        let text = "😀😀😀😀😀😀\nNormal text";
        let rope = Rope::from_str(text);
        let counts = BufferUtils::get_wrapped_line_counts(&rope, 4);
        assert_eq!(counts, vec![3, 3]);
    }
}
