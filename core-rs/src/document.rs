use crate::buffer::BufferUtils;
use crate::io::{DetectedEncoding, FileIO, FileStyle, LineEnding};
use crate::syntax::{Language, LexerState, TokenSpan, Tokenizer};
use crate::undo::UndoManager;
use ropey::Rope;
use std::io;
use std::path::Path;

/// Copy-on-write text and matching file metadata, captured under one read lock.
pub(crate) struct DocumentSnapshot {
    pub rope: Rope,
    revision: u64,
    encoding: DetectedEncoding,
    line_ending: LineEnding,
    pub(crate) style: FileStyle,
    path: Option<String>,
}

impl DocumentSnapshot {
    // Recovery must preserve literal text, including mixed endings and U+FEFF.
    pub(crate) fn write_draft(&self, path: &Path) -> io::Result<()> {
        use std::io::Write;
        let file = std::fs::File::create_new(path)?;
        let mut out = io::BufWriter::new(file);
        self.rope.write_to(&mut out)?;
        out.flush()?;
        out.get_ref().sync_all()
    }

    pub fn export(&self, path: &Path) -> io::Result<()> {
        FileIO::write_encoded(
            path,
            &self.rope,
            self.encoding,
            self.line_ending,
            self.style,
        )
    }

    pub fn save(&self, target: Option<&Path>) -> io::Result<String> {
        let path = target
            .or_else(|| self.path.as_deref().map(Path::new))
            .ok_or_else(|| {
                io::Error::new(io::ErrorKind::NotFound, "No file path specified for save")
            })?;
        self.export(path)?;
        Ok(path.to_string_lossy().into_owned())
    }
}

pub struct Document {
    rope: Rope,
    undo_mgr: UndoManager,
    path: Option<String>,
    encoding: DetectedEncoding,
    line_ending: LineEnding,
    pub(crate) style: FileStyle,
    is_modified: bool,
    is_read_only: bool,
    language: Language,
    line_states: Vec<LexerState>,
    states_valid_up_to: usize,
    revision: u64,
}

impl Default for Document {
    fn default() -> Self {
        Self::new_empty()
    }
}

impl Document {
    pub fn new_empty() -> Self {
        Self {
            rope: Rope::new(),
            undo_mgr: UndoManager::default(),
            path: None,
            encoding: DetectedEncoding::Utf8,
            line_ending: LineEnding::LF,
            style: FileStyle::default(),
            is_modified: false,
            is_read_only: false,
            language: Language::PlainText,
            line_states: vec![LexerState::Normal; 1],
            states_valid_up_to: 1,
            revision: 0,
        }
    }

    pub fn from_text(text: &str) -> Self {
        let line_ending = LineEnding::detect(text);
        let rope = Rope::from_str(text);
        let len_lines = rope.len_lines();
        Self {
            rope,
            undo_mgr: UndoManager::default(),
            path: None,
            encoding: DetectedEncoding::Utf8,
            line_ending,
            style: FileStyle::default(),
            is_modified: false,
            is_read_only: false,
            language: Language::PlainText,
            line_states: vec![LexerState::Normal; len_lines],
            states_valid_up_to: 0,
            revision: 0,
        }
    }

    pub fn open_file<P: AsRef<Path>>(path: P) -> io::Result<Self> {
        Self::open_file_with_encoding(path, None)
    }

    pub fn open_file_with_encoding<P: AsRef<Path>>(
        path: P,
        forced_encoding: Option<&str>,
    ) -> io::Result<Self> {
        let path_str = path.as_ref().to_string_lossy().to_string();
        let is_read_only = match std::fs::metadata(path.as_ref()) {
            Ok(meta) => meta.permissions().readonly(),
            Err(_) => false,
        };

        let (rope, encoding, line_ending, style) = FileIO::load_document(&path, forced_encoding)?;
        let language = Language::from_file_name_or_ext(&path_str);
        let len_lines = rope.len_lines();
        Ok(Self {
            rope,
            undo_mgr: UndoManager::default(),
            path: Some(path_str),
            encoding,
            line_ending,
            style,
            is_modified: false,
            is_read_only,
            language,
            line_states: vec![LexerState::Normal; len_lines],
            states_valid_up_to: 0,
            revision: 0,
        })
    }

    // Detached ownership for work that may outlive the tab. Rope clones share
    // their chunks. Undo history, lexer caches and the source path stay behind.
    pub(crate) fn fork_draft(&self) -> Self {
        Self {
            rope: self.rope.clone(),
            encoding: self.encoding,
            line_ending: self.line_ending,
            style: self.style,
            states_valid_up_to: 0,
            ..Self::new_empty()
        }
    }

