use ropey::Rope;

/// Helper functions for converting between UTF-16 code unit offsets (used by Android IME / Java String)
/// and char/line offsets in `ropey::Rope`.
pub struct BufferUtils;

impl BufferUtils {
    /// Convert a UTF-16 code unit offset to a char index in the rope.
    pub fn utf16_offset_to_char_idx(rope: &Rope, utf16_offset: usize) -> usize {
        rope.utf16_cu_to_char(utf16_offset)
    }

    /// Convert a char index in the rope to a UTF-16 code unit offset.
    pub fn char_idx_to_utf16_offset(rope: &Rope, char_idx: usize) -> usize {
        rope.char_to_utf16_cu(char_idx)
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
}

#[cfg(test)]
mod tests {
    use super::*;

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
}
