<div align="center">
<img src="assets/showcase/en/00_cover_banner_1024_500.png" alt="Yomika — Manga & Light Novels, Translated In-App" width="100%"/>
</div>

<div align="center">
<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="88" height="88" alt="Yomika"/>

# Yomika

A free, open source Android reader for novels, manga and video. Translation is built in, so you can read in your own language without leaving the app.

English · [Bahasa Indonesia](README.id.md)

[![Release](https://img.shields.io/github/v/release/ranarth/Yomika?style=flat-square&labelColor=27303D&color=0D1117)](https://github.com/ranarth/Yomika/releases/latest)
[![License: GPL-3.0](https://img.shields.io/github/license/ranarth/Yomika?style=flat-square&labelColor=27303D&color=0D1117)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-brightgreen?style=flat-square&labelColor=27303D&color=3DDC84&logo=android&logoColor=white)](https://github.com/ranarth/Yomika/releases/latest)

</div>

> Yomika started as a fork of [MiruTime](https://github.com/HnDK0/MiruTime) by HnDK0. The interface has been redesigned and a few translation features were added along the way, but the original app is HnDK0's work, and the credit for it stays with them.

## Download

**[Get the latest APK](https://github.com/ranarth/Yomika/releases/latest)** — requires Android 8.0+

## Features

- Sources are Lua plugins. Install them from a repository, or add a local `.lua` file yourself
- A source catalog you can filter and search, with your most-used sources pinned at the top
- Your own EPUB, FB2, TXT and PDF files, imported one by one or in bulk
- OPDS catalogues work as library sources too, audiobooks included
- Font, theme, background and line spacing settings for the reader, with a live preview while you change them
- Translation inside the reader, either replacing the text or showing the original next to it
- Per-book and per-chapter translation settings, so one book does not have to follow your global setup
- Text-to-speech that keeps playing in the background, with normal player controls
- A manga reader that translates pages on the device: it finds the text, reads it, and letters the translation back in
- A video player that picks a working source for you, plus video downloads
- Downloads, background library updates, and update checks inside the app
- Regex cleanup for messy text, with a preview before you apply it and import/export for your rules
- Move a book to another source and take your progress, text and translations with it
- Backups you can run by hand or on a schedule, and restore by merging instead of overwriting

## What Yomika adds

- The whole interface was redesigned, with 24 themes of its own: soft light and dark palettes, plus iOS-style Frosted Glass and Dark Glass. System follows your phone between the two glass themes, and Custom builds a theme around your own background
- For the OpenAI-compatible provider: a response JSON path setting and a Test model button, so you can check your setup before translating a chapter with it
- Deep Thinking for the Gemini, OpenAI, OpenAI-compatible and Anthropic providers. Pick Off, Low, Medium or High and the model spends longer reasoning before it translates. It is slower and uses more tokens, so it suits hard passages more than whole chapters
- Translation Tuning for the Gemini, OpenAI, OpenAI-compatible and Anthropic providers: extra JSON merged into the request, for things like temperature or top_p. Leave it empty and nothing changes
- Fallback models for the Gemini, OpenAI, OpenAI-compatible and Anthropic providers. Add up to five, and if the main model fails the next one takes over, in the order you set
- Translation logs in the MiruProxy style, for every provider. Each entry shows the model, a masked API key, the status and how long it took, grouped by chapter session
- If part of a chapter fails to translate, you do not start over. Retrying only redoes the missing chunks, clearing that partial cache never deletes finished translations, and you can set how long it is kept (20 minutes to 3 days)
- Reading trackers for [MyAnimeList](https://myanimelist.net), [AniList](https://anilist.co), [Kitsu](https://kitsu.app), [MangaUpdates](https://www.mangaupdates.com), [Shikimori](https://shikimori.io), [Bangumi](https://bgm.tv), [Hikka](https://hikka.io), [Comick](https://comick.dev) and [MangaBaka](https://mangabaka.org). Link a book with the Tracker button on its detail page, then sync status, chapter progress, score and dates. Progress can update on its own after reading or when you mark chapters as read, and scores can use decimals where the service allows it
- Book details show the author above the status, and long titles scroll on one line instead of wrapping into a block
- An optional Fallback provider. If the main provider fails partway through a chapter, the unfinished chunks continue on the backup provider and finished chunks stay as they are
- Limit Template presets in Advanced limits (Default, OpenRouter, Gemini, Paid API and Slower FREE API) that set timeout, retries, characters per request and parallel requests in one tap
- DNS Over HTTPS in Settings, under Network. Pick CleanBrowsing, OpenDNS, NextDNS, Cloudflare, Google, AdGuard or your own DoH address, or leave it Off. It helps sources your network blocks by DNS
- Download notifications show the book title and percentage while downloading, then stay as a Download complete notification with the Yomika icon
- Manga engine controls: delete the downloaded engine, see which OCR languages are installed, and manage OCR models one by one. Pages ahead now defaults to 2
- Shikimori and Bangumi log in directly, with no setup sheet
- A glossary for global and per-book terms, so names stay the same from one chapter to the next

## Screenshots

| <img src="assets/showcase/en/01_meet_yomika.png" width="180" alt="01_meet_yomika.png"/> | <img src="assets/showcase/en/02_unified_library.png" width="180" alt="02_unified_library.png"/> | <img src="assets/showcase/en/03_series_hub_book_tools.png" width="180" alt="03_series_hub_book_tools.png"/> | <img src="assets/showcase/en/04_manga_webtoon_reader.png" width="180" alt="04_manga_webtoon_reader.png"/> |
| <img src="assets/showcase/en/05_light_novel_reader.png" width="180" alt="05_light_novel_reader.png"/> | <img src="assets/showcase/en/06_instant_translation_api.png" width="180" alt="06_instant_translation_api.png"/> | <img src="assets/showcase/en/07_smart_glossary.png" width="180" alt="07_smart_glossary.png"/> | <img src="assets/showcase/en/08_local_online_sources.png" width="180" alt="08_local_online_sources.png"/> |
| <img src="assets/showcase/en/09_lightweight_extensions.png" width="180" alt="09_lightweight_extensions.png"/> | <img src="assets/showcase/en/10_progress_trackers.png" width="180" alt="10_progress_trackers.png"/> | <img src="assets/showcase/en/11_themes_backgrounds.png" width="180" alt="11_themes_backgrounds.png"/> | <img src="assets/showcase/en/12_clean_settings.png" width="180" alt="12_clean_settings.png"/> |

## License

GPL-3.0, same as MiruTime. The full text is in [LICENSE](LICENSE).
