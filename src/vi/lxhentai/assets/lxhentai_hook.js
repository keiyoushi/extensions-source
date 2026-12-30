(function() {
    'use strict';
    if (window.__lxNativeFunction) return;
    window.__lxNativeFunction = window.Function;
    window.__lxNativeEval = window.eval;

    function captureIfViewer(code) {
        if (typeof code !== 'string') return code;
        if (code.indexOf('__lxMfkid') < 0) return code;
        const match = /__lxMfkid\s*=\s*["'][^"']+["']\s*;?/.exec(code);
        if (!match) return code;
        const prefix = '(function(){' + code.substring(0, match.index + match[0].length) +
            'return JSON.stringify({m:__lxV.m,t:__lxV.t,u:__lxV.u,' +
            'a:__lxP.a,b:__lxP.b,c:__lxP.c,d:__lxP.d});})()';
        try {
            const result = window.__lxNativeEval(prefix);
            if (typeof result === 'string' && result.charAt(0) === '{') {
                window.lxViewerConfig.postMessage(result);
            }
        } catch (e) {}
        return code;
    }

    window.Function = function() {
        var args = Array.prototype.slice.call(arguments);
        args[args.length - 1] = captureIfViewer(args[args.length - 1]);
        return window.__lxNativeFunction.apply(this, args);
    };
    window.eval = function(s) {
        return window.__lxNativeFunction(captureIfViewer(s))();
    };
})();
