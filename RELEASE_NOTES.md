## DuelSira v1.5.0

**Güncelleme:** Yalnızca jar'ı değiştirin, `plugins/DuelSira` klasörüne dokunmayın. Arenalar, setler, NPC'ler, kitler ve ayarlar kalır.

- **Her set ayrı bir sıra:** Oyuncu en çok parçasını giydiği setin sırasına girer (Odin sırası, Yeti sırası...). Aynı sıradaki ilk kişiyle eşleşir, parça sayısına bakılmaz. Yazılar hangi sırada olduğunuzu ve o sırada kaç kişi olduğunu gösterir.
- **NPC blok gibi katı:** İçine girilemez, üstüne çıkılamaz. Yerine görünmez bariyer konur, NPC kaldırılınca silinir. Eski NPC'ler de kendiliğinden katı olur. NPC koyan yetkili önüne alınır.
- **Eşleşmeme nedeni yazılıyor:** Sıradaki tek kişi daha önce reddedilen kişiyse ikisine de söylenir. Süresinde yanıt vermemek artık red sayılmaz, aynı iki kişi yeniden eşleşebilir.
- Uzaktan kaldırılan NPC'nin mobu dünyada kalıyordu. Bozuk `npcs.yml` üzerine yazılıp NPC'leri siliyordu, artık kopyası saklanıyor.

## DuelSira v1.4.0

**Güncelleme:** Yalnızca jar'ı değiştirin, `plugins/DuelSira` klasörüne dokunmayın. Arenalar, NPC'ler, kitler, geçmiş ve ayarlar kalır; yeni ayarlar `config.yml`'e eklenir.

### Duel sırası setleri
- `/duelsira set` menüsünden set eklenir, düzenlenir, silinir. Zırha tıklayarak ya da giyileni ekleyerek.
- Sıraya üstünde set giyili olanlar girer. En çok parçası giyili olan set oyuncunun setidir (2 Odin + 1 Yeti = Odin).
- Aynı sete sahip oyuncular eşleşir, parça sayısı en yakın olan önce seçilir.
- Sıradayken set değişirse yeni sete göre aranır. Eşleştikten sonra setini değiştiren çıkarılır.
- Hiç set eklenmemişse sıra eskisi gibi çalışır.
- `/duelsira set kontrol [oyuncu]` algılanan seti gösterir.

### Yasaklı eşyalar
- Envanterinde shulker kutusu olan sıraya giremez, sıradayken alırsa çıkarılır. Liste `queue.forbidden-items` ayarından değişir.
- Envanter yalnızca sırada ve eşleşme sorusu açıkken, içine eşya girince kontrol edilir. Duel başlayınca ya da sıradan çıkınca kontrol yoktur.

## DuelSira v1.3.0

### RoseAC hile kontrolü bağlantısı
- Duelde kontrole çekilen oyuncunun dueli kazanansız biter, rakibi HubThat'te ayarlı spawn'a gönderilir.
- Duel sırasındaki oyuncu kontrole çekilince sıradan çıkarılır, eşleştiği rakip sıranın başına döner.
- Kontrol sürerken duel atılamaz, sıraya girilemez. Kontrol iptal edilince oyuncu arenaya değil spawn'a döner.
- RoseAC'de değişiklik gerekmez; RoseAC ya da HubThat yoksa plugin eskisi gibi çalışır.

### Arena yedek sistemi yenilendi
- 16x16x16 bölüm yerine **yalnızca değişen bloklar** yazılır.
- Bütün iş tick başına süre sınırıyla (`arena-reset.max-ms-per-tick`, 3 ms) yayılır. Eskiden bir arenanın bütün görüntüsü ve yazımı tek tick'e biniyordu.
- WorldEdit panosu bellekte tutulmaz, blok başına 2 baytlık şablon tutulur.
- Yedek önce geçici dosyaya yazılır; yazarken çökme yedeği bozmaz. Sıfırlama hata verirse tekrar denenir, arena kirli işaretli kalır.
- Çakışan ve aşırı büyük arenalar reddedilir. `smart`, `full-threshold` ve `max-operations-per-tick` ayarları kalktı.

