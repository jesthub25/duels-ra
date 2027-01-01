# DuelSira

Jestron'un Duel plugininin yeni sürümü. Duel sandığı kaldırıldı, yerine **Duel Sırası** eklendi.
Paper/Spigot **1.20.1+** · Java 17 · Gereken pluginler: **WorldEdit** (veya FAWE), **WorldGuard**. İsteğe bağlı: **RoseAC**, **HubThat**.

## Özellikler

### Duel Sırası (yeni)
- `/duelsira ekle <mob>` (alias `/duelsıra`): tab'da Minecraft'taki tüm moblar listelenir. Mob, durduğun bloğun **tam ortasına** konur ve **baktığın yöne** döner. AI'si kapalıdır, sağa sola dönmez, hasar almaz, yanmaz, dönüşmez. Ticaret, binme ve kayış kullanılamaz. Biri silerse otomatik geri gelir. Blok gibi katıdır: yerine görünmez bariyer konur, içine girilemez, üstüne çıkılamaz; bariyere tıklamak da sıraya alır. NPC'yi `/duelsira kaldır` ile kaldırınca bariyer silinir (`npc.solid: false` ile kapatılır).
- Sıraya **sadece NPC'ye sağ tıklayarak** girilir (komutla girilemez). Tekrar sağ tık atarsan sıradan çıkarsın.
- Sırada kalmak için WorldGuard **pvp=deny** olan bir bölgede olmalısın. PvP açık bölgeye girersen sıradan atılırsın.
- Eşleşince oyuncular hemen ışınlanmaz. Sohbette şu soru çıkar: *"X oyuncusuyla eşleştin! Kabul ediyor musun?"* **[EVET] [HAYIR]**
  - İki taraf da **EVET** derse rastgele boş bir arenada duel başlar.
  - Sıradaki tüm duellolar **Kuvvet I** ile atılır. Bunu sadece admin `/duelsira kuvvet <aç|kapat>` ile değiştirebilir.
  - **HAYIR** diyen sıradan çıkar. Karşı taraf sıranın başına geri alınır ve yeni rakip bekler.
  - Reddeden oyuncu, reddettiği kişiyle **en az bir kez başka biriyle eşleşmeden** tekrar eşleşmez.
  - **15 saniye** içinde yanıt vermeyen taraf veya taraflar sıradan çıkarılır. Yanıt veren taraf sırada kalır.
- Arenaların hepsi doluysa uyarı verir: *"Tüm arenalar dolu, boş arena bekleniyor"*. Hiç arena yoksa uyarır: *"Boş arena yok"*.

### Duel sırası setleri
- `/duelsira set` menüsünden set eklenir: **Yeni set ekle** → adını sohbete yaz → envanterindeki zırha tıkla ya da **Üstümdekileri ekle**. Eşya sende kalır, sete kopyası yazılır. Setler `setler.yml`'de durur.
- **Her set ayrı bir sıradır:** Odin setini eklersen Odin sırası, Yeti'yi eklersen Yeti sırası olur.
- Oyuncu, **en çok parçası giyili** olan setin sırasına kendiliğinden girer: yalnız Odin ya da 2 Odin + 1 Yeti = Odin sırası. Eşitse ikisinden de rakip bulabilir.
- Aynı sıradaki ilk kişiyle eşleşir; kaç parçası olduğuna bakılmaz. Farklı sıralar karışmaz.
- Üstünde hiçbir setten parça giyili olmayan giremez. Hiç set eklenmemişse tek sıra vardır, herkes girebilir.
- Sıradaki tek kişi daha önce reddedilen kişiyse neden eşleşmedikleri ikisine de yazılır.
- Parça; türü, adı ve model numarasıyla tanınır. Büyü, dayanıklılık ve lore içeriği fark etmez. Renkli adlı parçanın yerine örste ad verilmiş sahte parça geçmez (renksiz adlı parçada bu ayrım yapılamaz).
- Sıradayken set değişirse yeni sete göre aranır; set kalmazsa 3 saniye sonra sıradan çıkarılır.
- En az parça sayısı menüden ayarlanır (`queue.sets.min-pieces`, varsayılan 1).

