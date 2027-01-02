(function() {
    'use strict';
    if (window.__lxNativeFunction) return;

    const nativeFunction = window.Function;
    window.__lxNativeFunction = nativeFunction;
    window.__lxNativeEval = window.eval;

    function captureIfViewer(code) {
        if (typeof code !== 'string') return code;
        if (code.indexOf('var __lxV=') < 0) return code;

        const vStart = code.indexOf('var __lxV=');
        const vEndMarker = code.indexOf('})();', vStart);
        if (vEndMarker < 0) return code;
        let prefixEnd = vEndMarker + 5;
        // Engine layout with scheme (var __lxP=...) right after __lxV
        const pStart = code.indexOf('var __lxP=', prefixEnd);
        if (pStart >= 0 && pStart - prefixEnd < 80) {
            const pEnd = code.indexOf('})();', pStart);
            if (pEnd >= 0) prefixEnd = pEnd + 5;
        }
        // var __lxMfkid="..." may follow the scheme block
        const mStart = code.indexOf('var __lxMfkid', prefixEnd);
        if (mStart >= 0 && mStart - prefixEnd < 120) {
            const mEnd = code.indexOf('\n', mStart);
            if (mEnd > mStart) prefixEnd = mEnd;
        }

        const prefix = '(function(){' + code.substring(0, prefixEnd) +
            ';var p=(typeof __lxP==="object"&&__lxP)?__lxP:{};' +
            'var v=(typeof __lxV==="object"&&__lxV)?__lxV:{};' +
            'return JSON.stringify({m:(typeof v.m==="string")?v.m:"",t:v.t,u:v.u,' +
            'k:(typeof __lxMfkid==="string")?__lxMfkid:"",' +
            'a:(typeof p.a==="number"&&p.a>0)?p.a:3,b:(typeof p.b==="number"&&p.b>=0)?p.b:7,' +
            'c:(typeof p.c==="number"&&p.c>0)?p.c:31,d:(typeof p.d==="number"&&p.d>=0)?p.d:13,' +
            'f:(typeof p.f==="number"&&p.f>=0)?p.f:0});})()';
        try {
            const result = window.__lxNativeEval(prefix);
            if (typeof result === 'string' && result.charAt(0) === '{') {
                window.lxViewerConfig.postMessage(result);
            }
        } catch (e) {}
        return code;
    }

    // Transparent proxy: keeps Function.prototype / instanceof / new Function behavior intact
    window.Function = new Proxy(nativeFunction, {
        apply(target, thisArg, args) {
            try {
                if (args.length) args[args.length - 1] = captureIfViewer(args[args.length - 1]);
            } catch (e) {}
            return Reflect.apply(target, thisArg, args);
        },
        construct(target, args, newTarget) {
            try {
                if (args.length) args[args.length - 1] = captureIfViewer(args[args.length - 1]);
            } catch (e) {}
            return Reflect.construct(target, args, newTarget);
        },
    });
})();