    pub(crate) fn open_draft(path: &Path) -> io::Result<Self> {
        Ok(Self {
            rope: Rope::from_reader(std::fs::File::open(path)?)?,
            states_valid_up_to: 0,
            ..Self::new_empty()
        })
    }

    pub(crate) fn snapshot(&self) -> DocumentSnapshot {
        DocumentSnapshot {
            rope: self.rope.clone(),
            revision: self.revision,
            encoding: self.encoding,
            line_ending: self.line_ending,
            style: self.style,
            path: self.path.clone(),
        }
    }

    pub(crate) fn finish_save(&mut self, snapshot: &DocumentSnapshot, path: String) -> bool {
        if self.revision != snapshot.revision
            || self.style != snapshot.style
            || self.encoding != snapshot.encoding
            || self.line_ending != snapshot.line_ending
        {
            return false;
        }
        self.path = Some(path);
        self.is_modified = false;
        true
    }

    pub fn save<P: AsRef<Path>>(&mut self, target_path: Option<P>) -> io::Result<()> {
        let snapshot = self.snapshot();
        let path = snapshot.save(target_path.as_ref().map(AsRef::as_ref))?;
        self.finish_save(&snapshot, path);
        Ok(())
    }

    /// Insert text at a UTF-16 code unit offset. Returns the new cursor UTF-16 offset.
    pub fn insert_utf16(&mut self, utf16_offset: usize, text: &str) -> usize {
        if self.is_read_only || text.is_empty() {
            return utf16_offset;
        }

        let char_idx = BufferUtils::utf16_offset_to_char_idx(&self.rope, utf16_offset);
        let line_idx = self.rope.char_to_line(char_idx);
        self.states_valid_up_to = self.states_valid_up_to.min(line_idx);
        self.rope.insert(char_idx, text);
        self.undo_mgr.push_insert(char_idx, text);
        self.is_modified = true;
        self.revision += 1;

        let inserted_utf16_len: usize = text.chars().map(|c| c.len_utf16()).sum();
        utf16_offset + inserted_utf16_len
    }

    /// Delete text range starting at UTF-16 offset with given length in UTF-16 code units.
    /// Returns the new cursor UTF-16 offset.
    pub fn delete_utf16(&mut self, utf16_offset: usize, length_utf16: usize) -> usize {
        if self.is_read_only || length_utf16 == 0 {
            return utf16_offset;
        }

        let start_char = BufferUtils::utf16_offset_to_char_idx(&self.rope, utf16_offset);
        let line_idx = self.rope.char_to_line(start_char);
        self.states_valid_up_to = self.states_valid_up_to.min(line_idx);
        let end_char =
            BufferUtils::utf16_offset_to_char_idx(&self.rope, utf16_offset + length_utf16);

        if start_char < end_char && start_char < self.rope.len_chars() {
            let actual_end = end_char.min(self.rope.len_chars());
            let deleted_slice = self.rope.slice(start_char..actual_end);
            let deleted_text = deleted_slice.to_string();

            self.rope.remove(start_char..actual_end);
            self.undo_mgr.push_delete(start_char, &deleted_text);
            self.is_modified = true;
            self.revision += 1;
        }

        utf16_offset
    }

    /// Undo last edit group. Returns new cursor UTF-16 offset if undo succeeded.
    pub fn undo(&mut self) -> Option<usize> {
        if self.is_read_only {
            return None;
        }
        let char_cursor = self.undo_mgr.undo(&mut self.rope)?;
        self.is_modified = true;
        self.revision += 1;
        self.states_valid_up_to = 0;
        Some(BufferUtils::char_idx_to_utf16_offset(
            &self.rope,
            char_cursor,
        ))
    }

    /// Redo last undone edit group. Returns new cursor UTF-16 offset if redo succeeded.
    pub fn redo(&mut self) -> Option<usize> {
        if self.is_read_only {
            return None;
        }
        let char_cursor = self.undo_mgr.redo(&mut self.rope)?;
        self.is_modified = true;
        self.revision += 1;
        self.states_valid_up_to = 0;
        Some(BufferUtils::char_idx_to_utf16_offset(
            &self.rope,
            char_cursor,
        ))
    }

