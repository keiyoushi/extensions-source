// The series page once the site has filled it in, with its whole synopsis, and all its chapters when they are wanted.
(withChapters, state) => {
    const press = (element) => element.dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true, view: window }));
    const more = document.getElementById("ver-mais");
    const count = document.querySelectorAll(".chapter-item").length;
    // A series without chapters has a note in their place
    if (!document.querySelector(".chapter-list").childElementCount || !document.querySelector(".h1-titulo").textContent) return null;
    if (withChapters && getComputedStyle(more).display !== "none") {
        if (state.count !== count) {
            state.count = count;
            press(more);
        }
        return null;
    }
    const synopsis = document.querySelector(".toggle-synopsis");
    if (synopsis && !state.synopsis) {
        state.synopsis = true;
        press(synopsis);
    }
    return { html: document.documentElement.outerHTML };
}
