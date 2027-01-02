# Stopify2

## Aturan setiap update
1. ZIP bersifat **kumulatif**: berisi semua file baru/berubah sejak source awal (versi 62), bukan hanya perubahan terakhir.
2. `versionCode` dan `versionName` naik ke angka berikutnya, sama dengan nomor ZIP.
3. `applicationId` dan keystore tidak diganti, agar APK menimpa versi lama tanpa kehilangan data.
4. GitHub workflow hanya membangun Release APK bertanda tangan, otomatis setiap ada file baru di `main`.
5. `.github/workflows/build.yml` selalu disertakan dalam ZIP.
6. README ini diperbarui di setiap update; catatan lama tidak dihapus.

## Catatan abadi: perangkat (jangan dihapus)
Aplikasi dipakai di **dua perangkat**, dan setiap perubahan harus cocok di keduanya:
1. **Tecno Spark 30C** (HP, layar memanjang, dipakai tegak maupun landscape).
2. **Tecno MegaPad 11** (tablet, layar jauh lebih lebar, dipakai tegak maupun landscape).

Yang wajib dicek setiap mengubah tampilan atau pemutar:
- Ukuran mengikuti lebar **dan** tinggi layar, jangan hanya lebar.
- Tegak dan landscape dua-duanya, termasuk cover 3D.
- Layar selalu menyala hanya di pemutar utama (tegak dan landscape).
- Tetap ringan di Spark 30C.

## Catatan update (kumulatif)

### 369
- Putar audio YouTube: mesin Blood jadi yang utama, NewPipe cadangan (tanpa toast). Download tetap NewPipe.

### 368
- Mode video: pencarian YouTube tidak lagi selalu dijalankan. Baru jalan kalau AI Mode tidak menemukan video atau link yang ada gagal diputar.

### 367
- ZIP hanya berisi file update, dipasang di atas source 366.
- Lagu dari YT Music diberi label "YouTube" (bukan "YouTube 2"). Cara putar tidak berubah.

### 366
- ZIP hanya berisi file update, kumulatif dari 360 sampai 366.
- Discovery: tombol back diturunkan ke bawah tab (seperti YT Music).
- Discovery: warna header playlist diteruskan sampai atas layar, tidak lagi hitam.

### 365
- ZIP hanya berisi file update, kumulatif dari 360 sampai 365.
- Geser YT Music, Discovery, dan Home diberi animasi tipis seperti Home ke Local. YT Music sekarang ikut jari.
- Discovery (web) hanya mengecil, tidak memudar, supaya tidak berkedip.

### 364
- ZIP hanya berisi file update, kumulatif dari 360 sampai 364, dipasang di atas source 359 atau lebih baru.

### 363
- ZIP berisi seluruh project (mencakup semua perubahan kumulatif).
- YT Music: latar buram dari sampul di atas Home, dasar hitam.
- Chip (Relax, Energize, dst.) sedikit tembus pandang.
- Tombol profil menampilkan foto akun berbentuk bulat.

### 362
- ZIP berisi seluruh project (mencakup semua perubahan kumulatif).
- Profil YT Music muncul sebagai panel di atas: foto, nama, dan Sign out saja (Ganti akun dihapus). Belum login = langsung halaman login.

### 361
- ZIP berisi seluruh project (mencakup semua perubahan kumulatif).
- Tombol profil YT Music: kalau sudah login, tampil nama dan foto akun dengan tombol Ganti akun dan Keluar (sebelumnya layar hitam).
- Halaman login menutup sendiri setelah berhasil.
- Profil, cari, dan chip (Relax, Energize, dst.) jadi satu deret; profil dan cari tetap di kiri.

### 360
- ZIP berisi seluruh project (mencakup semua perubahan kumulatif).
- Tab YouTube Music: efek darah menetes dihapus; percikan saat pindah Home/Explore tetap.
- Discovery: percikan yang sama (hijau) saat pindah Home/Search.
- Pengaturan: bagian "Pemutaran" dihapus.
- Picture-in-picture dihapus.
- Putar otomatis hanya mengikuti antrean. Playlist diputar sampai lagu terakhirnya lalu berhenti; tidak ada lagi tambahan lagu serupa, acak terus-menerus, atau pengganti acak saat offline.

