(async () => {
    const pass = window.__DCN_PASS_NAME__;
    const reject = window.__DCN_REJECT_NAME__;
    if (!pass || !reject) return;

    const CAPTURED = window.__dcnCaptured || [];

    const OUTPUT_MIME = "image/webp";
    const OUTPUT_QUALITY = 0.9;

    const RETRIES = 10;
    const RETRY_DELAY_MS = 800;

    const CAPTURE_POLLS = 30;
    const CAPTURE_POLL_DELAY_MS = 100;

    const ALLOW_TIMEOUT_MS = 10000;

    const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
    let lastError = null;

    const findReader = () => document.querySelector("[data-cipher-path]");

    const collectImages = (root) => {
        const images = [...root.querySelectorAll("img[data-index]")];
        if (!images.length) return null;
        const pages = images
            .sort((a, b) => Number(a.dataset.index) - Number(b.dataset.index))
            .map((img) => img.dataset.src || img.getAttribute("src") || "")
            .filter((src) => /^https?:/.test(src));
        return pages.length ? pages : null;
    };

    const isProtected = (root) => Boolean(root.dataset.cipherDecoder && root.dataset.cipherPath);

    const loadImage = async (src) => {
        const response = await fetch(src);
        if (!response.ok) throw new Error("image " + response.status);
        const url = URL.createObjectURL(await response.blob());
        try {
            return await new Promise((resolve, reject) => {
                const img = new Image();
                img.onload = () => resolve(img);
                img.onerror = () => reject(new Error("image load failed"));
                img.src = url;
            });
        } finally {
            URL.revokeObjectURL(url);
        }
    };

    const paintPage = async (reader, page) => {
        const img = await loadImage(page.src);
        const canvas = document.createElement("canvas");
        await reader.paint(canvas, img, page.key);
        if (!canvas.width || !canvas.height) throw new Error("paint produced an empty canvas");
        return canvas.toDataURL(OUTPUT_MIME, OUTPUT_QUALITY);
    };

    const waitForHostAllow = () =>
        new Promise((resolve) => {
            const timer = setTimeout(resolve, ALLOW_TIMEOUT_MS);
            window.__dcnAllow = () => {
                clearTimeout(timer);
                resolve();
            };
        });

    const readCipher = async (root) => {
        const decoder = root.dataset.cipherDecoder;
        const path = root.dataset.cipherPath;
        if (!decoder || !path) return null;

        const module = await import(new URL(decoder, document.baseURI).href);
        const reader = module.default;
        if (!reader || typeof reader.open !== "function") {
            lastError = "decoder has no open()";
            return null;
        }

        const pages = await reader.open(path, async (suffix) => {
            for (let i = 0; i < CAPTURE_POLLS; i++) {
                const hit = CAPTURED.find((entry) => entry.url.endsWith(suffix));
                if (hit) return JSON.parse(hit.body);
                await sleep(CAPTURE_POLL_DELAY_MS);
            }
            throw new Error("no captured response for " + suffix);
        });
        if (!Array.isArray(pages) || !pages.length) {
            lastError = "decoder returned no pages";
            return null;
        }

        const entries = pages.map((page) => ({
            src: String((page && page.src) || ""),
            key: (page && page.key) || null,
        }));

        if (!entries.some((entry) => entry.key)) {
            return entries.map((entry) => ({ src: entry.src, data: null }));
        }
        if (typeof reader.paint !== "function") {
            lastError = "decoder has no paint()";
            return null;
        }

        pass(JSON.stringify({ phase: "list", p: entries }));
        await waitForHostAllow();

        const out = [];
        for (const entry of entries) {
            if (!entry.src || !entry.key) {
                out.push({ src: entry.src, data: null });
                continue;
            }
            out.push({ src: entry.src, data: await paintPage(reader, entry) });
        }
        return out;
    };

    const attempt = async () => {
        const root = findReader();
        if (root && isProtected(root)) {
            try {
                const cipher = await readCipher(root);
                return cipher ? JSON.stringify({ phase: "done", p: cipher }) : null;
            } catch (e) {
                if (e && e.code === "login_required") return JSON.stringify({ error: "login" });
                lastError = String((e && e.message) || e);
                return null;
            }
        }

        const pages = collectImages(document);
        return pages ? JSON.stringify({ phase: "done", p: pages.map((src) => ({ src, data: null })) }) : null;
    };

    for (let i = 0; i < RETRIES; i++) {
        try {
            const payload = await attempt();
            if (payload) {
                pass(payload);
                return;
            }
        } catch (e) {
            lastError = String((e && e.message) || e);
        }
        await sleep(RETRY_DELAY_MS);
    }
    pass(JSON.stringify({ error: "empty", detail: lastError }));
})();
