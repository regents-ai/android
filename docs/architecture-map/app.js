import {
  CHECKS,
  FLOWS,
  GROUPS,
  NODES,
  RAW_EDGES,
  REPO_META,
  STATE_MACHINES,
  TOURS,
  ZONES,
} from "./data.js";

const SVG_NS = "http://www.w3.org/2000/svg";

// ---------- Graph Analysis (DAG, Transitive Reduction, Longest Chain, Metrics) ----------

const nodeById = new Map(NODES.map((n) => [n.id, n]));
const groupById = new Map(GROUPS.map((g) => [g.id, g]));

function getCommonSublabel(commonNode) {
  const mappedNodes = NODES.filter((n) => !n.isCommonBar);
  const directUsers = mappedNodes.filter((n) => n.usesCommon).length;
  return `${commonNode.loc.toLocaleString()} lines · Gradle (${REPO_META.gradleModules} modules, minSdk 30 / targetSdk 36) + AndroidManifest + Network Security Config + THREAT_MODEL.md + 3 CI workflows, governing ${directUsers} of ${mappedNodes.length} modules`;
}

function analyzeGraph(nodes, rawEdges) {
  const nonCommon = nodes.filter((n) => !n.isCommonBar);
  const adj = new Map(nonCommon.map((n) => [n.id, new Set()]));
  const indeg = new Map(nonCommon.map((n) => [n.id, 0]));

  const uniqueMap = new Map();
  for (const e of rawEdges) {
    if (!adj.has(e.from) || !adj.has(e.to) || e.from === e.to) continue;
    const key = `${e.from}->${e.to}`;
    if (!uniqueMap.has(key)) {
      uniqueMap.set(key, { ...e, id: key });
      adj.get(e.from).add(e.to);
      indeg.set(e.to, indeg.get(e.to) + 1);
    }
  }
  const edges = Array.from(uniqueMap.values());

  const q = [];
  const indegCopy = new Map(indeg);
  for (const [id, d] of indegCopy) {
    if (d === 0) q.push(id);
  }
  const topo = [];
  while (q.length) {
    const u = q.shift();
    topo.push(u);
    for (const v of adj.get(u)) {
      indegCopy.set(v, indegCopy.get(v) - 1);
      if (indegCopy.get(v) === 0) q.push(v);
    }
  }
  const cycles = nonCommon.length - topo.length;

  const reach = new Map();
  function getReach(u) {
    if (reach.has(u)) return reach.get(u);
    const set = new Set();
    for (const v of adj.get(u)) {
      set.add(v);
      for (const w of getReach(v)) set.add(w);
    }
    reach.set(u, set);
    return set;
  }
  for (const n of nonCommon) getReach(n.id);

  for (const e of edges) {
    let implied = false;
    for (const mid of adj.get(e.from)) {
      if (mid !== e.to && reach.get(mid).has(e.to)) {
        implied = true;
        break;
      }
    }
    e.implied = implied;
  }

  const dist = new Map(nonCommon.map((n) => [n.id, 1]));
  const prev = new Map();
  for (const u of topo) {
    for (const v of adj.get(u)) {
      if (dist.get(u) + 1 > dist.get(v)) {
        dist.set(v, dist.get(u) + 1);
        prev.set(v, u);
      }
    }
  }
  let endNode = nonCommon[0]?.id;
  let longestChain = 1;
  for (const [id, d] of dist) {
    if (d > longestChain) {
      longestChain = d;
      endNode = id;
    }
  }
  const longestPath = [];
  for (let cur = endNode; cur; cur = prev.get(cur)) {
    longestPath.unshift(cur);
  }

  const directCount = edges.filter((e) => !e.implied).length;
  const totalLoc = nodes.reduce((sum, n) => sum + (n.loc || 0), 0);

  return {
    edges,
    totalRefs: edges.length,
    directCount,
    longestChain,
    longestPath,
    cycles,
    totalLoc,
    sourceNodeCount: nodes.length,
  };
}

const GRAPH = analyzeGraph(NODES, RAW_EDGES);

function fmtLoc(n) {
  if (!n) return "0";
  if (n >= 1000) {
    const k = n / 1000;
    return k >= 100 ? `${Math.round(k)}k` : `${k.toFixed(1)}k`;
  }
  return String(n);
}

// ---------- State ----------

const state = {
  activeTab: "map",
  showImplied: false,
  hoverNode: null,
  pinnedNode: null,
  hoverEdge: null,
  hoverGroup: null,
  pinnedGroup: null,
  securityFocus: false,
  activeFlowId: FLOWS[0].id,
  activeStepIdx: null,
  playTimer: null,
  tourOpen: false,
  tourId: TOURS[0].id,
  tourStepIdx: 0,
  tourTimer: null,
  // Simulator state (HybridInferenceCascade + DeviceTelemetry + FundingWaterfall)
  simRoute: "ON_DEVICE",
  simFlags: {
    localOnly: true,
    isOnline: false,
    isWifi: true,
    cloakLan: true,
    cloakTailscale: false,
    weightsInstalled: true,
    allowCloudEscalation: false,
  },
  simRamGb: 12.0,
  simReqUsdc: 25,
  simAcctUsdc: 12,
  activeSmStateId: STATE_MACHINES[0].states[3].id,
  matrixFilter: "all",
  matrixShowImplied: true,
  checkCategory: "all",
};

// ---------- KPI Strip, Subtitle & Tabs ----------

function renderKpis() {
  const totalTests = REPO_META.coreUnitTests + REPO_META.appUnitTests + REPO_META.instrumentedTests;
  document.getElementById("meta-subtitle").innerHTML =
    `Commit <code>${escapeHtml(REPO_META.commit)}</code> (<code>${escapeHtml(REPO_META.releaseVersion)}</code>), read ${escapeHtml(REPO_META.readDate)} · ${REPO_META.gradleModules} Gradle modules, ${REPO_META.roomTables} Room tables, ${totalTests} tests.`;
  document.getElementById("checks-desc").innerHTML =
    `Verified directly against <code>${escapeHtml(REPO_META.repo)}</code> at <code>${escapeHtml(REPO_META.commit)}</code> (${escapeHtml(REPO_META.releaseVersion)} · ${escapeHtml(REPO_META.phase)}).`;
  document.getElementById("kpi-modules").textContent = String(GRAPH.sourceNodeCount);
  document.getElementById("kpi-edges").textContent = String(GRAPH.totalRefs);
  document.getElementById("kpi-direct").textContent = String(GRAPH.directCount);
  document.getElementById("kpi-chain").textContent = String(GRAPH.longestChain);
  document.getElementById("kpi-cycles").textContent = String(GRAPH.cycles);
  document.getElementById("kpi-loc").textContent = fmtLoc(GRAPH.totalLoc);
}

function setupTabs() {
  const buttons = document.querySelectorAll(".tab-btn");
  buttons.forEach((btn) => {
    btn.addEventListener("click", () => {
      const tab = btn.dataset.tab;
      state.activeTab = tab;
      buttons.forEach((b) => {
        const active = b.dataset.tab === tab;
        b.classList.toggle("is-active", active);
        b.setAttribute("aria-selected", String(active));
      });
      document.querySelectorAll(".tab-panel").forEach((p) => {
        p.classList.toggle("is-active", p.id === `panel-${tab}`);
      });
      hideEdgeTooltip();
      if (tab !== "map") stopTourAutoPlay();
      if (tab === "matrix") renderMatrix();
    });
  });
}

// ---------- SVG Architecture Map Builder & Obstacle-Avoiding Corridor Router ----------

function svgEl(tag, attrs = {}, parent = null) {
  const el = document.createElementNS(SVG_NS, tag);
  for (const [k, v] of Object.entries(attrs)) {
    el.setAttribute(k, String(v));
  }
  if (parent) parent.appendChild(el);
  return el;
}

function roundedPolylinePath(pts, radius = 6.5) {
  const clean = [];
  for (const p of pts) {
    if (!clean.length || Math.hypot(p[0] - clean[clean.length - 1][0], p[1] - clean[clean.length - 1][1]) > 0.5) {
      clean.push(p);
    }
  }
  const simplified = [clean[0]];
  for (let i = 1; i < clean.length - 1; i++) {
    const a = simplified[simplified.length - 1];
    const b = clean[i];
    const c = clean[i + 1];
    const collinearX = Math.abs(a[0] - b[0]) < 0.5 && Math.abs(b[0] - c[0]) < 0.5;
    const collinearY = Math.abs(a[1] - b[1]) < 0.5 && Math.abs(b[1] - c[1]) < 0.5;
    if (!collinearX && !collinearY) simplified.push(b);
  }
  if (clean.length > 1) simplified.push(clean[clean.length - 1]);

  if (simplified.length <= 2) {
    return `M ${simplified[0][0].toFixed(1)} ${simplified[0][1].toFixed(1)} L ${simplified[simplified.length - 1][0].toFixed(1)} ${simplified[simplified.length - 1][1].toFixed(1)}`;
  }

  let d = `M ${simplified[0][0].toFixed(1)} ${simplified[0][1].toFixed(1)}`;
  for (let i = 1; i < simplified.length - 1; i++) {
    const p0 = simplified[i - 1];
    const p1 = simplified[i];
    const p2 = simplified[i + 1];
    const d1 = Math.hypot(p1[0] - p0[0], p1[1] - p0[1]);
    const d2 = Math.hypot(p2[0] - p1[0], p2[1] - p1[1]);
    const r = Math.min(radius, d1 * 0.45, d2 * 0.45);
    const ux1 = (p1[0] - p0[0]) / d1;
    const uy1 = (p1[1] - p0[1]) / d1;
    const ux2 = (p2[0] - p1[0]) / d2;
    const uy2 = (p2[1] - p1[1]) / d2;
    const bx = p1[0] - ux1 * r;
    const by = p1[1] - uy1 * r;
    const ax = p1[0] + ux2 * r;
    const ay = p1[1] + uy2 * r;
    d += ` L ${bx.toFixed(1)} ${by.toFixed(1)} Q ${p1[0].toFixed(1)} ${p1[1].toFixed(1)} ${ax.toFixed(1)} ${ay.toFixed(1)}`;
  }
  const last = simplified[simplified.length - 1];
  d += ` L ${last[0].toFixed(1)} ${last[1].toFixed(1)}`;
  return d;
}

