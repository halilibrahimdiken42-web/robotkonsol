// ============================================================================
// Robot Konsol - Özel Bluetooth Kontrol Yazılımı (HM-10 / BT05 & HC-05 / HC-06)
// ============================================================================
// Bu kod, özel "Robot Konsol" Android uygulamasıyla hem 4 Tuş Modu,
// hem PlayStation Çift Analog Joystick Modu (oransal hız kontrollü),
// hem de uygulama içinden Bluetooth modül adını değiştirme özelliğiyle çalışır.
//
// ÖNEMLİ: Pin 0 (RX) ve Pin 1 (TX) Bluetooth modülüne bağlı olduğu için
// bilgisayardan Arduino'ya kod yüklerken HM-10 / BT05 modülünün RX/TX kablolarını
// (veya modülün kendisini) geçici olarak çıkarıp yükleme bitince geri takın.
// ============================================================================

// Temel motor hızları (UnoDrive besleme kararlılığıyla uyumlu tam güç sınırı)
const int solHiz = 215;
const int sagHiz = 205;

// Sola/sağa nokta dönüş hızı (tam sağ/sol üst sınırı)
const int donusHizi = 145;

// Analog modda DC motorların kalkış yapabilmesi için en düşük PWM eşiği
const int minSurusPWM = 75;
const int minDonusPWM = 75;

// Kavisli dönüşlerde içte kalan motorun en düşük hız oranı
const float donusFaktoru = 0.35;

// Akım darbesi koruması: ~40 ms içinde tam güce yumuşak kalkış ve yön değişiminde 35 ms mola
const unsigned long RAMPA_ADIM_MS = 4;
const int RAMPA_ADIM_PWM = 14;
const unsigned long YON_DEGISIM_MOLA_MS = 35;

// Motor pinleri
const int SOL_ILERI_PIN = 5;
const int SOL_GERI_PIN  = 6;
const int SAG_GERI_PIN  = 9;
const int SAG_ILERI_PIN = 10;
const int DURUM_LED_PIN = 13;
const bool DURUM_LEDI_AKTIF = false; // Bazı robotlarda Pin 13'te buzzer olduğu için varsayılan kapalı

// Dijital Tuş Modu protokol sabitleri (3 bayt: 0xAA, maske, maske^0x5A)
const byte PAKET_BASLIK   = 0xAA;
const byte PAKET_ANAHTAR  = 0x5A;

// Analog Çift Joystick Modu protokol sabitleri (4 bayt: 0xAB, gaz+60, yon+60, dogrulama)
const byte ANALOG_BASLIK  = 0xAB;
const byte ANALOG_ANAHTAR = 0x35;
const int  ANALOG_OFSET   = 60;

// Bluetooth Adı Değiştirme protokol sabitleri (0xAC, uzunluk, ascii..., dogrulama)
const byte ISIM_BASLIK    = 0xAC;
const byte ISIM_ANAHTAR   = 0x4D;
const int  MAX_ISIM_UZUNLUK = 12;

const byte BIT_YUKARI = 0x01; // Bit 0: İleri
const byte BIT_ASAGI  = 0x02; // Bit 1: Geri
const byte BIT_SOL    = 0x04; // Bit 2: Sol
const byte BIT_SAG    = 0x08; // Bit 3: Sağ

// Bağlantı koparsa robotun otomatik durması için zaman aşımı (milisaniye)
const unsigned long BAGLANTI_ZAMAN_ASIMI_MS = 1000;

enum PaketDurumu {
  BEKLE_BASLIK,
  DIJITAL_BEKLE_KOMUT,
  DIJITAL_BEKLE_DOGRULAMA,
  ANALOG_BEKLE_GAZ,
  ANALOG_BEKLE_YON,
  ANALOG_BEKLE_DOGRULAMA,
  ISIM_BEKLE_UZUNLUK,
  ISIM_BEKLE_KARAKTER,
  ISIM_BEKLE_DOGRULAMA
};

PaketDurumu paketDurumu = BEKLE_BASLIK;
byte okunanKomut = 0;
byte okunanGazBayt = ANALOG_OFSET;
byte okunanYonBayt = ANALOG_OFSET;
byte okunanIsimUzunluk = 0;
byte okunanIsimIndeks = 0;
char okunanIsim[MAX_ISIM_UZUNLUK + 1];

bool analogMod = false;
byte aktifKomut = 0;
int aktifGaz = 0; // -60 .. +60
int aktifYon = 0; // -60 .. +60

bool bagli = false;
unsigned long sonPaketZamani = 0;