### 333
- Ketuk label ke Spotify tetapi tidak ketemu: lewati YouTube pilihan, cari YouTube 2 lalu YouTube 1. Pilihan tidak dihapus; putar otomatis tidak berubah.
- ZIP berisi file update 328 sampai 333.

### 332
- Ketuk label YouTube ke Spotify: YouTube tetap bunyi selama dicari. Tidak ketemu = tidak dimuat ulang dan tidak di-skip.
- ZIP berisi file update 328 sampai 332.

### 331
- Lagu berikutnya: token Spotify diperbarui dan dicoba lagi sebelum pindah ke cadangan.
- Baris Recently played di Library ikut mencari di Spotify untuk lagu tanpa ID.
- Tanda Liked/Recent/Most disimpan, tetap ada sesudah aplikasi ditutup.
- Saat ID Spotify ketemu, YouTube pilihan dan link sementara ikut pindah ke ID itu.
- ZIP berisi file update 328 sampai 331.

### 330
- Urutan putar: file HP, Spotify, link sementara, YouTube pilihanmu, YouTube 2, YouTube 1.
- Liked, Recent, Most Played tanpa ID Spotify: cek Liked/Recent, lalu cari di Spotify (selisih durasi maks. 30 detik, pilih terdekat). Di Liked, ID yang ketemu disimpan.
- ZIP berisi file update 328 sampai 330.

### 322
- Batas loading Spotify sebelum pindah ke cadangan YouTube: 10 detik menjadi 15 detik.
- ZIP berisi update 320 sampai 322.

### 321
- Tombol ganti suara (panah melingkar) hanya muncul kalau YouTube dipakai sebagai cadangan karena Spotify gagal atau kelamaan.
- ZIP berisi update 320 dan 321.

### 320
- Tab Local: dari tab mana pun, baris tab bergeser ke posisi yang sama dengan di Artists (profil mengintip sedikit).
- ZIP hanya berisi file update ini, dipasang di atas source 319.

### 315
- Mode video dan karaoke: satu halaman AI Mode disiagakan sejak tombol video ditekan; tiap pencarian mendapat halaman baru, lalu cadangannya disiapkan lagi. Ditutup saat mode video ditutup.
- Jeda tetap sebelum mengirim pertanyaan dipangkas.
- ZIP kumulatif (termasuk perbaikan build 314).

### 314
- Perbaikan build: build.gradle.kts di root dikembalikan (hanya deklarasi plugin), sehingga folder src/ di root tidak ikut dikompilasi.
- Perubahan di src/ root (antara lain preload lagu berikutnya dan pencarian YouTube paralel) belum digabung ke app/.

### 308
- Tulisan sumber Spotify di piringan memakai hijau yang lebih lembut.
- ZIP berisi seluruh project (mencakup semua perubahan kumulatif).

### 307
- Lagu yang tidak didapat di Spotify: dicari di YouTube 2 (link Download YT) dulu, gagal baru YouTube 1.
- ZIP berisi seluruh project (mencakup semua perubahan kumulatif).

### 306
- Unduhan berhasil: muncul toast berisi nama folder tujuan.
- ZIP berisi seluruh project (mencakup semua perubahan kumulatif).

### 305
- Pemutar utama: titik tiga diganti ikon download putih; saat mengunduh dialiri merah-putih; kalau filenya sudah ada muncul toast "Sudah diunduh".
- ZIP berisi seluruh project (mencakup semua perubahan kumulatif).

### 304
- Lirik per kata dan per kalimat dari sumber mana pun memakai tampilan Lyrics+ sebagai default. Teks tanpa waktu memakai mode biasa.
- ZIP berisi seluruh project (mencakup semua perubahan kumulatif).

### 303
- Liked Songs: sampul diganti kotak hati kecil seperti di Home; tampilan lain kembali seperti sebelum 302 (perubahan 302 dibatalkan). Tombol plus/centang tidak ada.
- ZIP berisi seluruh project (mencakup semua perubahan kumulatif).

### 302
- Liked Songs (dibuka dari Home): tanpa cover besar, tampil ringkas seperti Most played dengan judul berikon hati dan cover kecil di tiap lagu.
- ZIP berisi seluruh project (mencakup semua perubahan kumulatif).

### 301
- Discovery: setiap baris/kartu yang punya ID lagu bisa diputar (hasil pencarian, beranda, genre, section).
- ZIP berisi seluruh project (mencakup semua perubahan kumulatif).

