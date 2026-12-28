(() => {
    if (document.readyState !== 'complete') return null;

    const mangaId = __MANGA_ID__;
    const expectedTotal = __EXPECTED_TOTAL__;
    const prefix = `/manga/${mangaId}/capitulo/`;
    const isShown = (el) =>
        el.checkVisibility?.({ checkOpacity: true, checkVisibilityCSS: true }) ?? el.getClientRects().length > 0;

    if (typeof window.load_other_chapters === 'function' && !window.__kmCalledLoader) {
        window.__kmCalledLoader = true;
        try {
            window.load_other_chapters();
        } catch (_) {}
    } else if (!window.__kmClickedBtn) {
        const btn = document.querySelector('#otherChapters, button[onclick*="chapter" i], button.btn-more, button:has(.fa-plus)')
            ?? [...document.querySelectorAll('button, a')].find((el) => /ver\s+todo|mostrar\s+m[aá]s|cargar/i.test(el.textContent));
        if (btn && isShown(btn)) {
            window.__kmClickedBtn = true;
            try {
                btn.click();
            } catch (_) {}
        }
    }

    const seen = new Set();
    const chapters = [];
    for (const a of document.querySelectorAll(`a[href*="${prefix}"]`)) {
        if (!isShown(a)) continue;
        let pathname;
        try {
            pathname = new URL(a.href, location.href).pathname;
        } catch (_) {
            continue;
        }
        if (!pathname.startsWith(prefix) || seen.has(pathname)) continue;
        seen.add(pathname);

        const walker = document.createTreeWalker(a, NodeFilter.SHOW_TEXT);
        const parts = [];
        let node;
        while ((node = walker.nextNode())) {
            const text = node.textContent.trim();
            if (!text) continue;
            const parent = node.parentElement;
            if (parent && !isShown(parent)) continue;
            parts.push(text.replace(/:$/, '').trim());
        }
        const rawNum = pathname.split('/').filter(Boolean).pop() ?? '';
        const name = (parts.length >= 2 && /^cap[ií]tulo$/i.test(parts[0]) && /^\d+(?:\.\d+)?$/.test(parts[1]))
            ? [`${parts[0]} ${parts[1]}`, ...parts.slice(2)].join(': ')
            : (parts.join(': ') || `Capítulo ${rawNum}`);
        chapters.push({ url: pathname, name, number: rawNum });
    }

    return chapters.length >= expectedTotal ? chapters : null;
})()
