(imagePath) => {
    const scripts = [];
    new MutationObserver((records) => {
        for (const record of records) {
            for (const node of record.addedNodes) {
                if (node.nodeType !== Node.ELEMENT_NODE) continue;
                if (node.matches('script:not([src])')) scripts.push(node);
                scripts.push(...node.querySelectorAll('script:not([src])'));
            }
        }
    }).observe(document, { childList: true, subtree: true });

    const readList = (script) => {
        const combine = script.match(/codePointAt\(i\)\s*\+\s*([\w$]+)\s*\+\s*([\w$]+)\s*\)\s*&\s*255/);
        const mask = script.match(/charCodeAt\(i\s*%\s*[\w$]+\.length\)\s*\^\s*([\w$]+)/);
        const data = script.match(/JSON\.parse\((atob\([^;]*)\);/);
        if (!combine || !mask || !data) return null;
        const names = new Set([combine[1], combine[2], mask[1], ...data[1].match(/[\w$]+/g)]);
        const declarations = [...script.matchAll(/\b(?:var|let|const)\s+([\w$]+)\s*=\s*[^;]+;/g)]
            .filter((match) => names.has(match[1]))
            .map((match) => match[0])
            .join('\n');
        try {
            const terms = new Function('i', `${declarations}\nreturn [${combine[1]} + ${combine[2]}, ${mask[1]}];`);
            const list = new Function('i', `${declarations}\nreturn JSON.parse(${data[1]});`)(0);
            const length = Math.max(
                0,
                ...Object.values(list)
                    .flat()
                    .filter((value) => typeof value === 'string')
                    .map((value) => value.length),
            );
            return { data: list, terms: Array.from({ length }, (_, i) => terms(i)) };
        } catch {
            return null;
        }
    };

    let completeAt = 0;
    let solvedAt = 0;
    return () => {
        if (document.readyState !== 'complete') return null;
        const snapshot = (pageUrl) => ({
            url: location.href,
            html: document.documentElement.outerHTML,
            session: { ...sessionStorage },
            lists: scripts.map((node) => readList(node.textContent)).filter(Boolean),
            pageUrl,
        });
        if (document.querySelector('iframe[src*="player"]')) return snapshot(null);
        const image = performance
            .getEntriesByType('resource')
            .find((entry) => entry.name.includes(imagePath) && entry.responseStatus === 200);
        if (image) return snapshot(image.name);
        if (document.querySelector('.reading-content button[onclick*="reload"]')) return { ...snapshot(null), reload: true };
        const tokens = [...document.querySelectorAll('[name="cf-turnstile-response"]')];
        if (tokens.some((input) => !input.value)) {
            completeAt = 0;
            return null;
        }
        if (tokens.length) {
            solvedAt ||= Date.now();
            if (Date.now() - solvedAt > 3000) return { ...snapshot(null), reload: true };
        }
        completeAt ||= Date.now();
        return Date.now() - completeAt > 20000 ? snapshot(null) : null;
    };
}