    // Publish a prepared result as a single undo entry. Keep file metadata,
    // save state and existing history on the original document.
    pub(crate) fn publish_replacement(&mut self, expected: u64, next: Rope) -> bool {
        if self.revision != expected || self.is_read_only || self.undo_mgr.grouping() {
            return false;
        }
        self.undo_mgr
            .push_swap(std::mem::replace(&mut self.rope, next));
        self.states_valid_up_to = 0;
        self.is_modified = true;
        self.revision += 1;
        true
    }

    pub fn can_undo(&self) -> bool {
        self.undo_mgr.can_undo()
    }

    pub fn can_redo(&self) -> bool {
        self.undo_mgr.can_redo()
    }

    pub fn begin_undo_group(&mut self) {
        self.undo_mgr.begin_group();
    }

    pub fn end_undo_group(&mut self) {
        self.undo_mgr.end_group();
    }

    pub fn rope(&self) -> &Rope {
        &self.rope
    }

    pub fn revision(&self) -> u64 {
        self.revision
    }

    /// Replace text range [utf16_start, utf16_end) with new_text.
    /// Returns the new end UTF-16 offset.
    pub fn replace_utf16(&mut self, utf16_start: usize, utf16_end: usize, new_text: &str) -> usize {
        if self.is_read_only {
            return utf16_start;
        }
        self.begin_undo_group();
        let len_to_delete = utf16_end.saturating_sub(utf16_start);
        self.delete_utf16(utf16_start, len_to_delete);
        let result = self.insert_utf16(utf16_start, new_text);
        self.end_undo_group();
        result
    }

    pub fn len_lines(&self) -> usize {
        self.rope.len_lines()
    }

    pub fn get_wrapped_line_counts(&self, max_cols: usize) -> Vec<i32> {
        BufferUtils::get_wrapped_line_counts(&self.rope, max_cols)
    }

    pub fn len_chars(&self) -> usize {
        self.rope.len_chars()
    }

    pub fn len_utf16(&self) -> usize {
        BufferUtils::total_utf16_len(&self.rope)
    }

    pub fn offset_to_line_col(&self, utf16_offset: usize) -> (usize, usize) {
        BufferUtils::offset_to_line_col(&self.rope, utf16_offset)
    }

    pub fn line_col_to_offset(&self, line_idx: usize, col_utf16: usize) -> usize {
        BufferUtils::line_col_to_offset(&self.rope, line_idx, col_utf16)
    }

    pub fn get_text_slice_utf16(&self, utf16_offset: usize, length_utf16: usize) -> String {
        let total = self.len_utf16();
        if utf16_offset >= total || length_utf16 == 0 {
            return String::new();
        }
        let start_char = BufferUtils::utf16_offset_to_char_idx(&self.rope, utf16_offset);
        let end_utf16 = (utf16_offset + length_utf16).min(total);
        let end_char = BufferUtils::utf16_offset_to_char_idx(&self.rope, end_utf16);
        self.rope.slice(start_char..end_char).to_string()
    }

    pub fn get_line(&self, line_idx: usize, trim: bool) -> Option<String> {
        BufferUtils::get_line(&self.rope, line_idx, trim)
    }

    pub fn get_lines(&self, start: usize, end: usize, trim: bool) -> Vec<String> {
        BufferUtils::get_lines(&self.rope, start, end, trim)
    }

    pub fn is_modified(&self) -> bool {
        self.is_modified
    }

    pub fn set_modified(&mut self, modified: bool) {
        self.is_modified = modified;
    }

    pub fn is_read_only(&self) -> bool {
        self.is_read_only
    }

    pub fn set_read_only(&mut self, read_only: bool) {
        self.is_read_only = read_only;
    }

