# Maglev Rush

Game Android 2D (tampilan atas), kereta maglev di lintasan oval. Atur posisi magnet, daya, dan bentuk kereta
untuk mengejar kecepatan mendekati cahaya. Semua gambar dibuat lewat kode, tanpa asset.

## Cara main

- **MAGNET**: posisi kumparan di depan kereta. Posisi terbaik bergeser saat kereta makin cepat,
  dan jendela tepatnya makin sempit. Magnet hijau = efisien, merah = boros.
- **DAYA**: dorongan dan daya tahan tikungan. Daya di atas 0,8 menggerus keutuhan kereta pelan-pelan.
- **BENTUK**: tumpul = hambatan besar tapi tahan panas, runcing = hambatan kecil tapi cepat panas.
- Bar tipis di bawah angka kecepatan adalah keutuhan kereta. Kereta berubah merah saat terlalu panas,
  kuning saat beban tikungan melebihi batas.

Fisika: c = 1, momentum p, kecepatan v = p / sqrt(1 + p^2), jadi tidak ada batas buatan tapi tidak
pernah tepat mencapai c. Logikanya ada di `Sim.kt` (tanpa dependensi Android) supaya gampang dipindah
ke libGDX/SDL2 nanti.

## Build lewat GitHub Actions

1. Push repo ini ke GitHub.
2. Tab **Actions** > **Build APK** > **Run workflow** (pilih debug).
3. Unduh APK dari bagian **Artifacts** di run yang selesai, lalu pasang di HP.

## Build lokal

Butuh JDK 17 dan Android SDK (compileSdk 34), lalu: `gradle assembleDebug`.
Atau buka folder ini di Android Studio.

## Struktur

- `app/src/main/java/com/example/maglevrush/Sim.kt`: simulasi fisika
- `app/src/main/java/com/example/maglevrush/GameView.kt`: render Canvas dan input sentuh
- `.github/workflows/build.yml`: workflow dispatch untuk build APK