function computeEdgeGeometries(edges) {
  const OBSTACLES = NODES.filter((n) => !n.isCommonBar);
  const MARGIN = 4;

  function hHits(x1, x2, y, skipA, skipB) {
    const lo = Math.min(x1, x2);
    const hi = Math.max(x1, x2);
    if (hi - lo < 0.5) return 0;
    let hits = 0;
    for (const o of OBSTACLES) {
      if (o.id === skipA || o.id === skipB) continue;
      if (y > o.y - MARGIN && y < o.y + o.h + MARGIN && hi > o.x - MARGIN && lo < o.x + o.w + MARGIN) hits++;
    }
    return hits;
  }

  function vHits(x, y1, y2, skipA, skipB) {
    const lo = Math.min(y1, y2);
    const hi = Math.max(y1, y2);
    if (hi - lo < 0.5) return 0;
    let hits = 0;
    for (const o of OBSTACLES) {
      if (o.id === skipA || o.id === skipB) continue;
      if (x > o.x - MARGIN && x < o.x + o.w + MARGIN && hi > o.y - MARGIN && lo < o.y + o.h + MARGIN) hits++;
    }
    return hits;
  }

  function scorePolyline(pts, skipA, skipB) {
    let hits = 0;
    let len = 0;
    for (let i = 0; i < pts.length - 1; i++) {
      const [x1, y1] = pts[i];
      const [x2, y2] = pts[i + 1];
      len += Math.abs(x2 - x1) + Math.abs(y2 - y1);
      if (Math.abs(y1 - y2) < 0.5) hits += hHits(x1, x2, y1, skipA, skipB);
      else if (Math.abs(x1 - x2) < 0.5) hits += vHits(x1, y1, y2, skipA, skipB);
    }
    return hits * 100000 + len + pts.length * 16;
  }

  const outByFace = new Map();
  const inByFace = new Map();
  const addPort = (map, key, edge) => {
    if (!map.has(key)) map.set(key, []);
    map.get(key).push(edge);
  };

  function chooseFaces(a, b) {
    const acx = a.x + a.w / 2;
    const acy = a.y + a.h / 2;
    const bcx = b.x + b.w / 2;
    const bcy = b.y + b.h / 2;
    const dx = bcx - acx;
    const dy = bcy - acy;

    if (Math.abs(dy) < 28) {
      const spanX1 = dx >= 0 ? a.x + a.w : b.x + b.w;
      const spanX2 = dx >= 0 ? b.x : a.x;
      if (hHits(spanX1, spanX2, acy, a.id, b.id) === 0) {
        return dx >= 0 ? ["right", "left"] : ["left", "right"];
      }
      return ["bottom", "bottom"];
    }
    if (dy > 28) return ["bottom", "top"];
    return ["top", "bottom"];
  }

  const faceChoice = new Map();
  for (const e of edges) {
    const a = nodeById.get(e.from);
    const b = nodeById.get(e.to);
    const [fOut, fIn] = chooseFaces(a, b);
    faceChoice.set(e.id, [fOut, fIn]);
    if (!e.implied) {
      addPort(outByFace, `${a.id}:${fOut}`, e);
      addPort(inByFace, `${b.id}:${fIn}`, e);
    }
  }

  for (const [key, list] of outByFace) {
    const face = key.split(":")[1];
    list.sort((e1, e2) => {
      const b1 = nodeById.get(e1.to);
      const b2 = nodeById.get(e2.to);
      return face === "top" || face === "bottom"
        ? b1.x + b1.w / 2 - (b2.x + b2.w / 2)
        : b1.y + b1.h / 2 - (b2.y + b2.h / 2);
    });
  }
  for (const [key, list] of inByFace) {
    const face = key.split(":")[1];
    list.sort((e1, e2) => {
      const a1 = nodeById.get(e1.from);
      const a2 = nodeById.get(e2.from);
      return face === "top" || face === "bottom"
        ? a1.x + a1.w / 2 - (a2.x + a2.w / 2)
        : a1.y + a1.h / 2 - (a2.y + a2.h / 2);
    });
  }

  function portXY(node, face, idx, count) {
    const frac = count <= 1 ? 0.5 : 0.16 + (0.68 * idx) / (count - 1);
    if (face === "top") return [node.x + node.w * frac, node.y];
    if (face === "bottom") return [node.x + node.w * frac, node.y + node.h];
    if (face === "left") return [node.x, node.y + node.h * frac];
    return [node.x + node.w, node.y + node.h * frac];
  }

  // Exact obstacle-free horizontal corridors & vertical gutters for the 2-row spine + 6-zone layout
  const H_CORRIDORS = [134, 245, 342, 463, 543, 650, 796];
  const V_GUTTERS = [8, 232, 458, 684, 910, 1132, 1352];

  const validOutY = (y, p1, fOut) => (fOut === "bottom" ? y > p1[1] + 5 : y < p1[1] - 5);
  const validInY = (y, p2, fIn) => (fIn === "top" ? y < p2[1] - 5 : y > p2[1] + 5);
  const validOutX = (x, p1, fOut) => (fOut === "right" ? x > p1[0] + 5 : x < p1[0] - 5);
  const validInX = (x, p2, fIn) => (fIn === "left" ? x < p2[0] - 5 : x > p2[0] + 5);

  const paths = new Map();
  let directIdx = 0;

  for (const e of edges) {
    const a = nodeById.get(e.from);
    const b = nodeById.get(e.to);
    const [fOut, fIn] = faceChoice.get(e.id);

    if (e.implied) {
      const p1 = portXY(a, fOut, 0, 1);
      const p2 = portXY(b, fIn, 0, 1);
      const dx = p2[0] - p1[0];
      const dy = p2[1] - p1[1];
      const len = Math.hypot(dx, dy) || 1;
      const bow = Math.min(46, Math.max(18, len * 0.14)) * (e.from < e.to ? 1 : -1);
      const nx = (-dy / len) * bow;
      const ny = (dx / len) * bow;
      paths.set(
        e.id,
        `M ${p1[0].toFixed(1)} ${p1[1].toFixed(1)} C ${(p1[0] + dx * 0.33 + nx).toFixed(1)} ${(p1[1] + dy * 0.33 + ny).toFixed(1)}, ${(p1[0] + dx * 0.67 + nx).toFixed(1)} ${(p1[1] + dy * 0.67 + ny).toFixed(1)}, ${p2[0].toFixed(1)} ${p2[1].toFixed(1)}`
      );
      continue;
    }

    const outList = outByFace.get(`${a.id}:${fOut}`) || [e];
    const inList = inByFace.get(`${b.id}:${fIn}`) || [e];
    const p1 = portXY(a, fOut, outList.indexOf(e), outList.length);
    const p2 = portXY(b, fIn, inList.indexOf(e), inList.length);
    directIdx++;

    const candidates = [];
    const verticalFaces = (fOut === "bottom" || fOut === "top") && (fIn === "top" || fIn === "bottom");
    const horizontalFaces = (fOut === "right" || fOut === "left") && (fIn === "left" || fIn === "right");
    const laneJitter = ((directIdx % 5) - 2) * 1.5;

    if (verticalFaces) {
      if (Math.abs(p1[0] - p2[0]) < 2 && validOutY(p2[1], p1, fOut)) candidates.push([p1, p2]);
      for (const baseY of [...H_CORRIDORS, (p1[1] + p2[1]) / 2]) {
        const cy = baseY + laneJitter;
        if (validOutY(cy, p1, fOut) && validInY(cy, p2, fIn)) {
          candidates.push([p1, [p1[0], cy], [p2[0], cy], p2]);
        }
      }
      const clearA = H_CORRIDORS.filter((cy) => validOutY(cy, p1, fOut) && vHits(p1[0], p1[1], cy, a.id, b.id) === 0);
      const clearB = H_CORRIDORS.filter((cy) => validInY(cy, p2, fIn) && vHits(p2[0], cy, p2[1], a.id, b.id) === 0);
      clearA.sort((u, v) => Math.abs(u - p1[1]) - Math.abs(v - p1[1]));
      clearB.sort((u, v) => Math.abs(u - p2[1]) - Math.abs(v - p2[1]));
      for (const yA0 of clearA.slice(0, 2)) {
        for (const yB0 of clearB.slice(0, 2)) {
          const yA = yA0 + laneJitter * 0.6;
          const yB = yB0 - laneJitter * 0.6;
          if (!validOutY(yA, p1, fOut) || !validInY(yB, p2, fIn)) continue;
          for (const gx0 of V_GUTTERS) {
            const gx = gx0 + laneJitter * 0.5;
            candidates.push([p1, [p1[0], yA], [gx, yA], [gx, yB], [p2[0], yB], p2]);
          }
        }
      }
    } else if (horizontalFaces) {
      if (Math.abs(p1[1] - p2[1]) < 2 && validOutX(p2[0], p1, fOut)) candidates.push([p1, p2]);
      for (const baseX of [...V_GUTTERS, (p1[0] + p2[0]) / 2]) {
        const gx = baseX + laneJitter;
        if (validOutX(gx, p1, fOut) && validInX(gx, p2, fIn)) {
          candidates.push([p1, [gx, p1[1]], [gx, p2[1]], p2]);
        }
      }
      const clearA = V_GUTTERS.filter((gx) => validOutX(gx, p1, fOut) && hHits(p1[0], gx, p1[1], a.id, b.id) === 0);
      const clearB = V_GUTTERS.filter((gx) => validInX(gx, p2, fIn) && hHits(gx, p2[0], p2[1], a.id, b.id) === 0);
      clearA.sort((u, v) => Math.abs(u - p1[0]) - Math.abs(v - p1[0]));
      clearB.sort((u, v) => Math.abs(u - p2[0]) - Math.abs(v - p2[0]));
      for (const xA0 of clearA.slice(0, 2)) {
        for (const xB0 of clearB.slice(0, 2)) {
          const xA = xA0 + laneJitter * 0.5;
          const xB = xB0 - laneJitter * 0.5;
          if (!validOutX(xA, p1, fOut) || !validInX(xB, p2, fIn)) continue;
          for (const cy0 of H_CORRIDORS) {
            const cy = cy0 + laneJitter * 0.6;
            candidates.push([p1, [xA, p1[1]], [xA, cy], [xB, cy], [xB, p2[1]], p2]);
          }
        }
      }
    }

    if (!candidates.length) candidates.push([p1, [p2[0], p1[1]], p2]);

    let bestPts = candidates[0];
    let bestScore = Infinity;
    for (const pts of candidates) {
      const s = scorePolyline(pts, a.id, b.id);
      if (s < bestScore) {
        bestScore = s;
        bestPts = pts;
      }
    }
    paths.set(e.id, roundedPolylinePath(bestPts, 6.5));
  }
  return paths;
}

