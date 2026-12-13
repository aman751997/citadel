import test from 'node:test';
import assert from 'node:assert/strict';
import { mergeState, parseState, canonical, emptyState, type LearnerState } from '../src/lib/learner-state.ts';
import type { Item } from '../src/lib/revision.ts';

const T = 1_700_000_000_000;
const item = (id: string, lastAt: number | null, box = 1): Item =>
  ({ id, wing: 'dsa', path: 'dsa/lessons/heaps/', anchor: 'a', kind: 'quiz', title: 'Which heap → top-k?', lesson: 'Heaps', box, dueAt: T, lastAt, reviews: 1 });
const state = (p: Partial<LearnerState>): LearnerState => ({ ...emptyState(), ...p });
const withItems = (...items: Item[]) => ({ v: 1, items: Object.fromEntries(items.map((i) => [i.id, i])) });
const L = 'citadel-dsa-lessons-done-v1';

test('tick lists: the list changed last wins, so an untick on one device syncs', () => {
  const a = state({ lists: { [L]: { ids: ['heaps'], at: T + 5 } } });
  const b = state({ lists: { [L]: { ids: ['heaps', 'tries'], at: T } } });
  assert.deepEqual(mergeState(a, b).lists[L].ids, ['heaps']);
  assert.deepEqual(mergeState(b, a).lists[L].ids, ['heaps']);
});

test('tick lists: never-stamped lists (data from before sync) are unioned', () => {
  const a = state({ lists: { [L]: { ids: ['tries'], at: 0 } } });
  const b = state({ lists: { [L]: { ids: ['heaps'], at: 0 } } });
  assert.deepEqual(mergeState(a, b).lists[L].ids, ['heaps', 'tries']);
});

test('review queue: per item the most recently reviewed copy wins, others are kept', () => {
  const a = state({ revision: withItems(item('x', T + 10, 3), item('only-a', T)) });
  const b = state({ revision: withItems(item('x', T, 1), item('only-b', T)) });
  const m = mergeState(a, b).revision.items;
  assert.equal(m.x.box, 3);
  assert.deepEqual(Object.keys(m).sort(), ['only-a', 'only-b', 'x']);
});

test('review queue: a reset wins over history reviewed before it, not over reviews after it', () => {
  const reset = state({ revisionResetAt: T + 100, revision: withItems() });
  const older = state({ revision: withItems(item('old', T + 50), item('newer', T + 200), item('never', null)) });
  for (const m of [mergeState(reset, older), mergeState(older, reset)]) {
    assert.deepEqual(Object.keys(m.revision.items), ['newer']);
    assert.equal(m.revisionResetAt, T + 100);
  }
});

test('practice books: per concept the latest practice wins', () => {
  const k = 'citadel-heaps-review-v1';
  const a = state({ practice: { [k]: { topk: { last: T + 9, level: 2 }, kway: { last: T, level: 0 } } } });
  const b = state({ practice: { [k]: { topk: { last: T, level: 0 }, median: { last: T, level: 1 } } } });
  const m = mergeState(a, b).practice[k];
  assert.equal(m.topk.level, 2);
  assert.deepEqual(Object.keys(m).sort(), ['kway', 'median', 'topk']);
});

test('parseState drops malformed parts instead of throwing', () => {
  assert.deepEqual(parseState(null), emptyState());
  const s = parseState({ lists: { [L]: { ids: ['ok', 7], at: -3 }, bad: 'x' }, revision: { v: 99, items: {} }, practice: { 'not-a-key': {}, 'citadel-tries-review-v1': { a: { last: 'x' }, b: { last: T } } } });
  assert.deepEqual(s.lists[L], { ids: ['ok'], at: 0 });
  assert.deepEqual(s.revision.items, {});
  assert.deepEqual(Object.keys(s.practice), ['citadel-tries-review-v1']);
  assert.deepEqual(Object.keys(s.practice['citadel-tries-review-v1']), ['b']);
});

test('merging is stable: merged state merged again with either side does not change', () => {
  const a = state({ lists: { [L]: { ids: ['b', 'a'], at: 0 } }, revision: withItems(item('x', T)) });
  const b = state({ lists: { [L]: { ids: ['c'], at: 0 } }, revision: withItems(item('y', T)) });
  const m = mergeState(a, b);
  assert.equal(canonical(mergeState(m, b)), canonical(m));
  assert.equal(canonical(mergeState(a, m)), canonical(m));
  assert.equal(canonical(parseState(JSON.parse(canonical(m)))), canonical(m));
});
