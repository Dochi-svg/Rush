# Maglev Rush

Game Android panel instrumen: kapsul maglev di tabung vakum dengan parameter
rekayasa nyata. Semua gambar digambar lewat Canvas, suara disintesis lewat kode,
tanpa asset.

Versi 0.3 membuang fisika arcade lama (kapsul mendekati kecepatan cahaya,
baterai raksasa, pendingin nitrogen cair, vakum antarbintang). Sekarang yang
berlaku adalah batas yang juga berlaku di dunia nyata.

## Sistem yang dimodelkan

- Kapsul uji tanpa awak **1.000 kg**, luas depan 3,8 m² (diameter ±2,2 m).
- Jalur uji melingkar **jari-jari 15 km** (keliling ±94 km), celah levitasi
  nominal **10 mm**.
- Motor linear sinkron: gaya nominal **20 kN** pada arus 800 A.
- Gardu jalur maksimum **7 MW**. Propulsi dibayar gardu, bukan baterai.
- Baterai Li-ion **50 kWh** (200 kg sel × 250 Wh/kg), laju isi maksimum
  **50 kW (1C)**, pickup induktif maksimum 130 kW dengan efisiensi 88%.

## Cara main

Atur lima parameter, ketuk **LUNCURKAN**, lalu sesuaikan sambil kapsul melaju.

| Slider | Fisika nyata |
|---|---|
| ARUS KUMPARAN | Gaya ∝ arus × fluks magnet × sin(sudut beban). Panas kumparan I²R dengan hambatan tembaga naik 0,393%/°C. |
| FASE MAGNET | Sudut beban motor. Optimum sekitar 80°, tetapi tunda sensor+inverter 0,4 ms membuat fase perintah optimum bergeser naik bersama frekuensi listrik (v/2·jarak kutub). Terlalu jauh: gaya runtuh, lalu pull-out. |
| PENDINGIN CAIR | Q = UA·ΔT ke coolant 12 °C. Listrik pompa ∝ putaran³, chiller membayar Q/COP. Bukan kriogenik: magnet dan baterai tidak bekerja di -196 °C. |
| VAKUM TABUNG | Setpoint tekanan 101.325 Pa sampai ±10 Pa (skala log). Tekanan aktual mengejar setpoint dengan konstanta waktu puluhan detik, seperti pompa vakum sungguhan. Konsep hyperloop memakai ±100 Pa. |
| BENTUK HIDUNG | Runcing: Cd kecil. Tumpul: fraksi panas aerodinamis lebih kecil. Bentuk berubah lambat (aktuator), tidak seketika. |

## Hukum dan batas yang berlaku

- **Gerak**: hukum Newton. Hambatan udara ½ρv²CdA dengan ρ = p/(R·T) gas ideal,
  ditambah pengali penyumbatan transonik (Kantrowitz) dekat Mach 1 dan
  hambatan magnetik levitasi.
- **Daya**: P = F·v. Makin cepat, gaya yang sama makin mahal. Back-EMF naik
  bersama kecepatan sampai menyentuh tegangan bus inverter 3,2 kV, lalu gaya
  ter-derate (field weakening).
- **Baterai terisi saat bergerak — tapi tidak gratis**: pickup induktif hanya
  mengambil surplus gardu setelah propulsi, dibatasi 130 kW × 88% dan laju
  isi sel 1C, menaper di SOC tinggi dan suhu sel di luar 15-42 °C. Saat
  propulsi menyedot gardu penuh, pengisian berhenti dan baterai membayar
  beban bantu (levitasi, pendingin, kontrol).
- **Panas tiga massa**: kumparan, kulit, baterai, masing-masing dengan
  kapasitas panasnya. Panas aerodinamis dibatasi suhu stagnasi
  T₀ = T(1 + 0,2M²). Kulit membuang panas lewat pendingin, radiasi
  Stefan-Boltzmann, dan konveksi gas sisa.
- **Magnet NdFeB**: fluks turun 0,11%/°C. Di atas ±150 °C (kelas SH)
  demagnetisasi menjadi ireversibel — magnet melemah permanen.
- **Baterai**: di atas ±60 °C risiko thermal runaway naik eksponensial;
  130 °C adalah batas keras di model ini.
