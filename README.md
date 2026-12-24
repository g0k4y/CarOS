# RoadOS 1.0-beta — 8227L / TS907

Türkçe, yatay ekrana göre tasarlanmış hafif Android multimedya paneli.
Apple CarPlay / Android Auto'nun resmi alıcı yazılımı veya ekran yansıtma özelliği değildir.

## Cihaz hedefi
- 8227L, MCU TS907.190518(H), 2 GB RAM.
- HMI ailesi: TSKJ.D.Q.F.2.BZ01; mevcut Bluetooth müzik ekranı zaten çalışıyor.
- Fotoğrafta Android 10 gözüküyor. Bu cihaz ailesinde ekranda görünen sürüm ile gerçek Android API seviyesi farklı olabildiğinden minSdk 23 (Android 6.0) seçildi.
- Yatay ekran; farklı çözünürlüklerde ölçeklenen yerel arayüz.
- Native Java / Android SDK; WebView, AndroidX, reklam, ağ izni, sürekli servis veya ek bağımlılık yok.
- Medya oturumu ve saat olay temelli; yalnız görünür medya sayfasında saniyede bir konum güncellenir. Albüm görseli gerekirse 256 px'e küçültülür. RAM tüketimi/başlatma süresi gerçek cihazda henüz ölçülmedi.

## Bu sürüm ne yapar?

| Özellik | Durum |
|---|---|
| iPhone ve Android Bluetooth ses | Cihazın orijinal A2DP alıcısına bağlı; RoadOS ses akışını kendisi taşımaz. |
| Telefon eşleştirme | Orijinal Bluetooth ekranını veya Android Bluetooth ayarlarını açar. |
| Şarkı, sanatçı ve albüm | Standart Bluetooth MediaBrowser veya erişilebilir MediaSession varsa RoadOS'ta gösterilir. |
| Kapak, süre ve oynatma konumu | Kaynak sağlarsa gösterilir. |
| Önceki/sonraki/oynat/duraklat | Erişilebilir medya oturumuna gönderilir; MCU kabul ederse işler. |
| Deneysel medya tuşları | İsteğe bağlı Android sistem tuşu; farklı aktif oynatıcıya gidebilir. |
| Orijinal Bluetooth uygulaması | Açılabilir uygulamayı otomatik bulmaya çalışır; bulunmazsa elle seçilir. |
| Uygulamalar | Cihaza kurulu açılabilir uygulamalar; telefon uygulamalarını yansıtmaz. |
| Navigasyon | Cihazda geo: adreslerini açabilen mevcut uygulama varsa açar. |
| Gece parlaklığı | Yalnız RoadOS penceresinin parlaklığı azaltılır. |
| Uyumluluk raporu | SDK, cihaz modeli, BT/medya oturumu durumu ve ilgili paketler; yalnız kullanıcı kopyalarsa paylaşılabilir. |
| Gerçek CarPlay/Android Auto, Siri, çağrı rehberi, telefon ekranı | Dahil değil. |

## APK üretme (GitHub, bilgisayara Android Studio kurmadan)

ZIP'i açınca **app**, **.github**, **settings.gradle**, **build.gradle**, **gradle.properties** ve **README.md** aynı seviyede bulunur. Bunların tamamını GitHub depo köküne yükle; ZIP'in kendisini yüklemek yeterli değil.

1. GitHub'da yeni bir depo aç (özel/Private olabilir).
2. Arşivi çıkar. Çıkarılan klasörün içindeki TÜM dosyaları ve klasörleri deponun köküne yükle. Özellikle **.github/workflows/android.yml** dosyasının varlığını kontrol et. Web arayüzü gizli klasörü atlıyorsa GitHub Desktop ile tüm dosyaları commit et veya GitHub'da bu yolu elle oluşturup ZIP'teki YAML içeriğini yapıştır.
3. Commit sonrası GitHub'da **Actions → RoadOS APK → Run workflow**. Varsayılan dal main veya master ise push da iş akışını başlatır.
4. Başarılı çalışmayı aç. **Artifacts → RoadOS-APK** dosyasını indir.
5. Artifact ZIP'ini çıkarınca **RoadOS-1.0-beta.apk** bulunur.
6. Araç park halindeyken APK'yı multimedya cihazına kopyalayıp aç. Android yükleyicisinin yönergelerini izle. Cihazın mevcut firmware'ini silme, güncelleme veya root etme.

