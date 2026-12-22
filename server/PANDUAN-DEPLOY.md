# Panduan Deploy Publik — MuseTerm Sync Server v3.0

Server ini memungkinkan aplikasi **MuseTerm Android** berjalan secara **online dan publik** untuk banyak client dengan akun yang berbeda-beda:
- Setiap client mendaftar/login dengan `username` + `password` sendiri (`PBKDF2-HMAC-SHA256`).
- Daftar akun Muse AI (`/api/accounts`) **terisolasi per user** (Client A tidak bisa melihat daftar akun Client B).
- Room chat (`/api/messages?room=global`) dapat dipakai bersama oleh semua client (bisa bikin room custom seperti `#tim-1`, `#riset`, dll.).
- Password dan cookie `muse.ai` **tidak pernah** dikirim ke server — tetap terisolasi lokal di masing-masing HP.

---

## Opsi 1: Deploy Gratis ke Render (Paling Mudah)

1. Push folder `server/` (beserta `render.yaml`, `requirements.txt`, `server.py`) ke repo GitHub Anda (mis. repo `muse-akun-sync` atau repo baru).
2. Buka Render Dashboard → **New** → **Blueprint** → pilih repo tersebut.
3. Render otomatis membuat:
   - Web Service: `museterm-sync` (HTTPS publik, mis. `https://museterm-sync.onrender.com`)
   - Database PostgreSQL: `museterm-db`
4. Setelah status **Live**, cek di browser:
   ```
   https://<domain-anda>.onrender.com/health
   ```
   Harus muncul: `{"ok": true, "service": "museterm-sync", "version": "3.0", "storage": "postgres", "registration": true}`.
5. **Catatan penting:** Postgres gratis Render kedaluwarsa ±30 hari. Untuk penggunaan jangka panjang tanpa kedaluwarsa, gunakan Neon.tech / Supabase Postgres gratis lalu isi env `DATABASE_URL` secara manual.

## Opsi 2: Deploy dengan Docker (Railway / Fly.io / VPS)

```bash
docker build -t museterm-sync ./server
docker run -d -p 8787:8787 \
  -e ALLOW_REGISTRATION=true \
  -e DATABASE_URL="postgres://..." \
  museterm-sync
```

*(Tanpa `DATABASE_URL`, server otomatis memakai SQLite lokal `museterm.db`.)*

## Menggunakan di Aplikasi Android MuseTerm

1. Buka tab **`~/sync`** di aplikasi **MuseTerm**.
2. Masukkan URL server HTTPS Anda (mis. `https://museterm-sync.onrender.com`).
3. Tekan **`$ ping /health`** untuk memastikan server online (`[OK] service=museterm-sync v3.0`).
4. Isi `username`, `password` (min 8 karakter), dan `display name`, lalu tekan **`$ register`** (atau **`$ login`** jika sudah punya akun).
5. Gunakan **`$ pull`** / **`$ push`** untuk menyinkronkan daftar akun pribadi Anda, dan buka tab **`~/chat`** untuk berinteraksi dengan semua client lain!
