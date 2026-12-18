(function (slug, chapter, lang, cdnHost, step) {
    const SKIP = new Set(['return', 'child', 'sibling', 'alternate', '_owner', 'stateNode', 'ref']);
    const MAX_DEPTH = 5;
    const ZOOM = '0.05';

    function fields(value) {
        const out = {};
        for (const name of Object.getOwnPropertyNames(value)) {
            const descriptor = Object.getOwnPropertyDescriptor(value, name);
            if (descriptor && 'value' in descriptor) out[name] = descriptor.value;
        }
        return out;
    }

    function isThisChapter(value, withSlug) {
        const values = Object.values(value).map(String);
        return values.includes(chapter) && values.includes(lang) && (!withSlug || values.includes(slug));
    }

    function pageUrls(value) {
        if (!Array.isArray(value.images) || value.images.length === 0) return null;
        const urls = value.images.map((image) => (image && typeof image === 'object' ? fields(image).url : null));
        if (!urls.every((url) => typeof url === 'string')) return null;
        if (urls.every((url) => url.includes('/api/cdn/p/'))) return null;
        return isThisChapter(value, true) ? urls : null;
    }

    function isPointsLock(value) {
        return typeof value.price === 'number' && 'balance' in value && isThisChapter(value, false);
    }

    function isDenial(value) {
        return typeof value.reason === 'string' && typeof value.message === 'string';
    }

    function find(root) {
        const found = {};
        const seen = new Map();

        function scan(value, depth) {
            if (!value || typeof value !== 'object' || depth > MAX_DEPTH || seen.get(value) <= depth) return;
            seen.set(value, depth);
            let own;
            // Other frames' windows throw on access
            try {
                if (value instanceof Node) return;
                own = fields(value);
                if (own.$$typeof) return;
            } catch {
                return;
            }
            if (!Array.isArray(value)) {
                if (!found.pages) found.pages = pageUrls(own);
                if (!found.lock && isPointsLock(own)) found.lock = own;
                if (!found.denial && isDenial(own)) found.denial = own;
            }
            for (const [key, child] of Object.entries(own)) {
                if (!SKIP.has(key)) scan(child, depth + 1);
            }
        }

        const fibers = [root];
        while (fibers.length && !found.pages) {
            const fiber = fields(fibers.pop());
            scan(fiber.memoizedProps, 0);
            for (let hook = fiber.memoizedState; hook && typeof hook === 'object';) {
                const own = fields(hook);
                if (!('next' in own)) break;
                scan(own.memoizedState, 0);
                hook = own.next;
            }
            if (fiber.sibling) fibers.push(fiber.sibling);
            if (fiber.child) fibers.push(fiber.child);
        }
        return found;
    }

    const body = fields(document.body);
    const key = Object.keys(body).find((name) => name.startsWith('__reactFiber$'));
    if (!key) return { check: false };
    let root = body[key];
    for (let parent = fields(root).return; parent; parent = fields(parent).return) root = parent;

    const found = find(root);
    if (found.pages) {
        const page = document.documentElement;
        page.style.zoom = ZOOM;
        window.scrollTo({ top: step * window.innerHeight, behavior: 'instant' });
        const bottom = step * window.innerHeight >= page.scrollHeight;
        const veils = performance
            .getEntriesByType('resource')
            .filter((entry) => entry.initiatorType !== 'img' && new URL(entry.name).host === cdnHost)
            .map((entry) => entry.name);
        return { pages: found.pages, veils, bottom };
    }
    if (found.lock) return { price: found.lock.price, balance: found.lock.balance };
    if (found.denial) return { reason: found.denial.reason, message: found.denial.message };

    const visible = (selector) =>
        [...document.querySelectorAll(selector)].some((widget) => (widget.parentElement || widget).getBoundingClientRect().height > 0);
    const puzzle = 'iframe[src*="hcaptcha"][src*="frame=challenge"]';
    const puzzleOpen = [...document.querySelectorAll(puzzle)].some((frame) => frame.getBoundingClientRect().height > 0);
    const turnstile = visible('input[name="cf-turnstile-response"]');
    return {
        check: turnstile || puzzleOpen || visible('textarea[name="h-captcha-response"], iframe[src*="hcaptcha"]'),
        turnstile,
        area: puzzleOpen ? puzzle : null,
    };
})