Not: GitHub, CI ortamında Android SDK 35, Java 17 ve Gradle 8.9 ile debug APK oluşturur ve APK imzasını kontrol eder. Depoyu GitHub'da çalıştırma/gerçek cihaz testi bu teslimatta yapılmadı. Her CI makinesi farklı debug imza anahtarı oluşturabileceğinden farklı derlemeler doğrudan güncelleme olmayabilir. Güncellemeyi kuramıyorsan eski beta sürümünü kaldırıp yenisini kurman gerekir (RoadOS ayarları sıfırlanır). Bu diğer uygulamaları etkilemez.

## İlk test — mutlaka park halindeyken

1. Orijinal Bluetooth uygulamasında telefonunu eşleştir. Telefonundan normal şekilde müzik başlat; aracın hoparlörlerinden ses geldiğini doğrula.
2. RoadOS'u aç. **Bağlantı → Medya erişimi izni** üzerinden RoadOS medya erişimini etkinleştir ve geri dön. Bu izin Android'deki medya oturumlarını görmemizi sağlar; uygulama diğer bildirimleri saklamaz.
3. **Yenile / yeniden bağlan** düğmesini kullan ve **Medya** sayfasını kontrol et.
4. Şarkı adı geliyorsa önceki/sonraki ve oynat/duraklatı tek tek doğrula.
5. Şarkı adı gelmiyorsa **Bağlantı → Medya kaynağını seç** seçeneğinde Bluetooth'a ait bir oturum varsa onu seç. Yoksa **Bluetooth uygulamasını seç** ile gerçek orijinal ekranını tanıt.
6. **Ayarlar → Uyumluluk raporunu kopyala** ile raporu aç. Gerekirse yalnız rapor metnini paylaş. Bu rapor şarkı adlarını, telefon kişilerini, MAC adresini veya seri numarasını içermez.
7. Aynı adımları diğer telefon işletim sistemiyle tekrarla. Kullanmadığın telefonun BT bağlantısını kapatıp sadece test edeceğin telefonu bağlı tut.

## 8227L'deki özel Bluetooth kısıtı
Bluetooth sesinin ve parça bilgilerinin üretici uygulamasında görünmesi, üçüncü taraf APK'ların bunları okuyabileceğini kanıtlamaz. TS907 firmware'i Bluetooth donanımını MCU üzerinden özel bir protokolle kullanıyorsa standart Android medyası açık olmayabilir. Bu durumda RoadOS boş şarkı alanını gerçek verilerle dolduramaz ve medya düğmeleri varsayılan olarak pasiftir; kendi Bluetooth ekranına geçiş çalışırsa sesi ve kontrolleri oradan kullanırsın.

Böyle bir sonuçta ilerlemek için **uyumluluk raporu**, orijinal Bluetooth uygulamasının adı/paket adı ve gerekirse üreticinin dökümante edilmiş medya erişim API'si gerekir. Uygulama bilinmeyen komutları MCU'ya göndermez; sistem uygulamalarını değiştirmez. Firmware/MCU güncellemesi dahil değildir.

Gerçek Apple CarPlay ve Android Auto için uyumlu alıcı donanım/yazılım ve kablosuz kullanımda Wi-Fi desteği gerekir. Bluetooth A2DP/AVRCP, telefon ekranını veya Spotify'ın telefon arayüzünü taşımak için yeterli değildir.

## Teknik kaynaklar
- Apple: https://support.apple.com/guide/iphone/connect-to-carplay-iph6860e6b53/ios
- Google: https://support.google.com/androidauto/answer/6348029
- Android MediaSession: https://developer.android.com/reference/android/media/session/MediaSessionManager
- Android araç Bluetooth profilleri: https://source.android.com/docs/automotive/ivi_connectivity

## Derleme ve doğrulama
Bu teslimatta Java kaynak sözdizimi, XML, YAML ve ZIP yapısı yerel olarak kontrol edilir. Android SDK ve Gradle bu çalışma ortamında mevcut olmadığı için çalışır APK veya cihaz üzerinde doğrulanmış sürüm olarak değerlendirilmemelidir. Yukarıdaki GitHub iş akışı gerçek Android derlemesi ve imza kontrolünü yapar.
