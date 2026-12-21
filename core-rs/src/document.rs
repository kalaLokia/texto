use crate::bookmarks::ReplacementMap;
use crate::buffer::BufferUtils;
use crate::highlight::{Checkpoints, SyntaxJob};
use crate::io::{DetectedEncoding, Endings, FileIO, FileStyle, LineEnding};
use crate::syntax::{Language, TokenSpan};
use crate::undo::UndoManager;
use ropey::Rope;
use std::io;
use std::path::Path;
use std::sync::Arc;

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
    pub(crate) style: FileStyle,
    is_modified: bool,
    is_read_only: bool,
    language: Language,
    syntax: Checkpoints,
    changed_line: Option<(usize, bool)>,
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
            style: FileStyle::default(),
            is_modified: false,
            is_read_only: false,
            language: Language::PlainText,
            syntax: Checkpoints::default(),
            changed_line: None,
            revision: 0,
        }
    }

    pub fn from_text(text: &str) -> Self {
        let endings = Endings::from_text(text);
        let rope = Rope::from_str(text);
        Self {
            rope,
            undo_mgr: UndoManager::with_endings(endings),
            path: None,
            encoding: DetectedEncoding::Utf8,
            style: FileStyle {
                mixed: endings.mixed(),
                ..FileStyle::default()
            },
            is_modified: false,
            is_read_only: false,
            language: Language::PlainText,
            syntax: Checkpoints::default(),
            changed_line: None,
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

        let (rope, encoding, endings, style) = FileIO::load_document(&path, forced_encoding)?;
        let language = Language::from_file_name_or_ext(&path_str);
        Ok(Self {
            rope,
            undo_mgr: UndoManager::with_endings(endings),
            path: Some(path_str),
            encoding,
            style,
            is_modified: false,
            is_read_only,
            language,
            syntax: Checkpoints::default(),
            changed_line: None,
            revision: 0,
        })
    }

    // Detached ownership for work that may outlive the tab. Rope clones share
    // their chunks. Undo history, lexer caches and the source path stay behind.
    pub(crate) fn fork_draft(&self) -> Self {
        Self {
            rope: self.rope.clone(),
            encoding: self.encoding,
            undo_mgr: {
                let mut history = UndoManager::with_endings(self.undo_mgr.endings);
                history.marks = self.undo_mgr.marks.clone();
                history
            },
            style: self.style,
            ..Self::new_empty()
        }
    }

    pub(crate) fn open_draft(path: &Path) -> io::Result<Self> {
        let rope = Rope::from_reader(std::fs::File::open(path)?)?;
        let endings = Endings::from_rope(&rope, LineEnding::LF);
        Ok(Self {
            rope,
            undo_mgr: UndoManager::with_endings(endings),
            style: FileStyle {
                mixed: endings.mixed(),
                ..FileStyle::default()
            },
            ..Self::new_empty()
        })
    }

    pub(crate) fn snapshot(&self) -> DocumentSnapshot {
        DocumentSnapshot {
            rope: self.rope.clone(),
            revision: self.revision,
            encoding: self.encoding,
            line_ending: self.undo_mgr.endings.preferred,
            style: self.style,
            path: self.path.clone(),
        }
    }

    pub(crate) fn finish_save(&mut self, snapshot: &DocumentSnapshot, path: String) -> bool {
        if self.revision != snapshot.revision
            || self.style != snapshot.style
            || self.encoding != snapshot.encoding
            || self.undo_mgr.endings.preferred != snapshot.line_ending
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
        let lines = self.len_lines();
        self.undo_mgr.push_insert(char_idx, text);
        self.undo_mgr
            .endings
            .edit(&self.rope, char_idx, char_idx, text);
        self.style.mixed = self.undo_mgr.endings.mixed();
        let splice = self.undo_mgr.marks.prepare(&self.rope, char_idx, char_idx);
        let before = self.rope.len_chars();
        self.rope.insert(char_idx, text);
        self.undo_mgr
            .track(&self.rope, splice, char_idx, self.rope.len_chars() - before);
        self.record_edit(line_idx, text, lines);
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
        let end_char =
            BufferUtils::utf16_offset_to_char_idx(&self.rope, utf16_offset + length_utf16);

        if start_char < end_char && start_char < self.rope.len_chars() {
            let actual_end = end_char.min(self.rope.len_chars());
            let deleted_slice = self.rope.slice(start_char..actual_end);
            let deleted_text = deleted_slice.to_string();

            let lines = self.len_lines();
            self.undo_mgr.push_delete(start_char, &deleted_text);
            self.undo_mgr
                .endings
                .edit(&self.rope, start_char, actual_end, &deleted_text);
            self.style.mixed = self.undo_mgr.endings.mixed();
            let splice = self
                .undo_mgr
                .marks
                .prepare(&self.rope, start_char, actual_end);
            self.rope.remove(start_char..actual_end);
            self.undo_mgr.track(&self.rope, splice, start_char, 0);
            self.record_edit(line_idx, &deleted_text, lines);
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
        self.style.mixed = self.undo_mgr.endings.mixed();
        self.is_modified = true;
        self.revision += 1;
        self.syntax = Checkpoints::default();
        self.changed_line = None;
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
        self.style.mixed = self.undo_mgr.endings.mixed();
        self.is_modified = true;
        self.revision += 1;
        self.syntax = Checkpoints::default();
        self.changed_line = None;
        Some(BufferUtils::char_idx_to_utf16_offset(
            &self.rope,
            char_cursor,
        ))
    }

    // Publish a prepared result as a single undo entry. Keep file metadata,
    // save state and existing history on the original document.
    pub(crate) fn publish_replacement(
        &mut self,
        expected: u64,
        next: Rope,
        mapping: Arc<ReplacementMap>,
        preserves_endings: bool,
    ) -> bool {
        let mut endings = self.undo_mgr.endings;
        if preserves_endings {
            // Match the preference chosen by a full recount, even after
            // a manual change to the preferred ending.
            endings.update_preference();
        } else {
            endings = Endings::from_rope(&next, endings.preferred);
        }
        self.publish_buffer(expected, next, endings, mapping)
    }

    pub(crate) fn stage_tool(
        &mut self,
        start: usize,
        end: usize,
        replacement: Rope,
        map: ReplacementMap,
        preserves_endings: bool,
    ) -> bool {
        let mut rope = self.rope.clone();
        let suffix = rope.split_off(end);
        rope.remove(start..);
        rope.append(replacement);
        rope.append(suffix);
        let endings = if preserves_endings {
            self.undo_mgr.endings
        } else {
            Endings::from_rope(&rope, self.undo_mgr.endings.preferred)
        };
        self.publish_buffer(self.revision, rope, endings, Arc::new(map))
    }

    pub(crate) fn prepared_buffer(&self) -> (Rope, Endings, Arc<ReplacementMap>) {
        (
            self.rope.clone(),
            self.undo_mgr.endings,
            self.undo_mgr.replacement_map(),
        )
    }

    pub(crate) fn publish_buffer(
        &mut self,
        expected: u64,
        next: Rope,
        endings: Endings,
        mapping: Arc<ReplacementMap>,
    ) -> bool {
        if self.revision != expected || self.is_read_only || self.undo_mgr.grouping() {
            return false;
        }
        let previous = std::mem::replace(&mut self.rope, next);
        self.undo_mgr.push_swap(previous, &self.rope, mapping);
        self.undo_mgr.endings = endings;
        self.style.mixed = endings.mixed();
        self.syntax = Checkpoints::default();
        self.changed_line = None;
        self.is_modified = true;
        self.revision += 1;
        true
    }

    pub(crate) fn restore_bookmarks(&mut self, lines: &[i32]) {
        self.undo_mgr.marks.restore(lines, self.rope.len_lines());
    }

    pub(crate) fn bookmarks(&self) -> Vec<i32> {
        self.undo_mgr.marks.lines()
    }

    pub(crate) fn toggle_bookmark(&mut self, line: usize) {
        if line < self.len_lines() {
            self.undo_mgr.marks.toggle(line);
        }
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

    /// LF, CRLF, CR and final newline. No scan on sheet open.
    pub(crate) fn ending_summary(&self) -> [usize; 4] {
        let [lf, crlf, cr] = self.undo_mgr.endings.counts();
        let last = self
            .rope
            .len_chars()
            .checked_sub(1)
            .map(|i| self.rope.char(i));
        [lf, crlf, cr, matches!(last, Some('\n' | '\r')) as usize]
    }

    pub fn line_ending_str(&self) -> &'static str {
        self.undo_mgr.endings.preferred.as_str()
    }

    pub fn is_empty_or_whitespace(&self) -> bool {
        BufferUtils::is_empty_or_whitespace(&self.rope)
    }

    /// Export a snapshot of the document without altering its modification or path state.
    pub fn export_snapshot<P: AsRef<Path>>(&self, target_path: P) -> io::Result<()> {
        self.snapshot().export(target_path.as_ref())
    }

    fn record_edit(&mut self, line: usize, text: &str, lines: usize) {
        let structural = self.len_lines() != lines
            || text.contains([
                '\r', '\n', '\u{b}', '\u{c}', '\u{85}', '\u{2028}', '\u{2029}',
            ]);
        self.syntax.invalidate(line, structural);
        self.changed_line = Some((line, structural));
    }

    // A single splice can only change the touched lines and adjoining CRLF
    // boundaries. Return the first index followed by the replacement counts.
    pub(crate) fn wrap_patch(&self, previous: u64, old_count: usize, cols: usize) -> Vec<i32> {
        let Some((line, structural)) = self.changed_line else {
            return Vec::new();
        };
        if previous.checked_add(1) != Some(self.revision) {
            return Vec::new();
        }
        let (first, end) = if structural {
            (
                line.saturating_sub(1),
                (line + 2 + self.len_lines().saturating_sub(old_count)).min(self.len_lines()),
            )
        } else {
            (line, line + 1)
        };
        let mut patch = vec![first as i32];
        patch.extend(
            self.rope
                .lines_at(first)
                .take(end - first)
                .map(|l| BufferUtils::wrapped_rows(l, cols)),
        );
        patch
    }

    pub(crate) fn syntax_job(&self) -> SyntaxJob {
        SyntaxJob {
            rope: self.rope.clone(),
            revision: self.revision,
            language: self.language,
            index: self.syntax.clone(),
        }
    }

    pub(crate) fn finish_syntax(&mut self, job: &SyntaxJob) {
        if self.language == job.language && self.revision == job.revision {
            self.syntax = job.index.clone();
        }
    }

    pub fn get_line_tokens(&mut self, line: usize) -> Vec<TokenSpan> {
        let mut job = self.syntax_job();
        let mut result = Vec::new();
        job.visit(line, line, || false, |_, tokens| result = tokens);
        self.finish_syntax(&job);
        result
    }

    pub fn get_visible_tokens(&mut self, start: usize, end: usize) -> Vec<i32> {
        let mut job = self.syntax_job();
        let packed = job.packed(start, end, || false);
        self.finish_syntax(&job);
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
        self.syntax = Checkpoints::default();
        self.changed_line = None;
    }

    pub fn set_encoding(&mut self, encoding: DetectedEncoding) {
        if self.is_read_only || self.encoding == encoding {
            return;
        }
        self.style.bom = matches!(
            encoding,
            DetectedEncoding::Utf16Le | DetectedEncoding::Utf16Be
        );
        self.encoding = encoding;
        self.is_modified = true;
    }

    pub fn set_line_ending(&mut self, line_ending: LineEnding) {
        if !self.is_read_only && self.undo_mgr.endings.preferred != line_ending {
            self.undo_mgr.endings.preferred = line_ending;
            self.is_modified = true;
        }
    }

    pub fn convert_line_endings(&mut self, new_ending: LineEnding) {
        if self.is_read_only || (self.undo_mgr.endings.preferred == new_ending && !self.style.mixed)
        {
            return;
        }
        let mut builder = ropey::RopeBuilder::new();
        // Ropey keeps CRLF together. Only materialize one chunk at a time.
        for chunk in self.rope.chunks() {
            let normalized = chunk.replace("\r\n", "\n").replace('\r', "\n");
            if new_ending == LineEnding::LF {
                builder.append(&normalized);
            } else {
                builder.append(&normalized.replace('\n', new_ending.as_str()));
            }
        }
        let next = builder.finish();
        let endings = Endings::from_rope(&next, new_ending);
        self.publish_buffer(self.revision, next, endings, Arc::default());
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
    fn toggling_between_keystrokes_and_insert_first_moves() {
        let mut doc = Document::from_text("a\nb\nc\nd");
        doc.insert_utf16(0, "x");
        doc.toggle_bookmark(1);
        doc.insert_utf16(1, "y");
        doc.undo();
        assert_eq!(doc.bookmarks(), [1]);
        doc.undo();
        assert_eq!(doc.bookmarks(), [1]);
        doc.toggle_bookmark(2);
        doc.begin_undo_group();
        doc.insert_utf16(0, "b\nc\n");
        doc.delete_utf16(6, 4);
        doc.end_undo_group();
        assert_eq!(doc.bookmarks(), [0, 1]);
        doc.undo();
        assert_eq!(doc.bookmarks(), [1, 2]);
        doc.redo();
        assert_eq!(doc.bookmarks(), [0, 1]);
    }

    #[test]
    fn bookmarks_follow_lines_groups_and_independent_toggles() {
        let mut doc = Document::from_text("one\r\n😀two\nthree\nend");
        doc.toggle_bookmark(1);
        assert!(!doc.is_modified());
        assert_eq!(doc.revision(), 0);
        assert!(!doc.can_undo());
        doc.insert_utf16(5, "new\n");
        assert_eq!(doc.bookmarks(), [2]);
        doc.toggle_bookmark(3);
        doc.undo();
        assert_eq!(doc.bookmarks(), [1, 2]);
        doc.redo();
        assert_eq!(doc.bookmarks(), [2, 3]);
        doc.toggle_bookmark(2);
        doc.undo();
        assert_eq!(doc.bookmarks(), [2]);
        doc.toggle_bookmark(1);
        doc.begin_undo_group();
        doc.delete_utf16(5, 6);
        doc.insert_utf16(0, "😀two\n");
        doc.end_undo_group();
        assert_eq!(doc.bookmarks(), [0, 2]);
        doc.undo();
        assert_eq!(doc.bookmarks(), [1, 2]);
        doc.redo();
        assert_eq!(doc.bookmarks(), [0, 2]);
    }

    #[test]
    fn bookmarks_survive_partial_edits_and_undo_whole_line_deletion() {
        let mut doc = Document::from_text("one\ntwo\nthree");
        doc.toggle_bookmark(1);
        doc.toggle_bookmark(2);
        doc.delete_utf16(4, 2);
        assert_eq!(doc.bookmarks(), [1, 2]);
        doc.delete_utf16(4, 2);
        assert_eq!(doc.bookmarks(), [1]);
        doc.undo();
        assert_eq!(doc.bookmarks(), [1, 2]);
        doc.redo();
        doc.delete_utf16(4, 5);
        assert!(doc.bookmarks().is_empty());
        doc.undo();
        assert_eq!(doc.bookmarks(), [1]);
        doc.convert_line_endings(LineEnding::CRLF);
        assert_eq!(doc.bookmarks(), [1]);
        doc.undo();
        assert_eq!(doc.bookmarks(), [1]);
    }

    #[test]
    fn late_marks_follow_prepared_deletions() {
        let mut doc = Document::from_text("drop\nkeep\ndrop\nend");
        let mut copy = doc.fork_draft();
        crate::search::SearchEngine::replace_all(
            &mut copy,
            "drop\n",
            "",
            &Default::default(),
            None,
        )
        .unwrap();
        doc.toggle_bookmark(2);
        doc.toggle_bookmark(3);
        let (next, endings, mapping) = copy.prepared_buffer();
        assert!(doc.publish_buffer(doc.revision(), next, endings, mapping));
        assert_eq!(doc.bookmarks(), [1]);
        doc.undo();
        assert_eq!(doc.bookmarks(), [2, 3]);
        doc.redo();
        assert_eq!(doc.bookmarks(), [1]);
    }

    #[test]
    fn late_marks_follow_swap_undo_and_redo() {
        let mut doc = Document::from_text("a\nsecond\nthird\nlast");
        crate::search::SearchEngine::replace_all(
            &mut doc,
            "a\n",
            "😀\nb\n",
            &Default::default(),
            None,
        )
        .unwrap();
        doc.toggle_bookmark(2);
        doc.undo();
        assert_eq!(doc.bookmarks(), [1]);
        doc.toggle_bookmark(2);
        doc.redo();
        assert_eq!(doc.bookmarks(), [2, 3]);
    }

    #[test]
    fn prepared_replacement_moves_marks_and_preserves_later_toggles() {
        let mut doc = Document::from_text("one\ntwo\nthree");
        doc.toggle_bookmark(1);
        doc.toggle_bookmark(2);
        let mut copy = doc.fork_draft();
        crate::search::SearchEngine::replace_all(
            &mut copy,
            "one",
            "a\nb",
            &Default::default(),
            None,
        )
        .unwrap();
        doc.toggle_bookmark(2);
        let (next, endings, mapping) = copy.prepared_buffer();
        assert!(doc.publish_buffer(doc.revision(), next, endings, mapping));
        assert_eq!(doc.bookmarks(), [2]);
        doc.undo();
        assert_eq!(doc.bookmarks(), [1]);
        doc.redo();
        assert_eq!(doc.bookmarks(), [2]);
    }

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
    fn mixed_edits_and_conversion_history() {
        let mut doc = Document::from_text("a\r\nb\nc\r");
        assert!(doc.style.mixed);
        doc.convert_line_endings(LineEnding::CRLF);
        assert!(!doc.style.mixed);
        assert_eq!(doc.to_string(), "a\r\nb\r\nc\r\n");
        doc.undo();
        assert!(doc.style.mixed);
        assert_eq!(doc.to_string(), "a\r\nb\nc\r");
        doc.redo();
        assert!(!doc.style.mixed);
        doc.insert_utf16(2, "x");
        assert!(doc.style.mixed);
        doc.delete_utf16(2, 1);
        assert!(!doc.style.mixed);
        doc.undo();
        assert!(doc.style.mixed);
        doc.redo();
        assert!(!doc.style.mixed);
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
        assert_eq!(doc.line_ending_str(), "\r\n");
        assert_eq!(doc.to_string(), "line1\r\nline2\r\nline3");
    }
}
