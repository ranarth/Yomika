<div align="center">
<img src="assets/showcase/id/00_banner_utama_1024_500.png" alt="Yomika — Manga & Light Novels, Translated In-App" width="100%"/>
</div>

<div align="center">
<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="88" height="88" alt="Yomika"/>

# Yomika

Pembaca novel, manga, dan video gratis dan open source untuk Android, dengan terjemahan AI bawaan.

[English](README.md) · Bahasa Indonesia

[![Release](https://img.shields.io/github/v/release/ranarth/Yomika?style=flat-square&labelColor=27303D&color=0D1117)](https://github.com/ranarth/Yomika/releases/latest)
[![License: GPL-3.0](https://img.shields.io/github/license/ranarth/Yomika?style=flat-square&labelColor=27303D&color=0D1117)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-brightgreen?style=flat-square&labelColor=27303D&color=3DDC84&logo=android&logoColor=white)](https://github.com/ranarth/Yomika/releases/latest)

</div>

> Yomika adalah fork dari [MiruTime](https://github.com/HnDK0/MiruTime) karya HnDK0, dengan tampilan yang dirombak dan fitur terjemahan tambahan. Seluruh kredit aplikasi aslinya untuk pembuatnya.

## Unduh

**[Ambil APK terbaru](https://github.com/ranarth/Yomika/releases/latest)** — butuh Android 8.0+

## Fitur

- Sumber sebagai plugin Lua, dipasang dari repositori atau file `.lua` lokal
- Katalog sumber dengan filter, pin, dan pencarian
- Perpustakaan lokal EPUB, FB2, TXT, dan PDF — satuan atau impor massal
- Katalog OPDS sebagai sumber perpustakaan, termasuk audiobook
- Pembaca dengan pengaturan font, tema, latar, dan spasi baris, plus pratinjau langsung
- Terjemahan di dalam pembaca, mode standar dan paralel (asli di samping terjemahan)
- Terjemahan untuk satu buku atau bab pilihan tanpa mengubah pengaturan global
- Text-to-speech dengan pemutaran latar dan kontrol pemutar
- Pembaca manga dengan terjemahan halaman di perangkat (deteksi teks, OCR, dan lettering)
- Pemutar video dengan pilihan sumber yang bekerja dan unduhan video
- Manajer unduhan, pembaruan perpustakaan di latar, dan cek pembaruan dalam aplikasi
- Pembersihan teks regex dengan pratinjau dan impor/ekspor aturan
- Migrasi buku antar sumber beserta progres, teks, dan terjemahan
- Cadangan dan pemulihan: manual dan terjadwal, dengan penggabungan cadangan

## Tambahan di Yomika

- Tampilan modern yang dirombak di seluruh aplikasi, dengan 24 tema sendiri: palet terang dan gelap yang lembut, plus Frosted Glass dan Dark Glass gaya iOS. Mode System mengikuti ponselmu di antara dua tema glass itu, dan Custom membuat tema dari latar belakang pilihanmu sendiri
- Response JSON path dan tombol Test model untuk penyedia terjemahan OpenAI-compatible
- Deep Thinking untuk penyedia Gemini, OpenAI, OpenAI-compatible, dan Anthropic. Pilih Off, Low, Medium, atau High supaya model berpikir lebih lama sebelum menerjemahkan. Hasilnya lebih lambat dan memakai lebih banyak token, jadi lebih cocok untuk bagian yang sulit daripada satu bab penuh
- Translation Tuning untuk penyedia Gemini, OpenAI, OpenAI-compatible, dan Anthropic: JSON tambahan yang digabung ke request, misalnya untuk temperature atau top_p. Kalau dikosongkan, tidak ada yang berubah
- Fallback models untuk penyedia Gemini, OpenAI, OpenAI-compatible, dan Anthropic. Tambahkan sampai lima model, dan kalau model utama gagal, model berikutnya mengambil alih sesuai urutan yang kamu atur
- Log terjemahan gaya MiruProxy untuk semua penyedia: model, API key tersamar, status, dan durasi, dikelompokkan per sesi bab
- Cache terjemahan parsial yang bisa dilanjutkan: kalau sebagian bab gagal, pengulangan hanya menerjemahkan potongan yang kurang; terjemahan yang sudah selesai tidak pernah terhapus saat cache dibersihkan, dan masa berlakunya bisa diatur (20 menit sampai 3 hari)
- Tracker bacaan untuk [MyAnimeList](https://myanimelist.net), [AniList](https://anilist.co), [Kitsu](https://kitsu.app), [MangaUpdates](https://www.mangaupdates.com), [Shikimori](https://shikimori.io), [Bangumi](https://bgm.tv), [Hikka](https://hikka.io), [Comick](https://comick.dev), dan [MangaBaka](https://mangabaka.org): tautkan buku lewat tombol Tracker di halaman detailnya, lalu sinkronkan status, progres bab, skor, dan tanggal. Progres bisa terupdate sendiri setelah membaca atau saat bab ditandai sudah dibaca, dan skor bisa memakai desimal di layanan yang mendukungnya
- Detail buku yang menampilkan nama author di atas status, dengan judul panjang yang bergeser dalam satu baris
- Fallback provider opsional. Kalau penyedia utama gagal di tengah bab, potongan yang belum selesai dilanjutkan penyedia cadangan dan yang sudah selesai tetap seperti semula
- Preset Limit Template di Advanced limits (Default, OpenRouter, Gemini, Paid API, dan Slower FREE API) untuk mengatur timeout, retry, karakter per request, dan request paralel dalam sekali ketuk
- DNS Over HTTPS di Settings, bagian Network. Pilih CleanBrowsing, OpenDNS, NextDNS, Cloudflare, Google, AdGuard, atau alamat DoH sendiri, atau biarkan Off. Ini membantu sumber yang diblokir jaringanmu lewat DNS
- Notifikasi unduhan menampilkan judul buku dan persentase saat mengunduh, lalu tetap muncul sebagai notifikasi Download complete dengan ikon Yomika
- Kontrol manga engine: hapus engine yang sudah diunduh, lihat bahasa OCR yang terpasang, dan kelola model OCR satu per satu. Pages ahead sekarang default 2
- Shikimori dan Bangumi login langsung, tanpa lembar setup
- Glossary untuk istilah global dan per buku, supaya nama dan istilah tetap konsisten di hasil terjemahan

## Lisensi

GPL-3.0, sama seperti proyek aslinya. Lihat [LICENSE](LICENSE).

## Tangkapan Layar

| <img src="assets/showcase/id/01_kenali_yomika.png" width="180" alt="01_kenali_yomika.png"/> | <img src="assets/showcase/id/02_pustaka_terpadu.png" width="180" alt="02_pustaka_terpadu.png"/> | <img src="assets/showcase/id/03_detail_seri_alat_buku.png" width="180" alt="03_detail_seri_alat_buku.png"/> | <img src="assets/showcase/id/04_pembaca_manga_webtoon.png" width="180" alt="04_pembaca_manga_webtoon.png"/> |
| <img src="assets/showcase/id/05_pembaca_light_novel.png" width="180" alt="05_pembaca_light_novel.png"/> | <img src="assets/showcase/id/06_terjemahan_instan_api.png" width="180" alt="06_terjemahan_instan_api.png"/> | <img src="assets/showcase/id/07_glosarium_cerdas.png" width="180" alt="07_glosarium_cerdas.png"/> | <img src="assets/showcase/id/08_sumber_lokal_online.png" width="180" alt="08_sumber_lokal_online.png"/> |
| <img src="assets/showcase/id/09_ekstensi_ringan.png" width="180" alt="09_ekstensi_ringan.png"/> | <img src="assets/showcase/id/10_sinkronisasi_tracker.png" width="180" alt="10_sinkronisasi_tracker.png"/> | <img src="assets/showcase/id/11_tema_latar_belakang.png" width="180" alt="11_tema_latar_belakang.png"/> | <img src="assets/showcase/id/12_pengaturan_lengkap.png" width="180" alt="12_pengaturan_lengkap.png"/> |