- **Jalur melingkar**: akselerasi lateral v²/R. Pada 330 m/s itu 7,3 m/s²;
  pada 500 m/s sudah 16,7 m/s² dan celah levitasi menutup karena defleksi
  plus getaran ketidakrataan jalur.
- **Kelelahan material**: aturan Miner sederhana dari siklus segmen jalur dan
  rasio tegangan (lateral, tekanan dinamis, longitudinal).

Sebagai pembanding dunia nyata: rekor maglev berawak adalah 603 km/jam
(SCMaglev L0, 2015), operasi komersial dirancang 500 km/jam, dan konsep
tabung vakum hyperloop menargetkan ±1.220 km/jam pada tekanan ±100 Pa.
Di game ini AI menjelajah sekitar 1.188 km/jam (330 m/s); memaksa jauh di
atas itu mungkin secara daya, tetapi risiko kegagalannya naik tajam.

## Kemungkinan eror / kegagalan

Kegagalan dimodelkan seperti analisis keandalan: tiap mode punya laju bahaya
λ (per detik), peluang kejadian dalam dt adalah 1 − exp(−λ·dt), dan
**PELUANG GAGAL MISI** yang ditampilkan adalah 1 − exp(−∫λ dt).
**RISIKO GAGAL/JAM** adalah laju kritis saat ini yang dikonversi ke per jam.

Mode fault (degradasi, kapsul masih jalan):

- elektronik / inverter ter-derate karena panas dan arus,
- sensor fase bergeser (sudut beban meleset),
- pompa pendingin melemah,
- kebocoran vakum (tekanan tabung naik, hambatan dan panas naik),
- sel baterai fault (kapasitas dan laju isi turun).

Mode kritis (run berakhir):

- kontak celah levitasi dengan jalur,
- kegagalan struktur / pemandu lateral,
- thermal runaway baterai,
- tabrakan puing di tabung (peluang per meter × energi tumbukan),
- motor pull-out karena sudut beban terlalu jauh,
- isolasi kumparan terbakar.

Laju dasar adalah orde besaran MTBF komponen, lalu dikalikan faktor tegangan:
suhu (Arrhenius, berlipat tiap ±10 °C), beban lateral, celah, kesalahan fase,
tekanan, dan kelelahan. Di dalam selubung aman risiko kritis sangat kecil;
melewati batas membuatnya naik eksponensial, bukan linear. Angka-angka ini
estimasi model untuk permainan dan pembelajaran, bukan data sertifikasi
keselamatan — tidak ada model yang bisa mengklaim 100% sama dengan kenyataan,
tetapi semua persamaan, konstanta material, dan batasnya diambil dari fisika
dan rekayasa yang dikenal.

## AI pengendali parameter

Ketuk **AI: MATI** di kiri atas. Autopilot lokal mengejar jelajah ±330 m/s
dengan akselerasi terbatas, fase di titik optimum, tekanan tabung 50-400 Pa,
dan arus diturunkan saat suhu, beban lateral, atau risiko naik. Menyentuh
slider mematikan AI.

Ketuk **API KEY** untuk AI eksternal (Gemini, Groq, atau OpenRouter — semua
punya free tier). AI menerima keadaan nyata kapsul (kecepatan, Mach, suhu
koil/kulit/baterai, tekanan, celah, risiko gagal) dan mengembalikan parameter
baru tiap ±10 detik. Jawabannya melewati pagar pengaman lokal, dan bila API
gagal autopilot lokal mengambil alih. API key hanya disimpan di HP dan hanya
dikirim ke penyedia pilihanmu; jangan menaruhnya di kode atau repo.

Peta jalur di kanan atas menunjukkan posisi kapsul di ring uji 94 km, dengan
penanda stasiun pengisi (titik emas).

## Build lewat GitHub Actions

1. Push repo ke GitHub.
2. Tab **Actions** > **Build APK** > **Run workflow**.
3. Unduh APK dari **Artifacts**, lalu pasang di HP.

## Struktur

- `Sim.kt`: simulasi fisika dan model keandalan (tanpa dependensi Android)
- `AiPilot.kt`: autopilot lokal + klien AI eksternal (Gemini/Groq/OpenRouter)
- `GameView.kt`: panel instrumen dan input sentuh
- `Fmt.kt`: pemformat angka (SI, kecepatan/Mach, peluang, durasi, jarak)
- `Sound.kt`: suara sintetis
- `.github/workflows/build.yml`: workflow dispatch
