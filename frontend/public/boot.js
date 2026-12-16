// Loaded by index.html before the app, as a file: the page's Content-Security-Policy refuses
// scripts written into the page itself.

// Sets data-theme on <html> before Angular bootstraps and before first paint, so the
// page never flashes the wrong theme. ThemeService (core/theme/theme.service.ts) reads
// whatever this leaves behind and takes over from there.
(function () {
  try {
    var stored = localStorage.getItem('techconnect.theme');
    var theme =
      stored === 'light' || stored === 'dark'
        ? stored
        : window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches
          ? 'dark'
          : 'light';
    document.documentElement.setAttribute('data-theme', theme);
  } catch (e) {
    document.documentElement.setAttribute('data-theme', 'light');
  }
})();

// Chromium fires `beforeinstallprompt` early, often before Angular has started. Hold on to
// it here so the "Install app" button (core/pwa/install.service.ts) can use it later.
window.addEventListener('beforeinstallprompt', function (event) {
  event.preventDefault();
  window.__tcInstallPrompt = event;
});
