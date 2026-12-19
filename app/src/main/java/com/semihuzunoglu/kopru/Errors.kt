package com.semihuzunoglu.kopru

/** Turns provider errors into plain Turkish sentences. */
object Errors {
    const val NO_MODEL = "Kullanılabilecek bir model yok. Menüden Ayarlar'a, oradan Sağlayıcılar'a girip bir sağlayıcıya API anahtarı girin ve bir model seçin."

    fun message(e: ApiException, noModel: Boolean = false): String {
        if (noModel) return NO_MODEL
        return when (e.kind) {
            ErrKind.NO_INTERNET -> "İnternete bağlanılamadı. Bağlantınızı kontrol edip yeniden deneyin."
            ErrKind.NO_ADDRESS -> "Sağlayıcının adresi boş ya da hatalı. Sağlayıcı ayarlarından adresi kontrol edin."
            ErrKind.INSECURE -> "Bu adres şifresiz http kullanıyor. Şifresiz bağlantıya yalnızca ev ya da iş ağınızdaki adreslerde izin verilir. İnternetteki servisler için https kullanın."
            ErrKind.KEY -> "API anahtarı kabul edilmedi. Anahtarın doğru yazıldığını ve hâlâ geçerli olduğunu kontrol edin."
            ErrKind.BALANCE -> "Bu hesabın bakiyesi ya da kullanım hakkı bitmiş. Sağlayıcının sitesinden hesabınızı kontrol edin."
            ErrKind.NOT_FOUND -> "Model bulunamadı. Adı değişmiş ya da kaldırılmış olabilir. Başka bir model seçin."
            ErrKind.LIMIT -> "Kullanım sınırına ulaşıldı. Biraz bekleyip yeniden deneyin ya da başka bir model seçin."
            ErrKind.BUSY -> "Sağlayıcı şu anda yoğun ya da geçici bir sorun yaşıyor. Biraz sonra yeniden deneyin."
            ErrKind.TOO_LONG -> "Sohbet ya da gönderilen dosyalar bu model için çok uzun. Sohbeti özetleyip yeni sohbette devam edebilir ya da daha büyük kapasiteli bir model seçebilirsiniz."
            ErrKind.IMAGE -> "Bu model resim ya da belge okuyamıyor. Ayarlar'dan ayrı bir görsel ve belge modeli seçebilirsiniz."
            ErrKind.BAD_REQUEST -> "Sağlayıcı isteği kabul etmedi. Başka bir model deneyin. Sorun sürerse teknik ayrıntıya bakabilirsiniz."
            ErrKind.PARAM -> "Model, Gelişmiş ayarlardaki bir değeri kabul etmedi. Ayarlar'daki Gelişmiş ayarları varsayılana döndürüp yeniden deneyin."
            ErrKind.TIMEOUT -> "Sağlayıcı zamanında yanıt vermedi. Yeniden deneyin."
            ErrKind.BLOCKED -> "Sağlayıcı bu isteği engelledi. İçerik kuralları ya da bölge kısıtlaması nedeniyle olabilir."
            ErrKind.TERMS -> "EVREN, kullanım koşullarını bu API anahtarıyla bir kez onaylamanızı istiyor. Sitede verdiğiniz onay bunun yerine geçmiyor. Kullanım koşullarını aç düğmesiyle koşulları okuyup kabul edin; Köprü ardından yeniden dener."
            ErrKind.CANCELED -> "Yanıt durduruldu."
            ErrKind.UNKNOWN -> "Beklenmedik bir hata oluştu. Yeniden deneyin."
        }
    }

    /** A few words, used when another model takes over. */
    fun short(k: ErrKind): String = when (k) {
        ErrKind.KEY -> "Anahtar kabul edilmedi"
        ErrKind.BALANCE -> "Bakiye bitti"
        ErrKind.NOT_FOUND -> "Model bulunamadı"
        ErrKind.LIMIT -> "Kullanım sınırı doldu"
        ErrKind.TIMEOUT -> "Yanıt gecikti"
        ErrKind.IMAGE -> "Model resim okuyamıyor"
        ErrKind.TERMS -> "Kullanım şartları onaylanmamış"
        else -> "Model yanıt vermedi"
    }

    fun describe(e: ApiException): String {
        val code = if (e.code > 0) "HTTP ${e.code}" else ""
        return listOf(code, e.raw.take(1500)).filter { it.isNotBlank() }.joinToString("\n")
    }
}
