---
status: accepted
---

# The MVP is a complete local file manager with one location per pane

The MVP lands on `main` as one squash-merge, so it must be small enough to finish and useful
enough to install. We keep everything that makes Hemisphere different (Single and Dual, full
gamepad support, the three themes) and everything needed to manage files safely (the queue,
conflicts, Trash with Undo). We leave out features that add screens but not core value: tabs,
Grid and Gallery, search, bookmarks, archives, viewers, properties, remapping and Material You.
The full in/out list is in `docs/architecture.md` section 1.

## Consequences

- Tabs are out, but each pane's state is already a list of `TabState` (with one tab in the MVP),
  so tabs can be added without changing callers.
- Archives were out at first, so ADR 0004 was decided before anything was built.
- Changed 2026-12-26: extracting zip (HEM-130), 7z and tar files (HEM-132) is in the MVP. The first release grows ticket by ticket;
  tabs, search, bookmarks, the grid and the text editor (HEM-152) are in it too, and
  the list in `docs/architecture.md` section 1 is the current one.