### Düzeltilen hatalar
- RoseAC'nin iptal ettiği hileli vuruşlar duelde yeniden açılıyordu.
- Kitli duelde imleçte ya da üretim gözünde tutulan, yere atılan veya ender sandığına konan kit eşyası dışarı çıkarılabiliyordu.
- Eşyaların düştüğü duelde imleçte tutulan eşya, oyundan çıkınca kaybedilmiyordu; ender sandığına eşya saklanabiliyordu.
- Kitli duelden hemen sonra sunucu çökerse envanter kaybolabiliyordu. Okunamayan envanter yedeği siliniyordu, artık saklanıyor.
- Duelde sunucu çökerse süresiz Kuvvet I oyuncuda kalıyordu.
- Arena sıfırlanamasa da temiz sayılıyordu. Kırılıp aynı yere konan sandığın içeriği geri gelmiyordu.
- Sıfırlama arenadaki hologramları siliyordu; duelde çerçeve, tablo ve zırh standı kalıcı olarak bozulabiliyordu.
- Arenadan dışarı su/lav akabiliyor, patlama arenanın dışını kırabiliyordu.
- `max-concurrent-duels` duel sırasında uygulanmıyordu.
- Pvp kapalı bölgedeki arenada her vuruşta WorldGuard'ın "PvP yapamazsın" yazısı çıkıyordu.
- Arena yapan yetkili arenada çıkıp girince lobiye atılıyordu.
- Duel geçmişi her sayfada yüzlerce oyuncu dosyası okuyabiliyordu. Sıra NPC'si yavru ya da binicili çıkabiliyordu.

## DuelSira v1.2.0

- **Kuvvet I seçeneği:** `/duel <oyuncu>` menüsünde Kuvvet I aç/kapat düğmesi var. Açıksa duel boyunca iki oyuncuya da Kuvvet I verilir; süt, totem veya `/effect clear` silerse otomatik geri gelir. Duel bitince kaldırılır.
- **Duel sırası:** Tüm sıra duelloları varsayılan olarak Kuvvet I ile atılır. Bunu sadece admin `/duelsira kuvvet <aç|kapat>` ile değiştirebilir (`queue.strength`).
- **Kaldırıldı:** Duel menüsündeki "eşyalar düşer/korunur" düğmesi. Kendi envanteriyle duelda bu artık `settings.items-drop` ayarından gelir; kitli duelde eşyalar her zaman korunur.
- **Kaldırıldı:** Duel kuralları sistemi (merdiven, slab, buton, ağ, elytra), kurallar menüsü ve `defaults` config bölümü.
- **Kaldırıldı:** Sıra eşleşmesindeki [ENVANTERİ GÖR] butonu ve `/duelsira envanter` komutu. Sohbette artık sadece [EVET] [HAYIR] var.
- Duel geçmişinde Kuvvet I bilgisi gösteriliyor.
- Yeni config ayarları: `settings.items-drop`, `settings.strength-default`, `queue.strength`.

## DuelSira v1.1.0: Akıllı arena sıfırlama

- **Değişiklik yoksa schem yapıştırılmaz.** Duel sonunda arena snapshot ile schem'e karşı arka planda karşılaştırılır. Hiçbir blok değişmediyse sunucu hiç yorulmaz.
- **Bölüm bazlı yapıştırma.** Sadece değişen 16×16×16 bölümler geri yüklenir. Değişiklik oranı `full-threshold` değerini geçerse tek seferde tam yapıştırma yapılır.
- **NBT takibi.** Sandık, tabela, fırın, huni, dağıtıcı ve iksir standı değişiklikleri olaylarla işaretlenir ve geri yüklenir.
- **Tekrar kontrol.** Sıfırlama sırasında akan sıvı, düşen kum veya patlama olursa arena tekrar kontrol edilir.
- **Lag koruması.** Kontrol ve yapıştırma işlemleri tick başına sınırlıdır (`max-operations-per-tick`).
- **Güvenlik.** Her N sıfırlamada bir tam yapıştırma yapılır (`full-reset-every`). Yeni `/duel arena <isim> sifirla` komutu.
- **Diğer optimizasyonlar.** Konumdan arena bulma artık chunk indeksiyle O(1). Komut izin listesi önbellekte tutuluyor. Schem karşılaştırma tablosu blok başına 2 bayt.
- Yeni config bölümü: `arena-reset` (smart, full-threshold, full-reset-every, max-operations-per-tick).

## DuelSira v1.0.1