### 300
- Discovery: menu titik tiga Spotify tidak lagi muncul (tombol disembunyikan, menu yang terbuka langsung ditutup, tekan lama dimatikan).
- ZIP berisi file yang berubah dari 291 (termasuk 292-299).

### 299
- Discovery: lagu satuan di hasil pencarian bisa diputar.
- ZIP berisi file yang berubah dari 291 (termasuk 292-298).

### 298
- Playlist sepenuhnya milik aplikasi: tambah, hapus, dan buat playlist tidak mengubah akun Spotify. Playlist akun Spotify tidak ditampilkan (kecuali Discover Weekly).
- Discovery: tombol share dihapus; "Add playlist" di ujung kiri.
- Layar playlist: tombol centang dihapus. Foto playlist = cover album lagu pertama.
- ZIP berisi file yang berubah dari 291 (termasuk 292-297).

### 297
- Discovery: "Add playlist" di tengah antara share dan acak; jarak acak ke tombol play dilebarkan.
- ZIP berisi file yang berubah dari 291 (termasuk 292-296).

### 296
- Tulisan "online/offline" di piringan dan layar video diganti sumber lagu: YouTube 1, YouTube 2, Local, atau Spotify.
- ZIP berisi file yang berubah dari 291 (termasuk 292-295).

### 295
- Mini player: warnanya sama di semua tab, mengikuti warna main player (dari cover), agak tembus pandang.
- ZIP berisi file yang berubah dari 291 (termasuk 292-294).

### 294
- Discovery: titik tiga disembunyikan; Follow dan love diganti tombol "Add playlist" (hijau = sudah ditambah).
- Playlist dari Discovery dibuka sebagai daftar lagu aplikasi, disimpan di HP, diperbarui saat dibuka bila sudah lewat 7 hari.
- Tombol "+ Create Playlist" di Home dihapus.
- ZIP berisi file yang berubah dari 291 (termasuk 292-293).

### 293
- Prioritas karaoke: video klip, lalu teks berjalan, lalu sisanya; yang paling cocok di urutan pertama.
- Pilihan pertama (otomatis) diberi bingkai putih.
- ZIP berisi file yang berubah dari 291 (termasuk 292).

### 292
- Karaoke: pilihan lagu berikutnya tampil 15 detik sebelum lagu habis.
- Pilihan karaoke diletakkan di paling bawah, lebih kecil, tanpa menggelapkan layar.
- ZIP berisi file yang berubah dari 291.

### 262
- Karaoke tidak ketemu: muncul pilihan "Lewati lagu" atau "Putar video klip". Dibiarkan 10 detik: video klip.
- ZIP berisi file update sejak source versi 250 (kumulatif 251-262).

### 261
- Notifikasi karaoke tidak ketemu sekarang berupa toast.
- ZIP berisi file update sejak source versi 250 (kumulatif 251-261).

### 260
- Mode karaoke: kalau karaoke tidak ketemu, video klip disiapkan (preload) dan diputar, dengan notifikasi. Toggle tetap aktif.
- ZIP berisi file update sejak source versi 250 (kumulatif 251-260).

### 259
- Jeda hening dari 258 dicabut. Video berikutnya sudah siap: langsung video. Belum siap: audio berbunyi, lalu video/karaoke menyusul di posisi yang sama.
- ZIP berisi file update sejak source versi 250 (kumulatif 251-259).

### 258
- Mode video dan karaoke: saat pindah lagu, audio asli ditahan sampai video siap (paling lama 15 detik), supaya awal lagu tidak terdengar dua kali.
- ZIP berisi file update sejak source versi 250 (kumulatif 251-258).

### 257
- Video klip dan karaoke sama-sama bisa dicubit: renggangkan = penuh, cubit = utuh. Bawaan video klip penuh, karaoke utuh.
- ZIP berisi file update sejak source versi 250 (kumulatif 251-257).

### 256
- Video karaoke bawaan tampil utuh (tidak dipotong). Renggangkan dua jari = penuh, cubit = utuh lagi. Video biasa tetap penuh.
- ZIP berisi file update sejak source versi 250 (kumulatif 251-256).

