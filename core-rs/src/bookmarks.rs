//! Logical lines belong to a document. Stable IDs let a user add or remove a
//! bookmark between a text edit and its undo without undoing that choice.
use ropey::Rope;
use std::{collections::BTreeMap, sync::Arc};

type Positions = Arc<BTreeMap<u64, usize>>;

#[derive(Clone, Debug, Default)]
pub(crate) struct Bookmarks {
    next: u64,
    positions: Positions,
}

#[derive(Clone, Debug)]
pub(crate) struct MarkHistory {
    before: Positions,
    after: Positions,
}

impl Bookmarks {
    pub fn lines(&self) -> Vec<i32> {
        let mut lines: Vec<_> = self.positions.values().map(|&line| line as i32).collect();
        lines.sort_unstable();
        lines.dedup();
        lines
    }

    pub fn toggle(&mut self, line: usize) {
        let map = Arc::make_mut(&mut self.positions);
        let n = map.len();
        map.retain(|_, l| *l != line);
        if n == map.len() {
            self.next += 1;
            map.insert(self.next, line);
        }
    }

    pub fn unchanged_since(&self, history: &MarkHistory) -> bool {
        Arc::ptr_eq(&self.positions, &history.after)
    }

    pub fn history(&self) -> MarkHistory {
        MarkHistory {
            before: self.positions.clone(),
            after: self.positions.clone(),
        }
    }

    pub fn record(&self, history: &mut MarkHistory) {
        history.after = self.positions.clone();
    }

    // Called after replaying the inverse splices. Later marks have already
    // followed those edits. Restore exact positions only for the original IDs.
    pub fn finish_replay(&mut self, history: MarkHistory, original: Self) -> MarkHistory {
        if original.positions == history.after {
            self.positions = history.before;
        } else {
            let map = Arc::make_mut(&mut self.positions);
            for (id, line) in history.before.iter() {
                if original.positions.contains_key(id) || !history.after.contains_key(id) {
                    map.insert(*id, *line);
                }
            }
        }
        MarkHistory {
            before: original.positions,
            after: self.positions.clone(),
        }
    }

    pub fn restore(&mut self, lines: &[i32], count: usize) {
        let mut map = BTreeMap::new();
        for &line in lines {
            if (line as usize) < count {
                self.next += 1;
                map.insert(self.next, line as usize);
            }
        }
        self.positions = Arc::new(map);
    }

    pub fn remap(&mut self, from: &Rope, to: &Rope, mapping: &ReplacementMap, reverse: bool) {
        if self.is_empty() {
            return;
        }
        if let Some((first, maps)) = &mapping.lines {
            let map = &maps[reverse as usize];
            let delta = maps[!reverse as usize].len() as isize - map.len() as isize;
            Arc::make_mut(&mut self.positions).retain(|_, line| {
                if *line < *first {
                    return true;
                }
                if let Some(&dest) = map.get(*line - first) {
                    if dest < 0 {
                        return false;
                    }
                    *line = *first + dest as usize;
                } else {
                    *line = line.saturating_add_signed(delta);
                }
                *line < to.len_lines()
            });
            return;
        }
        if mapping.runs.is_empty() {
            return;
        }
        Arc::make_mut(&mut self.positions).retain(|_, line| {
            let left = from.line_to_byte(*line);
            let right = from.line_to_byte(*line + 1);
            let Some(byte) = mapping.map(left, right, reverse) else {
                return false;
            };
            *line = to.byte_to_line(byte);
            true
        });
    }

    pub fn is_empty(&self) -> bool {
        self.positions.is_empty()
    }

    /// Capture offsets only for lines touching the splice. All later lines
    /// shift by the line-count delta, including CRLF joins and splits.
    pub fn prepare(&self, rope: &Rope, start: usize, end: usize) -> Option<Splice> {
        if self.is_empty() {
            return None;
        }
        let first = rope.char_to_line(start);
        let last = rope.char_to_line(end);
        let mut touched = Vec::new();
        for (&id, &line) in self.positions.iter() {
            if !(first..=last).contains(&line) {
                continue;
            }
            let left = rope.line_to_char(line);
            let right = rope.line_to_char(line + 1);
            let removed =
                start < end && start <= left && end >= right && (left < right || start < left);
            touched.push((id, left, removed));
        }
        Some(Splice {
            start,
            end,
            last,
            count: rope.len_lines(),
            touched,
        })
    }

    pub fn apply(
        &mut self,
        rope: &Rope,
        splice: Option<Splice>,
        inserted: usize,
    ) -> Vec<(u64, usize)> {
        let Some(s) = splice else { return Vec::new() };
        let delta = rope.len_lines() as isize - s.count as isize;
        let mut removed = Vec::new();
        if delta != 0 {
            for line in Arc::make_mut(&mut self.positions).values_mut() {
                if *line > s.last {
                    *line = line.saturating_add_signed(delta);
                }
            }
        }
        for (id, left, deleted) in s.touched {
            if deleted {
                Arc::make_mut(&mut self.positions).remove(&id);
                removed.push((id, left - s.start));
            } else {
                let offset = if left < s.start {
                    left
                } else if left >= s.end {
                    left - (s.end - s.start) + inserted
                } else {
                    s.start
                };
                let line = rope.char_to_line(offset);
                if self.positions.get(&id) != Some(&line) {
                    Arc::make_mut(&mut self.positions).insert(id, line);
                }
            }
        }
        removed
    }

