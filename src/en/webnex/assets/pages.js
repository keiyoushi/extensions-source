() => {
    const notice = document.querySelector('section.state .notice-error');
    if (notice) return { error: notice.textContent };
    if (document.querySelector('.reader-empty')) return { pages: [] };
    const element = document.querySelector('.reader-page');
    if (!element) return null;
    const key = Object.keys(element).find((name) => name.startsWith('__reactFiber$'));
    let pages = null;
    for (let node = element[key]; node; node = node.return) {
        const list = node.memoizedProps?.pages;
        if (Array.isArray(list) && list.every((page) => typeof page === 'string')) pages = list;
    }
    return pages && { pages };
}
