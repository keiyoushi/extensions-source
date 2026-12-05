// Records every drawImage call per canvas: the source image, its source and destination rects and the context's
// transform at that moment, so MangaTR.kt can replay the reader's draws on the downloaded file.
(function () {
    if (window.__mtrOps) return;
    var ops = new WeakMap();
    window.__mtrOps = ops;
    var drawImage = CanvasRenderingContext2D.prototype.drawImage;
    CanvasRenderingContext2D.prototype.drawImage = function (img) {
        try {
            var src = img && (img.currentSrc || img.src);
            if (src && /^https?:/.test(src)) {
                var nw = img.naturalWidth || img.width;
                var nh = img.naturalHeight || img.height;
                var a = arguments;
                var rects = a.length >= 9 ? [a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8]]
                    : a.length >= 5 ? [0, 0, nw, nh, a[1], a[2], a[3], a[4]]
                    : [0, 0, nw, nh, a[1], a[2], nw, nh];
                var canvas = this.canvas;
                var t = this.getTransform();
                var record = ops.get(canvas);
                if (!record || record.src !== src || record.w !== canvas.width || record.h !== canvas.height) {
                    record = { src: src, w: canvas.width, h: canvas.height, nw: nw, nh: nh, ops: [] };
                    ops.set(canvas, record);
                }
                if (record.ops.length < 64) record.ops.push(rects.concat([t.a, t.b, t.c, t.d, t.e, t.f]));
            }
        } catch (e) {}
        return drawImage.apply(this, arguments);
    };
})();