    pub fn reinsert(&mut self, rope: &Rope, start: usize, moved: &[(u64, usize)]) {
        for &(id, relative) in moved {
            Arc::make_mut(&mut self.positions).insert(id, rope.char_to_line(start + relative));
        }
    }
}

pub(crate) struct Splice {
    start: usize,
    end: usize,
    last: usize,
    count: usize,
    touched: Vec<(u64, usize, bool)>,
}

// Store matching spans in both byte spaces. Repeated edits with equal
// spacing (including dense replacements) share one run. Lookup only needs
// the first edit ending after the marked line starts.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct ReplacementMap {
    runs: Vec<Run>,
    // Absolute source and destination lines within a reordered block.
    lines: Option<(usize, [Vec<i32>; 2])>,
    cursor_utf16: [usize; 2],
}

#[derive(Clone, Debug, PartialEq, Eq)]
struct Run {
    start: [usize; 2],
    len: [usize; 2],
    gap: usize,
    count: usize,
}

impl Run {
    fn end(&self, side: usize) -> usize {
        self.start[side] + self.len[side] * self.count + self.gap * (self.count - 1)
    }
}

impl ReplacementMap {
    pub fn cursor(&self, rope: &Rope, redo: bool) -> usize {
        rope.utf16_cu_to_char(self.cursor_utf16[redo as usize].min(rope.len_utf16_cu()))
    }

    pub fn lines(first: usize, count: usize, origins: Vec<i32>, cursor_utf16: [usize; 2]) -> Self {
        let mut forward = vec![-1; count];
        for (dest, &old) in origins.iter().enumerate() {
            if old >= 0 {
                forward[old as usize] = dest as i32;
            }
        }
        Self {
            lines: Some((first, [forward, origins])),
            cursor_utf16,
            ..Self::default()
        }
    }
    pub fn replace(&mut self, a: usize, b: usize, bytes: usize) -> Result<(), String> {
        let len = [b - a, bytes];
        let mut dest = a;
        if let Some(last) = self.runs.last_mut() {
            let gap = a - last.end(0);
            if last.len == len && (last.count == 1 || last.gap == gap) {
                last.gap = gap;
                last.count += 1;
                return Ok(());
            }
            dest = last.end(1) + gap;
        }
        // Limit each undo map to 6 MiB on 64-bit targets. Check after merging
        // so regular dense replacements can still use a single run.
        const MAX_RUNS: usize = 1 << 17;
        if self.runs.len() >= MAX_RUNS {
            return Err("Too many irregular replacements. Try a smaller selection.".into());
        }
        self.runs
            .try_reserve(1)
            .map_err(|_| "Insufficient memory for replacement history")?;
        self.runs.push(Run {
            start: [a, dest],
            len,
            gap: 0,
            count: 1,
        });
        Ok(())
    }

    fn map(&self, left: usize, right: usize, reverse: bool) -> Option<usize> {
        let src = usize::from(reverse);
        let dst = 1 - src;
        let index = self.runs.partition_point(|run| run.end(src) <= left);
        let Some(run) = self.runs.get(index) else {
            let last = self.runs.last()?;
            return Some(last.end(dst) + (left - last.end(src)));
        };
        // A zero-width insertion at the anchor belongs before its text.
        let first_end = run.start[src] + run.len[src];
        let n = if left < first_end {
            0
        } else {
            1 + (left - first_end) / (run.len[src] + run.gap)
        };
        let start = |side: usize| run.start[side] + n * (run.len[side] + run.gap);
        if left < start(src) {
            Some(start(dst) - (start(src) - left))
        } else if right <= start(src) + run.len[src] {
            None // The entire marked line was removed.
        } else {
            Some(start(dst))
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn dense_runs_map_in_both_directions_across_gaps_and_insertions() {
        let mut map = ReplacementMap::default();
        for i in 0..100_000 {
            map.replace(3 * i, 3 * i + 2, 4).unwrap();
        }
        assert_eq!(map.runs.len(), 1);
        assert_eq!(map.map(150_002, 150_003, false), Some(250_004));
        assert_eq!(map.map(250_004, 250_005, true), Some(150_002));
        assert_eq!(map.map(250_000, 250_004, true), None);
        map.replace(300_001, 300_001, 5).unwrap();
        map.replace(300_004, 300_004, 5).unwrap();
        assert_eq!(map.map(300_001, 300_002, false), Some(500_006));
        assert_eq!(map.map(500_006, 500_007, true), Some(300_001));
        assert_eq!(map.map(300_004, 300_005, false), Some(500_014));
    }
}
