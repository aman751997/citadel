// The course: Dec 2026 → Apr 2027 plan as one ordered list of sessions, shown one at a time on /today/.
// Picks are written out (not derived from done flags) so a session never changes after you start it.
// Session ids are stable ("w3-tue"); progress is the list of finished ids (localStorage, synced to git).
// tests/course.test.ts checks every problem slug and lesson slug exists.
import { DSA, type DsaProblem } from './dsa.ts';

export const COURSE_KEY = 'citadel-course-v1';
// The private Notion page: mock & interview log + job hunt (never the schedule).
export const PLAN_URL = 'https://app.notion.com/p/435dcce9875a81e1ba60fb207336930b';

type Day = 'mon' | 'tue' | 'wed' | 'thu' | 'fri' | 'sat' | 'sun';
type Wed = { java: string } | { lld: string; extra?: string } | { mock: string };
type Sun = { mock: string } | { gate: 1 | 2 } | { job: string };

interface Week {
  w: number;
  light?: boolean; // holiday week: no Friday re-solve
  mon: string[]; tue: string[]; thu: string[]; // LeetCode slugs from src/dsa.ts
  wed?: Wed;
  sat: string[]; // SD lesson slugs (src/lessons)
  sun: Sun;
  apply?: string; // job-hunt step added to Sunday
}

