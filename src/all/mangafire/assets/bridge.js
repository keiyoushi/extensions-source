(async () => {
  // The site signs API requests and encrypts replies in an obfuscated module; run its own axios instance and hooks
  const polyfill = [...document.querySelectorAll('link[rel=modulepreload]')]
    .map((link) => link.href)
    .find((url) => /\/polyfill-[^/]+\.js$/.test(url));
  if (!polyfill) throw new Error('MangaFire site script not found');
  const m = await import(polyfill);
  const api = m.c.create({ baseURL: '/api/v2', withCredentials: true, headers: { Accept: 'application/json' } });
  api.interceptors.request.use((config) => m.a(config, (c) => api.getUri(c)));
  api.interceptors.response.use((response) => m.r(response));
  const results = await Promise.all(__PATHS__.map((path) => api.get(path).then(
    (response) => ({ status: response.status, data: response.data }),
    (e) => ({ status: e?.response?.status ?? 0, data: e?.response?.data ?? null, error: String(e?.message ?? e) }),
  )));
  window.mfBridge.postMessage(JSON.stringify({ results }));
})().catch((e) => window.mfBridge.postMessage(JSON.stringify({ error: String(e?.message ?? e) })));
