# MediaStudio (Android — Offline)

Android telefon uchun **100% offline** (internet ruxsatisiz) ishlaydigan ko‘p funksiyali media konverter ilovasi. **FFmpeg 9.1 Full-GPL** (`com.antonkarpenko:ffmpeg-kit-full-gpl:3.0.1`) asosida qurilgan.

## Tayyor APK yuklab olish

- **[MediaStudio-Offline.apk ni yuklab olish (96.6 MB)](https://github.com/abdubakir-kh/mediastudio-android/raw/apk-download/MediaStudio-Offline.apk)**
- Android 7.0 – 15 (`arm64-v8a` + `armeabi-v7a`)

O‘rnatish: yuklab olgach faylni bosing → **O‘rnatish (Install)**. Agar Play Protect ogohlantirish chiqarsa: *Batafsil → Baribir o‘rnatish*.

## Imkoniyatlar

1. **Video → FLAC** — istalgan videodan sifat yo‘qotmasdan `.flac` audio ajratish (`16-bit`/`24-bit`, `44.1`/`48`/`96 kHz`, mono/stereo, siqish `0–12`, audio trek tanlash).
2. **MP3 → Video (MP4)** — audio faylni videoga aylantirish:
   - **Rasm (Cover)** — galereyadan muqova rasmi tanlab video yasash
   - **Audio to‘lqin (Visualizer)** — jonli harakatlanuvchi audio to‘lqinli video
   - **Rangli fon** — minimalistik qorong‘u fonli video
   - O‘lchamlar: `720p (16:9)`, `1080p (16:9)`, `1:1 Kvadrat`, `9:16 Reels/Shorts`
3. **Video → Audio** — videodan `MP3`, `WAV`, `M4A`, `OGG (Opus)` chiqarish.
4. **Audio → Audio** — `FLAC ↔ MP3 ↔ WAV ↔ M4A ↔ OGG` o‘girish.
5. **Video → GIF** — Telegram va chatlar uchun sifatli palitrali GIF yaratish.
6. **Video siqish** — katta videolarni `H.264` bilan kichraytirish (`CRF 23/28/33`, `Asl`/`720p`/`480p`).
7. **Kesish (Trim) va Metadata** — boshlanish/tugash vaqti (`00:30` – `01:30`), `Nomi`, `Ijrochi`, `Albom`.
8. **Tarix, Ochish va Ulashish** — tayyor fayllar avtomatik telefonga (`Music/MediaStudio`, `Movies/MediaStudio`, `Downloads/MediaStudio`) saqlanadi.

## Qayta yig‘ish (APK build)

```bash
gradle assembleDebug
```

Yig‘ilgan APK fayli: `app/build/outputs/apk/debug/app-debug.apk`
