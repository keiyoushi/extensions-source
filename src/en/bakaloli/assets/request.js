// Sends a request from a page on the site's origin and posts the response back, its body as a data URL.
async (bridge, path, body) => {
    const post = (message) => window[bridge].postMessage(JSON.stringify(message));
    try {
        const headers = { 'Content-Type': 'application/json;charset=UTF-8' };
        const response = await fetch(path, body === null ? {} : { method: 'POST', headers, body });
        const reader = new FileReader();
        reader.onload = () => post({ status: response.status, data: reader.result });
        reader.readAsDataURL(await response.blob());
    } catch (e) {
        post({ error: String(e?.message ?? e) });
    }
}