- Duel sırasına **sadece NPC'ye sağ tıklayarak** girilir; komutla girme yolu yoktur (testle doğrulandı).
- `/duelsira kaldır <npc>`: tab'da eklenmiş tüm duel sırası NPC'leri listelenir (`kaldir` yazımı da çalışır). NPC verilmezse en yakın NPC kaldırılır.
- Tab tamamlamada Türkçe yazımlar: `hayır`, `ayrıl`, `kaldır`.

## DuelSira v1.0.0

Paper/Spigot **1.20.1+** · Java 17 · Gereken pluginler: WorldEdit 7.2.15+ (veya FAWE) ve WorldGuard 7.0.9+

### Yeni
- **Duel Sırası:** `/duelsira ekle <mob>` komutuyla hareketsiz bir NPC konur. NPC'ye sağ tıklayan oyuncu sıraya girer. Sırada kalmak için WorldGuard `pvp deny` bölgesinde olmak gerekir.
- Eşleşen oyunculara sohbette **[EVET] [HAYIR] [ENVANTERİ GÖR]** butonları gelir. İki taraf da kabul ederse rastgele boş bir arenada kuralsız duel başlar.
- Reddeden oyuncu sıradan çıkar, karşı taraf sıranın başına alınır. Reddeden, aynı kişiyle ancak araya başka bir eşleşme girdikten sonra tekrar eşleşebilir.
- 15 saniye içinde yanıt vermeyen taraf sıradan çıkar.
- **Arena schem:** Arena oluşturulurken `.schem` olarak kaydedilir ve her duel sonunda bu ilk haline döner. Sunucu çökerse arena açılışta onarılır.
- Arenaların hepsi doluysa veya hiç arena yoksa oyuncular uyarılır.

### Kaldırılan
- Duel sandığı.

### Düzeltilen hatalar (eski Duel 2.0.0)
- Detay menüsünde 1. oyuncunun kafasına tıklamak çalışmıyordu (slot 11 / 10 uyuşmazlığı).
- Kitli duelde hareket edince `NullPointerException` oluşuyordu (kural ayarı yoktu).
- Geçmişte kaybedenin envanteri boş kaydediliyordu.
- Sınır kontrolü iki kez çalışıyordu, sandık güncellemesi üç listener'da tekrar ediyordu.
- `request-timeout` ve diğer config ayarları, mesajlar kullanılmıyordu. Hepsi artık config'den okunuyor.
- Menüler başlık yerine InventoryHolder ile tanınıyor (sahte başlıkla açılamaz). Shift, sayı tuşu, çift tık ve sürükleme ile eşya alınamıyor.
- Ölen oyuncuya `hub` komutu ölüyken çalıştırılıyordu. Artık respawn'dan sonra çalışıyor.
- Kitli duelde oyundan çıkan veya sunucu çökünce envanterini kaybeden oyuncu sorunu giderildi. Envanter yedeği diske yazılıyor ve girişte geri yükleniyor.
- Duel sırasında `/fly`, ender pearl ya da chorus fruit ile arenadan kaçılabiliyordu. Arena dışına blok konulabiliyordu.
- Duel dışındaki oyuncuların duele müdahalesi (vurma) engellendi.
- Geri sayımda oyuncular hareket edemez ve hasar almaz.

### Optimizasyon
- Tüm veritabanı işlemleri tek bir arka plan thread'inde çalışır, ana thread hiç beklemez.
- SQLite sunucu jar'ında zaten olduğu için shade edilmedi (jar ~130 KB).
- Hareket dinleyicileri önce O(1) filtre uygular. WorldGuard sorgusu yalnızca sıradaki oyuncu blok değiştirdiğinde yapılır.
- Elytra kontrolü her harekette değil, `EntityToggleGlideEvent` ile yapılır.
- Arena şematikleri bellekte önbelleklenir ve komşu blok güncellemeleri kapalı yapıştırılır.

### Test
GitHub Actions her push'ta gerçek bir Paper 1.20.1 + WorldEdit 7.2.15 + WorldGuard 7.0.9 sunucusu açar ve üç botla uçtan uca testleri çalıştırır (`test/e2e.js`). Testler sıra, eşleşme, red, red engeli, zaman aşımı, envanter görüntüleme, PvP bölgesi, normal duel, kitli duel, arena sıfırlama ve NPC korumasını kapsar.