### 255
- Mode karaoke: tombol di kiri toggle mencari ulang karaoke (bukan video), menampilkan pilihan, dan video yang dipilih mulai dari awal.
- ZIP berisi file update sejak source versi 250 (kumulatif 251-255).

### 254
- Toggle karaoke dimatikan: lagu yang sedang diputar langsung kembali ke video biasa. Dinyalakan lagi: alurnya sama seperti pertama.
- ZIP berisi file update sejak source versi 250 (kumulatif 251-254).

### 253
- Mode video: tombol mic diganti toggle karaoke (bawaan mati; mati lagi saat kembali ke audio).
- Selama aktif, pencarian video biasa dibatalkan. Lagu berikutnya dicari setelah 60%, pilihannya muncul 30 detik sebelum habis; kalau tidak dipilih, yang pertama diputar.
- ZIP berisi file update sejak source versi 250 (kumulatif 251-253).

### 252
- Nomor versi dinaikkan; isi fitur sama dengan 251.
- ZIP hanya berisi file update sejak source versi 250 (kumulatif 251-252). Timpakan ke repo yang sudah berisi versi 250.

### 251
- Pengaturan paling bawah: jumlah pilihan karaoke (bawaan 3, bisa 1-10).

### 239
- Cover 3D landscape kebesaran (HP dan tablet): ukurannya sekarang mengikuti area yang terlihat, dibatasi lebar dan tinggi, skala halaman dikunci.

### 238
- Layar tidak lagi tidur sendiri di pemutar utama landscape (tablet). Berlaku hanya di pemutar utama.
- Catatan abadi dua perangkat ditambahkan.

### 237
- Prioritas Download Spotify di scan peta artis dibatalkan.

### 236
- Kode Download YT kembali seperti semula; Download Spotify punya jalur sendiri.

### 232-235
- Menu titik tiga pemutar: Download Spotify dan Download YT. Tab Local punya daftar Download Spotify.
- Cover 3D disesuaikan untuk tablet.

### 225
- Rak CD disiapkan saat aplikasi dibuka, dan cover kecil disimpan di HP supaya pembukaan pertama lebih cepat.

### 224
- Piringan 3D disamakan dengan piringan asli (ukuran, posisi, riak, tulisan, tangkai, sudut putar).
- Tutup kotak lebih pelan. Urutan muat: 3 cover, lalu 10, lalu sisanya.

### 223
- 3D rak CD dibatasi sekitar 25 fps.

### 222
- Optimasi untuk Tecno Spark 30C: cover tersimpan (maks 30) tidak dimuat ulang walau diacak, hanya yang terlihat digambar, diam = tidak menggambar, maks 60 fps, resolusi 3D 1,5x.

### 221
- Rak CD lebih ringan: 3 cover siaga di memori, sekitar 10 dimuat sambil jalan, yang jauh dilepas; tiap gambar hanya menggambar ulang kotaknya sendiri; cover diperkecil.

### 220
- Perbaikan hasil simulasi: rak CD bisa langsung menutup sendiri sebelum geseran diterima.

### 219
- Perbaikan layar kosong di rak CD: WebView dibuat memenuhi pemutar, dan piringan asli baru disembunyikan setelah HTML punya ukuran.

### 218
- Rak CD memakai HTML asli (cover.html): tutup mengikuti jari, kotak 3D, efek, dan sensitivitas gyroscope sesuai desain; posisi HP saat rak dibuka dianggap lurus. three.js diunduh otomatis saat build.

### 217
- Tanpa perubahan fitur. ZIP hanya berisi file update (gabungan 216), plus README dan build.yml. Kembali ke CD: ketuk cover lagu sekarang atau tombol Back.

### 216
- Rak cover di pemutar utama: geser kanan-kiri di mana saja, CD masuk ke kotak. Kiri 10 lagu recent, kanan antrean. Ketuk cover = langsung putar. Bar progres tetap untuk seek.
- Geser tidak lagi mengganti lagu; pakai tombol maju/mundur.

### 195
- YT Music lebih ringan: pembersih pemutar web tidak lagi memindai seluruh halaman.

### 194
- Tombol "No lyrics · tap to search" membuka LyricFind, sama seperti tombol lirik di bawah.

### 193
- YT Music: pemutar bawaan web tidak lagi memuat lagu dan disembunyikan; web hanya untuk menjelajah.