    pub fn encoding_name(&self) -> &'static str {
        self.encoding.name()
    }

    pub fn line_ending_str(&self) -> &'static str {
        self.line_ending.as_str()
    }

    pub fn is_empty_or_whitespace(&self) -> bool {
        BufferUtils::is_empty_or_whitespace(&self.rope)
    }

    /// Export a snapshot of the document without altering its modification or path state.
    pub fn export_snapshot<P: AsRef<Path>>(&self, target_path: P) -> io::Result<()> {
        self.snapshot().export(target_path.as_ref())
    }

    fn ensure_states_up_to(&mut self, target_line: usize) {
        let total_lines = self.rope.len_lines();
        if self.line_states.len() != total_lines {
            self.line_states.resize(total_lines, LexerState::Normal);
        }
        if total_lines == 0 {
            return;
        }
        self.line_states[0] = LexerState::Normal;

        let limit = target_line.min(total_lines.saturating_sub(1));
        let mut curr_line = self.states_valid_up_to.min(total_lines.saturating_sub(1));
        if curr_line == 0 {
            self.line_states[0] = LexerState::Normal;
        }

        while curr_line <= limit {
            let line_slice = self.rope.line(curr_line);
            let line_str = line_slice.to_string();
            let initial_state = self.line_states[curr_line];
            let (_, end_state) = Tokenizer::tokenize_line(&line_str, self.language, initial_state);

            if curr_line + 1 < total_lines {
                self.line_states[curr_line + 1] = end_state;
            }
            curr_line += 1;
        }
        self.states_valid_up_to = self.states_valid_up_to.max(curr_line);
    }

    pub fn get_line_tokens(&mut self, line_idx: usize) -> Vec<TokenSpan> {
        if line_idx >= self.rope.len_lines() {
            return Vec::new();
        }
        self.ensure_states_up_to(line_idx);
        let line_slice = self.rope.line(line_idx);
        let line_str = line_slice.to_string();
        let initial_state = self.line_states[line_idx];
        let (tokens, _) = Tokenizer::tokenize_line(&line_str, self.language, initial_state);
        tokens
    }

    pub fn get_visible_tokens(&mut self, start_line: usize, end_line: usize) -> Vec<i32> {
        let total_lines = self.rope.len_lines();
        if start_line >= total_lines || start_line > end_line {
            return Vec::new();
        }
        let actual_end = end_line.min(total_lines.saturating_sub(1));
        self.ensure_states_up_to(actual_end);

        let mut packed = Vec::new();
        for line_idx in start_line..=actual_end {
            let line_slice = self.rope.line(line_idx);
            let line_str = line_slice.to_string();
            let initial_state = self.line_states[line_idx];
            let (tokens, _) = Tokenizer::tokenize_line(&line_str, self.language, initial_state);

            packed.push(line_idx as i32);
            packed.push(tokens.len() as i32);
            for t in tokens {
                packed.push(t.start_utf16 as i32);
                packed.push(t.end_utf16 as i32);
                packed.push(t.token_type as i32);
            }
        }
        packed
    }

    pub fn language(&self) -> Language {
        self.language
    }

    pub fn language_name(&self) -> &'static str {
        self.language.name()
    }

    pub fn set_language(&mut self, language: Language) {
        self.language = language;
        self.states_valid_up_to = 0;
    }

    pub fn set_encoding(&mut self, encoding: DetectedEncoding) {
        if self.encoding != encoding {
            self.style.bom = matches!(
                encoding,
                DetectedEncoding::Utf16Le | DetectedEncoding::Utf16Be
            );
        }
        self.encoding = encoding;
        self.is_modified = true;
    }

    pub fn set_line_ending(&mut self, line_ending: LineEnding) {
        if self.line_ending != line_ending {
            self.line_ending = line_ending;
            self.is_modified = true;
        }
    }

    pub fn convert_line_endings(&mut self, new_ending: LineEnding) {
        if self.line_ending == new_ending && !self.style.mixed {
            return;
        }
        self.begin_undo_group();
        let current_text = self.rope.to_string();
        let converted = match new_ending {
            LineEnding::LF => current_text.replace("\r\n", "\n").replace('\r', "\n"),
            LineEnding::CRLF => {
                let temp = current_text.replace("\r\n", "\n").replace('\r', "\n");
                temp.replace('\n', "\r\n")
            }
            LineEnding::CR => current_text.replace("\r\n", "\r").replace('\n', "\r"),
        };
        let total_utf16 = self.len_utf16();
        self.replace_utf16(0, total_utf16, &converted);
        self.line_ending = new_ending;
        self.style.mixed = false;
        self.end_undo_group();
    }
}

