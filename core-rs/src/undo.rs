use ropey::Rope;
use std::time::{Duration, Instant};

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Edit {
    Insert { char_offset: usize, text: String },
    Delete { char_offset: usize, text: String },
}

#[derive(Debug, Clone)]
pub struct EditGroup {
    pub edits: Vec<Edit>,
    pub timestamp: Instant,
}

impl EditGroup {
    pub fn new(edit: Edit) -> Self {
        Self {
            edits: vec![edit],
            timestamp: Instant::now(),
        }
    }
}

pub struct UndoManager {
    undo_stack: Vec<EditGroup>,
    redo_stack: Vec<EditGroup>,
    grouping_threshold: Duration,
    max_history: usize,
}

impl Default for UndoManager {
    fn default() -> Self {
        Self::new(Duration::from_millis(600), 1000)
    }
}

impl UndoManager {
    pub fn new(grouping_threshold: Duration, max_history: usize) -> Self {
        Self {
            undo_stack: Vec::new(),
            redo_stack: Vec::new(),
            grouping_threshold,
            max_history,
        }
    }

    pub fn can_undo(&self) -> bool {
        !self.undo_stack.is_empty()
    }

    pub fn can_redo(&self) -> bool {
        !self.redo_stack.is_empty()
    }

    pub fn push_insert(&mut self, char_offset: usize, text: &str) {
        self.redo_stack.clear();
        let now = Instant::now();

        // Check if we can merge with the last edit group:
        // Contiguous typing within the grouping threshold, non-newline
        if let Some(last_group) = self.undo_stack.last_mut() {
            if now.duration_since(last_group.timestamp) < self.grouping_threshold {
                if let Some(Edit::Insert {
                    char_offset: last_offset,
                    text: ref mut last_text,
                }) = last_group.edits.last_mut()
                {
                    let last_len = last_text.chars().count();
                    if *last_offset + last_len == char_offset
                        && !text.contains('\n')
                        && !last_text.ends_with(' ')
                    {
                        last_text.push_str(text);
                        last_group.timestamp = now;
                        return;
                    }
                }
            }
        }

        let group = EditGroup::new(Edit::Insert {
            char_offset,
            text: text.to_string(),
        });
        self.undo_stack.push(group);
        self.trim_history();
    }

    pub fn push_delete(&mut self, char_offset: usize, deleted_text: &str) {
        self.redo_stack.clear();
        let now = Instant::now();

        // Check if we can merge with consecutive backspace deletions
        if let Some(last_group) = self.undo_stack.last_mut() {
            if now.duration_since(last_group.timestamp) < self.grouping_threshold {
                if let Some(Edit::Delete {
                    char_offset: ref mut last_offset,
                    text: ref mut last_text,
                }) = last_group.edits.last_mut()
                {
                    // Backspacing backwards: new delete is right before last_offset
                    let del_len = deleted_text.chars().count();
                    if char_offset + del_len == *last_offset && !deleted_text.contains('\n') {
                        let mut merged = deleted_text.to_string();
                        merged.push_str(last_text);
                        *last_text = merged;
                        *last_offset = char_offset;
                        last_group.timestamp = now;
                        return;
                    }
                }
            }
        }

        let group = EditGroup::new(Edit::Delete {
            char_offset,
            text: deleted_text.to_string(),
        });
        self.undo_stack.push(group);
        self.trim_history();
    }

    /// Undo the last group of edits and apply inverse changes to `rope`.
    /// Returns the cursor char offset to place the cursor at.
    pub fn undo(&mut self, rope: &mut Rope) -> Option<usize> {
        let group = self.undo_stack.pop()?;
        let mut redo_edits = Vec::with_capacity(group.edits.len());
        let mut final_cursor = 0;

        // Apply edits in reverse order
        for edit in group.edits.into_iter().rev() {
            match edit {
                Edit::Insert { char_offset, text } => {
                    let len = text.chars().count();
                    rope.remove(char_offset..char_offset + len);
                    final_cursor = char_offset;
                    redo_edits.push(Edit::Insert { char_offset, text });
                }
                Edit::Delete { char_offset, text } => {
                    rope.insert(char_offset, &text);
                    let len = text.chars().count();
                    final_cursor = char_offset + len;
                    redo_edits.push(Edit::Delete { char_offset, text });
                }
            }
        }

        self.redo_stack.push(EditGroup {
            edits: redo_edits,
            timestamp: Instant::now(),
        });

        Some(final_cursor)
    }