const edgeEls = new Map();
const nodeEls = new Map();
const zoneEls = new Map();

function renderArchitectureSvg() {
  const svg = document.getElementById("arch-svg");
  svg.innerHTML = "";

  const defs = svgEl("defs", {}, svg);
  const markers = [
    ["arrow-default", "#8a94a6"],
    ["arrow-outgoing", "#111827"],
    ["arrow-incoming", "#6d28d9"],
    ["arrow-hover", "#111827"],
    ["arrow-flow", "#ea580c"],
  ];
  for (const [id, fill] of markers) {
    const m = svgEl("marker", { id, viewBox: "0 0 10 10", refX: 8.5, refY: 5, markerWidth: 6.2, markerHeight: 6.2, orient: "auto-start-reverse" }, defs);
    svgEl("path", { d: "M 1 1.6 L 9 5 L 1 8.4 z", fill }, m);
  }

  const zoneLayer = svgEl("g", { class: "layer-zones" }, svg);
  for (const z of ZONES) {
    const grp = groupById.get(z.id);
    const g = svgEl("g", { "data-zone": z.id }, zoneLayer);
    svgEl("rect", { class: "svg-zone-rect", x: z.x, y: z.y, width: z.w, height: z.h, rx: 12, fill: grp.zoneBg, stroke: grp.zoneBorder, "stroke-width": 1.15 }, g);
    const lbl = svgEl("text", { class: "svg-zone-label", x: z.x + 14, y: z.y + 18, fill: grp.zoneLabelColor }, g);
    lbl.textContent = z.label;
    zoneEls.set(z.id, g);
  }

  const edgeLayer = svgEl("g", { class: "layer-edges" }, svg);
  const edgePaths = computeEdgeGeometries(GRAPH.edges);
  const sortedEdges = [...GRAPH.edges].sort((a, b) => Number(b.implied) - Number(a.implied));
  for (const e of sortedEdges) {
    const d = edgePaths.get(e.id);
    const g = svgEl("g", { class: `svg-edge-group${e.implied ? " is-implied is-hidden-implied" : ""}`, "data-edge": e.id, "data-from": e.from, "data-to": e.to }, edgeLayer);
    const pathEl = svgEl("path", { class: "svg-edge-path", d, "marker-end": "url(#arrow-default)" }, g);
    const hitEl = svgEl("path", { class: "svg-edge-hit", d }, g);
    hitEl.addEventListener("mouseenter", (ev) => { state.hoverEdge = e; updateMapHighlight(); showEdgeTooltip(e, ev); });
    hitEl.addEventListener("mousemove", (ev) => positionEdgeTooltip(ev));
    hitEl.addEventListener("mouseleave", () => { state.hoverEdge = null; hideEdgeTooltip(); updateMapHighlight(); });
    edgeEls.set(e.id, { group: g, path: pathEl, edge: e });
  }

  const nodeLayer = svgEl("g", { class: "layer-nodes" }, svg);
  const maxLoc = Math.max(...NODES.filter((n) => !n.isCommonBar).map((n) => n.loc || 1));

  for (const n of NODES) {
    const grp = groupById.get(n.group);
    const g = svgEl("g", { class: "svg-node", "data-node": n.id, tabindex: "0", role: "button", "aria-label": `${n.label}, ${n.loc} lines of code` }, nodeLayer);

    if (n.isCommonBar) {
      svgEl("rect", { class: "node-bg", x: n.x, y: n.y, width: n.w, height: n.h, rx: 8, fill: "#e7eaef", stroke: "#9aa3b2", "stroke-width": 1.15 }, g);
      const t1 = svgEl("text", { x: n.x + 16, y: n.y + 27, fill: "#111827", "font-size": 12.5, "font-weight": 700 }, g);
      t1.textContent = n.label;
      const t2 = svgEl("text", { x: n.x + 188, y: n.y + 27, fill: "#4b5563", "font-size": 11.6, "font-weight": 400 }, g);
      t2.textContent = getCommonSublabel(n);
    } else if (n.isHero || n.isStage) {
      const fillBg = n.isHero ? "#111827" : "#1e293b";
      const strokeBg = n.isHero ? "#111827" : "#334155";
      svgEl("rect", { class: "node-bg", x: n.x, y: n.y, width: n.w, height: n.h, rx: 9, fill: fillBg, stroke: strokeBg, "stroke-width": 1.35 }, g);
      const title = svgEl("text", { x: n.x + 12, y: n.y + 22, fill: "#ffffff", "font-size": 12.4, "font-weight": 700 }, g);
      title.textContent = n.label;
      const barW = 36;
      const fillW = Math.max(6, Math.round((Math.sqrt(n.loc) / Math.sqrt(maxLoc)) * barW));
      svgEl("rect", { x: n.x + 12, y: n.y + 34, width: barW, height: 3.6, rx: 1.8, fill: "#374151" }, g);
      svgEl("rect", { x: n.x + 12, y: n.y + 34, width: fillW, height: 3.6, rx: 1.8, fill: "#e2e8f0" }, g);
      const locTxt = svgEl("text", { x: n.x + 12 + barW + 6, y: n.y + 38.5, fill: "#cbd5e1", "font-size": 10.1, "font-weight": 500 }, g);
      locTxt.textContent = `${fmtLoc(n.loc)} · ${n.sublabel || "store"}`;
      if (n.usesCommon) svgEl("circle", { cx: n.x + n.w - 9, cy: n.y + n.h - 9, r: 2.3, fill: "#cbd5e1" }, g);
    } else {
      svgEl("rect", { class: "node-bg", x: n.x, y: n.y, width: n.w, height: n.h, rx: 8, fill: "#ffffff", stroke: "#d8dde6", "stroke-width": 1.1 }, g);
      svgEl("rect", { x: n.x + 1, y: n.y + 5, width: 3.5, height: n.h - 10, rx: 1.75, fill: grp.color }, g);
      const title = svgEl("text", { x: n.x + 12, y: n.y + 21, fill: "#111827", "font-size": 11.7, "font-weight": 600 }, g);
      title.textContent = n.label;
      const barW = Math.min(34, Math.max(20, Math.round(n.w * 0.12)));
      const fillW = Math.max(5, Math.round((Math.sqrt(n.loc) / Math.sqrt(maxLoc)) * barW));
      svgEl("rect", { x: n.x + 12, y: n.y + 35, width: barW, height: 3.5, rx: 1.75, fill: "#e8ecf2" }, g);
      svgEl("rect", { x: n.x + 12, y: n.y + 35, width: fillW, height: 3.5, rx: 1.75, fill: grp.color }, g);
      const sub = svgEl("text", { x: n.x + 12 + barW + 6, y: n.y + 39.2, fill: "#6b7280", "font-size": 9.9 }, g);
      sub.textContent = `${fmtLoc(n.loc)}${n.sublabel ? ` · ${n.sublabel}` : ""}`;
      if (n.usesCommon) svgEl("circle", { cx: n.x + n.w - 9, cy: n.y + n.h - 9, r: 2.2, fill: "#475569" }, g);
    }

    g.addEventListener("mouseenter", () => { state.hoverNode = n.id; updateMapHighlight(); });
    g.addEventListener("mouseleave", () => { state.hoverNode = null; updateMapHighlight(); });
    g.addEventListener("click", () => {
      stopPlayFlow(); stopTourAutoPlay();
      state.tourOpen = false; state.activeStepIdx = null; state.securityFocus = false; state.pinnedGroup = null;
      state.pinnedNode = state.pinnedNode === n.id ? null : n.id;
      syncControlButtons(); renderTourStage(); renderInspector(); updateMapHighlight(); renderFlowSteps(); renderGroups();
    });
    g.addEventListener("keydown", (ev) => {
      if (ev.key === "Enter" || ev.key === " ") { ev.preventDefault(); g.dispatchEvent(new Event("click")); }
    });
    nodeEls.set(n.id, g);
  }
  updateMapHighlight();
}

