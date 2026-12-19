# Köprü

[English](README.md)

Köprü, kendi API anahtarlarınızla çalışan bir Android yapay zekâ sohbet uygulamasıdır. Baştan ekran okuyucu kullananlar düşünülerek tasarlandı. Arayüzün tamamı Türkçe ve İngilizce kullanılabilir.

Geliştiren: Semih Uzunoğlu.

## İndirme

Her derleme bu deponun Sürümler (Releases) sayfasında APK dosyası olarak yayımlanır. En yeni `Kopru-<sürüm>.apk` dosyasını indirip kurun. Android, ilk seferde tarayıcınızın ya da dosya yöneticinizin uygulama yüklemesine izin vermenizi isteyebilir.

Gereksinim: Android 8.0 (API 26) ya da daha yenisi.

## Özellikler

### Sağlayıcılar

- Hazır gelenler: EVREN, OpenRouter, Claude (Anthropic), Gemini (Google), ChatGPT (OpenAI), DeepSeek, Mistral, Groq, Grok (xAI) ve Cerebras.
- Özel sağlayıcılar: OpenAI sohbet API'si biçiminde çalışan istediğiniz kadar servis, kendi ağınızdaki sunucular dahil.
- Her sağlayıcının kendi adresi ve anahtarı vardır. Anahtarlar, Android Keystore'da tutulan bir anahtarla şifrelenir.
- Model listeleri servislerden alınır ve içinde arama yapılabilir. Model adı elle de yazılabilir.
- Her sağlayıcı için Bağlantıyı dene düğmesi.
- Yedek model sırası: model yoğunsa, bakiyesi bittiyse, sınıra takıldıysa ya da kaldırıldıysa listedeki sıradaki model devreye girer ve geçiş söylenir.
- Destekleyen servislerde (Gemini, OpenRouter, Claude) sohbet başına açılıp kapanan web araması.

### Sohbet

- Yanıtlar Markdown'dan Android'in kendi öğelerine çevrilir: gerçek başlıklar, listeler, alıntılar, işaretleri okunmayan kalın ve eğik yazı, kendi kutusunda duran ve Kopyala ile Dosya olarak kaydet düğmeleri olan kod parçaları (doğru dosya uzantısıyla), sütun adlarıyla satır satır okunan tablolar.
- Yanıt yazılırken ekran okuyucu her kelimeyle bölünmez: metin geldikçe hafif bir ses ya da titreşim olur, biten yanıt odağı oynatmadan bir kez okunur.
- Son yanıtı oku, Kopyala, Paylaş, Durdur, Yeniden üret, Düzenle ve yeniden gönder, yanıtı metin ya da Markdown dosyası olarak kaydetme, sohbetin tamamını kaydetme.
- Düşünen modellerin düşünme metni kapalı gelen ayrı bir bölümde durur.
- Türkçe karakterlere takılmayan arama, yeniden adlandırma, sabitleme ve silme özellikli sohbet listesi. Her sohbet kendi modelini hatırlar.
- Sohbet modelin sınırına yaklaşınca uyarı çıkar; uzun sohbet özetlenip yeni sohbette sürdürülebilir.

### Dosyalar

- Metin ve kod dosyaları, zip arşivleri (telefonda açılır, içindeki metin dosyaları tek tek gönderilir), Word, Excel, PowerPoint ve OpenDocument belgeleri (yazıları çıkarılır), resimler ve PDF dosyaları.
- Sabit boyut sınırı yok: dosyalar seçili modele sığdıkça eklenir; sığmayanlar listelenir, seçilip ayrı bir mesajla gönderilebilir.
- Resim ya da PDF içeren mesajlar için ayrı bir görsel ve belge modeli seçilebilir.
- Paylaşım hedefi: herhangi bir uygulamadan Köprü'ye yazı ve dosya gönderilebilir.

### Sesle yazma

- Mesaj kutusu sıradan, çok satırlı bir metin alanıdır. Siz yazarken ya da yanıt gelirken yeniden kurulmaz, kilitlenmez ve giriş türü değişmez. Bu yüzden klavyenin sesle yazma özelliği (örneğin Gboard'un mikrofonu) kesilmeden çalışır.
- Dikte düğmesi telefonun ses tanıma hizmetini kullanır ve yazıyı göndermeden kutuya koyar.
- Sesli sohbet modu bilerek eklenmedi.

### Erişilebilirlik

- Her düğmenin seçili dilde bir adı vardır. Adsız düğme, özel çizilmiş kontrol ya da web görünümü yoktur.
- Her ekran açıldığında adını söyler. Uzun sayfalar (Yardım, Hakkında, Gizlilik politikası) tek blok hâlinde değil; başlık, paragraf ve madde olarak ayrı ayrı okunur.
- Yardım, açılıp kapanan bölümlerden oluşur; ekran okuyucu bölümün açık mı kapalı mı olduğunu söyler.
- Arayüzdeki her metin dil işaretiyle gelir. Böylece ses motorları Türkçe ve İngilizce için doğru sesi seçer. Yanıtların dili de denetlenir, dil belliyse işaretlenir.
- Yalnızca Android'in standart erişilebilirlik altyapısı kullanılır. Uygulama TalkBack ve aynı altyapıyı kullanan diğer ekran okuyucularla çalışır.

### Dil

- Türkçe ve İngilizce. İlk açılışta sorulur, Ayarlar'dan değiştirilebilir. Değişiklik bütün ekranlara, mesajlara, hata metinlerine ve yardıma hemen uygulanır.
- Android 13 ve sonrasında uygulama dili telefonun kendi ayarlarından da değiştirilebilir.
- Modellere gizli talimat gönderilmez. İsteğe bağlı Talimatlarım kutusu boş gelir.

### Gizlilik

- Sunucu, reklam, kullanım istatistiği ve takip yok.
- Sohbetler telefonda kalır. İstekler telefondan doğrudan seçtiğiniz servise gider.
- Tek dosyalık yedekleme ve geri yükleme. API anahtarları yalnızca parola belirlerseniz yedeğe girer ve o parolayla şifrelenir.

## Derleme

Proje Kotlin, AndroidX ve Android'in klasik görünümleriyle yazıldı.

- Android Gradle Plugin 8.7, Gradle 8.9 (wrapper dahil), Kotlin 1.9
- compileSdk ve targetSdk 35, minSdk 26
- Java 17

Yayın APK'sı için:

```
./gradlew assembleRelease
```

`.github/workflows/build.yml` içindeki GitHub Actions iş akışı, `main` dalına yapılan her gönderimde APK'yı derler ve Sürümler sayfasında yayımlar.

### İmza

Yayın derlemeleri sabit bir anahtarla imzalanır, böylece güncellemeler eski sürümün üstüne kurulur. Anahtar depoda tutulmaz. İş akışı onu şu depo sırlarından okur:

- `KOPRU_KEYSTORE_BASE64`: base64 ile kodlanmış anahtar deposu dosyası
- `KOPRU_STORE_PASSWORD`: anahtar deposunun parolası
- `KOPRU_KEY_ALIAS`: anahtarın adı
- `KOPRU_KEY_PASSWORD`: anahtarın parolası

Bu sırlar yoksa derleme yine başarılı olur ama APK geçici bir anahtarla imzalanır ve adının sonuna `-test` eklenir.

### Sürüm

Sürüm yalnızca `app/build.gradle` içinde (`versionName` ve `versionCode`) değiştirilir. Uygulama Ayarlar ve Hakkında için bunu çalışırken okur.

## Lisans

MIT. Ayrıntılar için [LICENSE](LICENSE) dosyasına bakın.
