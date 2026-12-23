// Reads one page slot of the reader: its image, or the image pieces it lays out over a grid in percent of the page.
// `count` is the number of slots once the chapter's media has arrived. The reader lays slots out as they come near the
// screen: one not laid out yet is scrolled to, `moving` until it is there.
(index, mediaRequested) => {
    if (/\b5\d\d:/.test(document.title)) return { error: performance.timeOrigin };
    const row = document.querySelector('[data-reader-image-row]');
    if (!row) return {};
    if (!window.touched) return { touch: true };
    const scrollTo = (target) => {
        const { top, height } = target.getBoundingClientRect();
        const distance = top + (height - innerHeight) / 2;
        const from = scrollY;
        scrollBy({ top: Math.max(-300, Math.min(300, distance)), behavior: 'instant' });
        return Math.abs(distance) > 300 && scrollY !== from;
    };
    const list = row.parentElement;
    // The reader's status row: its security check before the remaining pages, "loading the remaining pages" after,
    // with a reload button when that failed.
    const status = [...list.children].find((child) => !child.querySelector('img') && child.textContent.trim());
    if (status) {
        const failed = !!status.querySelector('button');
        if (mediaRequested) return failed ? { error: performance.timeOrigin } : {};
        if (failed) return {};
        const moving = scrollTo(status);
        return { moving, check: !moving };
    }
    const count = list.children.length;
    const slot = list.children[index];
    if (!slot) return { count };
    // Page images, without the image the reader lays over each page.
    const images = [...slot.querySelectorAll('img')].filter(
        (image) =>
            !image.hasAttribute('srcset') &&
            /\.procomic\.im\/(i\/|chapters\/|api\/cdn-image\?)/.test(image.src) &&
            image.checkVisibility({ visibilityProperty: true, opacityProperty: true }),
    );
    const pieces = images
        .filter((image) => image.style.left)
        .map(({ src, style }) => ({
            url: src,
            left: parseFloat(style.left) / 100,
            top: parseFloat(style.top) / 100,
            width: parseFloat(style.width) / 100,
            height: parseFloat(style.height) / 100,
        }));
    // The pieces come one by one, and an image alone gets its final address by the time it has loaded.
    const covered = pieces.reduce((sum, { width, height }) => sum + width * height, 0);
    if (pieces.length ? covered < 0.999 : !images[0]?.complete) return { count, moving: scrollTo(slot) };
    return { count, origin: location.origin, ...(pieces.length ? { pieces } : { url: images[0].src }) };
}