function updateMapHighlight() {
  const focusNodeId = state.hoverNode || state.pinnedNode;
  const focusEdge = state.hoverEdge;
  const focusGroup = state.hoverGroup || state.pinnedGroup;
  const activeFlow = FLOWS.find((f) => f.id === state.activeFlowId);
  const activeStep = state.activeStepIdx !== null && activeFlow ? activeFlow.steps[state.activeStepIdx] : null;
  const activeTour = state.tourOpen ? TOURS.find((t) => t.id === state.tourId) : null;
  const activeTourStep = activeTour ? activeTour.steps[state.tourStepIdx] : null;

  for (const [, el] of nodeEls) el.classList.remove("is-dimmed", "is-selected", "is-incoming", "is-outgoing", "is-flow-active");
  for (const [, rec] of edgeEls) {
    rec.group.classList.remove("is-dimmed", "is-incoming", "is-outgoing", "is-edge-hover", "is-flow-edge");
    rec.group.classList.toggle("is-hidden-implied", rec.edge.implied && !state.showImplied);
    rec.path.setAttribute("marker-end", "url(#arrow-default)");
  }
  for (const [, zEl] of zoneEls) zEl.style.opacity = "1";

  if (focusEdge) {
    for (const [id, el] of nodeEls) {
      if (id === focusEdge.from) el.classList.add("is-selected");
      else if (id === focusEdge.to) el.classList.add("is-outgoing");
      else el.classList.add("is-dimmed");
    }
    for (const [eid, rec] of edgeEls) {
      if (eid === focusEdge.id) {
        rec.group.classList.remove("is-hidden-implied");
        rec.group.classList.add("is-edge-hover");
        rec.path.setAttribute("marker-end", "url(#arrow-hover)");
      } else rec.group.classList.add("is-dimmed");
    }
    return;
  }

  if (focusNodeId) {
    const node = nodeById.get(focusNodeId);
    const incomingNodes = new Set();
    const outgoingNodes = new Set();
    if (node.isCommonBar) {
      for (const n of NODES) if (n.usesCommon) incomingNodes.add(n.id);
      for (const [id, el] of nodeEls) {
        if (id === "common") el.classList.add("is-selected");
        else if (incomingNodes.has(id)) el.classList.add("is-incoming");
        else el.classList.add("is-dimmed");
      }
      for (const [, rec] of edgeEls) rec.group.classList.add("is-dimmed");
      return;
    }
    for (const [, rec] of edgeEls) {
      if (rec.edge.to === focusNodeId) {
        incomingNodes.add(rec.edge.from);
        rec.group.classList.remove("is-hidden-implied");
        rec.group.classList.add("is-incoming");
        rec.path.setAttribute("marker-end", "url(#arrow-incoming)");
      } else if (rec.edge.from === focusNodeId) {
        outgoingNodes.add(rec.edge.to);
        rec.group.classList.remove("is-hidden-implied");
        rec.group.classList.add("is-outgoing");
        rec.path.setAttribute("marker-end", "url(#arrow-outgoing)");
      } else rec.group.classList.add("is-dimmed");
    }
    for (const [id, el] of nodeEls) {
      if (id === focusNodeId) el.classList.add("is-selected");
      else if (id === "common" && node.usesCommon) el.classList.add("is-outgoing");
      else if (outgoingNodes.has(id)) el.classList.add("is-outgoing");
      else if (incomingNodes.has(id)) el.classList.add("is-incoming");
      else el.classList.add("is-dimmed");
    }
    return;
  }

  const stepObj = activeTourStep || activeStep;
  if (stepObj) {
    const modSet = new Set(stepObj.modules);
    const edgeSet = new Set(stepObj.edges.map(([a, b]) => `${a}->${b}`));
    for (const [id, el] of nodeEls) el.classList.add(modSet.has(id) ? "is-flow-active" : "is-dimmed");
    for (const [eid, rec] of edgeEls) {
      if (edgeSet.has(eid)) {
        rec.group.classList.remove("is-hidden-implied");
        rec.group.classList.add("is-flow-edge");
        rec.path.setAttribute("marker-end", "url(#arrow-flow)");
      } else rec.group.classList.add("is-dimmed");
    }
    return;
  }

  if (state.securityFocus) {
    const secSet = new Set([
      "app_vm", "chat_store", "cloak_store", "model_dl_coord", "aztec_coord", "approval_coord",
      "privacy_shield", "hybrid_cascade", "cloak_client", "cloak_models", "aztec_models",
      "universal_qr", "secure_vault", "prefs_repo", "transport_guard",
    ]);
    for (const [id, el] of nodeEls) {
      if (secSet.has(id)) {
        if (["privacy_shield", "secure_vault", "transport_guard", "aztec_coord", "approval_coord", "model_dl_coord"].includes(id)) {
          el.classList.add("is-flow-active");
        }
      } else el.classList.add("is-dimmed");
    }
    for (const [, rec] of edgeEls) {
      if (secSet.has(rec.edge.from) && secSet.has(rec.edge.to)) {
        rec.group.classList.add("is-outgoing");
        rec.path.setAttribute("marker-end", "url(#arrow-outgoing)");
      } else rec.group.classList.add("is-dimmed");
    }
    return;
  }

  if (focusGroup) {
    const inGroup = new Set(NODES.filter((n) => n.group === focusGroup).map((n) => n.id));
    for (const [id, el] of nodeEls) if (!inGroup.has(id)) el.classList.add("is-dimmed");
    for (const [, rec] of edgeEls) {
      const touches = inGroup.has(rec.edge.from) || inGroup.has(rec.edge.to);
      if (touches) {
        if (inGroup.has(rec.edge.to) && !inGroup.has(rec.edge.from)) {
          rec.group.classList.add("is-incoming");
          rec.path.setAttribute("marker-end", "url(#arrow-incoming)");
        } else {
          rec.group.classList.add("is-outgoing");
          rec.path.setAttribute("marker-end", "url(#arrow-outgoing)");
        }
      } else rec.group.classList.add("is-dimmed");
    }
  }
}

// ---------- Tooltip, Inspector, Groups & Flows ----------

const tooltipEl = document.getElementById("edge-tooltip");
const tooltipTitle = document.getElementById("edge-tooltip-title");
const tooltipBody = document.getElementById("edge-tooltip-body");
const tooltipMeta = document.getElementById("edge-tooltip-meta");

function showEdgeTooltip(edge, ev) {
  tooltipTitle.textContent = `${nodeById.get(edge.from).label} → ${nodeById.get(edge.to).label}`;
  tooltipBody.textContent = edge.desc;
  tooltipMeta.textContent = `${edge.implied ? "Implied via a longer path · " : ""}${edge.files} ${edge.files === 1 ? "file" : "files"}`;
  tooltipEl.setAttribute("aria-hidden", "false");
  tooltipEl.classList.add("is-visible");
  positionEdgeTooltip(ev);
}

function positionEdgeTooltip(ev) {
  const pad = 16;
  const rect = tooltipEl.getBoundingClientRect();
  let left = ev.clientX + 16;
  let top = ev.clientY + 14;
  if (left + rect.width > window.innerWidth - pad) left = ev.clientX - rect.width - 14;
  if (top + rect.height > window.innerHeight - pad) top = ev.clientY - rect.height - 14;
  tooltipEl.style.left = `${Math.max(pad, left)}px`;
  tooltipEl.style.top = `${Math.max(pad, top)}px`;
}

function hideEdgeTooltip() {
  tooltipEl.classList.remove("is-visible");
  tooltipEl.setAttribute("aria-hidden", "true");
}

function renderInspector() {
  const el = document.getElementById("node-inspector");
  if (!state.pinnedNode) { el.classList.add("is-hidden"); el.innerHTML = ""; return; }
  const n = nodeById.get(state.pinnedNode);
  const grp = groupById.get(n.group);
  const incoming = GRAPH.edges.filter((e) => e.to === n.id);
  const outgoing = GRAPH.edges.filter((e) => e.from === n.id);
  el.classList.remove("is-hidden");
  el.innerHTML = `
    <div class="inspector-grid">
      <div>
        <div class="inspector-head">
          <span class="inspector-swatch" style="background:${grp.color}"></span>
          <span class="inspector-name">${escapeHtml(n.label)}</span>
          <span class="inspector-loc">${n.loc.toLocaleString()} LOC · ${escapeHtml(grp.label)}</span>
        </div>
        <p class="inspector-summary">${escapeHtml(n.summary)}</p>
        <div class="inspector-files">
          ${(n.files || []).map((f) => `<code>${escapeHtml(f)}</code>`).join("")}
          ${(n.tables || []).map((t) => `<code>table: ${escapeHtml(t)}</code>`).join("")}
        </div>
      </div>
      <div class="inspector-col">
        <h3>Called by (${incoming.length})</h3>
        <div class="inspector-links">
          ${incoming.length ? incoming.map((e) => `<button class="inspector-chip incoming" data-jump="${e.from}" type="button">${escapeHtml(nodeById.get(e.from).label)}${e.implied ? " (implied)" : ""}</button>`).join("") : `<span class="inspector-empty">Top-level entry point</span>`}
        </div>
      </div>
      <div class="inspector-col">
        <h3>Calls (${outgoing.length}${n.usesCommon ? " + Build & Policy" : ""})</h3>
        <div class="inspector-links">
          ${outgoing.length || n.usesCommon ? [...outgoing.map((e) => `<button class="inspector-chip" data-jump="${e.to}" type="button">${escapeHtml(nodeById.get(e.to).label)}${e.implied ? " (implied)" : ""}</button>`), ...(n.usesCommon ? [`<button class="inspector-chip" data-jump="common" type="button">Build, CI &amp; Threat Model</button>`] : [])].join("") : `<span class="inspector-empty">Leaf foundation</span>`}
        </div>
      </div>
    </div>
  `;
  el.querySelectorAll("[data-jump]").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.pinnedNode = btn.dataset.jump;
      syncControlButtons(); renderInspector(); updateMapHighlight();
    });
  });
}

