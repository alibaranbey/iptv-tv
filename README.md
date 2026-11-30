# IPTV TV — Android TV için kişisel IPTV oynatıcı

IPTV Smarters Pro tarzında, kumandayla kullanılmak üzere tasarlanmış bir Android TV uygulaması.

## Özellikler
- **Hesaplar:** Birden çok profil. Xtream Codes API (sunucu + kullanıcı adı + şifre) veya M3U adresi.
  `get.php?username=…&password=…` içeren M3U adresleri otomatik olarak Xtream hesabına çevrilir.
- **Canlı TV:** Kategoriler, arama, favoriler, kanal logoları, sağ panelde EPG (şimdi / sonra + ilerleme çubuğu).
- **Filmler ve Diziler:** Kategorilere göre afiş ızgarası, arama, favoriler, detay sayfası (özet, tür, oyuncular),
  sezon/bölüm listesi.
- **Oynatıcı (Media3 ExoPlayer):** TS ve HLS desteği, canlıda yukarı/aşağı veya CH+/CH− ile kanal değiştirme,
  film/bölümde kaldığın yerden devam, bölüm bitince sonrakine geçme, ses ve altyazı dili seçimi,
  canlı yayın kopunca otomatik yeniden bağlanma.
- **Ayarlar:** Canlı yayın formatı (.ts / .m3u8), listeleri yenileme, hesap değiştirme.

## Kumanda
| Tuş | İşlev |
|---|---|
| OK | Aç / oynat |
| OK'u basılı tut | Favorilere ekle / çıkar |
| Geri | Önceki ekran |
| Oynatıcıda yukarı/aşağı, CH+/CH− | Canlı yayında kanal değiştir |
| Oynatıcıda OK | Kontrolleri göster (ses/altyazı ayar simgesinde) |

## Derleme (Android Studio)
1. Android Studio ile `IptvTv` klasörünü açın (**File > Open**).
2. Gradle senkronizasyonu bitene kadar bekleyin. Gradle JDK olarak 17 veya 21 seçili olmalı
   (**Settings > Build, Execution, Deployment > Build Tools > Gradle > Gradle JDK**).
3. **Build > Build App Bundle(s) / APK(s) > Build APK(s)**.
4. APK: `app/build/outputs/apk/debug/app-debug.apk`

Komut satırından: `./gradlew assembleDebug` (Windows'ta `gradlew.bat assembleDebug`).

## TV'ye kurulum
- **ADB ile:** TV'de Geliştirici seçenekleri > USB/Ağ hata ayıklama açın, sonra
  `adb connect TV_IP_ADRESI` ve `adb install -r app-debug.apk`.
- **USB bellek ile:** APK'yı belleğe kopyalayın, TV'de bir dosya yöneticisiyle açın
  (bilinmeyen kaynaklardan yüklemeye izin vermeniz gerekir).
- **Downloader uygulaması ile:** APK'yı bir bağlantıya yükleyip TV'deki Downloader ile indirin.

## Güncellemeler (GitHub)
- `main` dalına yapılan her push'ta `.github/workflows/release.yml` APK'yı derler, imzalar ve
  **Releases** bölümünde yeni bir sürüm olarak yayınlar (`IptvTV.apk` + `version.json`).
- Uygulama açılışta `releases/latest/download/version.json` dosyasına bakar. Yeni sürüm varsa ana
  sayfada **Güncelle** düğmesi çıkar; indirip Android yükleyicisini açar (son adımda "Yükle" onayı gerekir).
- İmza anahtarı depoda **değildir**; `KEYSTORE_B64` adlı Actions secret'ında durur. Anahtarın yedeğini
  saklayın: kaybolursa güncellemeler eski sürümün üzerine kurulamaz.

## Notlar
- Uygulama yalnızca oynatıcıdır; içerik ve abonelik sağlamaz. Kendi IPTV sağlayıcınızın bilgileriyle kullanın.
- M3U hesaplarında EPG ve film detayları yoktur (bunlar Xtream API'den gelir).
- Bazı filmlerde ses yoksa, TV'nin o ses formatını (ör. DTS) desteklemiyor olması muhtemeldir.
