# Değişiklikler

## 2.1

- EVREN'in kullanım koşulları onayı uygulamaya eklendi. EVREN, sitede verilen onaydan ayrı olarak koşulların anahtarla bir kez onaylanmasını istiyor; bu yapılana kadar her isteği reddediyor. Artık bu durumda Kullanım koşulları sayfası kendiliğinden açılıyor: koşulların tam metni satır satır okunuyor, sonda Kabul et ve Vazgeç düğmeleri var. Kabul edince onay gönderiliyor ve bağlantı, model listesi ya da yanıt kendiliğinden yeniden isteniyor. Vazgeç denirse hiçbir şey gönderilmiyor.
- Sağlayıcı sayfasına, model listesine ve hata veren yanıtın altına Kullanım koşullarını aç düğmesi eklendi.
- Kullanım koşulları onaylanmadığında artık yedek modele geçilmiyor; önce onay isteniyor.
- Yardım'a EVREN anahtarının nasıl alındığı ve koşul onayının nasıl verildiği eklendi.

## 2.0

Köprü sıfırdan, daha sade bir temel üzerine yeniden kuruldu.

### Temel

- Ekranlar Android'in kendi düz düğmeleri, yazıları ve anahtarlarıyla yapıldı. Material tasarım kütüphanesi ve Android'in uygulamaya özel dil altyapısı tamamen çıkarıldı. Tema sade AppCompat teması.
- Uygulama yalnızca Türkçe. İngilizce metinler, dil seçme ekranı, dil ayarı ve dil işaretleme kodu kaldırıldı.
- Yardım, Hakkında ve Gizlilik sayfaları tek parça kuruluyor; her başlık, paragraf ve madde ayrı okunuyor. Yardım konuları kendi sayfalarında açılıyor.
- Uygulama küçültülerek derleniyor.

### Ana ekran ve menü

- Ana ekran sadeleşti: üstte Menü düğmesi ve sohbetin adı, ortada mesajlar, altta model düğmesi, mesaj kutusu, Ekle, Dikte ve Gönder.
- Menü ekranın sağından açılıyor. Sohbet seçenekleri, web araması, sohbetlerde arama, ayarlar ve sohbet geçmişi burada. Talimat profilleri ve yedekleme yalnızca Ayarlar'da.
- Yanıt başlıkları artık yalnızca "Yanıt" diyor. Model adı, token sayısı ve ücret yanıtın seçeneklerindeki Yanıt bilgisi'nde.
- Sohbet listesinde zaman kısa söyleniyor (bugün, dün ya da gün ve ay) ve sabitlenen sohbetlerde "sabitli" yazıyor.

### Düzeltmeler

- Ayrı görsel modeli seçiliyken resim gönderip yazıyla devam edince eski resmin metin modeline gitmesi ve sohbetin bozulması düzeltildi.
- Resim ve PDF'ler artık her mesajda yeniden gönderilmiyor.
- Yedekten dönen, resim ya da PDF içeren sohbetlerde her mesajın hata vermesi düzeltildi. Telefonda olmayan ekler "bu telefonda yok" diye gösteriliyor.
- Gelişmiş ayarları kabul etmeyen modeller artık hata vermiyor; yanıt ayarsız olarak yeniden isteniyor.
- Gemini'de yanlış anahtar artık "anahtar kabul edilmedi" olarak bildiriliyor.
- Ücretsiz ve ücretli etiketleri düzeltildi. Yalnızca ücretsiz olduğu bilinen modellere ücretsiz deniyor; ücretli olabilecek modele geçmeden önce soruluyor.
- Yedeği birleştirerek geri yüklemek artık telefondaki ayarların, sağlayıcıların ve sohbetlerin üstüne yazmıyor.
- Yedek model sırası ve talimat profilleri sayfalarında düğmeye basınca okuma odağının kaybolması düzeltildi.
- Sohbet ekranındaki ekran okuyucu eylemleri artık her satırda yeniden kurulmuyor.
- Yanıt yazılırken metnin saniyede birkaç kez baştan yazılması ve yıldız işaretlerinin okunması düzeltildi.
- Kaydedilemeyen sohbet artık sessizce kaybolmuyor; kaydetme hep aynı sırayla yapılıyor, sorun olursa söyleniyor.
- Menüde arama yaparken nadiren yaşanan çökme düzeltildi.
- Başka bir uygulamadan paylaşınca Köprü'nün o uygulamanın içinde açılması düzeltildi.
- Bildirime dokununca ve paylaşınca da açılış ekranı gösteriliyor.
- Bildirim izni artık mesaj gönderirken değil, uygulama ilk açıldığında soruluyor.
- İki sohbetin bitiş bildirimleri artık birbirinin üstüne yazılmıyor.
- "C#" gibi diyezle biten başlıklar ve "100. yıl" gibi satırlar artık doğru gösteriliyor.
- Yan çekilmiş fotoğraflar doğru yöne çevriliyor. 32 MB'den büyük PDF'ler eklenmiyor.
- Kod düğmeleri "Python kodunu kopyala" gibi okunuyor.
- Android'in Google yedeği artık sohbetleri ve ayarları almıyor. Gizlilik politikası buna göre güncellendi.
- Güncelleme penceresi, imzası farklı bir sürüme geçerken ne yapılacağını doğru anlatıyor.

## 1.2

- Sohbet geçmişi için gezinme menüsü, yanıtların kendiliğinden okunmaması, hız iyileştirmeleri ve EVREN için hazır adres.

## 1.1

- Mesaj seçenekleri, talimat profilleri, kullanım ve ücret bilgisi, arka planda yanıt, gelişmiş ayarlar, parolalı yedek ve güncelleme denetimi.

## 1.0

- İlk sürüm.