function renderGroups() {
  const container = document.getElementById("groups-list");
  const stats = GROUPS.map((g) => {
    const members = NODES.filter((n) => n.group === g.id);
    return { ...g, count: members.length, loc: members.reduce((s, n) => s + (n.loc || 0), 0) };
  });
  const maxGroupLoc = Math.max(...stats.map((s) => s.loc), 1);
  container.innerHTML = stats.map((s) => {
    const pct = Math.max(2.5, (s.loc / maxGroupLoc) * 100);
    return `
      <div class="group-row${state.pinnedGroup === s.id ? " is-active" : ""}" data-group="${s.id}" role="button" tabindex="0">
        <div class="group-meta">
          <span class="group-swatch" style="background:${s.color}"></span>
          <span class="group-name">${escapeHtml(s.label)}</span>
          <span class="group-count">${s.count}</span>
        </div>
        <div class="group-bar-track"><div class="group-bar-fill" style="width:${pct.toFixed(1)}%;background:${s.color}"></div></div>
        <div class="group-loc">${fmtLoc(s.loc)}</div>
      </div>
    `;
  }).join("");

  container.querySelectorAll(".group-row").forEach((row) => {
    const gid = row.dataset.group;
    row.addEventListener("mouseenter", () => { state.hoverGroup = gid; updateMapHighlight(); });
    row.addEventListener("mouseleave", () => { state.hoverGroup = null; updateMapHighlight(); });
    row.addEventListener("click", () => {
      stopPlayFlow(); stopTourAutoPlay();
      state.tourOpen = false; state.pinnedNode = null; state.activeStepIdx = null; state.securityFocus = false;
      state.pinnedGroup = state.pinnedGroup === gid ? null : gid;
      syncControlButtons(); renderTourStage(); renderInspector(); renderGroups(); renderFlowSteps(); updateMapHighlight();
    });
  });
}

function renderFlowTabs() {
  const wrap = document.getElementById("flow-tabs");
  wrap.innerHTML = FLOWS.map((f) => `<button class="flow-tab-btn${f.id === state.activeFlowId ? " is-active" : ""}" data-flow="${f.id}" type="button">${escapeHtml(f.label)}</button>`).join("");
  wrap.querySelectorAll(".flow-tab-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      stopPlayFlow(); state.activeFlowId = btn.dataset.flow; state.activeStepIdx = null;
      renderFlowTabs(); renderFlowSteps(); updateMapHighlight();
    });
  });
}

function renderFlowSteps() {
  const flow = FLOWS.find((f) => f.id === state.activeFlowId);
  document.getElementById("flow-subtitle").textContent = flow.subtitle;
  const list = document.getElementById("flow-steps");
  list.innerHTML = flow.steps.map((s, idx) => `
    <li class="flow-step${state.activeStepIdx === idx ? " is-active" : ""}" data-step="${idx}" tabindex="0" role="button">
      <span class="step-num">${idx + 1}</span>
      <div class="step-body">
        <div class="step-title-row">
          <span class="step-title">${escapeHtml(s.title)}</span>
          <span class="step-mods">${escapeHtml(s.modules.map((id) => nodeById.get(id)?.label || id).join(", "))}</span>
        </div>
        <p class="step-detail"><code>${escapeHtml(s.code)}</code> — ${escapeHtml(s.detail)}</p>
      </div>
    </li>
  `).join("");
  list.querySelectorAll(".flow-step").forEach((el) => {
    const idx = Number(el.dataset.step);
    el.addEventListener("mouseenter", () => { if (!state.playTimer) { state.activeStepIdx = idx; updateMapHighlight(); } });
    el.addEventListener("mouseleave", () => { if (!state.playTimer) { state.activeStepIdx = null; updateMapHighlight(); } });
    el.addEventListener("click", () => {
      stopPlayFlow(); stopTourAutoPlay();
      state.tourOpen = false; state.pinnedNode = null; state.pinnedGroup = null; state.securityFocus = false;
      state.activeStepIdx = state.activeStepIdx === idx ? null : idx;
      syncControlButtons(); renderTourStage(); renderInspector(); renderFlowSteps(); updateMapHighlight();
    });
  });
}

function stopPlayFlow() {
  if (state.playTimer) {
    clearInterval(state.playTimer);
    state.playTimer = null;
    document.getElementById("btn-play-flow").textContent = "Step through";
  }
}

function togglePlayFlow() {
  if (state.playTimer) { stopPlayFlow(); return; }
  stopTourAutoPlay();
  state.tourOpen = false; state.pinnedNode = null; state.pinnedGroup = null; state.securityFocus = false;
  syncControlButtons(); renderTourStage(); renderInspector();
  const flow = FLOWS.find((f) => f.id === state.activeFlowId);
  let i = 0; state.activeStepIdx = 0; renderFlowSteps(); updateMapHighlight();
  document.getElementById("btn-play-flow").textContent = "Stop";
  state.playTimer = setInterval(() => {
    i += 1;
    if (i >= flow.steps.length) { stopPlayFlow(); return; }
    state.activeStepIdx = i; renderFlowSteps(); updateMapHighlight();
  }, 1900);
}

function syncControlButtons() {
  const tourBtn = document.getElementById("btn-tour");
  tourBtn.classList.toggle("is-active", state.tourOpen);
  tourBtn.setAttribute("aria-expanded", String(state.tourOpen));
  const secBtn = document.getElementById("btn-focus-security");
  secBtn.classList.toggle("is-active", state.securityFocus);
  secBtn.setAttribute("aria-pressed", String(state.securityFocus));
  const clearBtn = document.getElementById("btn-clear-pin");
  clearBtn.classList.toggle("is-hidden", !(state.pinnedNode || state.pinnedGroup || state.activeStepIdx !== null || state.securityFocus || state.tourOpen));
}

// ---------- Guided Tours ----------

function stopTourAutoPlay() {
  if (state.tourTimer) { clearInterval(state.tourTimer); state.tourTimer = null; }
}

function openTour(tourId = state.tourId, stepIdx = 0, { scrollToMap = false } = {}) {
  stopPlayFlow(); stopTourAutoPlay();
  if (state.activeTab !== "map") document.querySelector('.tab-btn[data-tab="map"]').click();
  state.pinnedNode = null; state.pinnedGroup = null; state.activeStepIdx = null; state.securityFocus = false;
  state.tourOpen = true; state.tourId = tourId; state.tourStepIdx = stepIdx;
  syncControlButtons(); renderInspector(); renderGroups(); renderFlowSteps(); renderTourStage(); updateMapHighlight();
  if (scrollToMap) document.querySelector(".map-card").scrollIntoView({ behavior: "smooth", block: "start" });
}

function closeTour() {
  stopTourAutoPlay(); state.tourOpen = false; syncControlButtons(); renderTourStage(); updateMapHighlight();
}

function stepTour(delta) {
  const tour = TOURS.find((t) => t.id === state.tourId);
  if (!tour) return;
  const next = state.tourStepIdx + delta;
  if (next < 0 || next >= tour.steps.length) return;
  state.tourStepIdx = next; renderTourStage(); updateMapHighlight();
}

function toggleTourAutoPlay() {
  if (state.tourTimer) { stopTourAutoPlay(); renderTourStage(); return; }
  const tour = TOURS.find((t) => t.id === state.tourId);
  if (!tour) return;
  if (state.tourStepIdx >= tour.steps.length - 1) state.tourStepIdx = 0;
  renderTourStage(); updateMapHighlight();
  state.tourTimer = setInterval(() => {
    const cur = TOURS.find((t) => t.id === state.tourId);
    if (!cur || state.tourStepIdx >= cur.steps.length - 1) { stopTourAutoPlay(); renderTourStage(); return; }
    state.tourStepIdx += 1; renderTourStage(); updateMapHighlight();
  }, 3400);
}