int sonYazilanSolPWM = 9999;
int sonYazilanSagPWM = 9999;
int hedefSolPWM = 0;
int hedefSagPWM = 0;
int mevcutSolPWM = 0;
int mevcutSagPWM = 0;
unsigned long sonRampaZamani = 0;
unsigned long solYonMolaBitis = 0;
unsigned long sagYonMolaBitis = 0;

void setup() {
  pinMode(SOL_ILERI_PIN, OUTPUT);
  pinMode(SOL_GERI_PIN, OUTPUT);
  pinMode(SAG_GERI_PIN, OUTPUT);
  pinMode(SAG_ILERI_PIN, OUTPUT);
  pinMode(DURUM_LED_PIN, OUTPUT);

  // Bluetooth Serial hattı (Pin 0 RX / Pin 1 TX)
  Serial.begin(9600);

  motorlariAnindaDurdur();
  digitalWrite(DURUM_LED_PIN, LOW);
}

void baslikSec(byte veri) {
  if (veri == PAKET_BASLIK) {
    paketDurumu = DIJITAL_BEKLE_KOMUT;
  } else if (veri == ANALOG_BASLIK) {
    paketDurumu = ANALOG_BEKLE_GAZ;
  } else if (veri == ISIM_BASLIK) {
    paketDurumu = ISIM_BEKLE_UZUNLUK;
  } else {
    paketDurumu = BEKLE_BASLIK;
  }
}

void loop() {
  unsigned long simdi = millis();

  // 1. Bluetooth üzerinden gelen dijital, analog ve isim değiştirme paketlerini oku
  while (Serial.available() > 0) {
    byte veri = (byte)Serial.read();

    switch (paketDurumu) {
      case BEKLE_BASLIK:
        baslikSec(veri);
        break;

      case DIJITAL_BEKLE_KOMUT:
        if (veri == PAKET_BASLIK || veri == ANALOG_BASLIK || veri == ISIM_BASLIK) {
          baslikSec(veri);
        } else if ((veri & 0xF0) == 0x00) {
          okunanKomut = veri;
          paketDurumu = DIJITAL_BEKLE_DOGRULAMA;
        } else {
          paketDurumu = BEKLE_BASLIK;
        }
        break;

      case DIJITAL_BEKLE_DOGRULAMA:
        if (veri == (byte)(okunanKomut ^ PAKET_ANAHTAR)) {
          analogMod = false;
          aktifKomut = okunanKomut;
          aktifGaz = 0;
          aktifYon = 0;
          bagli = true;
          sonPaketZamani = simdi;
        } else if (veri == PAKET_BASLIK || veri == ANALOG_BASLIK || veri == ISIM_BASLIK) {
          baslikSec(veri);
          continue;
        }
        paketDurumu = BEKLE_BASLIK;
        break;

      case ANALOG_BEKLE_GAZ:
        if (veri == PAKET_BASLIK || veri == ANALOG_BASLIK || veri == ISIM_BASLIK) {
          baslikSec(veri);
        } else if (veri <= 120) {
          okunanGazBayt = veri;
          paketDurumu = ANALOG_BEKLE_YON;
        } else {
          paketDurumu = BEKLE_BASLIK;
        }
        break;

      case ANALOG_BEKLE_YON:
        if (veri == PAKET_BASLIK || veri == ANALOG_BASLIK || veri == ISIM_BASLIK) {
          baslikSec(veri);
        } else if (veri <= 120) {
          okunanYonBayt = veri;
          paketDurumu = ANALOG_BEKLE_DOGRULAMA;
        } else {
          paketDurumu = BEKLE_BASLIK;
        }
        break;

      case ANALOG_BEKLE_DOGRULAMA:
        if (veri == (byte)((okunanGazBayt ^ okunanYonBayt ^ ANALOG_ANAHTAR) & 0x7F)) {
          analogMod = true;
          aktifGaz = (int)okunanGazBayt - ANALOG_OFSET;
          aktifYon = (int)okunanYonBayt - ANALOG_OFSET;
          aktifKomut = 0;
          bagli = true;
          sonPaketZamani = simdi;
        } else if (veri == PAKET_BASLIK || veri == ANALOG_BASLIK || veri == ISIM_BASLIK) {
          baslikSec(veri);
          continue;
        }
        paketDurumu = BEKLE_BASLIK;
        break;

      case ISIM_BEKLE_UZUNLUK:
        if (veri == PAKET_BASLIK || veri == ANALOG_BASLIK || veri == ISIM_BASLIK) {
          baslikSec(veri);
        } else if (veri >= 1 && veri <= MAX_ISIM_UZUNLUK) {
          okunanIsimUzunluk = veri;
          okunanIsimIndeks = 0;
          paketDurumu = ISIM_BEKLE_KARAKTER;
        } else {
          paketDurumu = BEKLE_BASLIK;
        }
        break;

      case ISIM_BEKLE_KARAKTER:
        if (veri == PAKET_BASLIK || veri == ANALOG_BASLIK || veri == ISIM_BASLIK) {
          baslikSec(veri);
        } else if (veri >= 0x20 && veri <= 0x7E) {
          okunanIsim[okunanIsimIndeks++] = (char)veri;
          if (okunanIsimIndeks >= okunanIsimUzunluk) {
            okunanIsim[okunanIsimUzunluk] = '\0';
            paketDurumu = ISIM_BEKLE_DOGRULAMA;
          }
        } else {
          paketDurumu = BEKLE_BASLIK;
        }
        break;

      case ISIM_BEKLE_DOGRULAMA: {
        byte beklenen = okunanIsimUzunluk ^ ISIM_ANAHTAR;
        for (byte i = 0; i < okunanIsimUzunluk; i++) {
          beklenen ^= (byte)okunanIsim[i];
        }
        beklenen &= 0x7F;
        if (veri == beklenen) {
          paketDurumu = BEKLE_BASLIK;
          bluetoothModuluAdiniDegistir(okunanIsim);
          simdi = millis();
        } else if (veri == PAKET_BASLIK || veri == ANALOG_BASLIK || veri == ISIM_BASLIK) {
          baslikSec(veri);
          continue;
        } else {
          paketDurumu = BEKLE_BASLIK;
        }
        break;
      }
    }
  }

  // 2. Emniyet Zamanlayıcısı: Bluetooth koparsa veya uygulama kapanırsa robotu durdur
  if (bagli && (simdi - sonPaketZamani > BAGLANTI_ZAMAN_ASIMI_MS)) {
    bagli = false;
    analogMod = false;
    aktifKomut = 0;
    aktifGaz = 0;
    aktifYon = 0;
  }

  // 3. Durum LED'i: Bağlıyken sürekli yanar, bağlantı beklerken yavaşça göz kırpar
  if (DURUM_LEDI_AKTIF) {
    if (bagli) {
      digitalWrite(DURUM_LED_PIN, HIGH);
    } else {
      digitalWrite(DURUM_LED_PIN, ((simdi % 1000) < 150) ? HIGH : LOW);
    }
  }

  // 4. Motor hedefini hesapla ve akım korumalı yumuşak rampayla uygula
  if (analogMod) {
    analogSur(aktifGaz, aktifYon);
  } else {
    komutuUygula(aktifKomut);
  }
  motorGuncelle(simdi);
}