const WEEKS: Week[] = [
  { w: 1, mon: ['container-with-most-water'], tue: ['3sum', 'squares-of-a-sorted-array'], thu: ['append-characters-to-string-to-make-subsequence'],
    wed: { java: 'Collections internals: HashMap, ConcurrentHashMap, equals/hashCode' }, sat: ['caching'],
    sun: { mock: 'URL shortener' }, apply: 'Rewrite your resume bullets outcome-first, from the Mastery war stories. Every claim true as built. Update LinkedIn (headline, about, recruiters-only open-to-work).' },
  { w: 2, light: true, mon: ['best-time-to-buy-and-sell-stock'], tue: ['permutation-in-string', 'fruit-into-baskets'], thu: [],
    sat: ['queues-streams'], sun: { job: 'Fill the target board (Notion): about 5 sparring, 8 solid-exit and 7 FAANG/adjacent companies.' } },
  { w: 3, light: true, mon: ['range-sum-query-immutable'], tue: ['product-of-array-except-self', 'subarray-sum-equals-k'], thu: ['group-anagrams', 'longest-consecutive-sequence'],
    wed: { lld: 'structural-patterns' }, sat: ['load-balancing'],
    sun: { job: 'Story 1 out loud, timed to 2 minutes: the multi-tenant filter leak (Field Notes → multi-tenant filter bugs). Then start a referral list per target company.' } },
  { w: 4, mon: ['valid-parentheses'], tue: ['min-stack', 'daily-temperatures'], thu: ['evaluate-reverse-polish-notation', 'car-fleet'],
    wed: { java: 'Concurrency I: threads, executors, CompletableFuture, synchronized vs Lock' }, sat: ['blob-cdn', 'search'],
    sun: { mock: 'Behavioral: tell me about yourself, why you are leaving, the layoff question, one project story' },
    apply: 'Finish the referral list. Send the first 3 sparring-tier applications.' },
  { w: 5, mon: ['reverse-linked-list'], tue: ['linked-list-cycle', 'merge-two-sorted-lists'], thu: ['reorder-list', 'lru-cache'],
    wed: { lld: 'behavioral-patterns' }, sat: ['rate-limiter'], sun: { mock: 'Rate limiter' }, apply: 'Send 3 sparring-tier applications.' },
  { w: 6, mon: ['binary-search'], tue: ['search-in-rotated-sorted-array', 'find-minimum-in-rotated-sorted-array'], thu: ['koko-eating-bananas', 'time-based-key-value-store'],
    wed: { java: 'Concurrency II: volatile and the memory model, atomics, deadlock, producer-consumer' }, sat: ['typeahead'],
    sun: { gate: 1 }, apply: 'Send 3 sparring-tier applications.' },
  { w: 7, mon: ['kth-largest-element-in-an-array'], tue: ['top-k-frequent-elements', 'k-closest-points-to-origin'], thu: ['task-scheduler', 'merge-k-sorted-lists'],
    wed: { lld: 'concurrency-for-lld' }, sat: ['url-shortener'],
    sun: { job: 'Story 2 out loud, timed: the PII vault. Send 3 applications.' } },
  { w: 8, mon: ['merge-intervals'], tue: ['insert-interval', 'non-overlapping-intervals'], thu: ['meeting-rooms-ii', 'remove-nth-node-from-end-of-list'],
    wed: { java: 'JVM: memory areas, G1 GC, class loading, diagnosing OOM and leaks' }, sat: ['pattern-realtime'],
    sun: { mock: 'News feed (fan-out)' }, apply: 'From now on, applications go to solid-exit companies too. Send 3.' },
  { w: 9, mon: ['invert-binary-tree'], tue: ['maximum-depth-of-binary-tree', 'diameter-of-binary-tree'], thu: ['lowest-common-ancestor-of-a-binary-tree', 'validate-binary-search-tree'],
    wed: { lld: 'machine-coding-protocol', extra: 'Then a 45-minute timed machine-coding round: Parking Lot.' }, sat: ['pattern-fanout'],
    sun: { job: 'Story 3 out loud, timed: the status-model consolidation. Send 3 applications.' } },
  { w: 10, mon: ['kth-smallest-element-in-a-bst'], tue: ['construct-binary-tree-from-preorder-and-inorder-traversal', 'binary-tree-level-order-traversal'], thu: ['binary-tree-right-side-view', 'binary-tree-zigzag-level-order-traversal'],
    wed: { java: 'Spring Boot: dependency injection, proxies, @Transactional traps' }, sat: ['pattern-contention'],
    sun: { mock: 'DSA: two never-seen mediums, 45 minutes' }, apply: 'Send 3 applications.' },
  { w: 11, mon: ['number-of-islands'], tue: ['max-area-of-island', 'rotting-oranges'], thu: ['clone-graph', 'pacific-atlantic-water-flow'],
    wed: { lld: 'classic-problems', extra: 'Then a 45-minute timed machine-coding round: Splitwise.' }, sat: ['pattern-geospatial'],
    sun: { mock: 'Behavioral: leadership, a conflict, a failure, and the reporting-engine story (claim only what is built)' },
    apply: 'Send 3 applications.' },
  { w: 12, mon: ['subsets'], tue: ['combination-sum', 'permutations'], thu: ['word-search', 'letter-combinations-of-a-phone-number'],
    wed: { java: 'JPA and PostgreSQL: N+1, lazy loading, isolation and MVCC, indexes, EXPLAIN' }, sat: ['pattern-async-jobs'],
    sun: { gate: 2 }, apply: 'Send 3 applications.' },
  { w: 13, mon: ['climbing-stairs'], tue: ['house-robber', 'coin-change'], thu: ['longest-increasing-subsequence', 'word-break'],
    wed: { lld: 'classic-problems', extra: 'Then a 45-minute timed machine-coding round: LRU cache or rate limiter.' }, sat: ['pattern-partitioning'],
    sun: { mock: 'Metrics monitoring system' }, apply: 'From now on, FAANG and FAANG-adjacent applications too. Send 3.' },
  { w: 14, mon: ['unique-paths'], tue: ['longest-common-subsequence', 'partition-equal-subset-sum'], thu: ['edit-distance', 'coin-change-ii'],
    wed: { java: 'Distributed services: idempotent APIs, retries and timeouts, outbox, dead-letter queues' }, sat: ['pattern-timeseries', 'pattern-sync-collab'],
    sun: { job: 'Story 5 out loud, timed: the AI pipeline / medical RAG (Mastery dossier). Send 3 applications.' } },
  { w: 15, mon: ['course-schedule'], tue: ['number-of-connected-components-in-an-undirected-graph', 'network-delay-time'], thu: ['implement-trie-prefix-tree', 'design-add-and-search-words-data-structure'],
    wed: { java: 'AI/LLM integration from Java, and your RAG flagship story' }, sat: ['llm-inference', 'rag'],
    sun: { mock: 'Document Q&A with RAG' }, apply: 'Send 3 applications.' },
  { w: 16, mon: ['maximum-subarray'], tue: ['jump-game', 'gas-station'], thu: ['single-number', 'rotate-image'],
    wed: { mock: 'Full Java tech round: 45 minutes mixed (collections, concurrency, Spring, JPA)' }, sat: ['llm-gateway'],
    sun: { mock: 'DSA: two never-seen mediums, 45 minutes' }, apply: 'Send 3 applications.' },
];

