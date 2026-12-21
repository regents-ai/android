import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import { createRequire } from "node:module";

const require = createRequire(import.meta.url);
const { chromium } = require(
  "/Users/sean/Documents/regent/repos/regents/platform/node_modules/playwright"
);

const MAP_DIR = path.dirname(new URL(import.meta.url).pathname);
const OUT_DIR = process.env.SHOT_OUT_DIR || "/Users/sean/.gemini/antigravity/brain/b42880b9-4540-49ee-b4dc-078ede249e9b/scratch";
const PREFIX = process.env.SHOT_PREFIX || "phase1";

fs.mkdirSync(OUT_DIR, { recursive: true });

const MIME = {
  ".html": "text/html; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".js": "application/javascript; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".svg": "image/svg+xml",
};

const server = http.createServer((req, res) => {
  const urlPath = (req.url || "/").split("?")[0];
  const filePath = path.join(MAP_DIR, urlPath === "/" ? "index.html" : urlPath);
  if (!filePath.startsWith(MAP_DIR) || !fs.existsSync(filePath)) {
    res.writeHead(404);
    res.end("not found");
    return;
  }
  const ext = path.extname(filePath);
  res.writeHead(200, { "Content-Type": MIME[ext] || "application/octet-stream" });
  fs.createReadStream(filePath).pipe(res);
});

await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
const { port } = server.address();
const baseUrl = `http://127.0.0.1:${port}/`;

const consoleErrors = [];
const pageErrors = [];

const browser = await chromium.launch({ headless: true });