function renderTourStage() {
  const el = document.getElementById("tour-stage");
  if (!state.tourOpen) { el.classList.add("is-hidden"); el.innerHTML = ""; return; }
  const tour = TOURS.find((t) => t.id === state.tourId) || TOURS[0];
  const step = tour.steps[state.tourStepIdx] || tour.steps[0];
  const total = tour.steps.length;
  const isPlaying = Boolean(state.tourTimer);

  el.classList.remove("is-hidden");
  el.innerHTML = `
    <div class="tour-top-bar">
      <div class="tour-switcher" role="tablist" aria-label="Choose guided tour">
        ${TOURS.map((t) => `<button class="tour-tab-btn${t.id === tour.id ? " is-active" : ""}" data-tour-id="${t.id}" role="tab" aria-selected="${t.id === tour.id}" type="button">${escapeHtml(t.shortLabel)}</button>`).join("")}
      </div>
      <div class="tour-nav-group">
        <div class="tour-dots" role="group" aria-label="Tour step progress">
          ${tour.steps.map((s, i) => `<button class="tour-dot${i === state.tourStepIdx ? " is-active" : i < state.tourStepIdx ? " is-done" : ""}" data-tour-dot="${i}" title="Step ${i + 1}: ${escapeHtml(s.title)}" aria-label="Go to step ${i + 1}: ${escapeHtml(s.title)}" type="button"></button>`).join("")}
        </div>
        <span class="tour-counter">${state.tourStepIdx + 1} / ${total}</span>
        <button class="tour-btn" id="tour-prev" type="button"${state.tourStepIdx === 0 ? " disabled" : ""}>← Prev</button>
        <button class="tour-btn is-primary" id="tour-next" type="button"${state.tourStepIdx === total - 1 ? " disabled" : ""}>Next →</button>
        <button class="tour-btn${isPlaying ? " is-playing" : ""}" id="tour-play" type="button">${isPlaying ? "Pause" : "Auto-play"}</button>
        <button class="tour-btn" id="tour-close" type="button" aria-label="Close guided tour">Close</button>
      </div>
    </div>
    <div class="tour-body-grid">
      <div>
        <div class="tour-step-meta">
          <span class="tour-step-pill">Step ${state.tourStepIdx + 1} of ${total}</span>
          <span class="tour-actor">${escapeHtml(step.actor)}</span>
        </div>
        <h3 class="tour-step-title">${escapeHtml(step.title)}</h3>
        <p class="tour-step-detail">${escapeHtml(step.detail)}</p>
        <div class="tour-modules-row">
          ${step.modules.map((id) => `<button class="tour-mod-chip" data-inspect-mod="${id}" type="button">${escapeHtml(nodeById.get(id)?.label || id)}</button>`).join("")}
        </div>
      </div>
      <div class="tour-trace-col">
        <pre class="tour-wire"><code>${escapeHtml(step.wire)}</code></pre>
        <div class="tour-guarantee"><strong>Safety guarantee:</strong> ${escapeHtml(step.guarantee)}</div>
      </div>
    </div>
  `;

  el.querySelectorAll("[data-tour-id]").forEach((btn) => btn.addEventListener("click", () => { stopTourAutoPlay(); state.tourId = btn.dataset.tourId; state.tourStepIdx = 0; renderTourStage(); updateMapHighlight(); }));
  el.querySelectorAll("[data-tour-dot]").forEach((btn) => btn.addEventListener("click", () => { stopTourAutoPlay(); state.tourStepIdx = Number(btn.dataset.tourDot); renderTourStage(); updateMapHighlight(); }));
  el.querySelector("#tour-prev").addEventListener("click", () => { stopTourAutoPlay(); stepTour(-1); });
  el.querySelector("#tour-next").addEventListener("click", () => { stopTourAutoPlay(); stepTour(1); });
  el.querySelector("#tour-play").addEventListener("click", toggleTourAutoPlay);
  el.querySelector("#tour-close").addEventListener("click", closeTour);
  el.querySelectorAll("[data-inspect-mod]").forEach((btn) => btn.addEventListener("click", () => {
    stopTourAutoPlay(); state.tourOpen = false; state.pinnedNode = btn.dataset.inspectMod;
    syncControlButtons(); renderTourStage(); renderInspector(); updateMapHighlight();
  }));
}

// ---------- Copy as Markdown Export ----------

function buildWholePageMarkdown() {
  const lines = [];
  const directEdges = GRAPH.edges.filter((e) => !e.implied);
  const impliedEdges = GRAPH.edges.filter((e) => e.implied);
  const totalTests = REPO_META.coreUnitTests + REPO_META.appUnitTests + REPO_META.instrumentedTests;

  lines.push("# Regents Android — Mobile Companion & Local AI Architecture Map");
  lines.push("");
  lines.push(`- **Repo:** \`${REPO_META.repo}\` · **Commit:** \`${REPO_META.commit}\` (\`${REPO_META.releaseVersion}\`) · **Read:** ${REPO_META.readDate}`);
  lines.push(`- **Scope:** ${REPO_META.gradleModules} Gradle modules (\`:core\`, \`:app\`) · ${REPO_META.roomTables} Room v2 tables · ${REPO_META.prodKotlinFiles} prod Kotlin files (${REPO_META.prodKotlinLoc.toLocaleString()} LOC) + ${REPO_META.configFiles} build/CI/security files (${REPO_META.configLoc.toLocaleString()} LOC) · ${totalTests} automated tests (${REPO_META.testLoc.toLocaleString()} test LOC)`);
  lines.push(`- **Headline metrics:** ${GRAPH.sourceNodeCount} architectural modules · ${GRAPH.totalRefs} references (${GRAPH.directCount} direct / ${impliedEdges.length} implied) · ${GRAPH.longestChain} longest chain · ${GRAPH.cycles} cycles · ${GRAPH.totalLoc.toLocaleString()} mapped LOC`);
  lines.push(`- **Longest chain (${GRAPH.longestChain} nodes):** ${GRAPH.longestPath.map((id) => `\`${nodeById.get(id).label}\``).join(" -> ")}`);
  lines.push("");

  lines.push("## Architectural Groups");
  lines.push("");
  lines.push("| Group | Modules | LOC |");
  lines.push("| --- | ---: | ---: |");
  for (const g of GROUPS) {
    const members = NODES.filter((n) => n.group === g.id);
    lines.push(`| ${g.label} | ${members.length} | ${members.reduce((s, n) => s + (n.loc || 0), 0).toLocaleString()} |`);
  }
  lines.push("");

  lines.push("## Core State Machines");
  lines.push("");
  for (const sm of STATE_MACHINES) {
    lines.push(`### ${sm.title}`);
    lines.push("");
    for (const st of sm.states) {
      lines.push(`- **${st.label}** — ${st.title}: ${st.desc} (\`${st.meta.join("` · `")}\`)`);
    }
    lines.push("");
  }

  lines.push("## Guided Interactive Tours");
  lines.push("");
  for (const tour of TOURS) {
    lines.push(`### ${tour.label} (${tour.audience})`);
    lines.push("");
    lines.push(tour.subtitle);
    lines.push("");
    tour.steps.forEach((st, idx) => {
      const mods = st.modules.map((id) => `\`${nodeById.get(id)?.label || id}\``).join(", ");
      lines.push(`${idx + 1}. **${st.title}** — *${st.actor}* (${mods})`);
      lines.push(`   - ${st.detail}`);
      lines.push(`   - Trace: \`${st.wire.replace(/\n/g, " | ")}\``);
      lines.push(`   - Safety guarantee: ${st.guarantee}`);
    });
    lines.push("");
  }

  lines.push("## Execution Flows, In Order");
  lines.push("");
  for (const flow of FLOWS) {
    lines.push(`### ${flow.label}`);
    lines.push("");
    flow.steps.forEach((st, idx) => {
      const mods = st.modules.map((id) => `\`${nodeById.get(id)?.label || id}\``).join(", ");
      lines.push(`${idx + 1}. **${st.title}** (${mods}) — \`${st.code}\`: ${st.detail}`);
    });
    lines.push("");
  }

  lines.push(`## All ${NODES.length} Architectural Modules`);
  lines.push("");
  lines.push("| Node | Group | LOC | Files | Room Tables | Summary |");
  lines.push("| --- | --- | ---: | --- | --- | --- |");
  for (const n of NODES) {
    lines.push(`| **${n.label}** | ${groupById.get(n.group).label} | ${n.loc.toLocaleString()} | ${(n.files || []).map((f) => `\`${f}\``).join(", ")} | ${(n.tables || []).length ? n.tables.map((t) => `\`${t}\``).join(", ") : "—"} | ${n.summary} |`);
  }
  lines.push("");

  lines.push(`## Direct Dependencies (${directEdges.length})`);
  lines.push("");
  for (const e of directEdges) {
    lines.push(`- \`${nodeById.get(e.from).label}\` -> \`${nodeById.get(e.to).label}\` (${e.files}): ${e.desc}`);
  }
  lines.push("");
  lines.push(`## Implied Dependencies (${impliedEdges.length})`);
  lines.push("");
  for (const e of impliedEdges) {
    lines.push(`- \`${nodeById.get(e.from).label}\` -> \`${nodeById.get(e.to).label}\` (${e.files}): ${e.desc}`);
  }
  lines.push("");
  lines.push("## Verification Checks");
  lines.push("");
  for (const c of CHECKS) {
    lines.push(`- **[${c.status.toUpperCase()}] ${c.title}** (\`${c.category}\`) — ${c.detail} _(${c.evidence})_`);
  }
  return lines.join("\n");
}

function setupMapControls() {
  document.getElementById("toggle-implied").addEventListener("change", (ev) => {
    state.showImplied = ev.target.checked;
    updateMapHighlight();
  });
  document.getElementById("btn-tour").addEventListener("click", () => {
    if (state.tourOpen) closeTour();
    else openTour(state.tourId, state.tourStepIdx);
  });
  document.querySelectorAll("[data-start-tour]").forEach((btn) => {
    btn.addEventListener("click", () => openTour(btn.dataset.startTour, 0, { scrollToMap: true }));
  });
  document.getElementById("btn-focus-security").addEventListener("click", () => {
    stopPlayFlow(); stopTourAutoPlay();
    state.tourOpen = false; state.pinnedNode = null; state.pinnedGroup = null; state.activeStepIdx = null;
    state.securityFocus = !state.securityFocus;
    syncControlButtons(); renderTourStage(); renderInspector(); renderGroups(); renderFlowSteps(); updateMapHighlight();
  });
  document.getElementById("btn-clear-pin").addEventListener("click", () => {
    stopPlayFlow(); stopTourAutoPlay();
    state.tourOpen = false; state.pinnedNode = null; state.pinnedGroup = null; state.activeStepIdx = null; state.securityFocus = false;
    syncControlButtons(); renderTourStage(); renderInspector(); renderGroups(); renderFlowSteps(); updateMapHighlight();
  });
  document.getElementById("btn-play-flow").addEventListener("click", togglePlayFlow);

  const copyBtn = document.getElementById("btn-copy-md");
  const copyLabel = document.getElementById("copy-md-label");
  copyBtn.addEventListener("click", async () => {
    const md = buildWholePageMarkdown();
    try {
      await navigator.clipboard.writeText(md);
    } catch {
      const ta = document.createElement("textarea");
      ta.value = md; ta.style.position = "fixed"; ta.style.opacity = "0";
      document.body.appendChild(ta); ta.select(); document.execCommand("copy"); document.body.removeChild(ta);
    }
    copyBtn.classList.add("is-copied");
    copyLabel.textContent = "Copied Markdown!";
    setTimeout(() => { copyBtn.classList.remove("is-copied"); copyLabel.textContent = "Copy as Markdown"; }, 1800);
  });

  document.addEventListener("keydown", (ev) => {
    if (!state.tourOpen || state.activeTab !== "map") return;
    if (ev.key === "ArrowRight") { ev.preventDefault(); stopTourAutoPlay(); stepTour(1); }
    else if (ev.key === "ArrowLeft") { ev.preventDefault(); stopTourAutoPlay(); stepTour(-1); }
    else if (ev.key === "Escape") { ev.preventDefault(); closeTour(); }
  });
}

