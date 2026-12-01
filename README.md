# Sambh (ਸਾਂਭ) — read-later PWA

A Readwise Reader–style app that runs entirely on your phone. It's static, so no server is needed.

## Deploy (GitHub Pages, from the phone)
1. Create a repo, e.g. `yesvarun/Sambh`.
2. **Add file → Upload files**, then upload all 7 files from this folder to the repo root:
   `index.html, sw.js, manifest.json, icon-192.png, icon-512.png, icon-maskable.png, README.md`
3. **Settings → Pages → Deploy from branch → main / root**.
4. Open `https://yesvarun.github.io/Sambh/` in Chrome, then use **⋮ → Install app**.
5. Open the installed app once. After that, **Sambh** shows up in Android's Share sheet for links, PDFs and EPUBs.

## Features
- **Library**: Inbox / Later / Shortlist (★) / Archive. Swipe right to move to Later (or back to Inbox), and swipe left to Archive. Tags, type filter, sort, and full-text search.
- **Save**: share any link from Chrome or other apps. Articles are cleaned up using Jina Reader, with a built-in extractor as a fallback.
- **Files**: PDFs are reflowed into readable text, and you can still open the original pages. EPUBs come in with their images. HTML, Markdown and text files work too.
- **Feed**: add RSS/Atom feeds (paste a site address and the feed is found for you), with Unseen/All and OPML import/export. Swipe right to save an item.
- **Reader**: Light/Sepia/Dark themes, serif or sans, adjustable size, spacing and width. Your reading position and progress are saved. Includes a contents list.
- **Highlights**: select text to Highlight, add a Note, Ask, or Copy. Four colours. Notebook per document, a global highlights page with a random Revisit card, and Markdown export.
- **Listen**: text-to-speech by paragraph, with speed control. Uses pa-IN or hi-IN voices automatically for Punjabi/Hindi text.
- **Ghostreader**: summaries, key points, Q&A, explain/define/simplify, and translation to Punjabi or Hindi. Uses your own Gemini or Claude key, and only runs when you tap.
- **Offline**: everything lives in IndexedDB. Backup and restore use JSON.

## Notes
- The free Jina Reader limit is about 20 links/minute. A free Jina key (Settings) raises that.
- No email-in newsletters, because that needs a server. Use Substack/RSS feeds instead.
