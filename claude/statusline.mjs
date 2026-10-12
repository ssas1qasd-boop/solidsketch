#!/usr/bin/env node
// Claude Code status line. Saves the plan usage numbers to ~/.claude/usage-live.json and prints them.
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { homedir } from 'node:os';
import { join } from 'node:path';

let input = {};
try { input = JSON.parse(readFileSync(0, 'utf8')); } catch {}
const rl = input.rate_limits || {};
const five = rl.five_hour || {}, week = rl.seven_day || {};

const toMs = v => (v == null ? null : typeof v === 'number' ? (v > 1e12 ? v : v * 1000) : Date.parse(v));
const left = ms => {
  if (ms == null || Number.isNaN(ms)) return '';
  const m = Math.max(0, Math.round((ms - Date.now()) / 60000));
  return m >= 60 ? `${Math.floor(m / 60)}h${String(m % 60).padStart(2, '0')}m` : `${m}m`;
};

const out = {
  at: Date.now(),
  five_hour_pct: five.used_percentage ?? null,
  five_hour_resets_at: five.resets_at ?? null,
  seven_day_pct: week.used_percentage ?? null,
  seven_day_resets_at: week.resets_at ?? null,
};
if (out.five_hour_pct !== null || out.seven_day_pct !== null) {
  try {
    const dir = join(homedir(), '.claude');
    mkdirSync(dir, { recursive: true });
    writeFileSync(join(dir, 'usage-live.json'), JSON.stringify(out));
  } catch {}
}

const parts = [];
if (out.five_hour_pct !== null) parts.push(`5h ${Math.round(out.five_hour_pct)}%` + (left(toMs(out.five_hour_resets_at)) ? ` (resets in ${left(toMs(out.five_hour_resets_at))})` : ''));
if (out.seven_day_pct !== null) parts.push(`week ${Math.round(out.seven_day_pct)}%`);
console.log(parts.length ? parts.join(' | ') : 'usage: waiting for first reply');
