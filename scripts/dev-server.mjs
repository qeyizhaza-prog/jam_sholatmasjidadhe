import http from "node:http";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const ROOT_DIR = path.resolve(__dirname, "..");
const DISPLAY_DIR = path.resolve(ROOT_DIR, "tv-receiver", "src", "main", "assets", "display");
const TV_APK = path.resolve(ROOT_DIR, "tv-receiver", "build", "outputs", "apk", "debug", "tv-receiver-debug.apk");
const ADMIN_APK = path.resolve(ROOT_DIR, "mobile-admin", "build", "outputs", "apk", "debug", "mobile-admin-debug.apk");
const PORT = Number(process.env.PORT) || 5173;

const MIME_TYPES = {
  ".html": "text/html; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".js": "application/javascript; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".png": "image/png",
  ".webp": "image/webp",
  ".svg": "image/svg+xml",
  ".mp4": "video/mp4",
  ".ico": "image/x-icon",
  ".apk": "application/vnd.android.package-archive"
};

function getLanIp() {
  const nets = os.networkInterfaces();
  for (const name of Object.keys(nets)) {
    for (const net of nets[name] || []) {
      if (net.family === "IPv4" && !net.internal) {
        return net.address;
      }
    }
  }
  return "localhost";
}

function sendFile(res, filePath, downloadName = null) {
  fs.stat(filePath, (err, stat) => {
    if (err || !stat.isFile()) {
      res.writeHead(404, { "Content-Type": "text/plain; charset=utf-8" });
      res.end("File tidak ditemukan. Pastikan APK sudah di-build.");
      return;
    }
    const ext = path.extname(filePath).toLowerCase();
    const headers = {
      "Content-Type": MIME_TYPES[ext] || "application/octet-stream",
      "Content-Length": stat.size,
      "Cache-Control": "no-cache"
    };
    if (downloadName) {
      headers["Content-Disposition"] = `attachment; filename="${downloadName}"`;
    }
    res.writeHead(200, headers);
    fs.createReadStream(filePath).pipe(res);
  });
}

const server = http.createServer((req, res) => {
  const urlPath = (req.url || "/").split("?")[0];

  if (urlPath === "/download" || urlPath === "/download/") {
    const tvSize = fs.existsSync(TV_APK) ? (fs.statSync(TV_APK).size / (1024 * 1024)).toFixed(1) + " MB" : "Belum di-build";
    const adminSize = fs.existsSync(ADMIN_APK) ? (fs.statSync(ADMIN_APK).size / (1024 * 1024)).toFixed(1) + " MB" : "Belum di-build";
    const html = `<!DOCTYPE html>
<html lang="id">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>Download APK — Masjid Digital</title>
  <style>
    body { font-family: system-ui, sans-serif; background: #0f172a; color: #f8fafc; margin: 0; padding: 24px; display: flex; justify-content: center; }
    .wrap { max-width: 480px; width: 100%; }
    h1 { font-size: 1.5rem; margin-bottom: 6px; }
    p { color: #cbd5e1; font-size: 0.95rem; line-height: 1.5; }
    .card { background: #1e293b; border: 1px solid #334155; border-radius: 14px; padding: 18px; margin-top: 16px; }
    .btn { display: block; text-align: center; text-decoration: none; padding: 14px; border-radius: 10px; font-weight: 700; color: #fff; margin-top: 10px; }
    .btn-admin { background: #157a3c; }
    .btn-tv { background: #0b74e5; }
    .meta { font-size: 0.85rem; color: #94a3b8; margin-top: 4px; }
  </style>
</head>
<body>
  <div class="wrap">
    <h1>Masjid Digital — Download APK</h1>
    <p>Install aplikasi sesuai perangkat Anda, lalu pastikan HP & TV Box berada di Wi-Fi / Hotspot yang sama.</p>
    <div class="card">
      <strong>1. Aplikasi HP Admin</strong>
      <div class="meta">Untuk mengelola jadwal sholat, pengumuman, foto/video & sinkronisasi (${adminSize})</div>
      <a class="btn btn-admin" href="/download/mobile-admin.apk">Download Mobile Admin APK</a>
    </div>
    <div class="card">
      <strong>2. Aplikasi Android TV Box</strong>
      <div class="meta">Untuk tampilan layar TV masjid & penerima sinkronisasi (${tvSize})</div>
      <a class="btn btn-tv" href="/download/tv-receiver.apk">Download TV Receiver APK</a>
    </div>
  </div>
</body>
</html>`;
    res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
    res.end(html);
    return;
  }

  if (urlPath === "/download/tv-receiver.apk") {
    return sendFile(res, TV_APK, "masjid-digital-tv-receiver.apk");
  }
  if (urlPath === "/download/mobile-admin.apk") {
    return sendFile(res, ADMIN_APK, "masjid-digital-mobile-admin.apk");
  }

  const relativePath = urlPath === "/" ? "index.html" : urlPath.replace(/^\/+/, "");
  const filePath = path.resolve(DISPLAY_DIR, relativePath);
  if (!filePath.startsWith(DISPLAY_DIR)) {
    res.writeHead(403, { "Content-Type": "text/plain" });
    res.end("Forbidden");
    return;
  }
  sendFile(res, filePath);
});

server.listen(PORT, "0.0.0.0", () => {
  const ip = getLanIp();
  console.log(`\n  Masjid Digital — Local Preview & APK Download`);
  console.log(`  ➜  Preview TV   : http://localhost:${PORT}/`);
  console.log(`  ➜  Download APK : http://${ip}:${PORT}/download  (buka di browser HP / TV Box)\n`);
});
