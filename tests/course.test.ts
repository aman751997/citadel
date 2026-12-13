import test from 'node:test';
import assert from 'node:assert/strict';
import { existsSync } from 'node:fs';
import { buildCourse, currentIndex } from '../src/course.ts';

const course = buildCourse('/citadel/');

test('session ids are unique and stable-looking', () => {
  const ids = course.map((s) => s.id);
  assert.equal(new Set(ids).size, ids.length);
  for (const id of ids) assert.match(id, /^w\d+-(mon|tue|wed|thu|fri|sat|sun)$/);
});

test('every lesson link points at a lesson file that exists', () => {
  const dirs: Record<string, string> = { dsa: 'src/dsa-lessons', sd: 'src/lessons', lld: 'src/lld-lessons' };
  for (const s of course) for (const st of s.steps) {
    const m = st.href?.match(/^\/citadel\/(dsa|sd|lld)\/lessons\/([^/]+)\/$/);
    if (m) assert.ok(existsSync(`${dirs[m[1]]}/${m[2]}.mdx`), `${s.id}: missing ${m[1]} lesson ${m[2]}`);
  }
});

test('no new DSA problem is assigned twice, and none is already solved in dsa.ts', async () => {
  const { DSA } = await import('../src/dsa.ts');
  const solved = new Set(DSA.flatMap((p) => p.problems.filter((q) => q.done).map((q) => q.lc)));
  const seen = new Set<string>();
  for (const s of course) for (const p of s.problems) {
    assert.ok(!seen.has(p.slug), `${p.slug} assigned twice`);
    seen.add(p.slug);
    if (s.id !== 'w1-mon') assert.ok(!solved.has(p.slug), `${s.id}: ${p.slug} already solved`);
  }
  assert.ok(seen.size >= 70, `only ${seen.size} problems`);
});

test('current session is the first unfinished one, in course order', () => {
  assert.equal(currentIndex(course, []), 0);
  assert.equal(currentIndex(course, [course[0].id, course[2].id]), 1);
  assert.equal(currentIndex(course, course.map((s) => s.id)), course.length);
});
