# Köprü

Köprü, kendi API anahtarlarınızla çalışan bir Android yapay zekâ sohbet uygulamasıdır. Baştan ekran okuyucu kullananlar düşünülerek tasarlandı. Arayüzün tamamı Türkçedir.

Geliştiren: Semih Uzunoğlu.

## İndirme

Her derleme bu deponun Sürümler (Releases) sayfasında APK dosyası olarak yayımlanır. En yeni `Kopru-<sürüm>.apk` dosyasını indirip kurun. Android, ilk seferde tarayıcınızın ya da dosya yöneticinizin uygulama yüklemesine izin vermenizi isteyebilir.

Gereksinim: Android 8.0 (API 26) ya da daha yenisi.

## Özellikler

### Sağlayıcılar

- Hazır gelenler: EVREN (adresi hazır gelir; EVREN'in anahtarla bir kez istediği kullanım koşulları onayı uygulamanın içinden okunup verilir), OpenRouter, Claude (Anthropic), Gemini (Google), ChatGPT (OpenAI), DeepSeek, Mistral, Groq, Grok (xAI) ve Cerebras.
- Özel sağlayıcılar: OpenAI sohbet API'si biçiminde çalışan istediğiniz kadar servis.
- Ollama ya da LM Studio gibi ev ağınızdaki sunuculara şifresiz http ile bağlanma. İnternetteki adreslere şifresiz bağlanılmaz.
- Her sağlayıcının kendi adresi ve anahtarı vardır. Anahtarlar, Android Keystore'da tutulan bir anahtarla şifrelenir.
- Servislerden alınan, içinde arama yapılabilen model listeleri. Model adı elle de yazılabilir.
- Yedek model sırası: model yoğunsa, bakiyesi bittiyse ya da sınıra takıldıysa sıradaki model devreye girer ve geçiş söylenir. Ücretsiz olduğu bilinen bir modelden ücretli olabilecek bir modele geçmeden önce sorulur.
- Destekleyen servislerde (Gemini, OpenRouter, Claude) sohbet başına açılıp kapanan web araması.

### Sohbet

- Sade ana ekran: üstte Menü düğmesi ve sohbetin adı, ortada mesajlar, altta model düğmesi, mesaj kutusu, Ekle, Dikte ve Gönder.
- Sağdan açılan menü: yeni sohbet, sohbet seçenekleri, sohbetlerde arama, ayarlar, yardım, hakkında, gizlilik ve sohbet geçmişi. Menü açıkken arkadaki ekran ekran okuyucudan gizlenir; geri hareketi menüyü kapatır ve odak Menü düğmesine döner.
- Yanıtlar Markdown'dan Android'in kendi öğelerine çevrilir: gerçek başlıklar, listeler, alıntılar, işaretleri okunmayan kalın ve eğik yazı, kendi kutusunda duran ve kopyalama ile doğru uzantıyla kaydetme düğmeleri olan kod parçaları, sütun adlarıyla satır satır okunan tablolar.
- Yanıtlar hiçbir zaman kendiliğinden okunmaz. Yazılırken yalnızca hafif bir ses ya da titreşim olur; bitince odak oynamadan "Yanıt tamamlandı" denir.
- Her mesajda tek bir seçenekler düğmesi. Aynı işlemler mesajın her parçasında ekran okuyucunun eylemler menüsünde de bulunur.
- Yanıtı durdurma, yeniden üretme, düzenleyip yeniden gönderme, tek mesajı silme ve herhangi bir mesajdan yeni sohbet açma.
- Sohbet başına model, talimat profili ve web araması. Başta hiç talimat profili yoktur; siz eklemedikçe modele talimat gönderilmez.
- Gelişmiş ayarlar: sıcaklık, en fazla yanıt uzunluğu ve düşünme seviyesi. Bir model bu ayarlardan birini kabul etmezse yanıt ayarsız olarak yeniden istenir.
- Ekran kilitlendiğinde yanıt ön plan hizmetiyle sürer; bitince her sohbet için ayrı bildirim gelir.
- Token sayısı ve servis fiyat yayımlıyorsa yaklaşık ücret.
- Uzun sohbeti özetleyip yeni sohbette sürdürme; sohbetin tamamını Markdown ya da düz metin olarak kaydetme ve paylaşma.

### Dosyalar

- Metin ve kod dosyaları, zip arşivleri (içindeki metin dosyaları tek tek gönderilir; derleme, bağımlılık ve sürüm denetim klasörleri atlanır; aşırı büyük arşivlere karşı sınır vardır), Word, Excel, PowerPoint ve OpenDocument belgeleri, resimler (yönü düzeltilir, küçültülür) ve PDF dosyaları.
- Dosyalar seçili modele sığdıkça eklenir; sığmayanlar seçilip ayrı mesajla gönderilebilir.
- Resim ya da PDF için ayrı bir görsel ve belge modeli seçilebilir. Resimler her mesajda yeniden gönderilmez; resim okuyamayan modellere resim gitmez.
- Paylaşım hedefi: herhangi bir uygulamadan Köprü'ye yazı ve dosya gönderilebilir.

### Sesle yazma

- Mesaj kutusu sıradan, çok satırlı bir yazı alanıdır ve yeniden kurulmaz. Klavyenin sesle yazma özelliği kesilmeden çalışır.
- Dikte düğmesi telefonun ses tanıma hizmetini Türkçe olarak açar ve yazıyı göndermeden kutuya koyar.

### Erişilebilirlik

- Yalnızca Android'in kendi düz düğmeleri, yazıları ve anahtarları kullanılır. Özel çizilmiş kontrol ya da web görünümü yoktur.
- Her düğmenin Türkçe bir adı vardır. Her ekran açıldığında adını söyler.
- Yardım, Hakkında ve Gizlilik politikası başlık, paragraf ve madde olarak ayrı ayrı okunur. Yardım konuları kendi sayfalarında açılır.
- TalkBack, Jieshuo ve Prudence gibi Android'in standart erişilebilirlik altyapısını kullanan ekran okuyucularla çalışacak biçimde hazırlandı.

### Gizlilik

- Sunucu, reklam, kullanım istatistiği ve takip yok.
- Sohbetler telefonda kalır. Android'in Google yedeğine ve telefondan telefona aktarıma veri verilmez. İstekler telefondan doğrudan seçtiğiniz servise gider.
- Tek dosyalık yedekleme ve geri yükleme. Parola belirlerseniz dosyanın tamamı şifrelenir (PBKDF2 ve AES-256-GCM, uygulamada sabit anahtar yok) ve API anahtarlarını da içerir; parolasız yedekte anahtar yoktur. Geri yüklerken birleştirme ya da değiştirme seçilebilir.
- Yalnızca düğmeye basınca yapılan, bu deponun sürümlerine bakan güncelleme denetimi.

## Derleme

Proje Kotlin, AndroidX AppCompat ve Android'in klasik görünümleriyle yazıldı. Bağımlılıklar: AndroidX Core, AppCompat, RecyclerView, DrawerLayout ve OkHttp.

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

Sürüm yalnızca `app/build.gradle` içinde (`versionName` ve `versionCode`) değiştirilir. Uygulama Ayarlar, Hakkında, Yardım ve Gizlilik politikası için bunu çalışırken okur.

## Lisans

MIT. Ayrıntılar için [LICENSE](LICENSE) dosyasına bakın.
