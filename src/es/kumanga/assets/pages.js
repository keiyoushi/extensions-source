(() => {
    if (!window.Alpine) return null;
    const forAttr = window.Alpine.prefixed('for');
    const bindAttr = window.Alpine.prefixed('bind:');
    const findImg = (root) =>
        root.querySelector('img') ?? [...root.querySelectorAll('template')].map((t) => findImg(t.content)).find(Boolean);
    const isShown = (img) => img.checkVisibility?.({ checkOpacity: true, checkVisibilityCSS: true }) ?? img.getClientRects().length > 0;
    const lists = [...document.querySelectorAll(`template[${CSS.escape(forAttr)}]`)]
        .map((loop) => {
            const binding = [...(findImg(loop.content)?.attributes ?? [])].find(
                (a) => (a.name.startsWith(':') || a.name.startsWith(bindAttr)) && a.name.endsWith('src'),
            );
            const [, item, index, list] =
                loop.getAttribute(forAttr).match(/^\s*\(?\s*([\w$]+)\s*(?:,\s*([\w$]+))?\s*\)?\s+(?:in|of)\s+([\s\S]+)$/) ?? [];
            if (!binding || !list) return null;
            const items = window.Alpine.evaluate(loop, list);
            if (!Array.isArray(items) || items.length === 0) return null;
            const pages = [...items].map((value, i) =>
                window.Alpine.evaluate(loop, binding.value, { scope: { [item]: value, ...(index ? { [index]: i } : {}) } }),
            );
            const srcAttr = binding.name.slice(binding.name.indexOf(':') + 1);
            const shown = [...loop.parentElement.querySelectorAll('img')].filter(isShown).map((img) => img.getAttribute(srcAttr));
            return pages.every((src) => shown.includes(src)) ? pages : null;
        })
        .filter(Boolean);
    const [pages] = lists;
    return lists.length === 1 && pages.every((src) => typeof src === 'string') && new Set(pages).size === pages.length ? pages : null;
})()