// ---------- TAB 2: HYBRID CASCADE & BASE USDC WATERFALL SIMULATOR ----------

function resolveHybridCascade() {
  const f = state.simFlags;
  const ramGateClear = state.simRamGb >= 6.8;
  const canUseOnDevice = f.weightsInstalled && ramGateClear;
  const canUseLan = f.cloakLan && f.isWifi;
  const canUseTailscale = f.cloakTailscale && f.isOnline && !f.localOnly;
  const allowTailscale = !f.localOnly && f.isOnline;
  const allowsCloud = !f.localOnly && f.isOnline;
  const steps = [];

  if (f.localOnly || !f.isOnline) {
    if (state.simRoute === "ON_DEVICE") {
      if (canUseOnDevice) {
        steps.push("On-Device LiteRT-LM");
        if (canUseLan) steps.push("Cloak Mesh (LAN)");
      } else {
        if (canUseLan) steps.push("Cloak Mesh (LAN)");
        steps.push("On-Device LiteRT-LM");
      }
    } else {
      if (canUseLan) steps.push("Cloak Mesh (LAN)");
      steps.push("On-Device LiteRT-LM");
    }
  } else {
    const canEscalateToCloud = f.allowCloudEscalation;
    if (state.simRoute === "VENICE_TEE") {
      steps.push("Privacy-Shielded Cloud (Venice TEE)");
    } else if (state.simRoute === "CLOAK_DESKTOP") {
      if (canUseLan) steps.push("Cloak Mesh (LAN)");
      if (canUseTailscale) steps.push("Cloak Mesh (Tailscale)");
      if (canUseOnDevice) {
        steps.push("On-Device LiteRT-LM");
      } else {
        if (canEscalateToCloud) steps.push("Privacy-Shielded Cloud (Venice TEE)");
        steps.push("On-Device LiteRT-LM");
      }
    } else {
      if (canUseOnDevice) {
        steps.push("On-Device LiteRT-LM");
        if (canUseLan) steps.push("Cloak Mesh (LAN)");
        if (canUseTailscale) steps.push("Cloak Mesh (Tailscale)");
      } else {
        if (canUseLan) steps.push("Cloak Mesh (LAN)");
        if (canUseTailscale) steps.push("Cloak Mesh (Tailscale)");
        if (canEscalateToCloud) steps.push("Privacy-Shielded Cloud (Venice TEE)");
        steps.push("On-Device LiteRT-LM");
      }
    }
  }

  const dedup = [...new Set(steps)];
  return { steps: dedup, ramGateClear, canUseOnDevice, allowTailscale, allowsCloud };
}

function evaluateFundingWaterfall(reqUsd, acctUsd, vaultUsd = 40) {
  const reqMicro = Math.round(reqUsd * 1_000_000);
  const acctMicro = Math.round(acctUsd * 1_000_000);
  const vaultMicro = Math.round(vaultUsd * 1_000_000);
  if (acctMicro >= reqMicro) {
    return { kind: "ready", text: `Ready: Smart Account ($${acctUsd.toFixed(2)}) covers full $${reqUsd.toFixed(2)} Base USDC payment immediately (0 extra steps).` };
  }
  const shortfall = (reqMicro - acctMicro) / 1_000_000;
  if (vaultMicro >= reqMicro - acctMicro) {
    return { kind: "vault_full", text: `TransferFromVault (full coverage): Shortfall $${shortfall.toFixed(2)} USDC covered by Linked Vault ($${vaultUsd.toFixed(2)} available).` };
  }
  if (vaultMicro > 0) {
    const remAfterVault = shortfall - vaultUsd;
    const rounded = Math.max(10, Math.ceil(remAfterVault / 5) * 5);
    return { kind: "vault_partial", text: `TransferFromVault (partial) + Onramp: Pull $${vaultUsd.toFixed(2)} from Linked Vault; remaining $${remAfterVault.toFixed(2)} shortfalls to $${rounded.toFixed(2)} suggested Hosted Onramp.` };
  }
  const suggested = Math.max(10, Math.ceil(shortfall / 5) * 5);
  return { kind: "onramp", text: `FundViaOnramp: Shortfall $${shortfall.toFixed(2)} USDC -> suggested Hosted Onramp top-up $${suggested.toFixed(2)} ($5 step, $10 floor).` };
}

function renderSimulator() {
  const res = resolveHybridCascade();
  document.getElementById("readout-ram").textContent = `${state.simRamGb.toFixed(1)} GB`;
  document.getElementById("input-ram").value = String(state.simRamGb);

  document.querySelectorAll("#sim-toggles .sim-chip").forEach((btn) => {
    btn.classList.toggle("is-on", Boolean(state.simFlags[btn.dataset.flag]));
  });
  document.querySelectorAll(".sched-btn").forEach((b) => {
    b.classList.toggle("is-active", b.dataset.route === state.simRoute);
  });

  document.getElementById("cascade-chain").innerHTML = res.steps
    .map((s, i) => `${i > 0 ? '<span class="sm-arrow" aria-hidden="true">→</span>' : ""}<span class="cascade-step${i > 0 ? " is-fallback" : ""}">${i === 0 ? "Primary: " : `Fallback ${i}: `}${escapeHtml(s)}</span>`)
    .join("");

  document.getElementById("calc-metrics").innerHTML = `
    <div class="metric-tile">
      <div class="metric-label">Primary Route</div>
      <div class="metric-value">${escapeHtml(res.steps[0] || "None")}</div>
      <div class="metric-sub">${res.steps.length} tier${res.steps.length === 1 ? "" : "s"} in plan</div>
    </div>
    <div class="metric-tile">
      <div class="metric-label">LiteRT-LM RAM Gate</div>
      <div class="metric-value">${res.ramGateClear ? "CLEAR (>= 6.8 GB)" : "BLOCKED (< 6.8 GB)"}</div>
      <div class="metric-sub">${state.simFlags.weightsInstalled ? "Weights verified on disk" : "Weights not downloaded"}</div>
    </div>
    <div class="metric-tile">
      <div class="metric-label">Tailscale Mesh</div>
      <div class="metric-value">${res.allowTailscale ? "Allowed" : "Blocked"}</div>
      <div class="metric-sub">${state.simFlags.localOnly ? "LOCAL_ONLY policy active" : state.simFlags.isOnline ? "Online & CLOUD_ALLOWED" : "Device offline"}</div>
    </div>
    <div class="metric-tile">
      <div class="metric-label">Cloud Escalation</div>
      <div class="metric-value">${res.allowsCloud && state.simFlags.allowCloudEscalation ? "Opted In" : "Zero Silent Send"}</div>
      <div class="metric-sub">${res.allowsCloud ? "Requires explicit user action" : "Blocked by offline / LOCAL_ONLY"}</div>
    </div>
  `;

  const verdict = document.getElementById("cap-verdict");
  if (state.simFlags.localOnly) {
    verdict.className = "cap-verdict";
    verdict.innerHTML = `<strong>LOCAL_ONLY enforced (0 public bytes):</strong> StrictTransportInterceptor blocks all public HTTPS and Tailscale sockets. Plan: <code>${escapeHtml(res.steps.join(" → "))}</code>.`;
  } else if (!res.ramGateClear && state.simRoute === "ON_DEVICE") {
    verdict.className = "cap-verdict is-capped";
    verdict.innerHTML = `<strong>RAM gate active (${state.simRamGb.toFixed(1)} GB &lt; 6.8 GB):</strong> On-device LiteRT-LM is deferred to prevent LMK OOM kills; Android routes to LAN/Tailscale or asks before sending to Venice TEE.`;
  } else {
    verdict.className = "cap-verdict";
    verdict.innerHTML = `<strong>Resolved plan:</strong> <code>${escapeHtml(res.steps.join(" → "))}</code> — matches <code>HybridInferenceCascade.resolve()</code> exactly.`;
  }

  // Funding waterfall
  document.getElementById("readout-req-usdc").textContent = `$${state.simReqUsdc.toFixed(2)}`;
  document.getElementById("readout-acct-usdc").textContent = `$${state.simAcctUsdc.toFixed(2)}`;
  const wf = evaluateFundingWaterfall(state.simReqUsdc, state.simAcctUsdc, 40);
  const wfEl = document.getElementById("waterfall-verdict");
  wfEl.className = `cap-verdict${wf.kind === "ready" ? "" : " is-capped"}`;
  wfEl.innerHTML = `<strong>${escapeHtml(wf.text)}</strong>`;
}

function renderStateMachines() {
  const wrap = document.getElementById("domain-state-machines");
  wrap.innerHTML = STATE_MACHINES.map((sm) => `
    <div class="sm-block">
      <div class="sm-title">${escapeHtml(sm.title)}</div>
      <div class="sm-chain">
        ${sm.states.map((st, idx) => `${idx > 0 ? '<span class="sm-arrow" aria-hidden="true">→</span>' : ""}<button class="sm-node tone-${st.tone}${st.id === state.activeSmStateId ? " is-active" : ""}" data-sm="${st.id}" type="button">${escapeHtml(st.label)}</button>`).join("")}
      </div>
    </div>
  `).join("");
  wrap.querySelectorAll(".sm-node").forEach((btn) => btn.addEventListener("click", () => {
    state.activeSmStateId = btn.dataset.sm;
    renderStateMachines();
  }));
  const all = STATE_MACHINES.flatMap((s) => s.states);
  const active = all.find((s) => s.id === state.activeSmStateId) || all[0];
  document.getElementById("sm-detail").innerHTML = `
    <h3>${escapeHtml(active.title)}</h3>
    <p>${escapeHtml(active.desc)}</p>
    <div class="sm-detail-meta">${active.meta.map((m) => `<span>${escapeHtml(m)}</span>`).join("")}</div>
  `;
}