### Yasaklı eşyalar
Envanterinde shulker kutusu (ve 1.21'deki bundle) olan sıraya giremez, sıradayken alırsa hemen çıkarılır. Liste: `queue.forbidden-items`. Kontrol yalnızca sıradaki ve eşleşme sorusu açık oyunculara yapılır; duel başlayınca ya da sıradan çıkınca yapılmaz.

### RoseAC hile kontrolü bağlantısı
RoseAC kuruluysa kendiliğinden bağlanır, ayar gerekmez. `/kontrol <oyuncu>` (veya menü, Discord) ile oyuncu kontrole çekilince:
- **Duelde ise:** duel kazanansız biter. Rakibi **HubThat'te ayarlı spawn'a** gönderilir (`/setspawn`). HubThat yoksa `/duel setlobby` noktasına, o da yoksa dünyanın doğma noktasına gider. Kontrol edilenin eşyaları düşmez; kitli duelde kit alınıp kendi envanteri geri verilir.
- **Sırada ise:** sıradan çıkarılır. Eşleşme sorusu açıksa rakibi sıranın başına döner.
- Kontrol sürerken oyuncuya duel atılamaz, sıraya giremez. Kontrol iptal edilirse arenaya değil spawn'a döner.
- RoseAC'nin iptal ettiği hileli vuruşlar duelde de işlemez.

### Arena yedeği ve sıfırlama
- `/duel olustur <isim>` komutu WorldEdit seçimini `plugins/DuelSira/arenas/<isim>.schem` olarak yedekler (en fazla 20 milyon blok, arenalar çakışamaz).
- **Her duel sonunda** arena arka planda yedekle karşılaştırılır:
  - Değişiklik yoksa hiçbir şey yazılmaz.
  - Değişiklik varsa **yalnızca değişen bloklar** yazılır. Sandık, tabela, fırın gibi blokların içeriği de geri gelir.
  - Yere düşen eşyalar, oklar, tekneler silinir. Hologram, zırh standı, çerçeve ve NPC'ler kalır; duel sürerken bunlar bozulamaz.
- İş, tick başına en fazla `arena-reset.max-ms-per-tick` (3 ms) olacak şekilde yayılır: büyük arena ya da aynı anda biten duellolar sunucuyu takmaz.
- Sunucu duel ortasında çökerse arena açılışta, oyuncuların envanteri girişte geri yüklenir.
- `/duel arena <isim> sifirla` arenayı hemen, bütün sandık içerikleriyle birlikte sıfırlar.
- Yedeği okunamayan arena kapatılır ve konsola yazılır; yedeksiz arenada duel başlamaz.

### Normal duel
- `/duel <oyuncu>` komutu GUI açar. GUI'de arena, kit ve **Kuvvet I** (aç/kapat) seçilir. Kuvvet I açıksa duel boyunca iki oyuncuya da verilir; süt veya totem silerse geri gelir.
- Kendi envanteriyle oynanan duellolarda eşyaların düşüp düşmeyeceğini `config.yml` içindeki `settings.items-drop` ayarı belirler. Kitli duellolarda eşyalar her zaman korunur.
- Duel geçmişi `/duel gui` ile açılır. Kayıtlarda tarih, kazanan, arena ve süre bulunur. Oyuncuların duel sonundaki envanteri de salt okunur olarak görülebilir.

## Komutlar

| Komut | Açıklama | Yetki |
|---|---|---|
| `/duel <oyuncu>` | Duel gönder (GUI) | duel.use |
| `/duel kabul <oyuncu>` / `/duel reddet` | İstek yanıtla | duel.use |
| `/duel toggle` | İstekleri aç/kapat | duel.toggle |
| `/duel olustur <isim>` | Seçimden arena + schem | duel.admin |
| `/duel sil <isim>` | Arena sil | duel.admin |
| `/duel arena <isim> setspawn1/setspawn2` | Spawn ayarla (arena içinde) | duel.admin |
| `/duel arena <isim> sifirla` | Arenayı zorla tam sıfırla | duel.admin |
| `/duel arenalar` | Arena durumları | duel.admin |
| `/duel kit olustur/sil <isim>` | Kit | duel.admin |
| `/duel gui` | Duel geçmişi | duel.admin |
| `/duel setlobby` | Duel sonrası dönüş noktası | duel.admin |
| `/duel reload` | Config yenile | duel.admin |
| `/duelsira ekle <mob>` | Sıra NPC'si koy | duelsira.admin |
| `/duelsira kaldır [npc]` | NPC kaldır (tab: eklenen tüm NPC'ler; boşsa en yakın) | duelsira.admin |
| `/duelsira set` | Set menüsü: ekle, düzenle, sil | duelsira.admin |
| `/duelsira set kontrol [oyuncu]` | Oyuncuda hangi set algılanıyor | duelsira.admin |
| `/duelsira liste` | NPC listesi | duelsira.admin |
| `/duelsira evet` / `hayır` / `ayrıl` | Eşleşmeyi yanıtla / sıradan çık | duelsira.use |
| `/duelsira kuvvet <aç\|kapat>` | Sıra duellolarında Kuvvet I | duelsira.admin |

`duel.admin.bypass`: duel sırasında komut engelini atlar.

## Kurulum
1. `DuelSira-1.5.0.jar` dosyasını `plugins/` klasörüne at. WorldEdit ve WorldGuard da kurulu olmalı.
2. Sunucuyu başlat.
3. `//wand` ile arena alanını seç, `/duel olustur arena1` yaz, sonra `setspawn1` ve `setspawn2` ile spawnları ayarla.
4. Lobide WorldGuard ile `pvp deny` olan bir bölge belirle. Örnek: `/rg flag spawn pvp deny`
5. O bölgede `/duelsira ekle villager` yaz.
6. İstersen `/duel setlobby` ile dönüş noktasını ayarla. `config.yml` içindeki `hub-command` duel sonunda çalıştırılacak komuttur.

> Not: `difficulty=peaceful` ise düşman moblar (zombie vb.) oyun tarafından silinir. NPC olarak villager gibi barışçıl bir mob kullan.
> Not: Plugin adında `ı` olamaz (Bukkit kuralı), bu yüzden plugin adı **DuelSira**. Komut hem `/duelsira` hem `/duelsıra` olarak çalışır.

## Güncelleme
Sunucuyu kapat, `plugins/` içindeki eski DuelSira jar'ını sil, yenisini koy, aç. `plugins/DuelSira` klasörüne dokunma: arenalar, NPC'ler, kitler, geçmiş ve ayarlar kalır, yeni ayarlar `config.yml`'e eklenir.

## Kaynak koddan derleme (.zip'ten .jar)

Gerekenler: **JDK 17** ve **Maven 3.8+**.

1. JDK 17 kur ([Adoptium Temurin 17](https://adoptium.net/temurin/releases/?version=17)). Kurulumda "Set JAVA_HOME" seçeneğini işaretle.
2. Maven kur ([maven.apache.org/download.cgi](https://maven.apache.org/download.cgi)). Zip'i aç ve `bin` klasörünü PATH'e ekle.
3. Kontrol et: `java -version` (17 görünmeli), `mvn -v`.
4. `DuelSira-v1.5.0-source.zip` dosyasını aç ve klasöre gir (içinde `pom.xml` olan klasör).
5. Derle:
   ```
   mvn clean package
   ```
6. Jar dosyası şuraya çıkar: `target/DuelSira-1.5.0.jar`

IntelliJ IDEA ile: *File → Open → pom.xml → Open as Project*. Sağdaki Maven panelinde *Lifecycle → package* adımına çift tıkla.

GitHub'a push edildiğinde Actions otomatik derler ve gerçek bir Paper 1.20.1 sunucusunda bot testlerini çalıştırır (`test/e2e.js`, RoseAC ve HubThat ile `test/kontrol.js`, güncelleme ve setler için `test/set.js`). `v*` etiketi atılırsa Release oluşturulur.
