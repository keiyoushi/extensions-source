(() => {
    const CAPTURE_LIMIT = 20;

    const captured = [];
    const originalFetch = window.fetch;
    window.fetch = function (input, init) {
        const url = typeof input === "string" ? input : (input && input.url) || "";
        const promise = originalFetch.apply(this, arguments);
        promise
            .then((response) => {
                const type = response.headers.get("content-type") || "";
                if (type.indexOf("json") === -1) return;
                response
                    .clone()
                    .text()
                    .then((body) => {
                        captured.push({ url, body });
                        if (captured.length > CAPTURE_LIMIT) captured.shift();
                    })
                    .catch(() => {});
            })
            .catch(() => {});
        return promise;
    };
    window.__dcnCaptured = captured;

    window.__DCN_PASS_NAME__ = (payload) => {
        try {
            window.__DCN_BRIDGE__.postMessage(payload);
        } catch (e) {}
    };
    window.__DCN_REJECT_NAME__ = (message) => {
        try {
            window.__DCN_ERROR_BRIDGE__.postMessage(message);
        } catch (e) {}
    };
})();
