// Browser → git auto-sync for progress. Commits src/progress.json to the repo through the
// GitHub Contents API using a fine-grained personal access token that lives ONLY in this
// browser's localStorage — it is never rendered into the site or sent anywhere except
// api.github.com. No token stored → sync is silently off and the manual copy-report flow
// still works.
//
// Merge strategy: always GET the latest progress.json from the repo first (another device
// or the buddy may be ahead of the build this page came from), union in the local overlay
// keys, and PUT only if something new appeared. localStorage is left untouched — overlays
// dedupe away on page load once the redeployed site bakes them in.
//
// The same sync also round-trips learner/state.json (lesson ticks, Review queue, practice
// reviews; see src/lib/learner-state.ts). That file is not baked into the site: it is merged
// back into localStorage, so a new device or a cleared cache gets its history back.

import { readLocal, writeLocal, mergeState, parseState, canonical } from './lib/learner-state.ts';

const OWNER = 'aman751997';
const REPO = 'citadel';
const FILE = 'src/progress.json';
const STATE_FILE = 'learner/state.json'; // browser-only learner state; deploy.yml ignores it
const BRANCH = 'main';
const TOKEN_KEY = 'sdc-gh-token';

const KEYS = {
  sd: 'sdc-progress',
  lld: 'sdc-lld-progress',
  dsa: 'sdc-dsa-solves',
} as const;

type Track = keyof typeof KEYS;
type Progress = Record<Track, string[]>;

export const getToken = (): string => localStorage.getItem(TOKEN_KEY) || '';
export const setToken = (t: string): void => localStorage.setItem(TOKEN_KEY, t.trim());
export const clearToken = (): void => localStorage.removeItem(TOKEN_KEY);

const localOf = (t: Track): string[] => {
  try {
    return JSON.parse(localStorage.getItem(KEYS[t]) || '[]');
  } catch {
    return [];
  }
};

const gh = (path: string, init?: RequestInit) =>
  fetch(`https://api.github.com/repos/${OWNER}/${REPO}/${path}`, {
    ...init,
    headers: {
      Authorization: `Bearer ${getToken()}`,
      Accept: 'application/vnd.github+json',
      'X-GitHub-Api-Version': '2022-11-28',
      ...(init?.headers as Record<string, string> | undefined),
    },
  });

export type SyncResult = 'synced' | 'nothing' | 'no-token' | 'error';

let inFlight: Promise<SyncResult> | null = null;

export async function sync(onStatus?: (msg: string) => void): Promise<SyncResult> {
  if (!getToken()) return 'no-token';
  if (inFlight) return inFlight;
  inFlight = doSync(onStatus).finally(() => {
    inFlight = null;
  });
  return inFlight;
}

async function doSync(onStatus?: (msg: string) => void): Promise<SyncResult> {
  const status = (m: string) => onStatus?.(m);
  try {
    status('🔄 syncing…');
    const added = await syncProgress();
    const learner = await syncLearner();
    if (added === 0 && !learner) {
      status('✅ synced');
      return 'nothing';
    }
    status(added ? `✅ synced (+${added})` : '✅ synced');
    return 'synced';
  } catch (e) {
    status('⚠️ sync failed');
    console.warn('[citadel sync]', e);
    return 'error';
  }
}

// Completion ids, baked into the site at build time: union with the repo copy, push if anything is new.
async function syncProgress(): Promise<number> {
  const res = await gh(`contents/${FILE}?ref=${BRANCH}`);
  if (!res.ok) throw new Error(`GET ${res.status}`);
  const file = await res.json();
  const current: Partial<Progress> = JSON.parse(fromBase64(file.content));

  const merged = {} as Progress;
  let added = 0;
  for (const t of Object.keys(KEYS) as Track[]) {
    const union = new Set([...(current[t] || []), ...localOf(t)]);
    merged[t] = [...union].sort();
    added += merged[t].length - (current[t] || []).length;
  }
  if (added === 0) return 0;

  const put = await gh(`contents/${FILE}`, {
    method: 'PUT',
    body: JSON.stringify({
      message: `progress: browser sync — ${added} new`,
      content: toBase64(JSON.stringify(merged, null, 2) + '\n'),
      sha: file.sha,
      branch: BRANCH,
    }),
  });
  if (!put.ok) throw new Error(`PUT ${put.status}`);
  return added;
}

// Learner state is two-way: pull the repo copy into this browser, push what only this browser has.
// Returns true when anything changed on either side. A 409/422 means another device wrote in
// between, so re-read and merge once more.
async function syncLearner(): Promise<boolean> {
  for (let attempt = 0; attempt < 3; attempt++) {
    const res = await gh(`contents/${STATE_FILE}?ref=${BRANCH}`);
    if (!res.ok && res.status !== 404) throw new Error(`GET state ${res.status}`);
    const file = res.ok ? await res.json() : null;
    const remote = parseState(file ? JSON.parse(fromBase64(file.content)) : null);
    const local = readLocal();
    const merged = mergeState(local, remote);
    const pulled = canonical(merged) !== canonical(local);
    if (pulled) writeLocal(merged);
    if (file && canonical(merged) === canonical(remote)) return pulled;

    const put = await gh(`contents/${STATE_FILE}`, {
      method: 'PUT',
      body: JSON.stringify({
        message: 'learner: browser sync',
        content: toBase64(canonical(merged)),
        ...(file ? { sha: file.sha } : {}),
        branch: BRANCH,
      }),
    });
    if (put.status === 409 || put.status === 422) continue;
    if (!put.ok) throw new Error(`PUT state ${put.status}`);
    return true;
  }
  throw new Error('state: kept conflicting with another device');
}

// GitHub's Contents API speaks base64; question titles in the Review queue are not ASCII-only.
function toBase64(text: string): string {
  let bin = '';
  for (const b of new TextEncoder().encode(text)) bin += String.fromCharCode(b);
  return btoa(bin);
}
const fromBase64 = (b64: string) => new TextDecoder().decode(Uint8Array.from(atob(b64.replace(/\n/g, '')), (c) => c.charCodeAt(0)));

let timer: number | undefined;

// Debounced sync — call after any completion click; batches rapid toggles into one commit.
export function queueSync(onStatus?: (msg: string) => void): void {
  if (!getToken()) return;
  clearTimeout(timer);
  timer = window.setTimeout(() => void sync(onStatus), 2000);
}
