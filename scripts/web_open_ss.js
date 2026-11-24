// M9-D: opens a .ss file in the web build v27 (reference/solidsketch_v27.html) in headless Chromium and prints the body count
// and the selected body's status line (area and volume), to show that a file the app wrote opens in the web build.
// Usage: node scripts/web_open_ss.js tests/models/crankshaft-27steps.ss [shot.png]
// Test harness only: the licence gate stays in the file; an offline licence record goes into localStorage and the licence
// server is blocked, so the gate starts the app on its 7-day offline grace. No key, no change to the html.
const { chromium } = require('playwright');
const path = require('path');
(async () => {
  const file = path.resolve(process.argv[2]);
  const b = await chromium.launch();
  const ctx = await b.newContext({ viewport: { width: 412, height: 915 }, deviceScaleFactor: 2, hasTouch: true, isMobile: true });
  await ctx.addInitScript(() => { try { if (!localStorage.getItem('ss_license_v1')) localStorage.setItem('ss_license_v1', JSON.stringify({ key: 'SCREENSHOT-HARNESS', instance: 'harness', at: Date.now(), plan: 'Yearly' })); } catch (e) {} });
  await ctx.route(/lemonsqueezy|solidsketchapp\.com/, r => r.abort());
  const p = await ctx.newPage();
  const errors = [];
  p.on('pageerror', e => errors.push(e.message));
  await p.goto('file://' + path.resolve(__dirname, '../reference/solidsketch_v27.html'));
  await p.waitForTimeout(6000);
  await p.setInputFiles('#ss-file-in', file);
  await p.waitForTimeout(12000);
  const toastText = await p.evaluate(() => [...document.querySelectorAll('*')].filter(e => e.offsetParent && e.children.length === 0 && /Opened/.test(e.textContent)).map(e => e.textContent).join(' | '));
  const count = await p.evaluate(() => (document.querySelector('#top .bar') || document.body).textContent.match(/(\d+)\s*bod(y|ies)/));
  await p.click('#xt-items-btn'); await p.waitForTimeout(500);
  await p.locator('b:visible', { hasText: /^Extrusion/ }).first().click(); await p.waitForTimeout(1500);
  await p.keyboard.press('Escape');
  const status = await p.evaluate(() => [...document.querySelectorAll('*')].filter(e => e.offsetParent && e.children.length === 0 && / mm\u00b3|mm3/.test(e.textContent)).map(e => e.textContent).join(' | '));
  if (process.argv[3]) await p.screenshot({ path: process.argv[3], type: 'jpeg', quality: 80 });
  console.log(JSON.stringify({ file: path.basename(file), toast: toastText, bodies: count ? count[1] : null, status, errors: errors.slice(0, 3) }));
  await b.close();
})();
