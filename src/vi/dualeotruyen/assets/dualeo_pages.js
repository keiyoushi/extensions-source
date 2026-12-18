(pass, reject) => {
    const TIMING = {
        pollMs: 100,
        slotTimeoutMs: 5000,
        scrollSettleMs: 120,
        totalTimeoutMs: 45000,
    };

    const SLOT_SELECTOR = "img, canvas";

    const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
    const startedAt = Date.now();
    const isHttp = (value) => typeof value === "string" && /^https?:\/\//i.test(value);
    const classTokens = (element) => (element.className || "").toString().split(/\s+/).filter(Boolean);

    const signatureOf = (element) => element.tagName + "|" + classTokens(element).sort().join(" ");

    const isVisible = (element) => {
        const style = getComputedStyle(element);
        if (style.display === "none" || style.visibility === "hidden" || style.opacity === "0") return false;
        const rect = element.getBoundingClientRect();
        return rect.width > 0 && rect.height > 0;
    };

    const findContainer = () => {
        let best = null;
        let bestCount = 1;
        document.querySelectorAll(SLOT_SELECTOR).forEach((element) => {
            const parent = element.parentElement;
            if (!parent || parent === document.body || parent === document.documentElement) return;
            const count = parent.querySelectorAll(SLOT_SELECTOR).length;
            if (count > bestCount) {
                best = parent;
                bestCount = count;
            }
        });
        return best;
    };

    const resolvedUrl = (element) => {
        let fallback = null;
        for (const name of Object.getOwnPropertyNames(element)) {
            let value;
            try {
                value = element[name];
            } catch (e) {
                continue;
            }
            if (value instanceof URL && isHttp(value.href)) value = value.href;
            if (!isHttp(value)) continue;
            if (/url/i.test(name)) return value;
            fallback = fallback || value;
        }
        if (fallback) return fallback;

        const names = element.getAttributeNames();
        const ordered = names.filter((name) => name === "src" || name === "srcset")
            .concat(names.filter((name) => name !== "src" && name !== "srcset"));
        for (const name of ordered) {
            const value = element.getAttribute(name);
            if (name === "srcset") {
                const first = (value || "").split(",")[0].trim().split(/\s+/)[0];
                if (isHttp(first)) return first;
            } else if (isHttp(value)) {
                return value;
            }
        }
        return null;
    };

    const pageSlots = (container) => {
        const groups = new Map();
        const slots = Array.from(container.querySelectorAll(SLOT_SELECTOR));
        slots.forEach((element) => {
            if (!isVisible(element)) return;
            const signature = signatureOf(element);
            groups.set(signature, (groups.get(signature) || 0) + 1);
        });
        return slots.filter((element) => isVisible(element) && (groups.get(signatureOf(element)) || 0) > 1);
    };

    const walk = async () => {
        let container = null;
        while (!container && Date.now() - startedAt < TIMING.totalTimeoutMs) {
            container = findContainer();
            if (!container) await sleep(TIMING.pollMs);
        }
        if (!container) throw new Error("reader container not found");

        const slots = pageSlots(container);
        if (!slots.length) throw new Error("reader has no page slots");

        let unresolved = 0;
        for (const element of slots) {
            if (Date.now() - startedAt > TIMING.totalTimeoutMs) break;
            if (resolvedUrl(element)) continue;
            element.scrollIntoView({ block: "center" });
            const waitedAt = Date.now();
            while (!resolvedUrl(element) && Date.now() - waitedAt < TIMING.slotTimeoutMs) {
                await sleep(TIMING.pollMs);
            }
            if (!resolvedUrl(element)) unresolved++;
            await sleep(TIMING.scrollSettleMs);
        }

        const finalContainer = findContainer() || container;
        const pages = [];
        let misses = 0;
        for (const element of pageSlots(finalContainer)) {
            const url = resolvedUrl(element);
            if (url) {
                pages.push(url);
            } else {
                misses++;
            }
        }
        if (!pages.length) {
            throw new Error(
                "no pages resolved (slots=" + slots.length +
                ", unresolved=" + unresolved +
                ", misses=" + misses +
                ", elapsed=" + (Date.now() - startedAt) + "ms)",
            );
        }
        pass(JSON.stringify({
            pages,
            slots: finalContainer.querySelectorAll(SLOT_SELECTOR).length,
            misses,
            unresolved,
        }));
    };

    walk().catch((error) => reject((error && error.message) || String(error)));
}