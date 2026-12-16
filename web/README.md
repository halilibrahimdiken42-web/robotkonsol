# Robot Konsol Web BLE (iPhone Bluefy & Android Chrome)

Bu klasör (`web/`), hiçbir kurulum veya derleme gerektirmeden hem **iPhone (Bluefy tarayıcısı)** hem de **Android (Chrome)** üzerinden `BT05 / HM-10` robotlarını sürebilen web kumandasını içerir.

## Özellikler
- **4 Dev Tuş Modu:** Sol elde İleri/Geri, sağ elde Sol/Sağ çoklu dokunmatik butonlar
- **PlayStation Çift Analog Joystick Modu:** Oransal hız kontrollü sol gaz ve sağ direksiyon çubuğu
- **Hız & Manevra Ayarları:** Üst çubuktaki **Hız** butonundan maç öncesinde **İleri**, **Geri** ve **Sağ / Sol Dönüş** hızlarını (`%15`–`%100` veya **Hassas / Dengeli / Tam Güç** profilleri) bağımsız olarak ayarlama
- **Fiziksel PlayStation Kolu (PS5 DualSense / PS4 DualShock):** Bluetooth (**PS + Paylaş/Create** tuşlarına 3 sn basılı tutarak) veya USB-C ile bağlanan kolları otomatik algılar; **R2** ileri / **L2** geri tetik gazı, **Sol Çubuk (Sağ/Sol)** analog direksiyon, **`○`** acil fren, **`×`** turbo, **`□`** hassas manevra, **`L1/R1`** hız limiti (`%55/%80/%100`), **`△`** sürüş modu (`Yarış`/`Çift Çubuk`) ve **`Options`** rehber penceresi sunar.
- **Modül Adı Değiştirme (Yarışma Kuralı):** Bağlıyken üstteki **Modül Adı** butonundan takım adını kalıcı olarak güncelleme
- **Çift Protokol:** Hem güncel `arduino/robot_kontrol/robot_kontrol.ino` hem de eski Dabble koduyla uyumludur *(oransal analog hız ve uygulama içi isim değiştirme için `robot_kontrol.ino` yüklü olmalıdır)*.

## Öğrencilere Nasıl Paylaşılır? (Ücretsiz HTTPS)

Web Bluetooth güvenlik gereği yalnızca **`https://`** adreslerinde çalışır (`file://` veya yerel `http://192.168...` adreslerinde çalışmaz). En hızlı iki ücretsiz yöntem:

1. **Netlify Drop (1 dakika, hesap gerektirmez veya ücretsiz hesap):**
   - Bilgisayardan `https://app.netlify.com/drop` adresini açın.
   - `c:\Users\pc\Desktop\robotkonsol\web` klasörünü doğrudan sürükleyip bırakın.
   - Size kalıcı bir `https://...netlify.app` adresi verir. Bu adresin QR kodunu sınıfta paylaşabilirsiniz.
2. **GitHub Pages (Ücretsiz):**
   - `web/` klasörünün içeriğini bir GitHub reposuna yükleyip **Settings > Pages** altından yayınlayarak `https://kullaniciadi.github.io/robotkonsol/` adresi alabilirsiniz.

## iPhone Öğrencileri İçin Kullanım Adımları

1. App Store'dan **ücretsiz** **"Bluefy – Web BLE Browser"** uygulamasını indirin. *(Apple Safari ve standart tarayıcılar Web Bluetooth desteklemez.)*
2. **Bluefy** uygulamasını açıp adres çubuğuna oluşturduğunuz `https://...` linkini yazın ve yer imlerine ekleyin.
3. Telefonu yan çevirin, sağ üstteki **Bluetooth Bağlan** butonuna dokunun ve açılan listeden robotun modülünü (`BT05` veya takım adınızı) seçin.