try {
  // Desktop 1440x900
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2 });
  const page = await ctx.newPage();
  page.on("console", (msg) => {
    if (msg.type() === "error") consoleErrors.push(`desktop: ${msg.text()}`);
  });
  page.on("pageerror", (err) => pageErrors.push(`desktop: ${err.message}`));

  await page.route("https://fonts.googleapis.com/**", (r) => r.fulfill({ status: 200, contentType: "text/css", body: "" }));
  await page.route("https://fonts.gstatic.com/**", (r) => r.fulfill({ status: 200, body: "" }));
  await page.goto(baseUrl, { waitUntil: "domcontentloaded" });
  await page.waitForSelector("#arch-svg .svg-node");

  const desktopMetrics = await page.evaluate(() => {
    const headerTop = document.querySelector(".header-top");
    const h1 = document.querySelector("h1");
    const subtitle = document.querySelector("#meta-subtitle");
    const svgNodes = document.querySelectorAll("#arch-svg .svg-node").length;
    const svgEdges = document.querySelectorAll("#arch-svg .svg-edge-group").length;
    const overflowX = document.documentElement.scrollWidth > window.innerWidth;
    // Check if any SVG text overflows its parent card rect width
    const clippedTexts = [];
    document.querySelectorAll("#arch-svg .svg-node").forEach((g) => {
      const rect = g.querySelector(".node-bg");
      if (!rect) return;
      const rx = parseFloat(rect.getAttribute("x"));
      const rw = parseFloat(rect.getAttribute("width"));
      g.querySelectorAll("text").forEach((t) => {
        const bb = t.getBBox();
        if (bb.x + bb.width > rx + rw - 4) {
          clippedTexts.push({ node: g.dataset.node, text: t.textContent, overBy: Math.round(bb.x + bb.width - (rx + rw - 4)) });
        }
      });
    });
    return {
      headerHeight: Math.round(headerTop.getBoundingClientRect().height),
      h1Rect: h1.getBoundingClientRect().toJSON(),
      subtitleLines: Math.round(subtitle.getBoundingClientRect().height / 20),
      svgNodes,
      svgEdges,
      overflowX,
      clippedTexts,
      kpiModules: document.querySelector("#kpi-modules")?.textContent,
      kpiLoc: document.querySelector("#kpi-loc")?.textContent,
      kpiCycles: document.querySelector("#kpi-cycles")?.textContent,
    };
  });

  await page.screenshot({ path: `${OUT_DIR}/${PREFIX}_desktop_map.png`, fullPage: false });

  // Active tour step screenshot (Tour 2 step 4: Aztec local proof verify + BankingPiiGuard)
  await page.click('[data-start-tour="cloak_aztec_approvals"]');
  await page.waitForSelector("#tour-stage:not(.is-hidden)");
  await page.click("#tour-next");
  await page.click("#tour-next");
  await page.click("#tour-next");
  await page.evaluate(() => window.scrollTo(0, 0));
  await page.waitForTimeout(200);
  await page.screenshot({ path: `${OUT_DIR}/${PREFIX}_desktop_tour.png`, fullPage: false });
  await page.keyboard.press("Escape");

  // Simulator & States tab
  await page.click('[data-tab="simulator"]');
  await page.waitForSelector("#panel-simulator.is-active");
  await page.waitForTimeout(150);
  await page.screenshot({ path: `${OUT_DIR}/${PREFIX}_desktop_simulator.png`, fullPage: false });

  // Checks tab
  await page.click('[data-tab="checks"]');
  await page.waitForSelector("#panel-checks.is-active");
  await page.waitForTimeout(150);
  await page.screenshot({ path: `${OUT_DIR}/${PREFIX}_desktop_checks.png`, fullPage: false });

  // Matrix tab smoke check
  await page.click('[data-tab="matrix"]');
  await page.waitForSelector("#matrix-container table tbody tr");

  // Copy as Markdown check
  await ctx.grantPermissions(["clipboard-read", "clipboard-write"]);
  await page.click("#btn-copy-md");
  await page.waitForTimeout(150);
  const mdLen = await page.evaluate(async () => {
    try {
      const txt = await navigator.clipboard.readText();
      return txt.length;
    } catch {
      return -1;
    }
  });

  await ctx.close();

  // Tablet 768x1024
  const tabCtx = await browser.newContext({ viewport: { width: 768, height: 1024 }, deviceScaleFactor: 2 });
  const tabPage = await tabCtx.newPage();
  tabPage.on("console", (msg) => {
    if (msg.type() === "error") consoleErrors.push(`tablet: ${msg.text()}`);
  });
  tabPage.on("pageerror", (err) => pageErrors.push(`tablet: ${err.message}`));
  await tabPage.route("https://fonts.googleapis.com/**", (r) => r.fulfill({ status: 200, contentType: "text/css", body: "" }));
  await tabPage.route("https://fonts.gstatic.com/**", (r) => r.fulfill({ status: 200, body: "" }));
  await tabPage.goto(baseUrl, { waitUntil: "domcontentloaded" });
  await tabPage.waitForSelector("#arch-svg .svg-node");
  await tabPage.screenshot({ path: `${OUT_DIR}/${PREFIX}_tablet.png`, fullPage: false });
  await tabCtx.close();

  // Mobile 390x844
  const mobCtx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2 });
  const mobPage = await mobCtx.newPage();
  mobPage.on("console", (msg) => {
    if (msg.type() === "error") consoleErrors.push(`mobile: ${msg.text()}`);
  });
  mobPage.on("pageerror", (err) => pageErrors.push(`mobile: ${err.message}`));
  await mobPage.route("https://fonts.googleapis.com/**", (r) => r.fulfill({ status: 200, contentType: "text/css", body: "" }));
  await mobPage.route("https://fonts.gstatic.com/**", (r) => r.fulfill({ status: 200, body: "" }));
  await mobPage.goto(baseUrl, { waitUntil: "domcontentloaded" });
  await mobPage.waitForSelector("#arch-svg .svg-node");
  const mobileOverflowX = await mobPage.evaluate(() => document.documentElement.scrollWidth > window.innerWidth);
  await mobPage.screenshot({ path: `${OUT_DIR}/${PREFIX}_mobile.png`, fullPage: false });
  await mobCtx.close();

  console.log(JSON.stringify({
    prefix: PREFIX,
    outDir: OUT_DIR,
    desktopMetrics,
    mobileOverflowX,
    markdownExportLength: mdLen,
    consoleErrors,
    pageErrors,
  }, null, 2));

  if (consoleErrors.length > 0 || pageErrors.length > 0) {
    process.exitCode = 1;
  }
} finally {
  await browser.close();
  server.close();
}