function setupSimulatorControls() {
  const PRESETS = {
    offline_local: { route: "ON_DEVICE", ram: 12.0, flags: { localOnly: true, isOnline: false, isWifi: true, cloakLan: true, cloakTailscale: false, weightsInstalled: true, allowCloudEscalation: false } },
    home_lan: { route: "CLOAK_DESKTOP", ram: 12.0, flags: { localOnly: false, isOnline: true, isWifi: true, cloakLan: true, cloakTailscale: true, weightsInstalled: true, allowCloudEscalation: false } },
    cellular_tailscale: { route: "CLOAK_DESKTOP", ram: 8.0, flags: { localOnly: false, isOnline: true, isWifi: false, cloakLan: true, cloakTailscale: true, weightsInstalled: true, allowCloudEscalation: false } },
    low_ram_cloud: { route: "ON_DEVICE", ram: 6.0, flags: { localOnly: false, isOnline: true, isWifi: false, cloakLan: false, cloakTailscale: false, weightsInstalled: true, allowCloudEscalation: true } },
  };

  document.querySelectorAll(".sched-btn").forEach((btn) => btn.addEventListener("click", () => {
    state.simRoute = btn.dataset.route;
    document.querySelectorAll(".preset-btn").forEach((b) => b.classList.remove("is-active"));
    renderSimulator();
  }));

  document.querySelectorAll(".preset-btn").forEach((btn) => btn.addEventListener("click", () => {
    const p = PRESETS[btn.dataset.preset];
    if (!p) return;
    state.simRoute = p.route;
    state.simRamGb = p.ram;
    state.simFlags = { ...p.flags };
    document.querySelectorAll(".preset-btn").forEach((b) => b.classList.toggle("is-active", b === btn));
    renderSimulator();
  }));

  document.querySelectorAll("#sim-toggles .sim-chip").forEach((btn) => btn.addEventListener("click", () => {
    const k = btn.dataset.flag;
    state.simFlags[k] = !state.simFlags[k];
    document.querySelectorAll(".preset-btn").forEach((b) => b.classList.remove("is-active"));
    renderSimulator();
  }));

  document.getElementById("input-ram").addEventListener("input", (ev) => {
    state.simRamGb = Number(ev.target.value);
    document.querySelectorAll(".preset-btn").forEach((b) => b.classList.remove("is-active"));
    renderSimulator();
  });

  document.getElementById("input-req-usdc").addEventListener("input", (ev) => {
    state.simReqUsdc = Number(ev.target.value);
    renderSimulator();
  });
  document.getElementById("input-acct-usdc").addEventListener("input", (ev) => {
    state.simAcctUsdc = Number(ev.target.value);
    renderSimulator();
  });
}

// ---------- TAB 3: MATRIX ----------

function renderMatrix() {
  const container = document.getElementById("matrix-container");
  let nodes = NODES.filter((n) => !n.isCommonBar);
  if (state.matrixFilter === "ai_privacy") {
    const keep = new Set(["main_activity", "chat_ui", "app_vm", "chat_store", "model_dl_coord", "hybrid_cascade", "cloud_clients", "on_device_engine", "range_downloader", "privacy_shield", "secure_vault", "room_db", "prefs_repo", "transport_guard"]);
    nodes = nodes.filter((n) => keep.has(n.id));
  } else if (state.matrixFilter === "cloak_aztec") {
    const keep = new Set(["wallet_agents_ui", "cloak_auth_ui", "app_vm", "cloak_store", "aztec_coord", "approval_coord", "cloak_client", "nsd_discovery", "cloak_models", "aztec_models", "universal_qr", "privacy_shield", "notifications", "secure_vault", "prefs_repo", "transport_guard"]);
    nodes = nodes.filter((n) => keep.has(n.id));
  } else if (state.matrixFilter === "wallet_security") {
    const keep = new Set(["main_activity", "wallet_agents_ui", "app_vm", "wallet_store", "agents_store", "approval_coord", "privy_auth", "api_client", "wallet_models", "secure_vault", "room_db", "prefs_repo", "transport_guard"]);
    nodes = nodes.filter((n) => keep.has(n.id));
  }

  const edgeLookup = new Map(GRAPH.edges.map((e) => [`${e.from}->${e.to}`, e]));
  const headCells = nodes.map((n) => `<th class="col-head" data-col="${n.id}"><div class="col-head-inner">${escapeHtml(n.label)}</div></th>`).join("");
  const bodyRows = nodes.map((r) => {
    const grp = groupById.get(r.group);
    const cells = nodes.map((c) => {
      if (r.id === c.id) return `<td class="matrix-cell is-diag" data-row="${r.id}" data-col="${c.id}"></td>`;
      const edge = edgeLookup.get(`${r.id}->${c.id}`);
      if (edge && (!edge.implied || state.matrixShowImplied)) {
        return `<td class="matrix-cell has-edge" data-row="${r.id}" data-col="${c.id}" data-edge="${edge.id}"><span class="matrix-dot ${edge.implied ? "implied" : "solid"}"></span></td>`;
      }
      return `<td class="matrix-cell" data-row="${r.id}" data-col="${c.id}"></td>`;
    }).join("");
    return `<tr><th class="row-head" data-row="${r.id}"><span class="row-head-swatch" style="background:${grp.color}"></span>${escapeHtml(r.label)}</th>${cells}</tr>`;
  }).join("");

  container.innerHTML = `<table class="matrix-table"><thead><tr><th></th>${headCells}</tr></thead><tbody>${bodyRows}</tbody></table>`;
  const allCells = container.querySelectorAll(".matrix-cell");
  allCells.forEach((cell) => {
    cell.addEventListener("mouseenter", (ev) => {
      const r = cell.dataset.row, c = cell.dataset.col;
      allCells.forEach((other) => other.classList.toggle("is-cross", other.dataset.row === r || other.dataset.col === c));
      if (cell.dataset.edge) { const e = edgeLookup.get(cell.dataset.edge); if (e) showEdgeTooltip(e, ev); }
    });
    cell.addEventListener("mousemove", (ev) => { if (cell.dataset.edge) positionEdgeTooltip(ev); });
    cell.addEventListener("mouseleave", () => { allCells.forEach((o) => o.classList.remove("is-cross")); hideEdgeTooltip(); });
  });
}

function setupMatrixControls() {
  const filterSelect = document.getElementById("matrix-filter");
  const allOpt = filterSelect.querySelector('option[value="all"]');
  if (allOpt) allOpt.textContent = `All modules (${NODES.filter((n) => !n.isCommonBar).length})`;
  filterSelect.addEventListener("change", (ev) => { state.matrixFilter = ev.target.value; renderMatrix(); });
  document.getElementById("toggle-matrix-implied").addEventListener("change", (ev) => { state.matrixShowImplied = ev.target.checked; renderMatrix(); });
}

// ---------- TAB 4: CHECKS ----------

function renderChecks() {
  const cat = state.checkCategory;
  const filtered = cat === "all" ? CHECKS : CHECKS.filter((c) => c.category === cat);
  const passed = filtered.filter((c) => c.status === "pass").length;
  const warned = filtered.length - passed;
  const totalTests = REPO_META.coreUnitTests + REPO_META.appUnitTests + REPO_META.instrumentedTests;

  const summaryEl = document.getElementById("checks-summary");
  summaryEl.classList.toggle("has-warn", warned > 0);
  summaryEl.innerHTML = `
    <span>${passed} / ${filtered.length} checks passing${warned ? ` (${warned} Phase 2 audit findings open)` : ""}</span>
    <span>Commit: ${escapeHtml(REPO_META.commit)} (${escapeHtml(REPO_META.releaseVersion)})</span>
    <span>${REPO_META.roomTables} Room tables · ${totalTests} automated tests</span>
  `;

  document.getElementById("checks-list").innerHTML = filtered.map((c) => `
    <div class="check-row">
      <span class="check-badge${c.status === "warn" ? " is-warn" : ""}">${c.status === "warn" ? "Audit" : "Pass"}</span>
      <div>
        <h3 class="check-title">${escapeHtml(c.title)}</h3>
        <p class="check-detail">${formatInlineCode(c.detail)}</p>
      </div>
      <div class="check-meta">${escapeHtml(c.evidence)}</div>
    </div>
  `).join("");
}

function setupCheckFilters() {
  const buttons = document.querySelectorAll("#check-filters .pill-btn");
  buttons.forEach((btn) => btn.addEventListener("click", () => {
    state.checkCategory = btn.dataset.cat;
    buttons.forEach((b) => b.classList.toggle("is-active", b === btn));
    renderChecks();
  }));
}

function escapeHtml(str) {
  return String(str).replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;").replaceAll('"', "&quot;");
}

function formatInlineCode(str) {
  return escapeHtml(str).replace(/`([^`]+)`/g, "<code>$1</code>");
}

// ---------- Init ----------
renderKpis();
setupTabs();
renderArchitectureSvg();
renderGroups();
renderFlowTabs();
renderFlowSteps();
setupMapControls();
setupSimulatorControls();
renderSimulator();
renderStateMachines();
setupMatrixControls();
setupCheckFilters();
renderChecks();
syncControlButtons();
