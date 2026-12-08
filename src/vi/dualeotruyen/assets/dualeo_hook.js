try {
    Object.defineProperty(Navigator.prototype, "webdriver", { get: () => false });
    Object.defineProperty(navigator, "webdriver", { get: () => false });
} catch (e) {}

const upgrade = (value) =>
    typeof value === "string" && value.startsWith("http://") ? "https://" + value.slice(7) : value;

try {
    const srcDescriptor = Object.getOwnPropertyDescriptor(HTMLImageElement.prototype, "src");
    if (srcDescriptor && srcDescriptor.set) {
        Object.defineProperty(HTMLImageElement.prototype, "src", {
            configurable: true,
            enumerable: srcDescriptor.enumerable,
            get: srcDescriptor.get,
            set(value) {
                srcDescriptor.set.call(this, upgrade(value));
            },
        });
    }
} catch (e) {}

try {
    const setAttribute = Element.prototype.setAttribute;
    Element.prototype.setAttribute = function (name, value) {
        if (name === "src" || name === "srcset") value = upgrade(value);
        return setAttribute.apply(this, arguments);
    };
} catch (e) {}