### 192
- Tombol video pada lagu YT Music kembali mencari video klipnya, tidak memakai ID audio.

### 191
- YT Music: ketukan juga dikenali dari judul di data halaman, dan permintaan antrean memakai tanda tangan akun.

### 190
- Lirik di mode video dihapus, layar video kembali normal.
- YT Music: ketukan dibaca langsung dari halaman dan antrean diminta sendiri, lalu diputar pemutar aplikasi.
- Lirik otomatis: Lyrics+ pertama, lalu Unison, lalu Spotify (Musixmatch), teks biasa dari YouTube Music. KuGou jadi cadangan terakhir untuk per kata dan per kalimat.

### 189
- Lagu dari YouTube Music tidak lagi dikirim ke riwayat/status putar Spotify.
- Catatan README dilengkapi. ZIP berisi file update 187-189 (versi 174-186 belum tercatat di README).

### 188
- Tab YT Music di kiri Discovery: ketuk lagu atau putar playlist, diputar oleh pemutar aplikasi; playlist bisa disimpan ke Home.

### 187
- Lirik karaoke di mode video.

### 173
- Lyrics+ aktif sejak awal; kalau dimatikan, pilihan itu tetap diingat.

### 172
- Tombol Lyrics+: ikon baris lirik (biasa) dan baris lirik bertanda plus (aktif), berganti memudar halus.

### 171
- Lyrics+: pegas baris sedikit memantul, gulir mendahului suara sampai 1 detik, suku kata naik saat dinyanyikan, baris lain lebih kabur, baris lama lebih cepat redup, titik jeda lebih halus.

### 170
- Lyrics+: gerak baris bergelombang (pegas, menyusul per baris), sapuan terang per piksel, posisi lagu dihaluskan per frame.

### 169
- Saat Lyrics+ aktif (tegak, landscape, layar penuh): latar warna cover yang dikaburkan, baris aktif putih tebal, baris lain redup dan kabur, gulir pegas, sapuan terang per huruf.

### 168
- Lyrics+: duet (penyanyi kedua rata kanan, warna hangat).
- Lirik: tiga titik saat intro dan jeda musik minimal 5 detik.

### 167
- Perbaikan build Lyrics+ (import model dan nama judul lagu salah); durasi lagu ikut dikirim.

### 166
- Tombol putar (tegak dan landscape) menjadi saklar lirik Lyrics+ per suku kata; latar abu-abu saat aktif.
- Landscape: tombol "Sync: ON/OFF" terpisah untuk sync manual.
- Perbaikan build: file 164/165 yang terunggah di luar `app/` dipindah, `build.gradle.kts` di root dipulihkan.

### 143
- Antrean maksimal 20 lagu dari daftar asal saja (Local, playlist, pencarian, web, riwayat), tidak dicampur offline/online.
- Daftar isi 1-3 lagu: sisanya diisi dari luar dengan jenis yang sama.
- Tombol Shuffle di Queue: campur bebas offline dan online, tanpa lagu kembar (menggantikan shuffle peta di layar Queue).

### 142
- Home: Most played paling atas; playlist tampil di bawah Discover Weekly.
- Tab Playlists menjadi Discovery: web Spotify satu halaman penuh (kartu Spotify Web dihapus).
- Pop-up yang muncul sendiri di web Spotify ditutup otomatis.
- Jumlah Liked Songs langsung tampil, tidak menunggu Spotify.

### 141
- Tanpa perubahan fitur. ZIP hanya berisi file yang berubah atau baru sejak versi 137 (gabungan 138-140), plus README dan build.yml.

### 140
- Play di web Spotify diteruskan ke pemutar aplikasi, dengan urutan daftar Spotify (tidak diacak).
- Love/batal love di web ikut masuk ke Liked Songs aplikasi.

### 139
- Kartu "Spotify Web" di bawah playlist (Home) membuka web player satu layar penuh.
- Liked dari Spotify diambil semua halaman, tidak hanya 50 lagu.
- Sinkron tidak lagi menghapus love hanya karena lagunya tidak muncul di daftar; unlike hanya dari tombol love.

### 138
- Sinkron ListenBrainz ditulis ulang: Liked dan Most played digabung dari semua HP, termasuk data sebelum akun disambungkan.
- Link lagu ikut disimpan di cloud; love dari notifikasi ikut tersinkron; lagu kembar di Most played disatukan.
- Semua HP harus memakai versi ini. Urutan pertama: sinkron HP, lalu tablet, lalu HP lagi.

