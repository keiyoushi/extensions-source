(function() {
    try {
        var isBlocked = false;
        var elems = document.querySelectorAll('p, span, div, h1, h2, h3');
        for (var i = 0; i < elems.length; i++) {
            var el = elems[i];
            if (el.tagName === 'SCRIPT' || el.tagName === 'STYLE') continue;
            var txt = (el.innerText || el.textContent || "").toLowerCase();
            if (txt.indexOf("để đọc chương này bạn cần") !== -1 || txt.indexOf("bạn cần đăng nhập") !== -1) {
                isBlocked = true;
                break;
            }
        }

        window.scrollBy(0, Math.max(window.innerHeight * 4, 1));
        var imgs = document.querySelectorAll('.img-block img');
        if (!imgs || imgs.length === 0) {
            imgs = document.querySelectorAll('div.image-section .img-block img');
        }
        if (!imgs || imgs.length === 0) {
            imgs = document.querySelectorAll('img.image.finished');
        }
        if (!imgs || imgs.length === 0) {
            imgs = document.querySelectorAll('img.image');
        }

        var urls = [];
        for (var j = 0; j < imgs.length; j++) {
            var img = imgs[j];
            var src = img.getAttribute('data-src') ||
                img.getAttribute('data-original') ||
                img.getAttribute('data-lazy-src') ||
                img.src ||
                img.getAttribute('src');
            if (!src) continue;

            var lowerSrc = src.toLowerCase();
            if (lowerSrc.indexOf('google') !== -1 || lowerSrc.indexOf('logo') !== -1 || lowerSrc.indexOf('avatar') !== -1 || lowerSrc.indexOf('facebook') !== -1) {
                continue;
            }

            if (src.indexOf('http') === 0 || src.indexOf('/') === 0) {
                if (urls.indexOf(src) === -1) {
                    urls.push(src);
                }
            }
        }
        var pageHeight = Math.max(document.body.scrollHeight, document.documentElement.scrollHeight);
        var bottomThreshold = Math.max(window.innerHeight / 2, 100);
        var reachedBottom = window.scrollY + window.innerHeight >= pageHeight - bottomThreshold;
        return { needLogin: isBlocked, urls: urls, done: reachedBottom, pageHeight: pageHeight };
    } catch (e) {
        return { needLogin: false, urls: [], done: false, pageHeight: 0 };
    }
})()
