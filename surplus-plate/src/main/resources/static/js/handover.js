// Camera access is requested only after the participant presses Start camera.
document.addEventListener('DOMContentLoaded', () => {
  const start = /** @type {HTMLButtonElement} */ (document.getElementById('start-scanner'));
  if (!(start instanceof HTMLButtonElement)) return;
  const stop = document.getElementById('stop-scanner');
  const message = document.getElementById('scanner-status');
  let scanner;
  let active = false;
  async function stopCamera() {
    if (scanner && active) {
      await scanner.stop();
      active = false;
    }
    start.disabled = false;
    stop.hidden = true;
  }
  async function loadScanner() {
    if (window.Html5Qrcode) return;
    await new Promise((resolve,reject) => {
      const script=document.createElement('script');
      script.src='https://unpkg.com/html5-qrcode@2.3.8/html5-qrcode.min.js';
      script.onload=()=>resolve(undefined);
      script.onerror=()=>{script.remove();reject(new Error('scanner'));};
      document.head.append(script);
    });
  }
  start.addEventListener('click', async () => {
    start.disabled = true;
    try { await loadScanner(); } catch {
      start.disabled = false;
      window.SurplusI18n.text(message,'The camera scanner could not load. Enter the handover code manually.');
      return;
    }
    window.SurplusI18n.text(message,'Allow camera access, then point at the volunteer’s current pass.');
    try {
      scanner = scanner || new Html5Qrcode('qr-reader');
      await scanner.start({ facingMode: 'environment' }, { fps: 10, qrbox: { width: 220, height: 220 } }, async text => {
        if (!/^[a-f0-9]{64}$/.test(text.trim())) {
          window.SurplusI18n.text(message,'This is not a Surplus Plate handover code.');
          return;
        }
        const token = document.getElementById('handover-token');
        if (token instanceof HTMLInputElement) token.value = text.trim();
        window.SurplusI18n.text(message,'Code read. Inspect the food and complete the form before confirming.');
        await stopCamera();
      }, () => {});
      active = true;
      stop.hidden = false;
    } catch (_) {
      window.SurplusI18n.text(message,'Camera access is unavailable. Use HTTPS or localhost, allow camera access, or enter the code manually.');
      start.disabled = false;
    }
  });
  stop.addEventListener('click', async () => {
    try { await stopCamera(); window.SurplusI18n.text(message,'Camera stopped.'); }
    catch (_) { window.SurplusI18n.text(message,'Close this page to release the camera.'); }
  });
  window.addEventListener('pagehide', () => { if (active) stopCamera().catch(() => {}); });
});
