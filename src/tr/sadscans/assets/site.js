// Answers the app with the site's own data, and hands it the pages of the open chapter
(() => {
    const bridge = window.sadscans;
    for (const name of ["sadscans", "android", "SharedWorker"]) delete window[name];
    const { fetch } = window;
    const { getContext } = HTMLCanvasElement.prototype;
    const { drawImage } = CanvasRenderingContext2D.prototype;
    const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
    const until = async (read) => {
        for (;;) {
            const value = read();
            if (value) return value;
            await sleep(100);
        }
    };

    // The first value the test has for a component of the page, given its props, itself and the number of the page it is in
    const find = (test) => {
        const key = Object.getOwnPropertyNames(document).find((name) => name.startsWith("__reactContainer$"));
        const stack = key ? [[document[key].stateNode?.current ?? document[key]]] : [];
        while (stack.length) {
            const [component, outerNumber] = stack.pop();
            const props = Object(component.memoizedProps);
            const number = props.pageNumber ?? outerNumber;
            const value = test(props, component, number);
            if (value) return value;
            if (component.sibling) stack.push([component.sibling, outerNumber]);
            if (component.child) stack.push([component.child, number]);
        }
    };
    const findQuery = (test) => find(({ client }) => client?.getQueryCache?.().getAll().find(test));

    // The site names its queries anew with each release, except for their last part
    const queries = {};
    const ask = async ({ name, input, path }) => {
        const read = () => queries[name] ??= findQuery(({ queryKey, options }) => queryKey[0].at(-1) === name && options.queryFn);
        if (!read()) {
            if (location.pathname !== path) find(({ value }) => value?.prefetch && value).push(path);
            await until(read);
        }
        const { queryKey, options } = queries[name];
        return options.queryFn({ queryKey: [queryKey[0], { input, type: "query" }], signal: new AbortController().signal });
    };

    const readImage = async (path) => {
        const response = await fetch(path);
        if (!response.ok) throw new Error(`HTTP error ${response.status}`);
        const reader = new FileReader();
        reader.readAsDataURL(await response.blob());
        await new Promise((resolve) => { reader.onload = resolve; });
        return reader.result.split(",")[1];
    };

    const countPages = () => until(() => find(({ chapter, nav }) => nav && chapter?.images?.length));

    // Shows a page at its own size from the given point, above a strip of the given color
    let cover, copy, strip, copied;
    const showPage = async ({ page, left, top, color, stripHeight }) => {
        if (!cover) {
            [cover, copy, strip] = ["div", "canvas", "div"].map((name) => document.createElement(name));
            cover.append(copy, strip);
            cover.popover = "manual";
        }
        if (copied !== page) {
            const changePage = await until(() => find((props) => "currentPage" in props && props.onPageChange));
            changePage(page);
            const canvas = await until(() => find((props, { type, stateNode }, number) => (
                number === page && type === "canvas" && getComputedStyle(stateNode).display !== "none" && stateNode
            )));
            Object.assign(copy, { width: canvas.width, height: canvas.height });
            drawImage.call(getContext.call(copy, "2d", { willReadFrequently: true }), canvas, 0, 0);
            copied = page;
        }
        const px = (size) => `${size / devicePixelRatio}px`;
        const { width, height } = copy;
        cover.style.cssText = "position:fixed;inset:0;width:100%;height:100%;margin:0;padding:0;border:0;overflow:hidden;background:#fff";
        copy.style.cssText = `position:absolute;left:${px(-left)};top:${px(-top)};width:${px(width)};height:${px(height)}`;
        strip.style.cssText = `position:absolute;left:0;right:0;bottom:0;height:${px(stripHeight)};background:${color}`;
        if (!cover.isConnected) {
            document.documentElement.append(cover);
            cover.showPopover();
        }
        return { width, height };
    };

    bridge.onmessage = async ({ data }) => {
        const { id, ...request } = JSON.parse(data);
        const answer = { id };
        // The site refuses some requests at random
        for (let attempt = 1; attempt <= 3 && answer.result === undefined; attempt++) {
            if (attempt > 1) await sleep(2000 * (attempt - 1));
            try {
                if (request.name) answer.result = await ask(request);
                else if (request.image) answer.result = await readImage(request.image);
                else if (request.page) answer.result = await showPage(request);
                else answer.result = await countPages();
                delete answer.error;
            } catch (error) {
                answer.error = `${error.message}`;
                if (error.data?.code === "NOT_FOUND") break;
            }
        }
        bridge.postMessage(JSON.stringify(answer, (key, value) => typeof value === "bigint" ? Number(value) : value));
    };

    addEventListener("load", () => {
        const { responseStatus } = performance.getEntriesByType("navigation")[0];
        if (responseStatus >= 400) bridge.postMessage(JSON.stringify({ id: 0, error: `HTTP error ${responseStatus}` }));
    });
    until(() => findQuery(({ state }) => state.dataUpdateCount)).then(() => bridge.postMessage(JSON.stringify({ id: 0 })));
})();
