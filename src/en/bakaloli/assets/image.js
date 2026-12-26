// Loads an image from a page on the site's origin and posts it back as a data URL.
(bridge, path) => {
    const post = (message) => window[bridge].postMessage(JSON.stringify(message));
    const image = new Image();
    // An image doesn't tell why it failed
    image.onerror = () => post({ status: 403 });
    image.onload = async () => {
        try {
            // The original file, where a canvas would encode it again
            const response = await fetch(path, { cache: 'only-if-cached', mode: 'same-origin' });
            const reader = new FileReader();
            reader.onload = () => post({ status: 200, data: reader.result });
            reader.readAsDataURL(await response.blob());
        } catch {
            // Too large for the WebView's cache
            const canvas = document.createElement('canvas');
            canvas.width = image.naturalWidth;
            canvas.height = image.naturalHeight;
            canvas.getContext('2d').drawImage(image, 0, 0);
            post({ status: 200, data: canvas.toDataURL() });
        }
    };
    image.src = path;
}
