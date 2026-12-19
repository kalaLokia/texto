//! Sparse lexer checkpoints. UI mutations only adjust the valid frontier.
//! A worker owns its rope snapshot and extends a copy-on-write index.
use crate::syntax::{Language, LexerState, TokenSpan, Tokenizer};
use ropey::Rope;
use std::sync::Arc;

const STEP: usize = 128;
// The tokenizer needs a contiguous line. Treat oversized records as plain
// text and resume at the next line with a fresh lexer state.
const MAX_LEXER_BYTES: usize = 64 * 1024;

#[derive(Clone)]
pub(crate) struct Checkpoints {
    states: Arc<Vec<LexerState>>,
    valid: usize,
    reuse_after: usize,
}

impl Default for Checkpoints {
    fn default() -> Self {
        Self {
            states: Arc::new(vec![LexerState::Normal]),
            valid: 0,
            reuse_after: 0,
        }
    }
}

impl Checkpoints {
    pub fn invalidate(&mut self, line: usize, structural: bool) {
        // A CRLF can be split or joined on the previous line.
        self.valid = self.valid.min(line.saturating_sub(1) / STEP);
        self.reuse_after = if structural {
            usize::MAX
        } else {
            self.reuse_after.max(line + 1)
        };
    }

    fn advance(&mut self, line: usize, state: LexerState) {
        let slot = line / STEP;
        if slot <= self.valid {
            return;
        }
        if line >= self.reuse_after && self.states.get(slot) == Some(&state) {
            // The unchanged suffix starts in the same state as before the edit.
            self.valid = self.states.len() - 1;
            self.reuse_after = 0;
            return;
        }
        let states = Arc::make_mut(&mut self.states);
        if self.reuse_after == usize::MAX {
            states.truncate(slot);
            self.reuse_after = 0;
        }
        if slot == states.len() {
            states.push(state);
        } else {
            states[slot] = state;
            // Until convergence the following suffix is still speculative,
            // including when a second edit interrupts this propagation.
            self.reuse_after = self.reuse_after.max(line + 1);
        }
        self.valid = slot;
    }
}

pub(crate) struct SyntaxJob {
    pub rope: Rope,
    pub language: Language,
    pub revision: u64,
    pub index: Checkpoints,
}

impl SyntaxJob {
    // Skip building spans for prefix lines that cannot change lexer state.
    fn propagate(&self, text: &str, state: LexerState) -> LexerState {
        use Language::*;
        let marker = match self.language {
            Rust | KotlinJava | JavaScript | C => {
                if state == LexerState::InBlockComment {
                    "*/"
                } else {
                    "/*"
                }
            }
            Python => "\"\"\"",
            XmlHtml => {
                if state == LexerState::InXmlComment {
                    "-->"
                } else {
                    "<!--"
                }
            }
            Markdown => "```",
            _ => return LexerState::Normal,
        };
        if !text.contains(marker) {
            return state;
        }
        Tokenizer::tokenize_line(text, self.language, state).1
    }

    pub fn visit(
        &mut self,
        start: usize,
        end: usize,
        cancelled: impl Fn() -> bool,
        mut emit: impl FnMut(usize, Vec<TokenSpan>),
    ) -> bool {
        if start > end || start >= self.rope.len_lines() {
            return true;
        }
        let end = end.min(self.rope.len_lines() - 1);
        let independent = matches!(
            self.language,
            Language::PlainText | Language::Json | Language::Shell | Language::YamlIni
        );
        let slot = self.index.valid.min(start / STEP);
        let mut line = if independent { start } else { slot * STEP };
        let mut state = self.index.states[slot];
        let mut lines = self.rope.lines_at(line);
        let mut buf = String::new();
        while line <= end {
            if cancelled() {
                return false;
            }
            let slice = lines.next().unwrap();
            if slice.len_bytes() > MAX_LEXER_BYTES {
                if line >= start {
                    emit(line, Vec::new());
                }
                state = LexerState::Normal;
            } else {
                let text = slice.as_str().unwrap_or_else(|| {
                    buf.clear();
                    for chunk in slice.chunks() {
                        buf.push_str(chunk);
                    }
                    &buf
                });
                if line < start {
                    state = self.propagate(text, state);
                } else {
                    let (tokens, next) = Tokenizer::tokenize_line(text, self.language, state);
                    emit(line, tokens);
                    state = next;
                }
            }
            line += 1;
            if !independent && line.is_multiple_of(STEP) {
                self.index.advance(line, state);
                let jump = self.index.valid.min(start / STEP);
                if line < jump * STEP {
                    line = jump * STEP;
                    state = self.index.states[jump];
                    lines = self.rope.lines_at(line);
                }
            }
        }
        true
    }