bool atYanitBekle(char *tampon, int boyut, unsigned long bekleMs) {
  int idx = 0;
  unsigned long baslangic = millis();
  while (millis() - baslangic < bekleMs) {
    while (Serial.available() > 0) {
      char c = (char)Serial.read();
      if (idx < boyut - 1) {
        tampon[idx++] = c;
      }
    }
  }
  tampon[idx] = '\0';
  return idx > 0;
}

void serialTamponuTemizle() {
  delay(40);
  while (Serial.available() > 0) {
    Serial.read();
  }
}

void bluetoothModuluAdiniDegistir(const char *yeniAd) {
  // Önce motorları durdur ve bağlantı durumunu sıfırla
  motorlariAnindaDurdur();
  bagli = false;
  analogMod = false;
  aktifKomut = 0;
  aktifGaz = 0;
  aktifYon = 0;

  // Telefonun BLE bağlantısını kapatıp modülün AT moduna düşmesi için bekle
  for (int i = 0; i < 6; i++) {
    if (DURUM_LEDI_AKTIF) {
      digitalWrite(DURUM_LED_PIN, (i % 2 == 0) ? HIGH : LOW);
    }
    delay(220);
  }
  serialTamponuTemizle();

  char yanit[64];
  bool crlfGerekli = true;
  bool atBulundu = false;

  // 1) Önce BT05 / MLT-BT05 (\r\n bekleyen modüller) yoklaması yap
  Serial.print("AT\r\n");
  if (atYanitBekle(yanit, sizeof(yanit), 300) && strstr(yanit, "OK") != NULL) {
    crlfGerekli = true;
    atBulundu = true;
  } else {
    serialTamponuTemizle();
    // 2) Orijinal HM-10 / HC-06 (\r\n istemeyen modüller) yoklaması yap
    Serial.print("AT");
    if (atYanitBekle(yanit, sizeof(yanit), 350) && strstr(yanit, "OK") != NULL) {
      crlfGerekli = false;
      atBulundu = true;
    }
  }

  // Bağlantı geç koptuysa son bir AT\r\n yoklaması daha dene
  if (!atBulundu) {
    delay(500);
    serialTamponuTemizle();
    Serial.print("AT\r\n");
    if (atYanitBekle(yanit, sizeof(yanit), 350) && strstr(yanit, "OK") != NULL) {
      crlfGerekli = true;
    } else {
      crlfGerekli = true; // BT05 varsayılanı
    }
  }

  serialTamponuTemizle();

  if (crlfGerekli) {
    // BT05 / CC41-A standardı: AT+NAME<isim>\r\n (eşittir işareti olmadan)
    Serial.print("AT+NAME");
    Serial.print(yeniAd);
    Serial.print("\r\n");
    atYanitBekle(yanit, sizeof(yanit), 450);

    bool hataVar = (strstr(yanit, "ERR") != NULL || strstr(yanit, "err") != NULL);
    bool isimOnayli = (strstr(yanit, "OK") != NULL || strstr(yanit, yeniAd) != NULL);

    if (!hataVar && !isimOnayli) {
      serialTamponuTemizle();
      Serial.print("AT+NAME\r\n");
      atYanitBekle(yanit, sizeof(yanit), 350);
      isimOnayli = (strstr(yanit, yeniAd) != NULL);
    }

    // Yalnızca AT+NAME=... formatını kabul eden MLT-BT05 sürümleri için yedek deneme
    if (hataVar || !isimOnayli) {
      serialTamponuTemizle();
      Serial.print("AT+NAME=");
      Serial.print(yeniAd);
      Serial.print("\r\n");
      atYanitBekle(yanit, sizeof(yanit), 450);
    }

    serialTamponuTemizle();
    Serial.print("AT+RESET\r\n");
    delay(450);
  } else {
    // Orijinal HM-10 / HC-06 standardı (\r\n olmadan)
    Serial.print("AT+NAME");
    Serial.print(yeniAd);
    atYanitBekle(yanit, sizeof(yanit), 450);
    serialTamponuTemizle();
    Serial.print("AT+RESET");
    delay(450);
  }

  serialTamponuTemizle();
  digitalWrite(DURUM_LED_PIN, LOW);
}