    /// Redo the last undone group of edits and apply changes to `rope`.
    /// Returns the cursor char offset to place the cursor at.
    pub fn redo(&mut self, rope: &mut Rope) -> Option<usize> {
        let group = self.redo_stack.pop()?;
        let mut undo_edits = Vec::with_capacity(group.edits.len());
        let mut final_cursor = 0;

        for edit in group.edits.into_iter().rev() {
            match edit {
                Edit::Insert { char_offset, text } => {
                    rope.insert(char_offset, &text);
                    let len = text.chars().count();
                    final_cursor = char_offset + len;
                    undo_edits.push(Edit::Insert { char_offset, text });
                }
                Edit::Delete { char_offset, text } => {
                    let len = text.chars().count();
                    rope.remove(char_offset..char_offset + len);
                    final_cursor = char_offset;
                    undo_edits.push(Edit::Delete { char_offset, text });
                }
            }
        }

        self.undo_stack.push(EditGroup {
            edits: undo_edits,
            timestamp: Instant::now(),
        });

        Some(final_cursor)
    }

    pub fn clear(&mut self) {
        self.undo_stack.clear();
        self.redo_stack.clear();
    }

    fn trim_history(&mut self) {
        if self.undo_stack.len() > self.max_history {
            let overflow = self.undo_stack.len() - self.max_history;
            self.undo_stack.drain(0..overflow);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_undo_redo_basic_insert() {
        let mut rope = Rope::new();
        let mut undo_mgr = UndoManager::default();

        assert!(!undo_mgr.can_undo());
        assert!(!undo_mgr.can_redo());

        // Insert "Hello"
        rope.insert(0, "Hello");
        undo_mgr.push_insert(0, "Hello");

        assert!(undo_mgr.can_undo());
        assert_eq!(rope.to_string(), "Hello");

        // Undo
        let cursor = undo_mgr.undo(&mut rope);
        assert_eq!(cursor, Some(0));
        assert_eq!(rope.to_string(), "");
        assert!(undo_mgr.can_redo());

        // Redo
        let cursor = undo_mgr.redo(&mut rope);
        assert_eq!(cursor, Some(5));
        assert_eq!(rope.to_string(), "Hello");
    }

    #[test]
    fn test_undo_redo_delete() {
        let mut rope = Rope::from_str("Hello World");
        let mut undo_mgr = UndoManager::default();

        // Delete " World" (at offset 5, len 6)
        rope.remove(5..11);
        undo_mgr.push_delete(5, " World");

        assert_eq!(rope.to_string(), "Hello");

        // Undo restores " World"
        let cursor = undo_mgr.undo(&mut rope);
        assert_eq!(cursor, Some(11));
        assert_eq!(rope.to_string(), "Hello World");

        // Redo removes it again
        let cursor = undo_mgr.redo(&mut rope);
        assert_eq!(cursor, Some(5));
        assert_eq!(rope.to_string(), "Hello");
    }

    #[test]
    fn test_typing_grouping() {
        let mut rope = Rope::new();
        let mut undo_mgr = UndoManager::default();

        // Simulate typing "h-e-l-l-o" in quick succession
        for (i, c) in "hello".chars().enumerate() {
            let s = c.to_string();
            rope.insert(i, &s);
            undo_mgr.push_insert(i, &s);
        }

        assert_eq!(rope.to_string(), "hello");
        assert_eq!(undo_mgr.undo_stack.len(), 1); // Auto-grouped into 1 group

        undo_mgr.undo(&mut rope);
        assert_eq!(rope.to_string(), "");
    }
}
