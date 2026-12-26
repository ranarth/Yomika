<div align="center">
<img src="assets/yomika-banner.png" alt="Yomika — Manga & Light Novels, Translated In-App" width="100%"/>
</div>

<div align="center">
<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="88" height="88" alt="Yomika"/>

# Yomika

Free and open source reader for novels, manga and video on Android, with built-in AI translation.

English · [Bahasa Indonesia](README.id.md)

[![Release](https://img.shields.io/github/v/release/ranarth/Yomika?style=flat-square&labelColor=27303D&color=0D1117)](https://github.com/ranarth/Yomika/releases/latest)
[![License: GPL-3.0](https://img.shields.io/github/license/ranarth/Yomika?style=flat-square&labelColor=27303D&color=0D1117)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-brightgreen?style=flat-square&labelColor=27303D&color=3DDC84&logo=android&logoColor=white)](https://github.com/ranarth/Yomika/releases/latest)

</div>

> Yomika is a fork of [MiruTime](https://github.com/HnDK0/MiruTime) by HnDK0, with a redesigned interface and extra translation features. All credit for the original app goes to its author.

## Download

**[Get the latest APK](https://github.com/ranarth/Yomika/releases/latest)** — requires Android 8.0+

## Features

- Sources as Lua plugins, installed from a repository or a local `.lua` file
- Source catalog with filters, pinned sources and search
- Local EPUB, FB2, TXT and PDF library — single books or bulk import
- OPDS catalogues as library sources, including audiobooks
- Reader with font, theme, background and line-spacing settings, plus a live preview
- In-reader translation with standard and parallel (original next to translation) modes
- Translation for a single book or selected chapters without touching global settings
- Text-to-speech with background playback and player controls
- Manga reader with on-device page translation (text detection, OCR and lettering)
- Video player with working-source selection and video downloads
- Download manager, background library updates and in-app update checks
- Regex text cleanup with preview and rule import/export
- Book migration between sources with progress, text and translations
- Backup and restore: manual and scheduled, with backup merging

## What Yomika adds

- A redesigned, modern interface across the whole app, keeping the original themes
- Response JSON path and a Test model button for the OpenAI-compatible translation provider
- MiruProxy-style translation logs for every provider: model, masked API key, status and duration, grouped per chapter session
- Resumable partial translation cache: if part of a chapter fails, retrying only re-translates the missing chunks; finished translations are never deleted by clearing it, and its lifetime is configurable (20 minutes to 3 days)
- Reading trackers for MyAnimeList, AniList, Kitsu, MangaUpdates, Shikimori, Bangumi, Hikka, Comick and MangaBaka: link a book from its detail page through Select tracker, then sync status, chapter progress, score and dates. Progress can update on its own after reading or when chapters are marked as read, and scores can use decimals where the service allows it
- Book details that show the author above the status, with long titles scrolling on one line instead of wrapping
- Glossary for global and per-book terms, so names and terms stay consistent across translations

## Screenshots

| <img src="assets/showcase/01_meet_yomika.png" width="160" alt="01_meet_yomika.png"/> | <img src="assets/showcase/02_organized_library.png" width="160" alt="02_organized_library.png"/> | <img src="assets/showcase/03_manga_comics.png" width="160" alt="03_manga_comics.png"/> | <img src="assets/showcase/04_instant_translation.png" width="160" alt="04_instant_translation.png"/> | <img src="assets/showcase/05_per_book_tools.png" width="160" alt="05_per_book_tools.png"/> |
| <img src="assets/showcase/06_book_glossary.png" width="160" alt="06_book_glossary.png"/> | <img src="assets/showcase/07_global_glossary.png" width="160" alt="07_global_glossary.png"/> | <img src="assets/showcase/08_local_sources.png" width="160" alt="08_local_sources.png"/> | <img src="assets/showcase/09_lightweight_plugins.png" width="160" alt="09_lightweight_plugins.png"/> | <img src="assets/showcase/10_custom_reader_api.png" width="160" alt="10_custom_reader_api.png"/> |

## License

GPL-3.0, same as the original project. See [LICENSE](LICENSE).
