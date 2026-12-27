# Mobile editing release plan

## Current release

- Long-press paired symbols and hold navigation or forward delete to repeat. Keep the existing key layouts.
- Customize the scrolling Quick Tools row with active and inactive tools. Remove the fixed More button and overflow entry.
- Preview Title Case, camelCase and snake_case on affected lines. Apply as one undoable edit.
- Extend Shift selection to document edges and show the indent guide in the settings preview.
- Offer six opt-in typing settings for indentation, lists, brackets and quotes.
- Use dedicated Find and Replace buttons for match case, whole word and regex, with a scope button when a selection is available.

## Next release candidates

1. Add selection anchors, matching-bracket jumps, paragraph selection and line cleanup. Keep previews for destructive operations and preserve bookmarks and mixed endings.
2. Evaluate additional list and pairing behavior, including fenced code blocks, surrounding selected text and removing empty pairs.

## Later phases

- Search and navigation can add occurrence highlighting, copy matching lines, temporary log filtering and history. Bound memory and cancel stale work across tab changes.
- File safety work can add external change detection, reload and comparison with the saved version. Validate document-provider behavior and preserve private recovery drafts.
- Evaluate folding, Markdown editing aids and per-file display preferences after large-document measurements. Keep additional keyboard customization outside this plan.
