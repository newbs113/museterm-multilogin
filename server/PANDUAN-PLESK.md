# Panduan Deploy Online di Plesk (IDCloudHost `sgz99.cloudhost.id:8443`)

Server **MuseTerm Sync v3.0** (`server.py` + `passenger_wsgi.py`) siap dijalankan langsung di **Plesk** tanpa perlu root maupun migrasi ke platform lain.

> **Penting:** Untuk keamanan, jangan pernah membagikan password login Plesk di chat. Lakukan langkah upload/konfigurasi langsung dari browser Anda di panel Plesk.

---

## Persiapan di Plesk

1. Login ke Plesk (`https://sgz99.cloudhost.id:8443/login_up.php`).
2. Buat subdomain khusus API (disarankan), misalnya: **`api.domainanda.com`** (atau pakai domain utama Anda).
3. Pastikan **SSL/TLS Certificate (Let's Encrypt)** sudah aktif agar URL berawalan **`https://`** (aplikasi MuseTerm mewajibkan HTTPS demi keamanan).

---

## Opsi A — Deploy via Git / File Manager + Python WSGI (Paling Mudah)

1. Upload isi folder `server/` (`server.py`, `passenger_wsgi.py`, `requirements.txt`) ke folder aplikasi subdomain Anda di Plesk (misalnya `/api.domainanda.com/server`), **atau** gunakan menu **Git** di Plesk untuk clone repo:
   ```
   https://github.com/newbs113/museterm-multilogin.git
   ```
2. Jika tersedia menu **Python** / **Phusion Passenger** di subdomain:
   - **Application root:** `api.domainanda.com/server`
   - **Application startup file:** `passenger_wsgi.py`
   - **Application Entry point:** `application`
   - **Python version:** 3.9+ / 3.10+ / 3.11+ / 3.12+
   - Environment variables (opsional):
     - `ALLOW_REGISTRATION=true`
     - `DATABASE_URL` (kosongkan untuk memakai SQLite `museterm.db` bawaan, atau isi URL PostgreSQL bila tersedia)
3. Klik **Restart App / Enable**.

## Opsi B — Deploy via Docker (Jika ekstensi Docker aktif di Plesk)

1. Upload folder `server/` (beserta `Dockerfile`).
2. Build & jalankan container dengan port internal `8787` di-mapping ke proxy domain Anda (`https://api.domainanda.com` → `http://127.0.0.1:8787`).

## Opsi C — Deploy via SSH + Nginx Reverse Proxy (VPS)

```bash
git clone https://github.com/newbs113/museterm-multilogin.git
cd museterm-multilogin/server
PORT=8787 ALLOW_REGISTRATION=true python3 server.py
```

Lalu di Plesk → **Apache & nginx Settings → Additional nginx directives**:
```nginx
location / {
    proxy_pass http://127.0.0.1:8787;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
}
```

---

## Verifikasi Online

Buka di browser:
```
https://api.domainanda.com/health
```
Respon yang benar:
```json
{"ok": true, "service": "museterm-sync", "version": "3.0", "storage": "sqlite", "registration": true}
```

Setelah aktif, kirim domain HTTPS publik Anda (bukan URL login Plesk) jika Anda ingin saya **menanamkan default URL tersebut ke dalam APK `MuseTerm-v1.0.1.apk`** dan mempublishnya ke GitHub Releases!
