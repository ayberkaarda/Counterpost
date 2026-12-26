<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo-dark.svg">
  <img src="docs/images/logo.svg" alt="Counterpost" width="360">
</picture>

**Bakiyeleri her zaman yalnızca eklenebilen çift kayıtlı bir deftere dayanan ödeme servisi.**

[English](README.md) | Türkçe

[![CI](https://github.com/ayberkaarda/Counterpost/actions/workflows/ci.yml/badge.svg)](https://github.com/ayberkaarda/Counterpost/actions/workflows/ci.yml)
[![Lisans: MIT](https://img.shields.io/badge/lisans-MIT-blue.svg)](LICENSE)

</div>

> **Yapım aşamasında.** Bugün nelerin çalıştığı [proje durumunda](#proje-durumu) yazıyor. Aşağıda anlatılan her şey yazıldı ve test edildi.

## Hızlı başlangıç

**Gerekenler:** Docker ve Docker Compose.

```sh
git clone https://github.com/ayberkaarda/Counterpost.git
cd Counterpost
docker compose up --build --wait
docker compose run --rm seed   # örnek veri
```

Compose ayrıca `operator`/`operator` ve `auditor`/`auditor` deneme kullanıcılarıyla Keycloak'u başlatır. `scripts/smoke.sh` çalışan sistemi dışarıdan sınar.

API http://localhost:8080 adresinde, belgeleri http://localhost:8080/docs adresinde açılır.

```sh
# Tutarlar en küçük birimde tam sayıdır: 25000, 250,00 EUR demektir
TOKEN=$(scripts/token.sh)
curl -X POST localhost:8080/v1/accounts -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -H "Idempotency-Key: $(uuidgen)" \
  -d '{"id":"CUST-0001","currency":"EUR","name":"Örnek müşteri"}'
curl -X POST localhost:8080/v1/deposits -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -H "Idempotency-Key: $(uuidgen)" \
  -d '{"accountId":"CUST-0001","amount":25000,"currency":"EUR"}'
curl -H "Authorization: Bearer $TOKEN" localhost:8080/v1/accounts/CUST-0001/entries
```

## Testleri çalıştırma

```sh
./gradlew build
```

Entegrasyon testleri PostgreSQL'i Testcontainers ile başlatır, bu yüzden Docker çalışıyor olmalıdır.

## Proje durumu

| Faz | Kapsam | Durum |
|---|---|---|
| 1 | Hesaplar, defter şeması, değişmez kurallar, para yatırma ve çekme, bakiyeler ve ekstreler | Tamam |
| 2 | Transferler, ters kayıtlar, idempotency, eşzamanlılık denetimi | Tamam |
| 3 | Blokeler, tahsilat, iptal, süre dolması, iadeler | Tamam |
| 4 | Outbox, Kafka olayları, idempotent tüketici | Tamam |
| 5 | Mutabakat, güvenlik, gözlemlenebilirlik, yük testleri | Tamam |
| 6 | Web konsolu | Planlandı |

## Belgeler

| Belge | İçerik |
|---|---|
| [docs/architecture.md](docs/architecture.md) | Modüller, işaret kuralı, bakiyeler, veritabanı kuralları, eşzamanlılık, hata senaryoları |
| [docs/events.md](docs/events.md) | Olaylar, sıraları ve teslim güvencesi |
| [docs/operations.md](docs/operations.md) | Portlar, ayarlar, metrikler ve sorun çıktığında yapılacaklar |
| [docs/benchmarks.md](docs/benchmarks.md) | Yük testleri: yöntem, sayılar ve onları sınırlayan etkenler |
| [docs/adr/](docs/adr/) | Karar kayıtları |

## Lisans

[MIT Lisansı](LICENSE) ile yayımlanmıştır.