impl std::fmt::Display for Document {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{}", self.rope)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn draft_survives_edits_and_preserves_literal_text() {
        let text = "\u{feff}क😀\r\nmixed\rends\n";
        let mut doc = Document::from_text(text);
        doc.set_encoding(DetectedEncoding::Windows1252);
        let draft = doc.fork_draft();
        doc.delete_utf16(0, doc.len_utf16());
        drop(doc);
        let path = std::env::temp_dir().join(format!("texto-{}.draft", std::process::id()));
        draft.snapshot().write_draft(&path).unwrap();
        assert_eq!(Document::open_draft(&path).unwrap().rope(), draft.rope());
        assert_eq!(std::fs::read_to_string(&path).unwrap(), text);
        assert!(draft.snapshot().write_draft(&path).is_err());
        std::fs::remove_file(path).unwrap();
    }

    #[test]
    fn stale_save_preserves_new_edits_and_format_changes() {
        let mut doc = Document::from_text("old");
        let original = doc.snapshot();
        doc.insert_utf16(3, "!");
        assert!(!doc.finish_save(&original, "stale".into()));
        let edited = doc.snapshot();
        doc.set_line_ending(LineEnding::CRLF);
        assert!(!doc.finish_save(&edited, "stale".into()));
        let formatted = doc.snapshot();
        doc.set_encoding(DetectedEncoding::Utf16Le);
        assert!(!doc.finish_save(&formatted, "stale".into()));
        assert!(doc.is_modified());
        assert!(doc.path.is_none());
        assert!(doc.finish_save(&doc.snapshot(), "current".into()));
        assert!(!doc.is_modified());
    }

    #[test]
    fn test_document_insert_delete_utf16() {
        let mut doc = Document::new_empty();
        assert_eq!(doc.len_chars(), 0);
        assert!(!doc.is_modified());

        // Insert "Hello 🌍" ("🌍" is 2 UTF-16 code units)
        let new_cursor = doc.insert_utf16(0, "Hello 🌍");
        assert_eq!(new_cursor, 8); // "Hello " is 6 + 2 = 8
        assert_eq!(doc.len_chars(), 7); // 6 + 1 char
        assert_eq!(doc.len_utf16(), 8);
        assert!(doc.is_modified());

        // Delete "🌍" at offset 6 (len 2)
        let cur = doc.delete_utf16(6, 2);
        assert_eq!(cur, 6);
        assert_eq!(doc.to_string(), "Hello ");

        // Undo delete -> restores "🌍"
        let cur = doc.undo();
        assert_eq!(cur, Some(8));
        assert_eq!(doc.to_string(), "Hello 🌍");

        // Redo -> removes "🌍" again
        let cur = doc.redo();
        assert_eq!(cur, Some(6));
        assert_eq!(doc.to_string(), "Hello ");
    }

    #[test]
    fn test_read_only_document_prevents_edits() {
        let mut doc = Document::from_text("Read only text");
        doc.set_read_only(true);

        doc.insert_utf16(0, "prefix ");
        assert_eq!(doc.to_string(), "Read only text");

        doc.delete_utf16(0, 4);
        assert_eq!(doc.to_string(), "Read only text");
    }

    #[test]
    fn test_document_empty_or_whitespace() {
        let empty_doc = Document::new_empty();
        assert!(empty_doc.is_empty_or_whitespace());

        let mut whitespace_doc = Document::from_text("  \t\n  \r\n ");
        assert!(whitespace_doc.is_empty_or_whitespace());

        whitespace_doc.insert_utf16(2, "hello");
        assert!(!whitespace_doc.is_empty_or_whitespace());
    }

    #[test]
    fn test_export_snapshot_preserves_modified_state() {
        let temp_dir = std::env::temp_dir();
        let snapshot_file = temp_dir.join("texto_test_snapshot.txt");

        let mut doc = Document::new_empty();
        doc.insert_utf16(0, "Draft content");
        assert!(doc.is_modified());

        doc.export_snapshot(&snapshot_file).unwrap();
        // Modification status must NOT be reset by snapshot export
        assert!(doc.is_modified());

        let content = std::fs::read_to_string(&snapshot_file).unwrap();
        assert_eq!(content, "Draft content");

        let _ = std::fs::remove_file(snapshot_file);
    }

    #[test]
    fn test_document_visible_tokens() {
        let mut doc = Document::from_text("fn main() {\n    let val = 100;\n}\n");
        doc.set_language(Language::Rust);

        let tokens = doc.get_visible_tokens(0, 1);
        assert!(!tokens.is_empty());
        // Packed tokens format: [line_idx, token_count, start_col, end_col, token_type, ...]
        assert_eq!(tokens[0], 0); // Line 0
        let line0_count = tokens[1] as usize;
        assert!(line0_count > 0);
    }

    #[test]
    fn test_document_convert_line_endings() {
        let mut doc = Document::from_text("line1\r\nline2\r\nline3");
        assert_eq!(doc.line_ending_str(), "\r\n");

        doc.convert_line_endings(LineEnding::LF);
        assert_eq!(doc.line_ending_str(), "\n");
        assert_eq!(doc.to_string(), "line1\nline2\nline3");

        // Undo reverts line ending conversion
        doc.undo();
        assert_eq!(doc.to_string(), "line1\r\nline2\r\nline3");
    }
}
