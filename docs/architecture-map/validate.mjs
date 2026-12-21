import fs from "node:fs";
import path from "node:path";
import { CHECKS, FLOWS, GROUPS, NODES, RAW_EDGES, STATE_MACHINES, TOURS, ZONES } from "./data.js";

let fails = 0;
let warns = 0;
const fail = (m) => { console.error("FAIL:", m); fails++; };
const warn = (m) => { console.warn("WARN:", m); warns++; };

const nodeById = new Map(NODES.map((n) => [n.id, n]));
const groupIds = new Set(GROUPS.map((g) => g.id));
const zoneById = new Map(ZONES.map((z) => [z.id, z]));

// 1. DAG cycle check via Kahn's topological sort
const nonCommon = NODES.filter((n) => !n.isCommonBar);
const adj = new Map(nonCommon.map((n) => [n.id, new Set()]));
const indeg = new Map(nonCommon.map((n) => [n.id, 0]));
const edgeSet = new Set();

for (const e of RAW_EDGES) {
  if (!nodeById.has(e.from)) fail(`Edge references missing from-node: ${e.from}`);
  if (!nodeById.has(e.to)) fail(`Edge references missing to-node: ${e.to}`);
  if (e.from === e.to) fail(`Self-edge on ${e.from}`);
  const key = `${e.from}->${e.to}`;
  if (edgeSet.has(key)) warn(`Duplicate edge ${key}`);
  edgeSet.add(key);
  if (adj.has(e.from) && adj.has(e.to)) {
    if (!adj.get(e.from).has(e.to)) {
      adj.get(e.from).add(e.to);
      indeg.set(e.to, indeg.get(e.to) + 1);
    }
  }
}

const q = [];
for (const [id, d] of indeg) if (d === 0) q.push(id);
let visited = 0;
while (q.length) {
  const u = q.shift();
  visited++;
  for (const v of adj.get(u)) {
    indeg.set(v, indeg.get(v) - 1);
    if (indeg.get(v) === 0) q.push(v);
  }
}
const cycles = nonCommon.length - visited;
if (cycles !== 0) {
  const stuck = [...indeg.entries()].filter(([, d]) => d > 0).map(([id]) => id);
  fail(`Graph has ${cycles} cycle nodes: ${stuck.join(", ")}`);
}

// 2. Overlap & zone containment check
for (let i = 0; i < NODES.length; i++) {
  const a = NODES[i];
  if (!groupIds.has(a.group)) fail(`Node ${a.id} has unknown group ${a.group}`);
  const z = zoneById.get(a.group);
  if (z) {
    if (a.x < z.x || a.y < z.y || a.x + a.w > z.x + z.w || a.y + a.h > z.y + z.h) {
      fail(`Node ${a.id} extends outside zone ${z.id}`);
    }
  }
  for (let j = i + 1; j < NODES.length; j++) {
    const b = NODES[j];
    const overlap = a.x < b.x + b.w && a.x + a.w > b.x && a.y < b.y + b.h && a.y + a.h > b.y;
    if (overlap) fail(`Nodes ${a.id} and ${b.id} overlap`);
  }
}

// 3. Tour & flow reference integrity
for (const t of TOURS) {
  for (const [idx, s] of t.steps.entries()) {
    for (const m of s.modules) {
      if (!nodeById.has(m)) fail(`Tour ${t.id} step ${idx + 1} missing node ${m}`);
    }
    for (const [a, b] of s.edges) {
      if (!edgeSet.has(`${a}->${b}`)) fail(`Tour ${t.id} step ${idx + 1} missing edge ${a}->${b}`);
    }
  }
}
for (const f of FLOWS) {
  for (const [idx, s] of f.steps.entries()) {
    for (const m of s.modules) {
      if (!nodeById.has(m)) fail(`Flow ${f.id} step ${idx + 1} missing node ${m}`);
    }
    for (const [a, b] of s.edges) {
      if (!edgeSet.has(`${a}->${b}`)) fail(`Flow ${f.id} step ${idx + 1} missing edge ${a}->${b}`);
    }
  }
}

// 4. Public-copy jargon hygiene check
const dir = path.dirname(new URL(import.meta.url).pathname);
const banned = /\bfail[- ]?closed\b|\bfailing[- ]?closed\b|\bfails[- ]?closed\b/i;
for (const file of ["index.html", "data.js", "app.js", "styles.css"]) {
  const txt = fs.readFileSync(path.join(dir, file), "utf8");
  if (banned.test(txt)) fail(`Public-copy banned jargon found in ${file}`);
}

console.log(
  `VALIDATE: nodes=${NODES.length} edges=${edgeSet.size} cycles=${cycles} tours=${TOURS.length} flows=${FLOWS.length} stateMachines=${STATE_MACHINES.length} checks=${CHECKS.length} | ${fails} FAIL, ${warns} WARN`
);
process.exit(fails > 0 ? 1 : 0);
