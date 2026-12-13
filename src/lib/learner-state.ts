// Learner state that otherwise lives only in this browser: DSA lesson ticks, Mastery chapter ticks,
// the Review queue and each pattern's practice reviews. src/sync.ts commits it to learner/state.json
// so it survives cache resets, follows you across devices, and a tutor can read what you keep missing.
// Merge rules (pure, tested in tests/learner-state.test.ts):
//   tick lists      - the list changed most recently wins (so unticking syncs); never-stamped lists union
//   Review queue    - per item, the most recently reviewed copy wins; a Reset wins over anything reviewed before it
//   practice books  - per concept, the most recently practised record wins
import { getJSON, setJSON } from './learn-store.ts';
import { loadStore, loadWarning, migrate, emptyStore, REVISION_KEY, STORE_VERSION, type Store, type Item } from './revision.ts';

export const LIST_KEYS = ['citadel-dsa-lessons-done-v1', 'citadel-mastery-chapters-done-v1', 'citadel-course-v1'] as const;
export const stampKey = (key: string) => `${key}:at`;
export const RESET_KEY = `${REVISION_KEY}:resetAt`;
const PRACTICE_KEY = /^citadel-[a-z0-9-]+-review-v1$/;

type Row = { last: number } & Record<string, unknown>;
export interface LearnerState {
  v: 1;
  lists: Record<string, { ids: string[]; at: number }>;
  revision: Store;
  revisionResetAt: number;
  practice: Record<string, Record<string, Row>>;
}

export const emptyState = (): LearnerState => ({ v: 1, lists: {}, revision: emptyStore(), revisionResetAt: 0, practice: {} });

const num = (x: unknown) => (typeof x === 'number' && Number.isFinite(x) && x >= 0 ? x : 0);
const isObj = (x: unknown): x is Record<string, unknown> => !!x && typeof x === 'object' && !Array.isArray(x);

// Untrusted JSON (the git file) -> a valid state; anything malformed is dropped, never thrown.
export function parseState(raw: unknown): LearnerState {
  const s = emptyState();
  if (!isObj(raw)) return s;
  if (isObj(raw.lists)) for (const [k, v] of Object.entries(raw.lists)) {
    if (isObj(v) && Array.isArray(v.ids)) s.lists[k] = { ids: v.ids.filter((x): x is string => typeof x === 'string'), at: num(v.at) };
  }
  const rev = migrate(raw.revision);
  if (rev.ok) s.revision = rev.store;
  s.revisionResetAt = num(raw.revisionResetAt);
  if (isObj(raw.practice)) for (const [k, book] of Object.entries(raw.practice)) {
    if (!PRACTICE_KEY.test(k) || !isObj(book)) continue;
    s.practice[k] = parseBook(book);
  }
  return s;
}

function parseBook(book: Record<string, unknown>): Record<string, Row> {
  const out: Record<string, Row> = {};
  for (const [id, row] of Object.entries(book)) if (isObj(row) && num(row.last) > 0) out[id] = row as Row;
  return out;
}

export function mergeState(a: LearnerState, b: LearnerState): LearnerState {
  const lists: LearnerState['lists'] = {};
  for (const k of new Set([...Object.keys(a.lists), ...Object.keys(b.lists)])) {
    const x = a.lists[k] ?? { ids: [], at: 0 }, y = b.lists[k] ?? { ids: [], at: 0 };
    lists[k] = x.at === y.at ? { ids: [...new Set([...x.ids, ...y.ids])].sort(), at: x.at } : x.at > y.at ? x : y;
  }

  // The side reset more recently is the base; the other side contributes only items reviewed after that reset.
  const [base, other] = a.revisionResetAt >= b.revisionResetAt ? [a, b] : [b, a];
  const resetAt = base.revisionResetAt;
  const items: Record<string, Item> = { ...base.revision.items };
  for (const it of Object.values(other.revision.items)) {
    if (resetAt > 0 && (it.lastAt ?? 0) <= resetAt) continue;
    const mine = items[it.id];
    if (!mine || (it.lastAt ?? 0) > (mine.lastAt ?? 0)) items[it.id] = it;
  }

  const practice: LearnerState['practice'] = {};
  for (const k of new Set([...Object.keys(a.practice), ...Object.keys(b.practice)])) {
    const book = { ...(a.practice[k] ?? {}) };
    for (const [id, row] of Object.entries(b.practice[k] ?? {})) if (!book[id] || row.last > book[id].last) book[id] = row;
    practice[k] = book;
  }
  return { v: 1, lists, revision: { v: STORE_VERSION, items }, revisionResetAt: resetAt, practice };
}

// Key-sorted JSON, so two states with the same content compare equal and the git diff stays stable.
export function canonical(value: unknown): string {
  const sort = (x: unknown): unknown =>
    Array.isArray(x) ? x.map(sort) : isObj(x) ? Object.fromEntries(Object.keys(x).sort().map((k) => [k, sort(x[k])])) : x;
  return JSON.stringify(sort(value), null, 2) + '\n';
}

// --- browser side ---

// Call after a Review "Reset" or "Replace" import: that choice then wins over older synced history.
export const markRevisionReset = () => setJSON(RESET_KEY, Date.now());

export function readLocal(): LearnerState {
  const s = emptyState();
  for (const k of LIST_KEYS) {
    const ids = getJSON<unknown>(k);
    if (Array.isArray(ids)) s.lists[k] = { ids: ids.filter((x): x is string => typeof x === 'string'), at: num(getJSON(stampKey(k))) };
  }
  s.revision = loadStore(); // an unreadable local store loads as empty and is never overwritten (see writeLocal)
  s.revisionResetAt = num(getJSON(RESET_KEY));
  for (let i = 0; i < localStorage.length; i++) {
    const k = localStorage.key(i)!;
    const book = PRACTICE_KEY.test(k) ? getJSON<unknown>(k) : null;
    if (isObj(book)) s.practice[k] = parseBook(book);
  }
  return s;
}

export function writeLocal(s: LearnerState): void {
  for (const [k, { ids, at }] of Object.entries(s.lists)) {
    if (!(LIST_KEYS as readonly string[]).includes(k)) continue;
    setJSON(k, ids);
    setJSON(stampKey(k), at);
  }
  if (!loadWarning()) setJSON(REVISION_KEY, s.revision);
  setJSON(RESET_KEY, s.revisionResetAt);
  for (const [k, book] of Object.entries(s.practice)) if (PRACTICE_KEY.test(k)) setJSON(k, book);
}
