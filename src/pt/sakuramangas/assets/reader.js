// Tells the app how many pages the chapter has, then hands it the pages it asks for
(async () => {
    const wrapper = document.querySelector("#pag-wrapper");
    if (!wrapper) return;

    // One long strip, wide enough for the pages to keep their own size
    localStorage.setItem("sakura_view_mode", "scroll");
    const style = document.createElement("style");
    style.textContent = `#pag-wrapper > :not(#loading) { width: ${6000 / devicePixelRatio}px !important; max-width: none !important; }`;
    document.head.append(style);

    const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
    const pages = () => [...wrapper.querySelector(":scope > :not(#loading)").children]
        .sort((a, b) => getComputedStyle(a).order - getComputedStyle(b).order);
    // The strip gets its next pages as its last one is reached
    const show = (index) => (pages()[index] ?? pages().at(-1))?.scrollIntoView({ block: "center" });

    let wanted;
    sakuraReader.onmessage = async ({ data }) => {
        wanted = data;
        while (wanted === data) {
            const canvas = pages()[data]?.querySelector("canvas");
            if (canvas?.width) return sakuraReader.postMessage(`${data}:${canvas.toDataURL("image/jpeg", 0.92).split(",")[1]}`);
            show(data);
            await sleep(100);
        }
    };

    let wasAsking = false;
    for (let i = 0; ; i++) {
        const error = document.querySelector(".preloader h2 + p")?.innerText;
        if (error) return sakuraReader.postMessage(JSON.stringify({ error }));
        const isAsking = getComputedStyle(document.querySelector("#rate-limit-challenge")).display !== "none";
        if (isAsking !== wasAsking) sakuraReader.postMessage(JSON.stringify({ isAsking }));
        wasAsking = isAsking;
        // "3 / 18", once the strip has moved
        const count = document.querySelector("#page-counter").textContent.split("/")[1];
        if (count) return sakuraReader.postMessage(JSON.stringify({ pages: +count }));
        show(i % 3);
        await sleep(250);
    }
})();
