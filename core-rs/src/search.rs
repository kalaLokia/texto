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

    // Windows overlap by the maximum possible match plus assertion context.
    // When byte width is unbounded, use the maximum number of line breaks.
    fn max_lf(hir: &regex_syntax::hir::Hir) -> Option<usize> {
        use regex_syntax::hir::{Class, HirKind};
        match hir.kind() {
            HirKind::Literal(lit) => Some(lit.0.iter().filter(|&&b| b == b'\n').count()),
            HirKind::Class(Class::Unicode(c)) => Some(usize::from(
                c.iter().any(|r| r.start() <= '\n' && r.end() >= '\n'),
            )),
            HirKind::Class(Class::Bytes(c)) => Some(usize::from(
                c.iter().any(|r| r.start() <= b'\n' && r.end() >= b'\n'),
            )),
            HirKind::Repetition(r) => match Self::max_lf(&r.sub)? {
                0 => Some(0),
                n => n.checked_mul(r.max? as usize),
            },
            HirKind::Alternation(subs) => subs
                .iter()
                .try_fold(0, |n, h| Some(n.max(Self::max_lf(h)?))),
            kind => kind
                .subs()
                .iter()
                .try_fold(0usize, |n, h| n.checked_add(Self::max_lf(h)?)),
        }
    }

    fn scan(
        rope: &Rope,
        query: &str,
        options: &SearchOptions,
        flag: Option<&AtomicBool>,
        mut visit: impl FnMut(usize, usize, &Regex, &str, usize) -> Result<bool, String>,
    ) -> Result<bool, String> {
        const STEP: usize = 128 * 1024;
        let cancelled = || flag.is_some_and(|c| c.load(Ordering::Relaxed));
        if cancelled() || query.is_empty() {
            return Ok(false);
        }
        let re = Self::build_regex(query, options)?;
        let (width, max_lf) = if options.is_regex {
            let hir = regex_syntax::ParserBuilder::new()
                .case_insensitive(!options.match_case)
                .build()
                .parse(query)
                .map_err(|e| e.to_string())?;
            (hir.properties().maximum_len(), Self::max_lf(&hir))
        } else {
            (Some(query.len().saturating_mul(4)), None)
        };
        let len = rope.len_bytes();
        let boundary = |byte: usize| rope.char_to_byte(rope.byte_to_char(byte.min(len)));
        let mut text = String::new();
        let mut base = 0;
        let mut next = 0;
        let mut previous_end = None;
        loop {
            if cancelled() {
                return Ok(false);
            }
            let mut stop = boundary(base + STEP);
            let left = boundary(base.saturating_sub(4));
            let mut right = len;
            if let Some(bytes) = width {
                right = boundary(stop.saturating_add(bytes).saturating_add(8));
            } else if let Some(mut remaining) = max_lf {
                let mut offset = stop;
                'lines: for chunk in rope.byte_slice(stop..).chunks() {
                    if cancelled() {
                        return Ok(false);
                    }
                    for (i, _) in chunk.match_indices('\n') {
                        if remaining == 0 {
                            if max_lf == Some(0) {
                                stop = offset + i + 1;
                            }
                            right = boundary(offset + i + 8);
                            break 'lines;
                        }
                        remaining -= 1;
                    }
                    offset += chunk.len();
                }
            }
            // Once the window reaches EOF there is no undecidable suffix.
            if right == len {
                stop = len;
            }
            // Never silently truncate a match that can span arbitrary lines.
            if right - left > 128 * 1024 * 1024 {
                return Err(
                    "Pattern needs more than 128 MiB of search space. Limit its repetition.".into(),
                );
            }
            text.clear();
            text.try_reserve_exact(right - left)
                .map_err(|_| "Insufficient memory for search")?;
            for chunk in rope.byte_slice(left..right).chunks() {
                if cancelled() {
                    return Ok(false);
                }
                text.push_str(chunk);
            }
            next = next.max(base);
            while next <= right {
                if cancelled() {
                    return Ok(false);
                }
                let Some(m) = re.find_at(&text, next - left) else {
                    break;
                };
                let (a, b) = (left + m.start(), left + m.end());
                if a >= stop && stop < len {
                    break;
                }
                next = if m.is_empty() {
                    b + text[m.end()..].chars().next().map_or(1, char::len_utf8)
                } else {
                    b
                };
                // Match regex::find_iter's suppression of adjacent empty matches.
                if m.is_empty() && previous_end == Some(b) {
                    continue;
                }
                previous_end = Some(b);
                if options.whole_word
                    && !Self::is_whole_word(rope, rope.byte_to_char(a), rope.byte_to_char(b))
                {
                    continue;
                }
                if !visit(a, b, &re, &text, m.start())? {
                    return Ok(!cancelled());
                }
            }
            if stop == len {
                return Ok(!cancelled());
            }
            base = stop;
        }
    }

    pub fn find_matches(
        rope: &Rope,
        query: &str,
        options: &SearchOptions,
        max_matches: usize,
        cancel_flag: Option<&AtomicBool>,
    ) -> Result<Vec<SearchMatch>, String> {
        let mut matches = Vec::new();
        if max_matches == 0 {
            return Ok(matches);
        }
        let mut last_byte = 0;
        let mut last_offset = 0;
        if !Self::scan(rope, query, options, cancel_flag, |a, b, _, text, start| {
            let left = a - start;
            // Count nearby matches incrementally. Jump over long gaps via Ropey.
            let mut utf16 = |byte: usize| {
                last_offset = if last_byte >= left && byte - last_byte <= 256 {
                    last_offset + text[last_byte - left..byte - left].encode_utf16().count()
                } else {
                    rope.char_to_utf16_cu(rope.byte_to_char(byte))
                };
                last_byte = byte;
                last_offset
            };
            matches.push(SearchMatch {
                start_utf16: utf16(a),
                end_utf16: utf16(b),
            });
            Ok(matches.len() < max_matches)
        })? {
            matches.clear();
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
            if start_char > end_char || end_char > rope.len_chars() {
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

    /// Stream into a private rope. No match list or per-occurrence undo entries.
    pub fn replace_all(
        doc: &mut Document,
        query: &str,
        replacement: &str,
        options: &SearchOptions,
        cancel_flag: Option<&AtomicBool>,
    ) -> Result<usize, String> {
        if doc.is_read_only() {
            return Ok(0);
        }
        let rope = doc.rope();
        let mut mapping = crate::bookmarks::ReplacementMap::default();
        let mut result = Rope::new();
        let mut output = ropey::RopeBuilder::new();
        let mut count = 0;
        let mut cursor = 0;
        let mut expanded = String::new();
        let cancelled = || cancel_flag.is_some_and(|c| c.load(Ordering::Relaxed));
        let complete = Self::scan(
            rope,
            query,
            options,
            cancel_flag,
            |a, b, re, text, start| {
                // Share long unchanged ranges with undo. Build dense edits in batches.
                if a - cursor >= 8192 {
                    result.append(std::mem::take(&mut output).finish());
                    result.append(Rope::from(rope.byte_slice(cursor..a)));
                } else if a > cursor {
                    if start >= a - cursor {
                        output.append(&text[start - (a - cursor)..start]);
                    } else {
                        for chunk in rope.byte_slice(cursor..a).chunks() {
                            output.append(chunk);
                        }
                    }
                }
                if options.is_regex && replacement.contains('$') {
                    expanded.clear();
                    re.captures_at(text, start)
                        .ok_or("Missing capture")?
                        .expand(replacement, &mut expanded);
                    mapping.replace(a, b, expanded.len())?;
                    output.append(&expanded);
                } else {
                    mapping.replace(a, b, replacement.len())?;
                    output.append(replacement);
                }
                cursor = b;
                count += 1;
                Ok(true)
            },
        )?;
        if !complete || count == 0 {
            return Ok(0);
        }
        result.append(output.finish());
        result.append(Rope::from(rope.byte_slice(cursor..)));
        // Nonempty literal substitutions without CR or LF cannot join
        // or split a CRLF pair. Regex matches and deletions can do both.
        let preserves_endings = !options.is_regex
            && !query.is_empty()
            && !replacement.is_empty()
            && !query.contains(['\r', '\n'])
            && !replacement.contains(['\r', '\n']);
        if cancelled()
            || !doc.publish_replacement(doc.revision(), result, mapping.into(), preserves_endings)
        {
            return Ok(0);
        }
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
    fn replacement_endings_match_a_full_recount_through_undo_and_redo() {
        for (input, query, replacement, is_regex) in [
            ("😀\r\nA\ra\n", "a", "longer", false),
            ("a\rX\nb", "X", "", false),
            ("a\r\nb", "\r", "X", false),
            ("a\rb", "b", "\nb", false),
            ("a\r\nb", r"\r?\n", "x", true),
            ("a\r\nb", r"\n", "$0$0", true),
        ] {
            let mut doc = Document::from_text(input);
            doc.set_line_ending(crate::io::LineEnding::CR);
            let original = doc.ending_summary();
            let options = SearchOptions {
                is_regex,
                ..Default::default()
            };
            assert!(
                SearchEngine::replace_all(&mut doc, query, replacement, &options, None).unwrap()
                    > 0
            );
            let expected = Document::from_text(&doc.to_string());
            assert_eq!(doc.ending_summary(), expected.ending_summary());
            if expected.ending_summary()[..3] != [0; 3] {
                assert_eq!(doc.line_ending_str(), expected.line_ending_str());
            }
            doc.undo();
            assert_eq!(doc.ending_summary(), original);
            assert_eq!(doc.line_ending_str(), "\r");
            doc.redo();
            assert_eq!(doc.ending_summary(), expected.ending_summary());
        }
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

    #[test]
    fn windows_preserve_offsets_boundaries_and_anchors() {
        let text = format!("{}😀a\nb {}\nend", "z".repeat(131067), "γ".repeat(80000));
        let rope = Rope::from_str(&text);
        let opts = SearchOptions {
            is_regex: true,
            ..Default::default()
        };
        for q in [
            r"😀a\nb",
            r"(?m)^b|end$",
            r"z{4}😀",
            r"γ+|z+",
            r"\b",
            r"(?s)a.*end",
            r"\A|\z",
        ] {
            let expected: Vec<_> = SearchEngine::build_regex(q, &opts)
                .unwrap()
                .find_iter(&text)
                .map(|m| SearchMatch {
                    start_utf16: text[..m.start()].encode_utf16().count(),
                    end_utf16: text[..m.end()].encode_utf16().count(),
                })
                .collect();
            assert_eq!(
                SearchEngine::find_matches(&rope, q, &opts, 1000, None).unwrap(),
                expected,
                "{q}"
            );
        }
    }

    #[test]
    fn zero_width_and_captures_beyond_display_limit() {
        let mut doc = Document::from_text(&"a7\n".repeat(1500));
        let opts = SearchOptions {
            is_regex: true,
            ..Default::default()
        };
        assert_eq!(
            SearchEngine::replace_all(&mut doc, r"(?m)^(a)(\d)", "$2$1", &opts, None).unwrap(),
            1500
        );
        assert_eq!(doc.to_string(), "7a\n".repeat(1500));
        assert_eq!(
            SearchEngine::replace_all(&mut doc, r"\b", "!", &opts, None).unwrap(),
            3000
        );
        assert_eq!(doc.to_string(), "!7a!\n".repeat(1500));
        doc.undo();
        doc.undo();
        assert_eq!(doc.to_string(), "a7\n".repeat(1500));
    }

    #[test]
    fn cancelled_or_stale_replacement_keeps_history() {
        let mut doc = Document::from_text("abc");
        let cancel = AtomicBool::new(true);
        assert_eq!(
            SearchEngine::replace_all(&mut doc, "a", "x", &Default::default(), Some(&cancel))
                .unwrap(),
            0
        );
        assert!(!doc.can_undo());
        let rev = doc.revision();
        doc.insert_utf16(3, "!");
        assert!(!doc.publish_replacement(rev, Rope::from_str("xyz"), Default::default(), false));
        assert_eq!(doc.to_string(), "abc!");
        doc.undo();
        assert_eq!(doc.to_string(), "abc");
    }
}
