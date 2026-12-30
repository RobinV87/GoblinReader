# One Tap reading widget

Add **GoblinReader · Continue reading** in the launcher widget picker, or use Settings → Reading tools → Add reading widget on supported launchers. Resize it for compact or wide layouts. Tap anywhere to resume your last local EPUB or CBZ at its existing saved position. If the publication is missing, the library opens. The privacy setting hides the title, author, artwork and percentage.

The widget uses Android RemoteViews, no new dependencies, permissions, background service or periodic polling. It refreshes when pinned, resized, the local library refreshes, a local publication opens or the reader returns to the background. Server-only streams are not supported. No new progress database.

## Device acceptance checklist
- Pin and resize on phone and tablet; verify readable layout.
- Open an EPUB, advance pages, return to launcher and check progress; tap to resume exact locator.
- Repeat with a local CBZ and verify saved page.
- Switch books; verify the widget follows the last local publication.
- Enable privacy and confirm no book metadata appears; tap still resumes.
- Remove current book; verify library fallback. Force-stop/relaunch and repeat.
- Check empty library, no cover and malformed/missing progress.
