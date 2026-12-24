// Answers the app with the site's own data, and hands it the pages of the chapter it asks for
(() => {
    const bridge = window.sadscans;
    for (const name of ["sadscans", "android", "SharedWorker"]) delete window[name];
    // The page's own frames get this script too
    if (window !== top) return;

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
    const findClient = () => find(({ client }) => client?.getQueryCache && client);
    const findQuery = (test) => findClient()?.getQueryCache().getAll().find(test);

    const failure = (message, isRefused) => Object.assign(new Error(message), { isRefused });
    const httpError = (status) => failure(`HTTP error ${status}`, [403, 429].includes(status));

    let cover, copy, strip, copied;

    // Moves to another page of the site as its links do
    const goTo = (path) => {
        cover?.remove();
        copied = undefined;
        if (location.pathname !== path) find(({ value }) => value?.prefetch && value).push(path);
    };

    // The site names its queries anew with each release, except for their last part
    const queries = {};
    const ask = async ({ name, input, path }) => {
        const read = () => queries[name] ??= findQuery(({ queryKey, options }) => queryKey[0].at(-1) === name && options.queryFn);
        if (!read()) {
            goTo(path);
            await until(read);
        }
        const { queryKey, options: { queryFn } } = queries[name];
        try {
            // Keeps the answer a while, so that a list cut short goes on from there
            return await findClient().fetchQuery({
                queryKey: [queryKey[0], { input, type: "query" }],
                queryFn,
                retry: false,
                staleTime: 300000,
            });
        } catch (error) {
            // The site's own errors have data
            throw error.data ? error : failure("unreadable answer", true);
        }
    };

    const readImage = async (path) => {
        const response = await fetch(path);
        if (!response.ok) throw httpError(response.status);
        const reader = new FileReader();
        reader.readAsDataURL(await response.blob());
        await new Promise((resolve) => { reader.onload = resolve; });
        return reader.result.split(",")[1];
    };

    // The number of pages of a chapter, once the site shows it
    const openChapter = (path) => {
        const count = () => find(({ chapter, nav }) => nav && path.endsWith(`/${chapter?.id}`) && chapter.images?.length);
        if (!count()) goTo(path);
        return until(count);
    };

    // Shows a page at its own size from the given point, above a strip of the given color
    const showPage = async ({ path, page, left, top, color, stripHeight }) => {
        await openChapter(path);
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

    const send = (answer) => bridge.postMessage(JSON.stringify(answer, (key, value) => typeof value === "bigint" ? Number(value) : value));
    const sendError = (id, { message, isRefused }, status) => send({ id, error: `${message}`, isRefused, status });

    bridge.onmessage = async ({ data }) => {
        const { id, ...request } = JSON.parse(data);
        try {
            let result;
            if (request.name) result = await ask(request);
            else if (request.image) result = await readImage(request.image);
            else if (request.page) result = await showPage(request);
            else result = await openChapter(request.path);
            send({ id, result });
        } catch (error) {
            sendError(id, error);
        }
    };

    addEventListener("load", () => {
        const { responseStatus: status } = performance.getEntriesByType("navigation")[0];
        // Cloudflare's check, which sets up its options in an inline script, passes by itself on most connections
        const isCheck = [...document.scripts].some((script) => script.textContent.includes("_cf_chl_opt"));
        if (status >= 400 && !isCheck) sendError(0, httpError(status), status);
    });
    until(() => findQuery(({ state }) => state.dataUpdateCount)).then(() => send({ id: 0, result: true }));
})();