    pub fn packed(&mut self, start: usize, end: usize, cancelled: impl Fn() -> bool) -> Vec<i32> {
        let mut packed = Vec::new();
        let complete = self.visit(start, end, cancelled, |idx, tokens| {
            packed.extend([idx as i32, tokens.len() as i32]);
            for t in tokens {
                packed.extend([
                    t.start_utf16 as i32,
                    t.end_utf16 as i32,
                    t.token_type as i32,
                ]);
            }
        });
        if !complete {
            packed.clear();
        }
        packed
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::document::Document;

    fn compare(doc: &mut Document, start: usize, end: usize) {
        let mut state = LexerState::Normal;
        let mut expected = Vec::new();
        for (idx, line) in doc.rope().lines().enumerate().take(end + 1) {
            let (tokens, next) = Tokenizer::tokenize_line(&line.to_string(), doc.language(), state);
            if idx >= start {
                expected.extend([idx as i32, tokens.len() as i32]);
                for t in tokens {
                    expected.extend([
                        t.start_utf16 as i32,
                        t.end_utf16 as i32,
                        t.token_type as i32,
                    ]);
                }
            }
            state = next;
        }
        assert_eq!(doc.get_visible_tokens(start, end), expected);
    }

    #[test]
    fn distant_windows_match_reference_after_edits_and_undo() {
        for (lang, open, close) in [
            (Language::Rust, "/*", "*/"),
            (Language::Python, "\"\"\"", "\"\"\""),
            (Language::XmlHtml, "<!--", "-->"),
            (Language::Markdown, "```", "```"),
        ] {
            let text = format!(
                "{}\n{}{}\n{}",
                open,
                "let x = 1;\n".repeat(510),
                close,
                "fn test() {}\n".repeat(300)
            );
            let mut doc = Document::from_text(&text);
            doc.set_language(lang);
            compare(&mut doc, 509, 515);
            compare(&mut doc, 740, 784);
            doc.delete_utf16(0, open.len());
            compare(&mut doc, 126, 254);
            doc.insert_utf16(0, " ");
            compare(&mut doc, 389, 520);
            doc.insert_utf16(2, "\n\n");
            compare(&mut doc, 508, 516);
            doc.undo();
            compare(&mut doc, 512, 513);
            doc.redo();
            compare(&mut doc, 512, 513);
            doc.set_language(Language::Json);
            compare(&mut doc, 400, 405);
        }
    }

    #[test]
    fn cancellation_keeps_prefix_and_convergence_skips_suffix() {
        use std::cell::Cell;
        let mut doc = Document::from_text(&"fn f() {}\n".repeat(5000));
        doc.set_language(Language::Rust);
        let mut job = doc.syntax_job();
        let steps = Cell::new(0);
        let tick = || {
            steps.set(steps.get() + 1);
            steps.get() > 512
        };
        assert!(job.packed(4999, 5000, tick).is_empty());
        assert_eq!(job.index.valid, 4);
        doc.finish_syntax(&job);
        compare(&mut doc, 4998, 5000);
        doc.insert_utf16(0, " ");
        steps.set(0);
        let mut job = doc.syntax_job();
        assert!(!job.packed(4998, 5000, tick).is_empty());
        assert!(steps.get() < 260);
        doc.insert_utf16(0, "/*");
        doc.finish_syntax(&job);
        compare(&mut doc, 4998, 5000);
    }

    #[test]
    fn unicode_delimiters_and_long_lines() {
        for (lang, marker) in [
            (Language::Rust, "/*abc*/"),
            (Language::Python, "\"\"\"abc\"\"\""),
            (Language::XmlHtml, "<!--abc-->"),
        ] {
            let line = format!("😀😀😀 {marker} {}\n", "x + 1 ".repeat(8000));
            let (tokens, state) = Tokenizer::tokenize_line(&line, lang, LexerState::Normal);
            assert_eq!(state, LexerState::Normal);
            assert!(tokens
                .iter()
                .any(|t| t.start_utf16 == 7 && t.end_utf16 == 7 + marker.len() as u32));
        }
    }
}
