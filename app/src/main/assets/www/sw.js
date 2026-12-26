const CACHE_VERSION = "capymusic-shell-v35";
const IMG_CACHE = "capymusic-img-v1";
const APP_SHELL = [
  "/",
  "/index.html",
  "/tw.css?v=35",
  "/vendor/lucide.min.js",
  "/manifest.json",
  "/firebase-config.js",
  "/icons/icon.svg",
  "/icons/favicon-32.png",
  "/icons/apple-touch-icon.png",
  "/icons/icon-192.png",
  "/icons/icon-512.png",
  "/icons/icon-maskable-512.png",
  "/icons/onsen.webp",
  "/icons/meadow.webp"
];

function fetchWithTimeout(req, init, ms) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error("timeout")), ms);
    fetch(req, init).then(
      (res) => { clearTimeout(timer); resolve(res); },
      (err) => { clearTimeout(timer); reject(err); }
    );
  });
}

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches.open(CACHE_VERSION).then((cache) => cache.addAll(APP_SHELL)).catch(() => {})
  );
  self.skipWaiting();
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(
        keys
          .filter((k) => k !== CACHE_VERSION && k !== IMG_CACHE)
          .map((k) => caches.delete(k))
      )
    )
  );
  self.clients.claim();
});

self.addEventListener("fetch", (event) => {
  const req = event.request;
  if (req.method !== "GET") return;

  const url = new URL(req.url);

  // Runtime cache for album thumbnails so offline library keeps its covers
  if (url.hostname === "i.ytimg.com") {
    event.respondWith(
      caches.open(IMG_CACHE).then(async (cache) => {
        const cached = await cache.match(req);
        if (cached) return cached;
        try {
          const res = await fetchWithTimeout(req, undefined, 4500);
          if (res && (res.ok || res.type === "opaque")) {
            cache.put(req, res.clone()).catch(() => {});
          }
          return res;
        } catch {
          return caches.match("/icons/onsen.webp");
        }
      })
    );
    return;
  }

  // Never intercept cross-origin audio streams, APIs, Firebase Auth/Firestore, or Worker endpoints
  if (url.origin !== self.location.origin) return;
  if (url.pathname.startsWith("/__/")) return;

  // Network-first with 2.8s timeout for HTML & config so offline/slow boot is instant
  if (
    req.mode === "navigate" ||
    url.pathname === "/" ||
    url.pathname.endsWith(".html") ||
    url.pathname === "/firebase-config.js"
  ) {
    event.respondWith(
      fetchWithTimeout(req, { cache: "no-store" }, 2800)
        .then((res) => {
          if (res && res.ok) {
            const copy = res.clone();
            caches.open(CACHE_VERSION).then((cache) => cache.put(req, copy)).catch(() => {});
          }
          return res;
        })
        .catch(() =>
          caches.match(req, { ignoreSearch: true })
            .then((cached) => cached || caches.match("/index.html") || caches.match("/"))
        )
    );
    return;
  }

  // Cache-first for static app shell (tw.css, lucide.min.js, icons, manifest)
  event.respondWith(
    caches.match(req).then((cached) => {
      if (cached) return cached;
      return fetch(req)
        .then((res) => {
          if (res && res.ok) {
            const copy = res.clone();
            caches.open(CACHE_VERSION).then((cache) => cache.put(req, copy)).catch(() => {});
          }
          return res;
        })
        .catch(() => caches.match(req, { ignoreSearch: true }));
    })
  );
});