### 120
- Kode dikembalikan ke versi 118 (lebih stabil). Semua perubahan 119 dibatalkan.

### 119
- Link di jawaban AI dipercaya walau nama artisnya beda; yang judulnya cocok tetap didahulukan.
- Jawaban AI ditunggu paling lama 15 detik.
- Video tidak ketemu: tetap di layar video, audio diputar, tidak di-skip, muncul toast.

### 117
- Mode video: lagu yang tidak dapat video dikeluarkan dari antrean (menggantikan pencarian cadangan di 116).
- Jawaban AI ditunggu diam 5 detik (paling lama 15 detik) supaya link yang belakangan tidak terlewat.

### 116
- Pencarian video AI: link diproses begitu jawabannya muncul, juga saat halaman AI sedang dibuka.
- Lagu tanpa link dipetakan di belakang lewat pencarian YTDown.
- Tombol acak di atas Queue: lagu online cukup mengacak antrean, peta artis hanya untuk lagu offline.

### 89
- Perpindahan video ke audio pakai fade pendek.
- Lirik penuh: tombol Sync selalu ada (otomatis ON untuk unsynced). Ketuk baris untuk menyetel waktunya.

### 88
- Daftar migrasi Liked Songs memakai judul YTDown persis aslinya; migrasi dijalankan ulang sekali.

### 87
- Migrasi sekali jalan: daftar lagu dari screenshot yang ada di HP masuk ke Liked Songs.

### 86
- Volume pemutar audio 80%.
- Layar awal kembali normal (layar kontrol ringan dari versi 80 dihapus).

### 85
- Lagu gagal diputar dicoba lagi otomatis 3 kali, lalu lanjut ke lagu berikutnya.

### 84
- Volume pemutar audio 90%.

### 83
- Aturan isi playlist (kurang dari 5 jadi 20, habis lalu jeda) berlaku untuk lagu lokal dan online, isiannya campuran.

### 82
- Playlist lagu lokal yang isinya kurang dari 5 dilengkapi lagu acak sampai 20.
- Kalau playlist habis, pemutar jeda dulu; 20 lagu baru sudah disiapkan.

### 81
- Kalau antrean kosong (cuma 1 lagu lokal yang diputar), otomatis ditambah 20 lagu acak.

### 80
- Buka aplikasi langsung tampil tombol kontrol; player lengkap, cover, dan peta menyusul.

### 79
- Meminta izin bebas penghemat baterai (sekali), supaya tidak gampang dimatikan di background.

### 78
- Tombol "Lainnya" di peta artis berwarna emas.
- Lagu dengan artis tidak dikenal tidak lagi meminjam cover lagu lain.

### 77
- Semua lagu lokal (pemutar, mini player, notifikasi, Local, Recently played, Most played) memakai judul, artis, dan cover dari database.
- Lagu tanpa cover meminjam cover artisnya. File kembar (SHA sama) ikut mendapat data yang sama setelah refresh.

### 68
- Tab Local: tahan lagu untuk "Putar selanjutnya" atau "Masukkan ke antrean akhir".

### 67
- Perbaikan build gagal (hapus playlist dan PlaylistScreen).
- Menu shuffle kembali: pilihan aktif disorot emas dan tersimpan sebagai patokan. Pindah lagu atau ganti pilihan hanya mengubah jalur. Menggantikan shuffle melebar di 63.

### 66
- README berisi aturan update dan catatan kumulatif.

### 65
- Tombol refresh pindah ke bawah ikon home, hanya tampil di tab Artists.

### 64
- Susunan peta artis menurut skor: lagu didengar lebih dari setengah durasi = 1 poin untuk artisnya.
- Peta disusun ulang hanya saat refresh. Poin ikut backup.

### 63
- Tab Local: baris folder hanya satu dan diam di bawah tab atas.
- Ketuk lagu di peta: antrean 20 lagu terdekat, maksimal 2 per artis.
- Shuffle: melebar ke 60% lalu 100% peta; Next tidak mengubah antrean.
- Simpan playlist dari pencarian, geser urutan (tahan lalu drag), perbaikan hapus playlist. Ikut backup.
