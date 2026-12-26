<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo-dark.svg">
  <img src="docs/images/logo.svg" alt="Counterpost" width="360">
</picture>

**Bakiyeleri her zaman yalnızca eklenebilen çift kayıtlı bir deftere dayanan ödeme servisi: eşzamanlı isteklerde, tekrar gönderimlerde ve çökmelerde bile para yoktan var olmaz, kaybolmaz, iki kez hareket etmez.**

[English](README.md) | Türkçe

[![CI](https://github.com/ayberkaarda/Counterpost/actions/workflows/ci.yml/badge.svg)](https://github.com/ayberkaarda/Counterpost/actions/workflows/ci.yml)
[![Lisans: MIT](https://img.shields.io/badge/lisans-MIT-blue.svg)](LICENSE)

<img src="docs/images/account.png" alt="Counterpost konsolunda CUST-0417 hesabı: 1.255,50 kullanılabilir, üç ödeme için 341,40 bloke, Void ve Capture düğmeleri ve her kayıttan sonraki bakiyeyi gösteren ekstre" width="900">

</div>

> **Ön sürüm.** Altı fazın hepsi tamamlandı; entegrasyon, çökme, yük ve tarayıcı testleriyle sınanıyor. Henüz etiketlenmiş bir sürüm yok. Bkz. [Proje durumu](#proje-durumu).

**Göz atmaya değer:**

- **Kuralların bozulmasına veritabanı izin vermez.** Bir işlemin kayıtları sıfıra toplanır, bakiye kayıtlarına eşittir, hiçbir şey güncellenmez veya silinmez. Kısıtlar ve tetikleyiciler bunu her yazan için denetler; çalışan servisin rolü bakiye yazma yetkisine hiç sahip değildir ([ADR-0002](docs/adr/0002-invariants-in-the-database.md)).
- **Aynı anda 1.000 transfer, tek kuruş kayıp yok.** Bir test bunları birkaç hesap üzerinde gönderir; toplamın değişmediğini ve kimsenin eksiye düşmediğini denetler. Hesaplar kimlik sırasıyla kilitlendiği için ters yöndeki transferler kilitlenip kalmak yerine birbirini bekler ([ADR-0003](docs/adr/0003-row-locks-over-serializable.md)).
- **50 kez gönderildi, bir kez hareket etti.** Idempotency anahtarı parayla aynı veritabanı işleminde saklanır. Tekrarlanan istek ilk yanıtı alır, ret yanıtı da hatırlanır, aynı anahtarla başka bir istek reddedilir ([ADR-0004](docs/adr/0004-idempotency-in-the-same-transaction.md)).
- **Gerçek çökme testleri.** `CrashTest` paketlenmiş servisi ayrı bir süreç olarak çalıştırır; commit ile yayın arasında, yayın ile işaretleme arasında ve yük altında tekrar tekrar öldürür. Hiçbir olay kaybolmaz, hiçbir transfer iki kez uygulanmaz ([ADR-0007](docs/adr/0007-transactional-outbox.md)).
- **Rastgele geçmişler.** Bir özellik testi rastgele yatırma, transfer, bloke, tahsilat, iade, ters kayıt ve tekrar gönderim dizilerini basit bir modelle birlikte çalıştırır ve her adımdan sonra ikisini karşılaştırır.
- **Yanıt kaybolduğunda dürüst bir ekran.** Bir istek yanıtsız kalırsa konsol, paranın hareket edip etmediğinin bilinmediğini söyler ve aynı isteği aynı anahtarla yeniden gönderir. Ödemenin zaman çizelgesinde bu, iki kez alındı, bir kez hareket etti diye görünür ([ADR-0011](docs/adr/0011-web-console.md)).
- **Deftere dokunmayan mutabakat.** Takas dosyası defterle karşılaştırılır ve her fark açıklanır. Düzeltme bir insanın kararıdır ([ADR-0009](docs/adr/0009-reconciliation-reports-and-never-corrects.md)).

## Demo

<img src="docs/images/demo.webp" alt="Konsol kaydı: 210,00 tutarındaki blokenin 150,00'si tahsil edilir, yanıt kaybolur, aynı istek yeniden gönderilir ve zaman çizelgesi bunu iki kez alındı, bir kez hareket etti diye gösterir" width="900">

Kayıt, çalışan sisteme bağlı gerçek konsolu gösterir. Servis tahsilatı yapar ama yanıtı tarayıcıya hiç ulaşmaz. Konsol aynı isteği aynı anahtarla yeniden gönderir ve para bir kez hareket eder.

## Özellikler

- **Hesaplar.** Müşteriler ve dış dünya için, her biri tek para biriminde. Kayıtlı, bloke ve kullanılabilir bakiye ayrı tutulur.
- **Yatırma, çekme, transfer.** Tutarlar en küçük birimde tam sayıdır; kayan noktalı sayı tarayıcıda bile kullanılmaz.
- **İki adımlı ödeme.** Provizyon, tam veya kısmi tahsilat, iptal, blokenin süresinin dolması, kısmi iade.
- **Ters kayıt.** Hata, eskisini aynalayan yeni bir işlemle ve en çok bir kez düzeltilir.
- **Ekstre.** İmleçle sayfalama, her kayıttan sonraki bakiye ve geçmişteki herhangi bir andaki bakiye. Geçmiş için bir kez bildirilen bakiye artık değişemez.
- **Olaylar.** Transactional outbox, olayları hesap ve ödeme bazında sırayla Kafka'ya yayımlar. Idempotent bir tüketici her hesabın günlük hareketini çıkarır ([docs/events.md](docs/events.md)).
- **Mutabakat.** Gün başına CSV takas dosyası: yanlış tutarlar, eksik satırlar, bilinmeyen satırlar, iki kez geçen satırlar.
- **Ödeme zaman çizelgesi.** Her adım; kayıtları, onu başlatan istek, isteğin kaç kez geldiği, önceki ve sonraki bakiyeler ve olayların Kafka'daki yeriyle birlikte.
- **Erişim denetimi.** Okuma, para hareketi ve mutabakat için ayrı kapsamları olan OAuth 2.0 erişim belirteçleri.
- **Web konsolu.** Masaüstünde ve telefonda hesaplar, ödemeler ve mutabakat. Para hareket ettiren her işlem önce onay ister.

Kapsam dışı: gerçek kart işlemleri, kart numaraları, döviz çevirme ve yalnızca kendi verisini görmesi gereken son müşterilerin erişimi.

## Mimari

```mermaid
flowchart LR
  subgraph Browser["Tarayıcı"]
    UI["Web konsolu<br/>React + TypeScript"]
  end
  KC["Keycloak<br/>erişim belirteçleri"]
  subgraph Service["Counterpost (tek Spring Boot süreci)"]
    API["REST API<br/>idempotency, kapsamlar"]
    LEDGER["Defter ve ödemeler"]
    REC["Mutabakat"]
    PUB["Outbox yayımlayıcısı"]
    CON["Hareket tüketicisi"]
  end
  PG[("PostgreSQL<br/>kayıtlar, bakiyeler, blokeler,<br/>idempotency anahtarları, outbox")]
  K[["Kafka<br/>counterpost.events"]]
  OBS["Prometheus / Tempo / Grafana"]

  UI -- "giriş (PKCE)" --> KC
  UI -- REST --> API
  API --> LEDGER & REC
  LEDGER -- "tek işlem" --> PG
  REC -- "kayıtları okur, raporu saklar" --> PG
  PG --> PUB --> K --> CON -- "günlük hareket" --> PG
  Service -.-> OBS
```

**Kritik yol: bir tahsilatın yanıtı kayboluyor**

```mermaid
sequenceDiagram
  participant C as İstemci
  participant S as Counterpost
  participant DB as PostgreSQL
  participant K as Kafka
  C->>S: POST /v1/payments/{id}/captures, anahtar K1
  S->>DB: K1 anahtarını ekle
  S->>DB: önce ödemeyi, sonra kimlik sırasıyla hesapları kilitle
  S->>DB: toplamı sıfır olan iki kayıt, yanıt, olaylar
  S->>DB: commit (tetikleyiciler kuralları denetler)
  S--xC: 201, yolda kayboldu
  S->>K: PaymentCaptured ve HoldReleased yayımla
  C->>S: aynı istek, anahtar K1
  S->>DB: K1 anahtarını ekle: zaten var
  S-->>C: ilk 201, Idempotency-Replayed: true
```

Kilit sırası, işaret kuralı ve hata senaryolarıyla tasarım [docs/architecture.md](docs/architecture.md) içinde, gerekçeler [docs/adr/](docs/adr/) altındadır (İngilizce).

## Ekran görüntüleri

Örnek veriyle çalışan sistemden, görünmez bir tarayıcıyla alındı.

### Hesap

Ne kadarının harcanabileceği, ne kadarının hangi ödeme için bloke olduğu ve sonrasındaki bakiyeyle her kayıt. Bir yatırma takas dosyasından farklı; ekstre bunu tam yerinde söylüyor.

![CUST-0417 hesabı: bakiye, üç bloke, ekstre ve bir yatırmanın ayrıntısı](docs/images/account.png)

### Hesaplar

Kullanılabilir, bloke ve kayıtlı bakiyeleriyle bütün hesaplar. Takas hesapları dış dünyayı yansıttığı için eksidedir.

![Bakiyeleriyle hesap listesi](docs/images/accounts.png)

### Ödeme zaman çizelgesi

Bir ödemenin her adımı, toplamı sıfır olan kayıtlarıyla birlikte. Tahsilat isteği iki kez geldi, para bir kez hareket etti.

![Bir ödemenin zaman çizelgesi: 180,00 provizyon, 142,50 tahsilat ve 37,50 serbest bırakma, 30,00 iade; her adımda istek, ödeyenin bakiyeleri ve yayımlanan olaylar](docs/images/payment.png)

### Ödemeler

Durumlarıyla bütün ödemeler; hesaba ve duruma göre süzülebilir.

![Bloke, tahsil edilmiş, iptal edilmiş ve süresi dolmuş ödemelerin listesi](docs/images/payments.png)

### Süresi dolan bloke

Bu ödemeyi zamanında kimse tahsil etmedi. Servis blokeyi kendiliğinden kaldırdı, bu yüzden o adımın arkasında bir istek yok.

![Blokesinin süresi dolan bir ödemenin zaman çizelgesi](docs/images/payment-expired.png)

### Para hareket etmeden önce onay

Her işlem ne yapacağını açıkça söyler. Odak Cancel düğmesinde başlar.

![Kısmi tahsilat onay penceresi](docs/images/capture-dialog.png)

![İptal onay penceresi](docs/images/void-dialog.png)

### Henüz yanıt yok

Bir tahsilatın yanıtı kayboldu. Pencere, paranın hareket edip etmediğinin bilinmediğini söyler, anahtarı gösterir ve aynı isteği yeniden gönderir.

![Kaybolan yanıttan sonraki pencere: idempotency anahtarı, Close ve Send again](docs/images/lost-answer.png)

### Mutabakat

Bir tutarı yanlış, bir satırı eksik ve bir satırı defterde bilinmeyen bir takas dosyası.

![Üç uyuşmazlık bulan bir mutabakatın sonucu](docs/images/reconciliation.png)

### Reddedilen takas dosyası

Hatalı satır içeren dosya, hatalı satırların numaralarıyla birlikte bütünüyle reddedilir.

![Bir takas dosyasının üç hatalı satırını listeleyen pencere](docs/images/upload-errors.png)

### Salt okunur rol

Denetçi her şeyi görür, ona hiçbir işlem sunulmaz.

![Denetçinin gördüğü, işlem düğmesi olmayan hesap sayfası](docs/images/auditor.png)

### Telefon

<p>
  <img src="docs/images/account-phone.png" alt="Telefonda hesap sayfası" width="300">
  <img src="docs/images/payment-phone.png" alt="Telefonda ödeme zaman çizelgesi" width="300">
</p>

## Modüller

| Modül | İçerik |
|---|---|
| `domain` | Para, yevmiye, ödeme ve mutabakat kuralları; düz Java. Yalnızca JDK'ya bağımlıdır |
| `server` | HTTP, SQL, Kafka, güvenlik ve zamanlama. Her paket kendi tablolarının sahibidir; kimin kimi çağırabileceğini mimari testler denetler |
| `web` | Konsol. API türleri [docs/openapi.json](docs/openapi.json) dosyasından üretilir; dosyanın güncelliğini bir test denetler |

## Teknolojiler

| Alan | Seçim |
|---|---|
| Dil | Java 25, TypeScript |
| Servis | Spring Boot 4.2, Spring Security (OAuth 2.0 resource server), `JdbcClient` ile açık SQL ([neden](docs/adr/0001-explicit-sql-on-the-write-path.md)) |
| Veri | PostgreSQL 18, Flyway |
| Mesajlaşma | Apache Kafka 4.4 |
| Konsol | React 19, Vite, TanStack Query, düz CSS |
| Kimlik | Deneme ortamında Keycloak. Servis JWT veren her sağlayıcıyı kabul eder; konsol bu alanı bekler |
| Gözlemlenebilirlik | Micrometer, OpenTelemetry, Grafana |
| Testler | JUnit, jqwik, Testcontainers, ArchUnit, Vitest, Playwright, k6 |

## Hızlı başlangıç

**Gerekenler:** Docker ve Docker Compose, yaklaşık 4 GB boş bellek.

```sh
git clone https://github.com/ayberkaarda/Counterpost.git
cd Counterpost
docker compose up --build --wait
```

http://localhost:8090 adresini açın. `operator` kullanıcısıyla (parola `operator`) ya da yalnızca okuyabilen `auditor` kullanıcısıyla (parola `auditor`) giriş yapın. Sistem örnek veriyle başlar.

API http://localhost:8080 adresinde, belgeleri http://localhost:8080/docs adresindedir.

```sh
# Tutarlar en küçük birimde tam sayıdır: 25000, 250,00 EUR demektir
TOKEN=$(scripts/token.sh)
curl -X POST localhost:8080/v1/accounts -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -H "Idempotency-Key: $(uuidgen)" -d '{"id":"CUST-0001","currency":"EUR","name":"Örnek müşteri"}'
curl -X POST localhost:8080/v1/deposits -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -H "Idempotency-Key: $(uuidgen)" -d '{"accountId":"CUST-0001","amount":25000,"currency":"EUR"}'
curl -H "Authorization: Bearer $TOKEN" localhost:8080/v1/accounts/CUST-0001/entries
```

`docker compose down -v` her şeyi durdurur ve veriyi siler.

## Gözlemlenebilirlik

```sh
COUNTERPOST_TELEMETRY=true docker compose --profile observability up --build --wait
```

http://localhost:3000 adresindeki Grafana'da Counterpost adlı bir pano vardır: türüne göre işlemler, gecikme, bekleyen olaylar, tekrarlanan istekler, veritabanı bağlantıları. <img src="docs/images/grafana.png" alt="Yük altında Grafana panosu: bekleyen olaylar, başarısız ve tekrarlanan istekler, türüne göre işlemler, gecikme, duruma göre istekler ve veritabanı bağlantıları" width="900">

Tek bir iz HTTP isteğini, outbox'ı ve Kafka'nın arkasındaki tüketiciyi kapsar. Ayarlar, metrikler ve sorun çıktığında yapılacaklar: [docs/operations.md](docs/operations.md).

## Ölçümler

`load/run.sh` API'yi k6 ile yükler, ardından defteri SQL ile denetler. Aynı anda başka işler de yapan tek bir masaüstü bilgisayarda, 64 istemciyle 1.000 hesap arasındaki transferler saniyede 227 ile 1.012 istek arasında; her isteğin aynı takas hesabını kilitlediği yatırmalar 64 ile 207 arasında kaldı. Hiçbir istek başarısız olmadı, defter denetimlerinin hepsi sıfır çıktı. Yöntem, bütün sayılar ve onları sınırlayan etkenler: [docs/benchmarks.md](docs/benchmarks.md).

## Testleri çalıştırma

```sh
./gradlew build                        # servis: biçim, statik analiz, bütün testler; Docker gerekir
cd web && pnpm install
pnpm lint && pnpm test && pnpm build   # konsol
pnpm exec playwright test              # çalışan sisteme karşı konsol
```

`scripts/smoke.sh` çalışan bir sistemi dışarıdan sınar.

## CI

Her pull request şu işlerden geçmek zorundadır:

| İş | Denetim |
|---|---|
| `build` | Uyarıları hata sayan Error Prone, biçim; gerçek PostgreSQL ve Kafka ile birim, özellik, entegrasyon ve çökme testleri |
| `web` | Türler, lint, biçim, bileşen testleri, üretim derlemesi |
| `stack` | Dışarıdan bütün Compose sistemi: smoke testi, defteri denetleyen kısa yük testi, masaüstü ve telefonda erişilebilirlik denetimli tarayıcı testleri |
| `dependencies` | İki derlemenin kilitli bağımlılıklarındaki bilinen açıklar |

## Güvenlik notları

- `docker-compose.yml` ve deneme alanındaki parolalar örnektir. Başka yerde kullanmayın.
- Servis; bakiyeleri, kayıtları ve şemayı değiştiremeyen bir veritabanı rolüyle çalışır. Migration'lar ayrı bir süreçte, başka bir rolle çalışır.
- Compose portları yalnızca loopback adresinde açar. Sağlık ve metrikler yayımlanmayan ayrı bir porttadır.
- Konsol erişim belirtecini yalnızca bellekte tutar ve sıkı bir içerik güvenliği politikası kullanır.
- Kapsamlar defterin tamamı için geçerlidir. Son müşterilere belirteç vermeyin.

## Proje durumu

| Faz | Kapsam | Durum |
|---|---|---|
| 1 | Hesaplar, defter şeması, değişmez kurallar, para yatırma ve çekme, bakiyeler ve ekstreler | Tamam |
| 2 | Transferler, ters kayıtlar, idempotency, eşzamanlılık denetimi | Tamam |
| 3 | Blokeler, tahsilat, iptal, süre dolması, iadeler | Tamam |
| 4 | Outbox, Kafka olayları, idempotent tüketici | Tamam |
| 5 | Mutabakat, güvenlik, gözlemlenebilirlik, yük testleri | Tamam |
| 6 | Web konsolu | Tamam |

### Bilinen sınırlar

- Aynı hesaptaki işlemler sırayla yapılır. Çok fazla yatırma alan bir para birimi birden çok takas hesabı gerektirir.
- Bir ödeme bir kez tahsil edilebilir. Blokenin kalanı serbest bırakılır.
- Lideri olmayan tek bir Kafka bölümü, geri gelene kadar bütün yayını durdurur. Para hareket etmeye devam eder.
- Idempotency anahtarları 30 gün saklanır. Sonrasında aynı anahtar yeni bir istektir.
- Mutabakat, işlem kimliğine göre eşleştirir ve en çok 10 MB'lık dosya okur.

## Proje yapısı

```
domain/       para, yevmiye, ödeme ve mutabakat kuralları
server/       servis, migration'ları ve testleri
web/          konsol
deploy/       Keycloak deneme alanı, Grafana panosu
load/         k6 senaryoları ve defter denetimi
scripts/      örnek veri, smoke testi, erişim belirteci
docs/         mimari, olaylar, işletim, ölçümler, kararlar
```

## Belgeler

Belgeler İngilizcedir.

| Belge | İçerik |
|---|---|
| [docs/architecture.md](docs/architecture.md) | Modüller, işaret kuralı, bakiyeler, veritabanı kuralları, eşzamanlılık, hata senaryoları |
| [docs/events.md](docs/events.md) | Olaylar, sıraları ve teslim güvencesi |
| [docs/operations.md](docs/operations.md) | Portlar, ayarlar, metrikler ve sorun çıktığında yapılacaklar |
| [docs/benchmarks.md](docs/benchmarks.md) | Yük testleri: yöntem, sayılar ve onları sınırlayan etkenler |
| [docs/adr/](docs/adr/) | Karar kayıtları |

## Katkı

Issue ve pull request'ler memnuniyetle karşılanır. Önce yukarıdaki testleri çalıştırın. API değişikliği ayrıca yeni bir `docs/openapi.json` ve `web` içinde `pnpm api` gerektirir; eksikse bir test söyler. `main` dalındaki migration'lar asla değiştirilmez.

## Lisans

[MIT Lisansı](LICENSE) ile yayımlanmıştır.
