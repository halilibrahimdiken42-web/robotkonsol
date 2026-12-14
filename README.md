# Robot Konsol (Çocuklar İçin Sade Bluetooth Robot Kumandası)

Bu proje, Dabble uygulamasındaki küçük ve kafa karıştırıcı tuşlar yerine çocukların iki eliyle rahatça kullanabileceği **4 Dev Tuş Modu**, **PlayStation Çift Analog Joystick Modu**, **Fiziksel PS5/PS4 Kolu Desteği** ve **Uygulama İçi Takım Adı Değiştirme** özelliklerini hem **Android yerli uygulaması** hem de **iPhone (Bluefy) & Android Web BLE uygulaması** olarak içerir.

## Hızlı Bağlantılar

- **Canlı Web Uygulaması (iPhone Bluefy & Android Chrome):** https://halilibrahimdiken42-web.github.io/robotkonsol/
- **Güncel Android APK İndir (`robot-konsol.apk`):** https://github.com/halilibrahimdiken42-web/robotkonsol/releases/latest/download/robot-konsol.apk

## Klasör Yapısı

- `arduino/robot_kontrol/robot_kontrol.ino` — Dijital, oransal analog joystick ve uygulama içi AT isim değiştirme destekli (350 ms bağlantı kopma korumalı) Arduino yazılımı
- `android/` — Android cihazlar için yerli uygulama kaynak kodları ve APK (`android/app/build/outputs/apk/debug/app-debug.apk`)
- `web/` — iPhone'da ücretsiz **Bluefy** tarayıcısı ve Android'de **Chrome** üzerinden çalışan kurulumsuz Web BLE kumandası ([web/README.md](web/README.md))

## Kontrol Modları ve Modül Adı Değiştirme

Üst çubuktaki **Tuşlar / Joystick** seçicisi ile anında geçiş yapılabilir:
- **Tuşlar Modu:** Sol elde dev **İLERİ** / **GERİ**, sağ elde dev **SOL** / **SAĞ** butonları (sabit hızlarda tam kontrol ve kavisli dönüşler).
- **Joystick Modu (PlayStation Çift Analog):** Sol çubuk ile **İleri / Geri oransal gaz** (az itince yavaş, tam itince hızlı), sağ çubuk ile **Sol / Sağ oransal direksiyon** (yumuşak kavislerden nokta dönüşüne).
- **Maç Öncesi Hız & Manevra Ayarları:** Üst çubuktaki **Hız** butonuna basarak **İleri**, **Geri** ve **Sağ / Sol Dönüş (Manevra)** hızlarını `%15`–`%100` arasında ayrı ayrı ayarlayabilir veya **Hassas / Dengeli / Tam Güç** hazır profillerinden birini seçebilirsiniz. Tüm sürüş modlarında anında çalışır (Arduino'ya tekrar kod yüklemek gerekmez).
- **Bluetooth Modül Adını Değiştirme (Yarışma Kuralı):** Robota bağlıyken üstteki **Modül Adı** butonuna dokunup takım adınızı yazarak `BT05` / `HM-10` modülünün adını uygulama içinden değiştirebilirsiniz.

## Fiziksel PlayStation Kolu (PS5 DualSense / PS4 DualShock)

Hem **Android** hem de **Web BLE** uygulaması, fiziksel PS5 DualSense / PS4 DualShock kollarını doğrudan destekler (Arduino kodunda değişiklik gerekmez):
- **Eşleştirme:** Kolu telefon/bilgisayara Bluetooth (**PS + Paylaş / Create** tuşlarına ışık hızlı yanıp sönene kadar ~3 sn basılı tutarak) veya USB-C kablo ile bağlayın. Uygulama kolu otomatik tanır ve üstteki **PS Kol** rozetini yeşile çevirir.
- **Yarış Modu (Varsayılan — En Rahat Kullanım):** **R2** oransal ileri gaz, **L2** oransal geri; **Sağ veya Sol Analog Çubuk** (hangisi daha baskınsa) ile kavisli yön kontrolü.
- **Çift Çubuk (RC) Modu:** **Sol Analog (Y)** gaz, yalnızca **Sağ Analog (X)** direksiyon.
- **Kısayol Tuşları:**
  - **`○` Yuvarlak:** Acil Fren (anında durdurur)
  - **`×` Çarpı (basılı tut):** Geçici `%100` Turbo
  - **`□` Kare (basılı tut):** Geçici `%50` Hassas manevra
  - **`L1` / `R1`:** Hız limitini kademeli azalt / artır (`%55` / `%80` / `%100`)
  - **`△` Üçgen:** Yarış / Çift Çubuk sürüş modu arasında geçiş yap
  - **`Options`:** Kol ayarları ve tuş rehberini aç / kapat
  - **`D-Pad`:** Sabit tam güç yön tuşları

## 1. Arduino'ya Kod Yükleme

1. `arduino/robot_kontrol/robot_kontrol.ino` dosyasını Arduino IDE ile açın.
2. **Önemli:** Pin 0 (`RX`) ve Pin 1 (`TX`) Bluetooth modülüne bağlı olduğu için yükleme sırasında Bluetooth modülünün RX/TX kablolarını çıkarın.
3. Kodu yükledikten sonra Bluetooth modülünü tekrar bağlayın (Bluetooth RX -> Arduino TX Pin 1, Bluetooth TX -> Arduino RX Pin 0).
4. Pin 13 LED'i bağlantı beklerken yavaşça göz kırpar, uygulama bağlandığında sürekli yanar. Bağlantı koparsa robot 350 ms içinde otomatik durur.

## 2. iPhone Öğrencileri İçin (Web BLE + Bluefy)

- Apple, Windows'tan doğrudan USB ile `.ipa` yüklemeye izin vermediği ve Safari Web Bluetooth desteklemediği için iPhone kullanıcıları `web/` klasörünün yayınlandığı `https://...` linkini App Store'daki ücretsiz **Bluefy – Web BLE Browser** uygulamasından açar. Detaylar için [web/README.md](web/README.md) dosyasına bakın.

## 3. Android Öğrencileri İçin

- `android/app/build/outputs/apk/debug/app-debug.apk` dosyasını kurarak veya aynı Web BLE linkini Chrome'da açarak doğrudan kullanabilirsiniz.
