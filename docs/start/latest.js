(() => {
  const button = document.getElementById('download');
  const status = document.getElementById('download-info');
  const filename = document.getElementById('apk-name');
  const fallback = button.href;
  const help = status.textContent;
  const genericName = filename.textContent;

  async function updateDownload() {
    // The permanent GitHub link also works without JavaScript or during API outages.
    button.href = fallback;
    status.textContent = help;
    filename.textContent = genericName;
    try {
      const response = await fetch('https://api.github.com/repos/DerAndr/playtive-robot/releases/latest', {
        cache: 'no-store',
        credentials: 'omit'
      });
      if (!response.ok) return;
      const release = await response.json();
      if (release.draft || release.prerelease || !release.tag_name) return;

      // Never guess between builds, or pick a checksum instead of the installer.
      const apks = release.assets.filter(file => /\.apk$/i.test(file.name));
      if (apks.length !== 1) return;
      const apk = apks[0];
      if (apk.state !== 'uploaded' || !(apk.size > 0)) return;
      const url = new URL(apk.browser_download_url);
      if (url.origin !== 'https://github.com' ||
          !url.pathname.startsWith('/DerAndr/playtive-robot/releases/download/') ||
          !/\.apk$/i.test(url.pathname)) return;

      const version = release.tag_name.replace(/^v(?=\d)/i, '');
      const size = (apk.size / 1e6).toLocaleString(document.documentElement.lang, {
        minimumFractionDigits: 1, maximumFractionDigits: 1
      });
      status.textContent = `Version ${version} · ${size} MB`;
      filename.textContent = apk.name;
      button.href = url.href;
    } catch {
      // Keep the link to the latest release and its download instructions.
    }
  }

  updateDownload();
  window.addEventListener('pageshow', event => {
    if (event.persisted) updateDownload();
  });
})();
