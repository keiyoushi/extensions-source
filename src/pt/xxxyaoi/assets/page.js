// Runs an inline script of a page against a stand-in for the browser. Returns the href of each element, the requests the
// script made, the cookies it set and the sitekey it gave Turnstile.
({ script, url, css, elements }, query) => {
    const requests = [];
    const cookies = [];
    const listeners = [];
    const timers = [];
    let siteKey = null;

    // Whatever the script uses that isn't defined below
    const any = new Proxy(function () {}, {
        get: (_, name) => (name === Symbol.toPrimitive ? () => '' : any),
        set: () => true,
        apply: () => any,
        construct: () => any,
    });
    // Names starting with _ are the script's own
    const stub = (known, has) => new Proxy(known, {
        has,
        get: (_, name) => {
            if (name in known) return known[name];
            return typeof name === 'symbol' || name.startsWith('_') ? undefined : (globalThis[name] ?? any);
        },
        set: (_, name, value) => {
            known[name] = value;
            return true;
        },
    });

    // An error ends only the callback that throws it
    const attempt = (callback, ...args) => {
        try {
            callback(...args);
        } catch (e) {}
    };
    const listen = (type, listener) => listeners.push({ type, listener });
    const dispatch = (type, target) => listeners.forEach((it) => it.type === type && attempt(it.listener, { target }));
    const schedule = (callback) => timers.push(callback);

    // QuickJS never settles its own promises here
    const settled = (value, failed) => ({
        then(onDone, onFailed) {
            const callback = failed ? onFailed : onDone;
            if (!callback) return this;
            try {
                const result = callback(value);
                return result?.then ? result : settled(result);
            } catch (e) {
                return settled(e, true);
            }
        },
        catch(onFailed) {
            return this.then(null, onFailed);
        },
    });

    const wrap = (attributes) => {
        const element = stub({
            tagName: attributes.tagName,
            getAttribute: (name) => attributes[name] ?? null,
            setAttribute: (name, value) => { attributes[name] = value; },
            closest: () => element,
        });
        return element;
    };
    const wrapped = elements.map(wrap);
    const select = (selector) => wrapped.filter((_, i) => Object.entries(elements[i]).some(
        ([name, value]) => selector.includes(`[${name}]`) || (name === 'id' && selector === `#${value}`),
    ));

    const document = stub({
        visibilityState: 'visible',
        set cookie(value) { cookies.push(value); },
        getElementById: (id) => select(`#${id}`)[0] ?? any,
        querySelector: (selector) => select(selector)[0] ?? any,
        querySelectorAll: select,
        createElement: (name) => wrap({ tagName: name.toUpperCase() }),
        addEventListener: listen,
    });
    const storage = stub({ getItem: () => null });
    const known = {
        document,
        location: stub({ href: url, origin: /^\w+:\/\/[^/]+/.exec(url)[0] }),
        navigator: stub({ webdriver: false }),
        localStorage: storage,
        sessionStorage: storage,
        innerWidth: 1080,
        addEventListener: listen,
        setTimeout: schedule,
        setInterval: schedule,
        getComputedStyle: (element) => new Proxy({}, {
            get: (_, name) => {
                const classes = element.getAttribute('class')?.trim().replace(/\s+/g, '|');
                const property = name.replace(/[A-Z]/g, (letter) => `-${letter.toLowerCase()}`);
                return new RegExp(`\\.(?:${classes})\\s*{[^}]*?\\b${property}\\s*:\\s*([^;!}]+)`).exec(css)?.[1];
            },
        }),
        TextDecoder: class {
            decode(bytes) { return decodeURIComponent(escape(Array.from(bytes, (byte) => String.fromCharCode(byte)).join(''))); }
        },
        atob: (text) => {
            const digits = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
            const bits = Array.from(text.replace(/=+$/, ''), (digit) => digits.indexOf(digit).toString(2).padStart(6, '0')).join('');
            return Array.from(bits.match(/.{8}/g) ?? [], (byte) => String.fromCharCode(parseInt(byte, 2))).join('');
        },
        URLSearchParams: class {
            get(name) { return query[name] ?? null; }
        },
        FormData: class {
            constructor() { this.fields = []; }
            append(name, value) { this.fields.push([name, String(value)]); }
        },
        // Forms are accepted; downloads fail, which has the reader ask for every page
        fetch: (address, { method, headers, body } = {}) => {
            requests.push({ url: address, headers, fields: body?.fields });
            return method === 'POST' ? settled({ ok: true, json: () => settled(any) }) : settled(null, true);
        },
        turnstile: stub({
            render: (_, options) => {
                siteKey = options.sitekey;
                options.callback('');
            },
        }),
    };
    known.window = known.self = stub(known);

    attempt(new Function('page', `with (page) { ${script} }`), stub(known, () => true));
    dispatch('DOMContentLoaded', document);
    wrapped.forEach((element) => dispatch('pointerdown', element));
    for (let i = 0; i < timers.length && i < 5000; i++) attempt(timers[i]);

    return JSON.stringify({ hrefs: elements.map((it) => it.href ?? null), requests, cookies, siteKey });
}
