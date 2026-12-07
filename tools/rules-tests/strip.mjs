// Usage: node strip.mjs <RTDBS-RULES.md> <out.json>
// Drops every key starting with "//" and writes the ruleset as JSON.
import { readFileSync, writeFileSync } from 'node:fs';

const [, , src, out] = process.argv;
const strip = (v) => {
  if (Array.isArray(v)) return v.map(strip);
  if (v && typeof v === 'object') {
    const o = {};
    for (const [k, val] of Object.entries(v)) if (!k.startsWith('//')) o[k] = strip(val);
    return o;
  }
  return v;
};
const stripped = strip(JSON.parse(readFileSync(src, 'utf8')));
writeFileSync(out, JSON.stringify(stripped, null, 2) + '\n');
console.log('wrote', out);
