# Maglev Rush

Game Android: atur mekanisme kapsul maglev seperti sains asli dan kejar kecepatan mendekati cahaya.
Tampilannya panel instrumen (angka dan slider), tanpa asset gambar atau suara. Gambar dibuat lewat Canvas,
suara disintesis lewat kode.

## Cara main

Atur lima parameter, ketuk **LUNCURKAN**, lalu terus sesuaikan saat kapsul makin cepat.

| Slider | Fungsi fisika |
|---|---|
| ARUS KUMPARAN | Gaya dorong motor linear sebanding dengan arus. Arus juga memanaskan koil (I²R). |
| FASE MAGNET | Posisi medan terhadap kapsul. Posisi ideal bergeser saat makin cepat dan jendelanya menyempit. |
| PENDINGIN KRIOGENIK | Memindahkan panas ke nitrogen cair (-196 °C). Pompanya memakai listrik. |
| VAKUM TABUNG | Tekanan dari 1 atm sampai kerapatan antarbintang (skala log). Menurunkan hambatan dan panas udara. |
| BENTUK HIDUNG | Runcing: hambatan kecil. Tumpul: panas aerodinamis lebih kecil. |

Yang berlaku:
- **Suhu (°C)**: hambatan koil naik bersama suhu (umpan balik positif). Di atas 500 °C struktur rusak, di atas 660 °C meleleh. Panas dibuang lewat pendingin aktif, radiasi, dan konveksi (hilang kalau di vakum).
- **Tekanan dinamis**: batas struktur 60 kPa. Makin cepat, vakum harus makin tinggi.
- **Daya**: daya terpakai = gaya x kecepatan, jadi makin cepat makin boros. Baterai terkuras lebih cepat, lalu dorongan dibatasi pasokan jalur (gaya = daya / kecepatan).
- **Relativitas**: kecepatan v = c·u/√(1+u²), tidak pernah mencapai c. γ bisa terus naik tanpa batas dan yang membatasi hanya panas, daya, dan struktur.
- **Kompresi waktu otomatis**: simulasi mempercepat waktu agar progres terasa, dan melambat saat bahaya. Waktu stasiun dan waktu kapsul ditampilkan terpisah (dilatasi waktu).
- **Skala kecepatan**: km/jam, km/s, % c, lalu faktor Lorentz γ.

## Build lewat GitHub Actions

1. Push repo ke GitHub.
2. Tab **Actions** > **Build APK** > **Run workflow**.
3. Unduh APK dari **Artifacts**, lalu pasang di HP.

## Struktur

- `Sim.kt`: simulasi fisika (tanpa dependensi Android, mudah dipindah ke libGDX/SDL2)
- `Fmt.kt`: pemformat angka (awalan SI, skala kecepatan, durasi)
- `Sound.kt`: suara sintetis (dengung motor, desis udara, bip peringatan, ledakan)
- `GameView.kt`: panel instrumen dan input sentuh
- `.github/workflows/build.yml`: workflow dispatch