export interface Step { text: string; href?: string }
export interface Problem { name: string; href: string; lesson: string; slug: string; diff: string }
export interface Session {
  id: string;
  week: number;
  title: string;
  minutes: number;
  kind: 'dsa' | 'resolve' | 'java' | 'lld' | 'sd' | 'mock' | 'job' | 'gate';
  steps: Step[];
  problems: Problem[]; // ticked as solved when the session is finished
}

const byLc = new Map<string, { p: DsaProblem; lesson: string; title: string; core: boolean }>();
for (const pat of DSA) for (const p of pat.problems) byLc.set(p.lc, { p, lesson: pat.lesson ?? '', title: pat.title, core: !!pat.core });

export const leetcode = (p: DsaProblem) => (p.premium && p.lint ? p.lint : `https://leetcode.com/problems/${p.lc}/`);
const problem = (lc: string): Problem => {
  const hit = byLc.get(lc);
  if (!hit) throw new Error(`course: unknown problem ${lc}`);
  return { name: hit.p.name, href: leetcode(hit.p), lesson: hit.lesson, slug: lc, diff: hit.p.diff };
};
const patternOf = (lc: string) => byLc.get(lc)!.title;

export function buildCourse(base: string): Session[] {
  const out: Session[] = [];
  const seenLessons = new Set<string>();
  const review: Step = { text: 'Warm-up, 5 minutes: clear what is due in the Review queue.', href: `${base}review/` };

  const dsa = (w: Week, day: Day, lcs: string[], timed: boolean): Session => {
    const probs = lcs.map(problem);
    const steps: Step[] = [review];
    if (lcs.some((lc) => byLc.get(lc)!.core)) steps.push({ text: 'Type this pattern’s template from memory (2 minutes), then check it.', href: `${base}dsa/lessons/core-templates/` });
    for (const p of probs) if (p.lesson && !seenLessons.has(p.lesson)) {
      seenLessons.add(p.lesson);
      steps.push({ text: `Read the ${patternOf(p.slug)} lesson up to its first problem (about 20 minutes).`, href: `${base}dsa/lessons/${p.lesson}/` });
    }
    for (const p of probs) steps.push({ text: timed
      ? `${p.name} — timer on, 30 minutes, then the hint ladder.`
      : `${p.name} — read only the problem, name the pattern, brute force out loud, then code it in Java.`, href: p.href });
    return { id: `w${w.w}-${day}`, week: w.w, kind: 'dsa', minutes: 50, problems: probs, steps,
      title: `${timed ? 'Timed DSA' : 'DSA'}: ${[...new Set(lcs.map(patternOf))].join(' + ')}${lcs.some((lc) => byLc.get(lc)!.core) ? ' ★ core' : ' · lite'}` };
  };

  const sd = (id: string, week: number, lessons: string[], title: string, minutes = 120): Session => ({ id, week, kind: 'sd', minutes, problems: [], title,
    steps: [review, ...lessons.flatMap((s) => [
      { text: `15 minutes, no reading: sketch your own design on paper for this lesson’s problem — requirements → API → boxes → data model → one deep dive.` },
      { text: 'Read the lesson. Mark where your sketch was wrong. Answer the quizzes; say the 30-second and 2-minute answers out loud before opening them.', href: `${base}sd/lessons/${s}/` }]),
      { text: 'Mark the lesson complete at the bottom of its page.' }] });

  const sync: Step = { text: 'One-time setup: click “🔗 link git sync” in the top bar, so this course and your ticks follow you to any device.' };
  for (const w of WEEKS) {
    const prev = WEEKS.find((x) => x.w === w.w - 1), older = WEEKS.find((x) => x.w === w.w - 3);
    const mon = dsa(w, 'mon', w.mon, false);
    if (w.w === 1) mon.steps.unshift(sync);
    out.push(mon, dsa(w, 'tue', w.tue, false));

    if (w.wed) {
      const wed = w.wed;
      if ('java' in wed) out.push({ id: `w${w.w}-wed`, week: w.w, kind: 'java', minutes: 50, problems: [], title: `Java grill: ${wed.java.split(':')[0]}`,
        steps: [review, { text: `In Claude, run /interview-buddy and say: "grill me on ${wed.java}". Answer out loud, no notes, as if in a round.` },
          { text: 'Write the 2–3 edges you missed into the mock log (Notion).', href: PLAN_URL }] });
      else if ('lld' in wed) out.push({ id: `w${w.w}-wed`, week: w.w, kind: 'lld', minutes: 50, problems: [], title: `LLD: ${wed.lld.replace(/-/g, ' ')}`,
        steps: [review, { text: 'Read the lesson. Before each design section, sketch your own classes on paper first.', href: `${base}lld/lessons/${wed.lld}/` },
          ...(wed.extra ? [{ text: `${wed.extra} Run it with /interview-buddy ("machine coding mock").` }] : []),
          { text: 'Tick the lesson on the LLD page.', href: `${base}lld/` }] });
      else out.push({ id: `w${w.w}-wed`, week: w.w, kind: 'mock', minutes: 50, problems: [], title: `Mock: ${wed.mock.split(':')[0]}`,
        steps: [{ text: `In Claude, run /interview-buddy and say: "mock: ${wed.mock}". Timer on, no notes.` },
          { text: 'Log the score and what hurt in the mock log (Notion).', href: PLAN_URL }] });
    }

    if (w.thu.length) out.push(dsa(w, 'thu', w.thu, true));

    if (!w.light) {
      const again = [prev?.tue[0], older?.thu[0]].filter((x): x is string => !!x);
      if (again.length) out.push({ id: `w${w.w}-fri`, week: w.w, kind: 'resolve', minutes: 30, problems: [], title: 'Re-solve from memory',
        steps: [review, ...again.map((lc) => ({ text: `${problem(lc).name} — blank file, no peeking. You solved it before; prove it stuck.`, href: problem(lc).href })),
          { text: 'Couldn’t do it? That is the useful result: reread its lesson section, then try once more tomorrow.' }] });
    }

    out.push(sd(`w${w.w}-sat`, w.w, w.sat, `System design: ${w.sat.map((s) => s.replace('pattern-', '').replace(/-/g, ' ')).join(' + ')}`));

    const sun = w.sun, apply = w.apply ? [{ text: w.apply, href: PLAN_URL }] : [];
    if ('mock' in sun) out.push({ id: `w${w.w}-sun`, week: w.w, kind: 'mock', minutes: 60, problems: [], title: `Mock: ${sun.mock.split(':')[0]}`,
      steps: [{ text: `In Claude, run /interview-buddy and say: "${/^(DSA|Behavioral)/.test(sun.mock) ? sun.mock : `SD mock: ${sun.mock}`}". 45 minutes, timer on, no notes.` },
        { text: 'Log the score, what hurt and next week’s fix in the mock log (Notion).', href: PLAN_URL }, ...apply] });
    else if ('job' in sun) out.push({ id: `w${w.w}-sun`, week: w.w, kind: 'job', minutes: 60, problems: [], title: 'Job hunt', steps: [{ text: sun.job, href: PLAN_URL }, ...apply] });
    else out.push({ id: `w${w.w}-sun`, week: w.w, kind: 'gate', minutes: 90, problems: [], title: `Gate ${sun.gate}`,
      steps: sun.gate === 1
        ? [{ text: 'Part 1 — in Claude: /interview-buddy, "Gate 1 DSA: one never-seen medium, 30-minute limit". Pass = solved and explained inside 30 minutes.' },
           { text: 'Part 2 — "Gate 1 SD mock: a problem I have not studied (you pick, e.g. a notification system), cold". Pass = you reach the wrap-up inside 45 minutes.' },
           { text: 'Log both results. Failed a part? This session stays open: retry it next weekend, and keep going with the course meanwhile.', href: PLAN_URL }, ...apply]
        : [{ text: 'Part 1 — /interview-buddy, "Gate 2 DSA mock: a graph problem, 30 minutes".' },
           { text: 'Part 2 — "grill me on Java concurrency, interview pace". Pass = no answer you would be embarrassed by.' },
           { text: 'Part 3 — "Gate 2 SD mock" on an unseen problem. Pass = average score 3/5 or better.' },
           { text: 'Log all three. Retry any failed part next weekend.', href: PLAN_URL }, ...apply] });
  }

  // Week 17: Boss week — every SD pattern in one design and the machine-coding set, before the final gate.
  const mc = (id: string, lesson: string, title: string): Session => ({ id, week: 17, kind: 'lld', minutes: 90, problems: [], title: `Machine coding: ${title}`,
    steps: [review,
      { text: 'Pick one problem. Read only its requirements, then sketch your classes on paper (10 minutes) before opening “find the classes”.', href: `${base}lld/lessons/${lesson}/` },
      { text: 'Type it from the lesson’s minute-by-minute plan: AI off, no copy-paste, Main must run (60 minutes).' },
      { text: 'Read the trap and the minute-60 follow-up, then add the follow-up code yourself.' },
      { text: 'The other problems on the page are your next drills: /interview-buddy, "machine coding mock" and name one.' },
      { text: 'Tick the lesson on the LLD page.', href: `${base}lld/` }] });
  out.push(
    { id: 'w17-mon', week: 17, kind: 'resolve', minutes: 50, problems: [], title: 'Boss week · re-solves + one unseen',
      steps: [review, ...['permutation-in-string', 'house-robber'].map((lc) => ({ text: `${problem(lc).name} — 20 minutes, blank file.`, href: problem(lc).href })),
        { text: '/interview-buddy, "one never-seen medium, 30 minutes". Name the pattern in the first 5 minutes.' }] },
    mc('w17-tue', 'mc-games-and-engines', 'games and a task scheduler'),
    sd('w17-wed', 17, ['latest-problems'], 'System design: the 2026 set (speed round)', 90),
    mc('w17-thu', 'mc-infra-builds', 'KV store, pub-sub queue, notifications'),
    mc('w17-fri', 'mc-money-and-marketplace', 'wallet, order book, cab booking'),
    sd('w17-sat', 17, ['boss-food-delivery'], 'Boss Fight I: food delivery, end to end'),
    sd('w17-sun', 17, ['boss-ai-agent'], 'Boss Fight II: AI research agent, end to end'),
  );
  out.at(-1)!.steps.push({ text: 'Then /interview-buddy, "SD mock: food delivery, cold, 45 minutes". Log the score.', href: PLAN_URL });

  // Week 18: the final gate is a whole simulated onsite.
  const mixed = ['3sum', 'lru-cache', 'koko-eating-bananas', 'course-schedule', 'coin-change', 'merge-intervals'];
  out.push(
    { id: 'w18-mon', week: 18, kind: 'gate', minutes: 50, title: 'Final gate · DSA round 1', problems: [],
      steps: [{ text: '/interview-buddy, "onsite DSA round: two never-seen mediums, 45 minutes". Pass = both solved, complexity explained.' }, { text: 'Log it.', href: PLAN_URL }] },
    { id: 'w18-tue', week: 18, kind: 'resolve', minutes: 50, problems: [], title: 'Final gate · timed re-solves',
      steps: mixed.slice(0, 3).map((lc) => ({ text: `${problem(lc).name} — 20 minutes, blank file.`, href: problem(lc).href })) },
    { id: 'w18-wed', week: 18, kind: 'mock', minutes: 50, problems: [], title: 'Final gate · behavioral round',
      steps: [{ text: '/interview-buddy, "behavioral mock: senior backend, 45 minutes". Use your 5 stories.' }, { text: 'Log it.', href: PLAN_URL }] },
    { id: 'w18-thu', week: 18, kind: 'mock', minutes: 60, problems: [], title: 'Final gate · LLD round',
      steps: [{ text: '/interview-buddy, "machine coding mock, 60 minutes, a problem I have not seen".' }, { text: 'Log it.', href: PLAN_URL }] },
    { id: 'w18-fri', week: 18, kind: 'resolve', minutes: 50, problems: [], title: 'Final gate · timed re-solves',
      steps: mixed.slice(3).map((lc) => ({ text: `${problem(lc).name} — 20 minutes, blank file.`, href: problem(lc).href })) },
    { id: 'w18-sat', week: 18, kind: 'gate', minutes: 60, problems: [], title: 'Final gate · SD round',
      steps: [{ text: '/interview-buddy, "onsite SD mock: an unseen problem, 45 minutes". Pass = 3/5 or better.' }, { text: 'Log it.', href: PLAN_URL }] },
    { id: 'w18-sun', week: 18, kind: 'gate', minutes: 60, problems: [], title: 'Final gate · DSA round 2 and debrief',
      steps: [{ text: '/interview-buddy, "onsite DSA round 2: two never-seen mediums, 45 minutes".' },
        { text: '/interview-buddy, "debrief my final gate week and plan what comes next". From here the course becomes: real interviews, plus whatever they expose.', href: PLAN_URL }] },
  );
  return out;
}

// First session not yet finished, in course order.
export const currentIndex = (sessions: { id: string }[], done: readonly string[]) => {
  const finished = new Set(done);
  const i = sessions.findIndex((s) => !finished.has(s.id));
  return i < 0 ? sessions.length : i;
};
