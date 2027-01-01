(() => {
  try {
    const base64 = __LX_PAYLOAD__;
    const key = new TextEncoder().encode(__LX_KEY__);
    const encrypted = Uint8Array.from(atob(base64), c => c.charCodeAt(0));
    const scheme = [__LX_A__, __LX_B__, __LX_C__, __LX_D__, __LX_F__];
    const decoded = encrypted.map((b, i) => {
      const ks = key[(i * scheme[0] + scheme[1]) % key.length];
      const ss = (i * scheme[2] + scheme[3]) & 255;
      return scheme[4] === 1 ? ((b - ks - ss) % 256 + 256) % 256 : (b ^ ks ^ ss);
    });
    return new TextDecoder().decode(decoded);
  } catch (_) {
    return null;
  }
})()