void analogSur(int gaz, int yon) {
  gaz = constrain(gaz, -60, 60);
  yon = constrain(yon, -60, 60);

  if (gaz == 0 && yon == 0) {
    motorSur(0, 0);
    return;
  }

  // Sadece sağ/sol itildiyse oransal hızda nokta dönüşü yap
  if (gaz == 0) {
    float yonOran = abs(yon) / 60.0;
    int pwm = (int)(minDonusPWM + (donusHizi - minDonusPWM) * yonOran);
    if (yon < 0) {
      motorSur(-pwm, pwm);
    } else {
      motorSur(pwm, -pwm);
    }
    return;
  }

  // İleri veya geri sürüş + kavisli direksiyon karışımı
  float gazOran = abs(gaz) / 60.0;
  float yonOran = abs(yon) / 60.0;
  float isaret = (gaz > 0) ? 1.0 : -1.0;

  float solBaz = minSurusPWM + (solHiz - minSurusPWM) * gazOran;
  float sagBaz = minSurusPWM + (sagHiz - minSurusPWM) * gazOran;
  float icOran = 1.0 - (1.0 - donusFaktoru) * yonOran;

  float solCarp = (yon < 0) ? icOran : 1.0;
  float sagCarp = (yon > 0) ? icOran : 1.0;

  motorSur((int)(isaret * solBaz * solCarp), (int)(isaret * sagBaz * sagCarp));
}

void komutuUygula(byte komut) {
  bool yukari = (komut & BIT_YUKARI) != 0;
  bool asagi  = (komut & BIT_ASAGI)  != 0;
  bool sol    = (komut & BIT_SOL)    != 0;
  bool sag    = (komut & BIT_SAG)    != 0;

  // Zıt yönler aynı anda gelirse güvenli şekilde iptal et
  if (yukari && asagi) {
    yukari = false;
    asagi = false;
  }
  if (sol && sag) {
    sol = false;
    sag = false;
  }

  // 1. DURUM: HEM İLERİ HEM DÖNÜŞ (Kavisli İleri)
  if (yukari) {
    if (sol) {
      motorSur((int)(solHiz * donusFaktoru), sagHiz);
    } else if (sag) {
      motorSur(solHiz, (int)(sagHiz * donusFaktoru));
    } else {
      motorSur(solHiz, sagHiz);
    }
  }
  // 2. DURUM: HEM GERİ HEM DÖNÜŞ (Kavisli Geri)
  else if (asagi) {
    if (sol) {
      motorSur((int)(-solHiz * donusFaktoru), -sagHiz);
    } else if (sag) {
      motorSur(-solHiz, (int)(-sagHiz * donusFaktoru));
    } else {
      motorSur(-solHiz, -sagHiz);
    }
  }
  // 3. DURUM: NOKTA DÖNÜŞÜ (Olduğu yerde yavaş dönme)
  else if (sol) {
    motorSur(-donusHizi, donusHizi);
  } else if (sag) {
    motorSur(donusHizi, -donusHizi);
  }
  // 4. DURUM: DUR
  else {
    motorSur(0, 0);
  }
}

