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
- **Daya**: daya terpakai = gaya x kecepatan, jadi makin cepat makin boros. Tapi selama kapsul bergerak, kumparan pickup melewati stasiun pengisi induktif di sepanjang jalur: daya isi = gaya ekivalen pengisi x kecepatan, sedikit di atas kebutuhan dorongan penuh. Jadi baterai bersihnya **terisi saat bergerak**, dan makin cepat kapsulnya makin besar daya isinya (lihat indikator BATERAI ▲ ISI dan sel PENGISIAN JALUR). Baterai mulai dari 65% supaya pengisiannya terlihat.
- **Relativitas**: kecepatan v = c·u/√(1+u²), tidak pernah mencapai c. γ bisa terus naik tanpa batas dan yang membatasi hanya panas, daya, dan struktur.
- **Kompresi waktu otomatis**: simulasi mempercepat waktu agar progres terasa, dan melambat saat bahaya. Waktu stasiun dan waktu kapsul ditampilkan terpisah (dilatasi waktu).
- **Skala kecepatan**: km/jam, km/s, % c, lalu faktor Lorentz γ.

## AI pengendali parameter

Ketuk **AI: MATI** di kiri atas untuk menghidupkan AI. AI menggerakkan kelima slider sendiri
menuju parameter aman tercepat (arus penuh, fase selalu di titik optimum, pendingin penuh,
vakum mengikuti kebutuhan tekanan dinamis), jadi kapsul bisa melaju sangat cepat tanpa
harus menggeser slider terus-menerus. Menyentuh slider mana pun mematikan AI dan
mengembalikan kendali manual.

Ada dua lapis AI:

1. **Autopilot lokal** (bawaan, gratis, tanpa internet): menghitung parameter aman tercepat
   langsung dari fisika simulasi.
2. **AI eksternal lewat API key** (opsional): ketuk **API KEY**, pilih penyedia yang punya
   free tier — Gemini (Google AI Studio), Groq (console.groq.com), atau OpenRouter
   (openrouter.ai) — lalu tempel API key kamu. Setiap ±10 detik AI menerima keadaan kapsul
   (kecepatan, γ, suhu, baterai, tekanan dinamis, efisiensi fase) dan mengembalikan parameter
   baru. Jawabannya tetap melewati pagar pengaman lokal, jadi AI yang menjawab buruk tidak
   bisa menghancurkan kapsul. Kalau API gagal (kuota habis, key salah, offline), autopilot
   lokal mengambil alih otomatis.

API key disimpan hanya di HP (penyimpanan privat aplikasi) dan hanya dikirim ke penyedia
yang dipilih. Jangan menaruh API key di dalam kode atau repo.

Peta jalur di kanan atas sekarang jauh lebih besar, dengan kapsul berpendar, ekor cahaya,
dan penanda stasiun pengisi (titik emas).

## Build lewat GitHub Actions

1. Push repo ke GitHub.
2. Tab **Actions** > **Build APK** > **Run workflow**.
3. Unduh APK dari **Artifacts**, lalu pasang di HP.

## Struktur

- `Sim.kt`: simulasi fisika (tanpa dependensi Android, mudah dipindah ke libGDX/SDL2)
- `Fmt.kt`: pemformat angka (awalan SI, skala kecepatan, durasi)
- `Sound.kt`: suara sintetis (dengung motor, desis udara, bip peringatan, ledakan)
- `GameView.kt`: panel instrumen dan input sentuh
- `AiPilot.kt`: autopilot lokal + klien AI eksternal (Gemini/Groq/OpenRouter) untuk mengendalikan parameter
- `.github/workflows/build.yml`: workflow dispatch
