(() => {
  const key = 'robot-setup-language';
  const page = document.documentElement.lang;
  const query = new URLSearchParams(location.search);

  // The printed QR code opens the neutral address. Explicit links always win.
  if (page === 'en' && query.get('lang') !== 'en') {
    let preferred = navigator.language;
    try {
      preferred = localStorage.getItem(key) || preferred;
    } catch { /* Storage is optional. */ }
    if (/^de(-|$)/i.test(preferred)) {
      location.replace('de.html' + location.hash);
      return;
    }
  }

  document.addEventListener('click', event => {
    const link = event.target.closest('.languages a');
    if (!link) return;
    try {
      localStorage.setItem(key, link.lang);
    } catch { /* The language links also work without storage. */ }
  });
})();
