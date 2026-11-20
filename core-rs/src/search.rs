use crate::buffer::BufferUtils;
use crate::document::Document;
use regex::{Regex, RegexBuilder};
use ropey::Rope;
use std::sync::atomic::{AtomicBool, Ordering};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct SearchOptions {
    pub match_case: bool,
    pub whole_word: bool,
    pub is_regex: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SearchMatch {
    pub start_utf16: usize,
    pub end_utf16: usize,
}

pub struct SearchEngine;

impl SearchEngine {
    /// Validates a search query.
    /// If `is_regex` is true, attempts to compile the regex.
    /// Returns `Ok(())` or `Err(error_string)`.
    pub fn validate_query(query: &str, options: &SearchOptions) -> Result<(), String> {
        if query.is_empty() {
            return Ok(());
        }
        if options.is_regex {
            RegexBuilder::new(query)
                .case_insensitive(!options.match_case)
                .build()
                .map(|_| ())
                .map_err(|e| e.to_string())
        } else {
            Ok(())
        }
    }

    /// Checks if a match at char range [start_char, end_char) represents a whole word boundary.
    fn is_whole_word(rope: &Rope, start_char: usize, end_char: usize) -> bool {
        let is_word_char = |c: char| c.is_alphanumeric() || c == '_';

        if start_char > 0 {
            let prev = rope.char(start_char - 1);
            if is_word_char(prev) {
                return false;
            }
        }
        if end_char < rope.len_chars() {
            let next = rope.char(end_char);
            if is_word_char(next) {
                return false;
            }
        }
        true
    }

    /// Build a compiled regex for either regex mode or escaped plain-text mode.
    fn build_regex(query: &str, options: &SearchOptions) -> Result<Regex, String> {
        let pattern = if options.is_regex {
            query.to_string()
        } else {
            regex::escape(query)
        };

        RegexBuilder::new(&pattern)
            .case_insensitive(!options.match_case)
            .build()
            .map_err(|e| e.to_string())
    }

    /// Find matches in the given rope up to `max_matches`.
    /// Matches are returned in ascending order as UTF-16 offset ranges.
    pub fn find_matches(
        rope: &Rope,
        query: &str,
        options: &SearchOptions,
        max_matches: usize,
        cancel_flag: Option<&AtomicBool>,
    ) -> Result<Vec<SearchMatch>, String> {
        if query.is_empty() || max_matches == 0 {
            return Ok(Vec::new());
        }

        let re = Self::build_regex(query, options)?;
        let mut matches = Vec::new();

        let query_has_newlines = query.contains('\n')
            || (options.is_regex && (query.contains("\\n") || query.contains("\\r")));
        let is_large_file = rope.len_bytes() > 4 * 1024 * 1024;

        if !query_has_newlines && is_large_file {
            // Stream line-by-line for large files to avoid 100MB buffer allocations
            for line_idx in 0..rope.len_lines() {
                if let Some(flag) = cancel_flag {
                    if flag.load(Ordering::Relaxed) {
                        break;
                    }
                }

                let line_slice = rope.line(line_idx);
                let line_str = line_slice.to_string();
                let line_start_char = rope.line_to_char(line_idx);

                for mat in re.find_iter(&line_str) {
                    let byte_start = mat.start();
                    let byte_end = mat.end();

                    let char_start_in_line = line_str[..byte_start].chars().count();
                    let match_char_len = line_str[byte_start..byte_end].chars().count();

                    let match_start_char = line_start_char + char_start_in_line;
                    let match_end_char = match_start_char + match_char_len;

                    if options.whole_word
                        && !Self::is_whole_word(rope, match_start_char, match_end_char)
                    {
                        continue;
                    }

                    let start_utf16 = rope.char_to_utf16_cu(match_start_char);
                    let end_utf16 = rope.char_to_utf16_cu(match_end_char);

                    matches.push(SearchMatch {
                        start_utf16,
                        end_utf16,
                    });

                    if matches.len() >= max_matches {
                        return Ok(matches);
                    }
                }
            }
        } else {
            // Contiguous search over full text (handles multiline regex or normal-sized documents)
            let full_text = rope.to_string();

            for mat in re.find_iter(&full_text) {
                if let Some(flag) = cancel_flag {
                    if flag.load(Ordering::Relaxed) {
                        break;
                    }
                }

                let byte_start = mat.start();
                let byte_end = mat.end();

                let match_start_char = full_text[..byte_start].chars().count();
                let match_char_len = full_text[byte_start..byte_end].chars().count();
                let match_end_char = match_start_char + match_char_len;

                if options.whole_word
                    && !Self::is_whole_word(rope, match_start_char, match_end_char)
                {
                    continue;
                }

                let start_utf16 = rope.char_to_utf16_cu(match_start_char);
                let end_utf16 = rope.char_to_utf16_cu(match_end_char);

                matches.push(SearchMatch {
                    start_utf16,
                    end_utf16,
                });

                if matches.len() >= max_matches {
                    break;
                }
            }
        }

        Ok(matches)
    }

    /// Replaces a single match in the document.
    /// If `is_regex` is true, expands capture groups `$1`, `$2`, etc.
    /// Returns the text that was inserted.
    pub fn replace_single(
        doc: &mut Document,
        match_start_utf16: usize,
        match_end_utf16: usize,
        replacement: &str,
        options: &SearchOptions,
        query: &str,
    ) -> Result<String, String> {
        let matched_text = {
            let rope = doc.rope();
            let start_char = BufferUtils::utf16_offset_to_char_idx(rope, match_start_utf16);
            let end_char = BufferUtils::utf16_offset_to_char_idx(rope, match_end_utf16);
            if start_char >= end_char || end_char > rope.len_chars() {
                return Err("Invalid match range".to_string());
            }
            rope.slice(start_char..end_char).to_string()
        };

        let new_text = if options.is_regex {
            let re = Self::build_regex(query, options)?;
            re.replace(&matched_text, replacement).to_string()
        } else {
            replacement.to_string()
        };

        doc.replace_utf16(match_start_utf16, match_end_utf16, &new_text);
        Ok(new_text)
    }

    /// Replaces all matches in the document within a single atomic undo transaction.
    /// Returns the number of replacements made.
    pub fn replace_all(
        doc: &mut Document,
        query: &str,
        replacement: &str,
        options: &SearchOptions,
        cancel_flag: Option<&AtomicBool>,
    ) -> Result<usize, String> {
        let matches = Self::find_matches(doc.rope(), query, options, usize::MAX, cancel_flag)?;
        if matches.is_empty() {
            return Ok(0);
        }

        let re = if options.is_regex {
            Some(Self::build_regex(query, options)?)
        } else {
            None
        };

        let count = matches.len();

        doc.begin_undo_group();

        // Iterate in reverse order so earlier offsets are not perturbed
        for m in matches.into_iter().rev() {
            let matched_text = {
                let rope = doc.rope();
                let start_char = BufferUtils::utf16_offset_to_char_idx(rope, m.start_utf16);
                let end_char = BufferUtils::utf16_offset_to_char_idx(rope, m.end_utf16);
                rope.slice(start_char..end_char).to_string()
            };

            let new_text = if let Some(ref r) = re {
                r.replace(&matched_text, replacement).to_string()
            } else {
                replacement.to_string()
            };

            doc.replace_utf16(m.start_utf16, m.end_utf16, &new_text);
        }

        doc.end_undo_group();
        Ok(count)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_regex_validation() {
        let options = SearchOptions {
            is_regex: true,
            ..Default::default()
        };
        assert!(SearchEngine::validate_query(r"\d+\.\d+", &options).is_ok());

        let invalid = SearchEngine::validate_query(r"(\d+", &options);
        assert!(invalid.is_err());
        assert!(invalid.unwrap_err().contains("unclosed"));
    }

    #[test]
    fn test_plain_search_case_sensitivity() {
        let rope = Rope::from_str("Hello hello HELLO");
        let insensitive = SearchOptions {
            match_case: false,
            whole_word: false,
            is_regex: false,
        };
        let matches = SearchEngine::find_matches(&rope, "hello", &insensitive, 10, None).unwrap();
        assert_eq!(matches.len(), 3);

        let sensitive = SearchOptions {
            match_case: true,
            whole_word: false,
            is_regex: false,
        };
        let matches = SearchEngine::find_matches(&rope, "hello", &sensitive, 10, None).unwrap();
        assert_eq!(matches.len(), 1);
        assert_eq!(matches[0].start_utf16, 6);
        assert_eq!(matches[0].end_utf16, 11);
    }

    #[test]
    fn test_whole_word_search() {
        let rope = Rope::from_str("cat concatenate cat_dog bobcat cat.");
        let options = SearchOptions {
            match_case: true,
            whole_word: true,
            is_regex: false,
        };
        let matches = SearchEngine::find_matches(&rope, "cat", &options, 10, None).unwrap();
        assert_eq!(matches.len(), 2);
        // First "cat" at 0..3
        assert_eq!(matches[0].start_utf16, 0);
        assert_eq!(matches[0].end_utf16, 3);
        // Last "cat" before '.' at 31..34
        assert_eq!(matches[1].start_utf16, 31);
        assert_eq!(matches[1].end_utf16, 34);
    }

    #[test]
    fn test_regex_search_with_captures() {
        let rope = Rope::from_str("host=10.0.0.4\nport=8080\nhost=10.0.0.9");
        let options = SearchOptions {
            match_case: false,
            whole_word: false,
            is_regex: true,
        };
        let matches =
            SearchEngine::find_matches(&rope, r"\d+\.\d+\.\d+\.\d+", &options, 10, None).unwrap();
        assert_eq!(matches.len(), 2);
        assert_eq!(matches[0].start_utf16, 5);
        assert_eq!(matches[0].end_utf16, 13);
    }

    #[test]
    fn test_replace_single_with_capture_groups() {
        let mut doc = Document::from_text("host=10.0.0.4");
        let options = SearchOptions {
            is_regex: true,
            ..Default::default()
        };
        let query = r"(\d+)\.(\d+)\.(\d+)\.(\d+)";
        let matches = SearchEngine::find_matches(doc.rope(), query, &options, 1, None).unwrap();
        assert_eq!(matches.len(), 1);

        let replaced = SearchEngine::replace_single(
            &mut doc,
            matches[0].start_utf16,
            matches[0].end_utf16,
            "ip-$1-$2",
            &options,
            query,
        )
        .unwrap();

        assert_eq!(replaced, "ip-10-0");
        assert_eq!(doc.to_string(), "host=ip-10-0");
    }

    #[test]
    fn test_replace_all_with_atomic_undo() {
        let mut doc = Document::from_text("foo bar foo baz foo");
        let options = SearchOptions {
            match_case: true,
            whole_word: true,
            is_regex: false,
        };

        let count = SearchEngine::replace_all(&mut doc, "foo", "qux", &options, None).unwrap();
        assert_eq!(count, 3);
        assert_eq!(doc.to_string(), "qux bar qux baz qux");

        // A single undo should revert all 3 replacements
        doc.undo();
        assert_eq!(doc.to_string(), "foo bar foo baz foo");

        // Redo re-applies all replacements
        doc.redo();
        assert_eq!(doc.to_string(), "qux bar qux baz qux");
    }

    #[test]
    fn test_cancellable_search() {
        let rope = Rope::from_str("one two three one two three one two three");
        let options = SearchOptions::default();
        let cancel = AtomicBool::new(true); // already cancelled

        let matches =
            SearchEngine::find_matches(&rope, "one", &options, 10, Some(&cancel)).unwrap();
        assert_eq!(matches.len(), 0);
    }
}
