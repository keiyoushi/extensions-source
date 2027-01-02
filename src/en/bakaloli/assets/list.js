// Lists a folder from the site's index and posts the response back, its body as a data URL.
async (bridge, listing) => {
    const post = (message) => window[bridge].postMessage(JSON.stringify(message));
    if (document.readyState === 'loading') {
        await new Promise((resolve) => document.addEventListener('DOMContentLoaded', resolve));
    }
    const request = new XMLHttpRequest();
    request.open('POST', '/?');
    request.responseType = 'blob';
    request.setRequestHeader('Content-Type', 'application/json;charset=utf-8');
    request.onload = () => {
        const reader = new FileReader();
        reader.onload = () => post({ status: request.status, data: reader.result });
        reader.readAsDataURL(request.response);
    };
    request.onerror = () => post({ error: 'The site could not be reached' });
    request.send(listing);
}