// -------------------------------------------------------------
// AKIM DARBESİ KORUMALI VE DEĞİŞİKLİK TABANLI MOTOR SÜRÜCÜ
// -------------------------------------------------------------
void motorSur(int solPWM, int sagPWM) {
  hedefSolPWM = constrain(solPWM, -255, 255);
  hedefSagPWM = constrain(sagPWM, -255, 255);
}

int rampaHesapla(
  int mevcut,
  int hedef,
  unsigned long simdi,
  unsigned long &molaBitis,
  bool adimZamani
) {
  if (hedef == 0) {
    return 0;
  }

  // Ani ileri <-> geri dönüşünde 35 ms serbest bırakma (ters-EMF akım darbesini keser)
  if ((mevcut > 0 && hedef < 0) || (mevcut < 0 && hedef > 0)) {
    molaBitis = simdi + YON_DEGISIM_MOLA_MS;
    return 0;
  }

  if (mevcut == 0) {
    if ((long)(simdi - molaBitis) < 0) {
      return 0;
    }
    int baslangic = min(abs(hedef), minSurusPWM);
    return (hedef > 0) ? baslangic : -baslangic;
  }

  int hedefAbs = abs(hedef);
  int mevcutAbs = abs(mevcut);
  if (hedefAbs <= mevcutAbs) {
    return hedef;
  }
  if (!adimZamani) {
    return mevcut;
  }

  int yeniAbs = min(hedefAbs, mevcutAbs + RAMPA_ADIM_PWM);
  return (hedef > 0) ? yeniAbs : -yeniAbs;
}

void motorGuncelle(unsigned long simdi) {
  bool adimZamani = (simdi - sonRampaZamani >= RAMPA_ADIM_MS);
  if (adimZamani) {
    sonRampaZamani = simdi;
  }
  mevcutSolPWM = rampaHesapla(mevcutSolPWM, hedefSolPWM, simdi, solYonMolaBitis, adimZamani);
  mevcutSagPWM = rampaHesapla(mevcutSagPWM, hedefSagPWM, simdi, sagYonMolaBitis, adimZamani);
  motorDonanimiYaz(mevcutSolPWM, mevcutSagPWM);
}

void motorlariAnindaDurdur() {
  hedefSolPWM = 0;
  hedefSagPWM = 0;
  mevcutSolPWM = 0;
  mevcutSagPWM = 0;
  solYonMolaBitis = 0;
  sagYonMolaBitis = 0;
  motorDonanimiYaz(0, 0);
}

void motorDonanimiYaz(int solPWM, int sagPWM) {
  solPWM = constrain(solPWM, -255, 255);
  sagPWM = constrain(sagPWM, -255, 255);

  if (solPWM == sonYazilanSolPWM && sagPWM == sonYazilanSagPWM) {
    return;
  }
  sonYazilanSolPWM = solPWM;
  sonYazilanSagPWM = sagPWM;

  // --- Sol Motor Kontrolü (Pin 5 ve Pin 6) ---
  if (solPWM > 0) {
    analogWrite(SOL_ILERI_PIN, solPWM);
    analogWrite(SOL_GERI_PIN, 0);
  } else if (solPWM < 0) {
    analogWrite(SOL_ILERI_PIN, 0);
    analogWrite(SOL_GERI_PIN, abs(solPWM));
  } else {
    analogWrite(SOL_ILERI_PIN, 0);
    analogWrite(SOL_GERI_PIN, 0);
  }

  // --- Sağ Motor Kontrolü (Pin 10 ve Pin 9) ---
  if (sagPWM > 0) {
    analogWrite(SAG_ILERI_PIN, sagPWM);
    analogWrite(SAG_GERI_PIN, 0);
  } else if (sagPWM < 0) {
    analogWrite(SAG_ILERI_PIN, 0);
    analogWrite(SAG_GERI_PIN, abs(sagPWM));
  } else {
    analogWrite(SAG_ILERI_PIN, 0);
    analogWrite(SAG_GERI_PIN, 0);
  }
}
