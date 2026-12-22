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
    pub scope_utf16: Option<(usize, usize)>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SearchMatch {
    pub start_utf16: usize,
    pub end_utf16: usize,
}

#[derive(Default)]
pub struct ReplacementPreview {
    pub count: usize,
    pub examples: Vec<(usize, String, String)>,
}

fn excerpt(text: &str) -> String {
    match text.char_indices().nth(64) {
        Some((end, _)) => format!("{}…", &text[..end]),
        None => text.to_owned(),
    }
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

    // Every suffix of a greedy single-character run either reaches the
    // original end or is too short to match. Captures don't change that.
    fn greedy_run(hir: &regex_syntax::hir::Hir) -> bool {
        use regex_syntax::hir::{Hir, HirKind};
        fn uncaptured(mut h: &Hir) -> &Hir {
            while let HirKind::Capture(c) = h.kind() {
                h = &c.sub;
            }
            h
        }
        let HirKind::Repetition(rep) = uncaptured(hir).kind() else {
            return false;
        };
        rep.greedy
            && match uncaptured(&rep.sub).kind() {
                HirKind::Class(_) => true,
                HirKind::Literal(lit) => {
                    std::str::from_utf8(&lit.0).is_ok_and(|s| s.chars().count() == 1)
                }
                _ => false,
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
        let (width, max_lf, greedy_run) = if options.is_regex {
            let hir = regex_syntax::ParserBuilder::new()
                .case_insensitive(!options.match_case)
                .build()
                .parse(query)
                .map_err(|e| e.to_string())?;
            (
                hir.properties().maximum_len(),
                Self::max_lf(&hir),
                Self::greedy_run(&hir),
            )
        } else {
            (Some(query.len().saturating_mul(4)), None, false)
        };
        let len = rope.len_bytes();
        let boundary = |byte: usize| rope.char_to_byte(rope.byte_to_char(byte.min(len)));
        let mut text = String::new();
        // Start inside the range, retaining document context for anchors and word boundaries.
        let (mut base, end) = if let Some((from, to)) = options.scope_utf16 {
            let byte = |offset| {
                if offset > rope.len_utf16_cu() {
                    return Err("Selection outside document");
                }
                let ch = rope.utf16_cu_to_char(offset);
                if rope.char_to_utf16_cu(ch) != offset {
                    return Err("Selection splits a character");
                }
                Ok(rope.char_to_byte(ch))
            };
            if from > to {
                return Err("Invalid selection".into());
            }
            (byte(from)?, byte(to)?)
        } else {
            (0, len)
        };
        let mut next = 0;
        let mut previous_end = None;
        // Charge only overlapping rescans, across all windows. Allow a few
        // full passes even on large documents, with a floor for small scopes.
        let mut retry_bytes = (16 * 1024 * 1024).max(len.saturating_mul(4));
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
                if a > end {
                    return Ok(!cancelled());
                }
                if a >= stop && stop < len {
                    break;
                }
                if b > end {
                    // Reject this occurrence without consuming later starts in the selection.
                    // A literal needs the same number of scalars at every start.
                    if !options.is_regex || greedy_run || a == end {
                        return Ok(!cancelled());
                    }
                    next = a + m.as_str().chars().next().unwrap().len_utf8();
                    // An unbounded alternative can inspect the entire suffix
                    // even when the chosen match itself is short.
                    let cost = width.unwrap_or(right - next).min(right - next);
                    retry_bytes = retry_bytes.checked_sub(cost).ok_or(
                        "Too many overlapping matches at selection end. Limit pattern repetition.",
                    )?;
                    continue;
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
            if stop == len || stop > end {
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
        let rope = doc.rope();
        if match_start_utf16 > match_end_utf16 || match_end_utf16 > rope.len_utf16_cu() {
            return Err("Invalid match range".into());
        }
        let new_text = if options.is_regex && replacement.contains('$') {
            use regex_automata::{meta::Regex as CaptureRegex, util::syntax, Anchored, Input};

            // Limit consumption to the known hit, but let assertions inspect the neighboring
            // scalars. A longer alternative must never see the context slice as its own EOF.
            let start = BufferUtils::utf16_offset_to_char_idx(rope, match_start_utf16);
            let end = BufferUtils::utf16_offset_to_char_idx(rope, match_end_utf16);
            let left = start.saturating_sub(1);
            let text = rope
                .slice(left..(end + 1).min(rope.len_chars()))
                .to_string();
            let base = rope.char_to_byte(left);
            let from = rope.char_to_byte(start) - base;
            let to = rope.char_to_byte(end) - base;
            let re = CaptureRegex::builder()
                .syntax(syntax::Config::new().case_insensitive(!options.match_case))
                .build(query)
                .map_err(|err| err.to_string())?;
            let mut captures = re.create_captures();
            let input = Input::new(&text).span(from..to).anchored(Anchored::Yes);
            re.captures(input, &mut captures);
            if captures.get_match().map(|m| m.range()) != Some(from..to) {
                return Err("Match changed".into());
            }
            captures.interpolate_string(&text, replacement)
        } else {
            replacement.to_string()
        };

        doc.replace_utf16(match_start_utf16, match_end_utf16, &new_text);
        Ok(new_text)
    }

    pub fn replace_all(
        doc: &mut Document,
        query: &str,
        replacement: &str,
        options: &SearchOptions,
        cancel_flag: Option<&AtomicBool>,
    ) -> Result<usize, String> {
        Self::prepare_all(doc, query, replacement, options, cancel_flag).map(|p| p.count)
    }

    /// Stream into a private rope. No match list or per-occurrence undo entries.
    pub fn prepare_all(
        doc: &mut Document,
        query: &str,
        replacement: &str,
        options: &SearchOptions,
        cancel_flag: Option<&AtomicBool>,
    ) -> Result<ReplacementPreview, String> {
        if doc.is_read_only() {
            return Ok(ReplacementPreview::default());
        }
        let rope = doc.rope();
        let mut mapping = crate::bookmarks::ReplacementMap::default();
        let mut result = Rope::new();
        let mut output = ropey::RopeBuilder::new();
        let mut preview = ReplacementPreview::default();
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
                let inserted = if options.is_regex && replacement.contains('$') {
                    expanded.clear();
                    re.captures_at(text, start)
                        .ok_or("Missing capture")?
                        .expand(replacement, &mut expanded);
                    expanded.as_str()
                } else {
                    replacement
                };
                if preview.examples.len() < 3 {
                    preview.examples.push((
                        rope.byte_to_line(a) + 1,
                        excerpt(&text[start..start + (b - a)]),
                        excerpt(inserted),
                    ));
                }
                mapping.replace(a, b, inserted.len())?;
                output.append(inserted);
                cursor = b;
                preview.count += 1;
                Ok(true)
            },
        )?;
        if !complete || preview.count == 0 {
            return Ok(ReplacementPreview::default());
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
            return Ok(ReplacementPreview::default());
        }
        Ok(preview)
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
            ..Default::default()
        };
        let matches = SearchEngine::find_matches(&rope, "hello", &insensitive, 10, None).unwrap();
        assert_eq!(matches.len(), 3);

        let sensitive = SearchOptions {
            match_case: true,
            whole_word: false,
            is_regex: false,
            ..Default::default()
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
            ..Default::default()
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
            ..Default::default()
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
            ..Default::default()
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
    fn regression_single_capture_respects_real_document_end() {
        let opts = SearchOptions {
            is_regex: true,
            ..Default::default()
        };
        for (text, query, replacement, expected) in [
            ("abc", r"ab$|(a)", "${1}x", "axbc"),
            ("abc", r"ab$|(a)", "$1x", "bc"),
            ("a😀c", r"a😀\z|(a)", "[$1]", "[a]😀c"),
            ("abc", r"ab.*$|(a)", "[$1]", "[]"),
            ("ab", r"ab$|(a)", "[$1]", "[]"),
        ] {
            let mut doc = Document::from_text(text);
            let hit = SearchEngine::find_matches(doc.rope(), query, &opts, 1, None).unwrap()[0];
            let mut batch = doc.fork_draft();
            SearchEngine::replace_all(&mut batch, query, replacement, &opts, None).unwrap();
            SearchEngine::replace_single(
                &mut doc,
                hit.start_utf16,
                hit.end_utf16,
                replacement,
                &opts,
                query,
            )
            .unwrap();
            assert_eq!(doc.to_string(), expected);
            assert_eq!(doc.to_string(), batch.to_string());
            doc.undo();
            assert_eq!(doc.to_string(), text);
        }
    }

    #[test]
    fn long_line_crossing_run_is_excluded_from_find_and_replace() {
        let n = 1 << 20;
        let original = format!("a {}", "a".repeat(n));
        let mut doc = Document::from_text(&original);
        let opts = SearchOptions {
            is_regex: true,
            scope_utf16: Some((0, n / 2)),
            ..Default::default()
        };
        let hits = SearchEngine::find_matches(doc.rope(), "a+", &opts, 10, None).unwrap();
        assert_eq!(
            hits,
            [SearchMatch {
                start_utf16: 0,
                end_utf16: 1
            }]
        );
        let preview = SearchEngine::prepare_all(&mut doc, "(a+)", "x", &opts, None).unwrap();
        assert_eq!(preview.count, 1);
        assert_eq!(doc.to_string(), original.replacen('a', "x", 1));
    }

    #[test]
    fn irregular_replacement_budget_is_atomic_but_dense_matches_still_fit() {
        let original = "a aa ".repeat(65537);
        let mut doc = Document::from_text(&original);
        let opts = SearchOptions {
            is_regex: true,
            ..Default::default()
        };
        let revision = doc.revision();
        let result = SearchEngine::prepare_all(&mut doc, "a+", "x", &opts, None);
        assert!(result.err().unwrap().contains("smaller selection"));
        assert_eq!(doc.revision(), revision);
        assert_eq!(doc.to_string(), original);
        assert!(doc.undo().is_none());

        let dense = "a".repeat(150000);
        let mut doc = Document::from_text(&dense);
        assert_eq!(
            SearchEngine::replace_all(&mut doc, "a", "x", &opts, None).unwrap(),
            150000
        );
        doc.undo().unwrap();
        assert_eq!(doc.to_string(), dense);
    }

    #[test]
    fn excessive_overlap_returns_an_error_without_partial_replacement() {
        let original = format!("b {}", "a".repeat(65536));
        let mut doc = Document::from_text(&original);
        let opts = SearchOptions {
            is_regex: true,
            scope_utf16: Some((0, 32768)),
            ..Default::default()
        };
        let result = SearchEngine::prepare_all(&mut doc, "a+|b", "x", &opts, None);
        assert!(result.err().unwrap().contains("overlap"));
        assert_eq!(doc.to_string(), original);
    }

    #[test]
    fn regression_scoped_scan_retries_overlapping_starts() {
        for (text, query, start) in [("abc", "abc|(b)", 1), ("😀bc", "😀bc|(b)", 2)] {
            let mut doc = Document::from_text(text);
            let opts = SearchOptions {
                is_regex: true,
                scope_utf16: Some((0, start + 1)),
                ..Default::default()
            };
            let hits = SearchEngine::find_matches(doc.rope(), query, &opts, 1, None).unwrap();
            assert_eq!(
                hits,
                [SearchMatch {
                    start_utf16: start,
                    end_utf16: start + 1
                }]
            );
            let preview = SearchEngine::prepare_all(&mut doc, query, "[$1]", &opts, None).unwrap();
            assert_eq!(preview.count, 1);
            assert_eq!(preview.examples, [(1, "b".to_owned(), "[b]".to_owned())]);
            assert_eq!(doc.to_string(), text.replace('b', "[b]"));
            doc.undo();
            assert_eq!(doc.to_string(), text);
        }
    }

    #[test]
    fn single_zero_width_replacement_preserves_boundary_context() {
        let mut doc = Document::from_text("😀word");
        let opts = SearchOptions {
            is_regex: true,
            ..Default::default()
        };
        SearchEngine::replace_single(&mut doc, 2, 2, "[$0]", &opts, r"\b").unwrap();
        assert_eq!(doc.to_string(), "😀[]word");
        doc.undo();
        assert_eq!(doc.to_string(), "😀word");
        SearchEngine::replace_single(&mut doc, 2, 2, "!", &opts, r"\b").unwrap();
        assert_eq!(doc.to_string(), "😀!word");
    }

    #[test]
    fn preview_counts_every_hit_and_does_not_edit_an_empty_result() {
        for count in [0, 1, 1000, 1001] {
            let original = "ab".repeat(count);
            let mut doc = Document::from_text(&original);
            let revision = doc.revision();
            let preview =
                SearchEngine::prepare_all(&mut doc, "ab", "x", &SearchOptions::default(), None)
                    .unwrap();
            assert_eq!(preview.count, count);
            assert_eq!(preview.examples.len(), count.min(3));
            assert_eq!(doc.to_string(), "x".repeat(count));
            if count == 0 {
                assert_eq!(doc.revision(), revision);
                assert!(!doc.can_undo());
            } else {
                doc.undo();
                assert_eq!(doc.to_string(), original);
                assert!(!doc.can_undo());
            }
        }
    }

    #[test]
    fn preview_uses_actual_expansions_and_counts_past_navigation_limit() {
        let original = "a7 a9\n".repeat(501);
        let mut doc = Document::from_text(&original);
        let opts = SearchOptions {
            is_regex: true,
            ..Default::default()
        };
        let preview = SearchEngine::prepare_all(&mut doc, r"a(\d)", "[$1]", &opts, None).unwrap();
        assert_eq!(preview.count, 1002);
        assert_eq!(
            preview.examples,
            vec![
                (1, "a7".into(), "[7]".into()),
                (1, "a9".into(), "[9]".into()),
                (2, "a7".into(), "[7]".into()),
            ]
        );
        doc.undo();
        assert_eq!(doc.to_string(), original);
        let insert = SearchEngine::prepare_all(&mut doc, r"\b", "!", &opts, None).unwrap();
        assert_eq!(insert.count, 2004);
        assert_eq!(insert.examples[0], (1, "".into(), "!".into()));
        doc.undo();
        assert_eq!(doc.to_string(), original);
    }

    #[test]
    fn preview_limits_unicode_and_excludes_unselected_text() {
        let original = format!("outside\n{}\noutside", "😀".repeat(1024));
        let mut doc = Document::from_text(&original);
        let opts = SearchOptions {
            is_regex: true,
            scope_utf16: Some((8, 2056)),
            ..Default::default()
        };
        let preview = SearchEngine::prepare_all(&mut doc, ".+", "", &opts, None).unwrap();
        assert_eq!(preview.count, 1);
        assert_eq!(
            preview.examples,
            vec![(2, format!("{}…", "😀".repeat(64)), "".into())]
        );
        assert_eq!(doc.to_string(), "outside\n\noutside");
        doc.undo();
        assert_eq!(doc.to_string(), original);
    }

    #[test]
    fn scoped_search_preserves_offsets_context_and_replacement_boundaries() {
        let original = "xx😀cat cat cat!";
        let mut doc = Document::from_text(original);
        let mut opts = SearchOptions {
            scope_utf16: Some((4, 11)),
            is_regex: true,
            ..Default::default()
        };
        let find = |q, options: &SearchOptions| {
            SearchEngine::find_matches(doc.rope(), q, options, 10, None)
        };
        assert_eq!(find("cat", &opts).unwrap().len(), 2);
        assert_eq!(find("cat cat cat", &opts).unwrap().len(), 0);
        assert_eq!(find("^cat", &opts).unwrap().len(), 0);
        assert_eq!(find(r"\b", &opts).unwrap().last().unwrap().start_utf16, 11);
        opts.scope_utf16 = Some((3, 11));
        assert!(find(".", &opts).is_err());
        opts.scope_utf16 = Some((5, 11));
        opts.whole_word = true;
        assert!(find("at", &opts).unwrap().is_empty());
        assert_eq!(
            SearchEngine::replace_all(&mut doc, "(c)at", "$1", &opts, None).unwrap(),
            1
        );
        assert_eq!(doc.to_string(), "xx😀cat c cat!");
        doc.undo();
        assert_eq!(doc.to_string(), original);
        assert_eq!(
            SearchEngine::replace_all(&mut doc, "cat", "", &opts, None).unwrap(),
            1
        );
        assert_eq!(doc.to_string(), "xx😀cat  cat!");
    }

    #[test]
    fn extra_navigation_hit_is_bounded_even_for_zero_width_matches() {
        for count in [0, 1, 1000, 1001, 2000] {
            let rope = Rope::from_str(&"😀x".repeat(count));
            for (query, is_regex) in [("x", false), (r"\b", true)] {
                let opts = SearchOptions {
                    is_regex,
                    ..Default::default()
                };
                let hits = SearchEngine::find_matches(&rope, query, &opts, 1001, None).unwrap();
                assert_eq!(hits.len(), (count * if is_regex { 2 } else { 1 }).min(1001));
            }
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
