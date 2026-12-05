// Reports the chapter's page count and the layout of every page that is ready and not yet known to MangaTR.kt
// (window.__mtrKnown), and scrolls the reader to the page that should load next.
(function () {
    var wraps = Array.prototype.slice.call(document.querySelectorAll('.reader-page-wrap[data-page-index]'));
    var known = {};
    (window.__mtrKnown || []).forEach(function (i) { known[i] = true; });

    // A page is ready once its recorded draws cover the whole canvas: a page caught between two draws, or with a
    // piece that failed to load, would otherwise be saved with a blank strip.
    function record(wrap) {
        var canvas = wrap.querySelector('canvas');
        var rec = canvas && window.__mtrOps && window.__mtrOps.get(canvas);
        if (!rec || !rec.ops.length || !rec.w || !rec.h) return null;
        var area = 0;
        rec.ops.forEach(function (o) { area += Math.abs(o[6] * o[7] * (o[8] * o[11] - o[9] * o[10])); });
        return area >= rec.w * rec.h * 0.98 ? rec : null;
    }

    function plainImage(wrap) {
        var img = wrap.querySelector('img');
        var url = img && (img.getAttribute('data-src') || img.currentSrc || img.src);
        return url && url.indexOf('data:') !== 0 && img.naturalWidth > 0 ? { img: img, url: new URL(url, location.href).href } : null;
    }

    var pages = [];
    var ready = {};
    wraps.forEach(function (wrap, i) {
        var rec = record(wrap);
        var plain = rec ? null : plainImage(wrap);
        if (!rec && !plain) return;
        ready[i] = true;
        if (known[i]) return;
        pages.push(rec
            ? { index: i, width: rec.w, height: rec.h, url: rec.src, ops: rec.ops, srcWidth: rec.nw || 0, srcHeight: rec.nh || 0 }
            : { index: i, width: plain.img.naturalWidth, height: plain.img.naturalHeight, url: plain.url });
    });

    // The reader loads a few pages around the viewport, so go to the page someone is waiting for, else to the first
    // missing one, and move on after a few seconds so that one page that never loads doesn't stall the rest.
    var target = null;
    var priority = window.__mtrPriority;
    if (priority >= 0 && priority < wraps.length && !ready[priority] && !known[priority]) {
        target = wraps[priority];
    } else {
        var dwell = window.__mtrDwell || (window.__mtrDwell = {});
        var now = Date.now();
        for (var i = 0; i < wraps.length; i++) {
            if (ready[i] || known[i]) continue;
            if (!dwell[i]) dwell[i] = now;
            if (now - dwell[i] < 4000) { target = wraps[i]; break; }
        }
    }
    if (target) target.scrollIntoView({ block: 'start' });

    return JSON.stringify({
        count: wraps.length,
        login: !wraps.length && !!document.querySelector('h2.mtr-auth-title, div#uyari'),
        turnstile: !!document.querySelector('input[name="cf-turnstile-response"]'),
        pages: pages
    });
})()
