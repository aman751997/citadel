import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

// Exercises every compiled design in src/lld-lessons/mc-infra-builds.mdx: the KV store (demo, nested rollback and
// commit, tombstones, TTL boundary, a random oracle comparison), the mini Kafka (demo, partition order by key,
// per-group offsets, rewind redelivery, back-pressure, producers against workers) and the notification service
// (demo, fallback, retry backoff, throttle, mute, template failures, decorator order).
public class Check {
    static int checks = 0;

    static void eq(Object expected, Object actual, String what) {
        checks++;
        if (!Objects.equals(expected, actual))
            throw new AssertionError(what + ": expected <" + expected + "> but got <" + actual + ">");
    }
    static void yes(boolean c, String what) { eq(true, c, what); }
    static void throwsOn(Class<? extends Throwable> type, Runnable r, String what) {
        checks++;
        try { r.run(); } catch (Throwable t) {
            if (type.isInstance(t)) return;
            throw new AssertionError(what + ": threw " + t + " instead of " + type.getSimpleName());
        }
        throw new AssertionError(what + ": did not throw " + type.getSimpleName());
    }

    public static void main(String[] args) throws Exception {
        kvDemo(); kvNested(); kvDeleteAndTtl(); kvOracle();
        mqDemo(); mqOrderAndGroups(); mqRewind(); mqBackPressure(); mqProducersVsWorkers(); mqFailureRedelivers();
        notifDemo(); notifBehaviours(); notifDecoratorOrder();
        System.out.println("OK mc-infra-builds: " + checks + " checks passed");
    }

    // ---------------------------------------------------------------- KV
    static String g(B_kv.KvStore kv, String k) { return kv.get(k).orElse("none"); }

    static void kvDemo() {
        eq(List.of("inner sees a=none", "after inner rollback a=2", "after commit a=2",
                   "session at 99ms=x", "session at 100ms=none"), B_kv.demo(), "kv demo transcript");
    }

    static void kvNested() {
        long[] now = {0};
        B_kv.KvStore kv = new B_kv.KvStore(() -> now[0]);
        kv.set("a", "1");
        kv.begin(); kv.set("a", "2");
        kv.begin(); kv.set("a", "3"); kv.set("b", "x");
        eq("3", g(kv, "a"), "innermost write visible");
        kv.rollback();
        eq("2", g(kv, "a"), "inner rollback restores outer write");
        eq("none", g(kv, "b"), "inner key gone after rollback");
        kv.rollback();
        eq("1", g(kv, "a"), "outer rollback restores committed");

        kv.begin(); kv.set("a", "2"); kv.begin(); kv.set("a", "3"); kv.commit();   // inner commit merges to parent
        eq("3", g(kv, "a"), "inner commit visible in parent");
        kv.rollback();                                                            // outer rollback undoes both
        eq("1", g(kv, "a"), "outer rollback undoes an inner commit");

        kv.begin(); kv.set("a", "9"); kv.commit();
        eq("9", g(kv, "a"), "last commit reaches committed data");
        throwsOn(IllegalStateException.class, kv::rollback, "rollback with no transaction");
        throwsOn(IllegalStateException.class, kv::commit, "commit with no transaction");
    }

    static void kvDeleteAndTtl() {
        long[] now = {0};
        B_kv.KvStore kv = new B_kv.KvStore(() -> now[0]);
        eq(false, kv.delete("nope"), "delete of a missing key");
        kv.set("a", "1");
        kv.begin();
        eq(true, kv.delete("a"), "delete returns existed");
        eq("none", g(kv, "a"), "tombstone hides committed value");
        eq(false, kv.delete("a"), "second delete is false");
        kv.rollback();
        eq("1", g(kv, "a"), "delete then rollback restores");
        kv.begin(); kv.delete("a"); kv.commit();
        eq("none", g(kv, "a"), "delete then commit removes");

        kv.set("t", "v", 50);
        now[0] = 49; eq("v", g(kv, "t"), "live one ms before expiry");
        now[0] = 50; eq("none", g(kv, "t"), "dead at expiry");
        kv.set("t", "v2", 50);                       // set again at now=50 -> expires 100
        kv.set("t", "forever");                      // plain set clears the TTL
        now[0] = 10_000; eq("forever", g(kv, "t"), "plain set removes expiry");

        kv.set("u", "old");
        kv.begin(); kv.set("u", "new", 10);
        now[0] += 10;
        eq("none", g(kv, "u"), "expired entry in a layer hides the older live value");
        kv.rollback();
        eq("old", g(kv, "u"), "rollback brings the committed value back");
    }

    // Oracle: begin copies the whole map, rollback restores it, commit merges it down. Same semantics, brute force.
    static void kvOracle() {
        Random rnd = new Random(7);
        long[] now = {0};
        B_kv.KvStore kv = new B_kv.KvStore(() -> now[0]);
        Deque<Map<String, String>> oracle = new ArrayDeque<>();
        Map<String, String> base = new HashMap<>();
        String[] keys = {"a", "b", "c", "d"};
        int mismatches = 0;
        for (int step = 0; step < 4000; step++) {
            Map<String, String> cur = oracle.isEmpty() ? base : oracle.peek();
            String k = keys[rnd.nextInt(keys.length)];
            switch (rnd.nextInt(7)) {
                case 0, 1 -> { String v = "v" + step; kv.set(k, v); cur.put(k, v); }
                case 2 -> { boolean had = cur.containsKey(k); if (kv.delete(k) != had) mismatches++; cur.remove(k); }
                case 3 -> { if (oracle.size() < 6) { kv.begin(); oracle.push(new HashMap<>(cur)); } }
                case 4 -> { if (!oracle.isEmpty()) { kv.rollback(); oracle.pop(); } }
                case 5 -> {
                    if (!oracle.isEmpty()) {
                        kv.commit();
                        Map<String, String> top = oracle.pop();
                        if (oracle.isEmpty()) { base.clear(); base.putAll(top); } else { oracle.peek().clear(); oracle.peek().putAll(top); }
                    }
                }
                default -> { /* read below */ }
            }
            Map<String, String> now2 = oracle.isEmpty() ? base : oracle.peek();
            for (String key : keys) if (!Objects.equals(now2.get(key), kv.get(key).orElse(null))) mismatches++;
        }
        eq(0, mismatches, "4000 random operations agree with the copy-on-begin oracle");
    }

    // ---------------------------------------------------------------- queue
    static void mqDemo() {
        eq(List.of("billing got 5", "user-A order: A0,A1,A2,A3", "audit still sees 5"), B_mq.demo(), "queue demo transcript");
    }

    static void mqOrderAndGroups() {
        B_mq.Broker b = new B_mq.Broker();
        b.createTopic("t", 4, 1000);
        b.subscribe("t", "g1"); b.subscribe("t", "g2");
        String[] keys = {"k1", "k2", "k3"};
        for (int i = 0; i < 50; i++) for (String k : keys) b.publish("t", k, k + ":" + i, 100);
        B_mq.GroupConsumer c1 = b.consumer("t", "g1", 0, 1);
        List<B_mq.Message> all = new ArrayList<>();
        while (true) { List<B_mq.Message> batch = c1.poll(7, 0); if (batch.isEmpty()) break; all.addAll(batch); }
        eq(150, all.size(), "g1 reads everything");
        for (String k : keys) {
            List<Integer> seq = new ArrayList<>(); Set<Integer> parts = new HashSet<>();
            for (B_mq.Message m : all) if (m.key().equals(k)) { seq.add(Integer.parseInt(m.value().split(":")[1])); parts.add(m.partition()); }
            eq(1, parts.size(), k + " lives in one partition");
            List<Integer> sorted = new ArrayList<>(seq); Collections.sort(sorted);
            eq(sorted, seq, k + " arrives in publish order");
            eq(50, seq.size(), k + " count");
        }
        c1.commit(all);
        eq(150, b.consumer("t", "g2", 0, 1).poll(1000, 0).size(), "g2 offsets untouched by g1 commits");
        eq(0, c1.poll(10, 0).size(), "g1 has nothing new");
        eq(0L, b.partitions("t").stream().mapToLong(p -> p.lag("g1")).sum(), "g1 lag is zero");
        yes(b.partitions("t").stream().mapToLong(p -> p.lag("g2")).sum() == 150, "g2 lag still 150");

        // two members of one group split partitions with no overlap
        B_mq.Broker b2 = new B_mq.Broker();
        b2.createTopic("t", 4, 1000); b2.subscribe("t", "g");
        for (int i = 0; i < 40; i++) b2.publish("t", "key" + i, "v" + i, 100);
        List<B_mq.Message> m0 = b2.consumer("t", "g", 0, 2).poll(100, 0), m1 = b2.consumer("t", "g", 1, 2).poll(100, 0);
        eq(40, m0.size() + m1.size(), "two members cover everything");
        Set<Integer> p0 = new HashSet<>(), p1 = new HashSet<>();
        m0.forEach(m -> p0.add(m.partition())); m1.forEach(m -> p1.add(m.partition()));
        p0.retainAll(p1);
        yes(p0.isEmpty(), "members never share a partition");
        // keyless messages spread out
        B_mq.Broker b3 = new B_mq.Broker();
        b3.createTopic("t", 3, 100); b3.subscribe("t", "g");
        Set<Integer> spread = new HashSet<>();
        for (int i = 0; i < 6; i++) spread.add(b3.publish("t", null, "x", 10).partition());
        eq(3, spread.size(), "null keys round-robin");
        throwsOn(IllegalArgumentException.class, () -> b3.publish("missing", "k", "v", 1), "unknown topic");
    }

    static void mqRewind() {
        B_mq.Broker b = new B_mq.Broker();
        b.createTopic("t", 1, 100); b.subscribe("t", "g");
        for (int i = 0; i < 5; i++) b.publish("t", "k", "v" + i, 10);
        B_mq.GroupConsumer c = b.consumer("t", "g", 0, 1);
        List<B_mq.Message> first = c.poll(3, 0);
        eq(3, first.size(), "batch of three");
        c.rewind();                                           // crash before commit
        List<B_mq.Message> again = c.poll(3, 0);
        eq(first, again, "uncommitted batch is redelivered");
        c.commit(again);
        c.rewind();
        List<B_mq.Message> rest = c.poll(10, 0);
        eq(2, rest.size(), "after commit only the rest is delivered");
        eq(3L, rest.get(0).offset(), "next offset is 3");
        throwsOn(IllegalArgumentException.class, () -> b.partitions("t").get(0).commit("g", 99), "commit beyond delivered");
        throwsOn(IllegalArgumentException.class, () -> b.partitions("t").get(0).commit("nobody", 1), "unknown group");
    }

    static void mqBackPressure() throws Exception {
        B_mq.Broker b = new B_mq.Broker();
        b.createTopic("t", 1, 2); b.subscribe("t", "g");
        b.publish("t", "k", "a", 10); b.publish("t", "k", "b", 10);
        throwsOn(B_mq.BackPressureException.class, () -> b.publish("t", "k", "c", 20), "third publish on a full partition");
        B_mq.GroupConsumer c = b.consumer("t", "g", 0, 1);
        List<B_mq.Message> got = c.poll(10, 0);
        throwsOn(B_mq.BackPressureException.class, () -> b.publish("t", "k", "c", 20), "reading alone does not free space");
        c.commit(got);
        b.publish("t", "k", "c", 10);                          // committing trimmed the log
        eq(1, c.poll(10, 0).size(), "space freed after commit");

        // a blocked producer wakes when a consumer commits
        B_mq.Broker b2 = new B_mq.Broker();
        b2.createTopic("t", 1, 1); b2.subscribe("t", "g");
        b2.publish("t", "k", "first", 10);
        CompletableFuture<B_mq.Message> blocked = CompletableFuture.supplyAsync(() -> b2.publish("t", "k", "second", 5000));
        Thread.sleep(50);
        yes(!blocked.isDone(), "producer is blocked while the buffer is full");
        B_mq.GroupConsumer c2 = b2.consumer("t", "g", 0, 1);
        c2.commit(c2.poll(10, 0));
        eq(1L, blocked.get(5, TimeUnit.SECONDS).offset(), "blocked producer completes after the commit");
    }

    static void mqProducersVsWorkers() throws Exception {
        B_mq.Broker b = new B_mq.Broker();
        b.createTopic("jobs", 6, 40);                          // small buffer: producers must back off
        b.subscribe("jobs", "workers");
        int producers = 8, perProducer = 500;
        ConcurrentHashMap<String, List<Integer>> seen = new ConcurrentHashMap<>();
        AtomicInteger handled = new AtomicInteger();
        AtomicBoolean stop = new AtomicBoolean();
        List<Thread> workers = B_mq.Workers.start(b, "jobs", "workers", 3, m -> {
            seen.computeIfAbsent(m.key(), k -> Collections.synchronizedList(new ArrayList<>())).add(Integer.parseInt(m.value()));
            handled.incrementAndGet();
        }, stop);
        ExecutorService pool = Executors.newFixedThreadPool(producers);
        List<Future<?>> fs = new ArrayList<>();
        for (int p = 0; p < producers; p++) {
            int id = p;
            fs.add(pool.submit(() -> { for (int i = 0; i < perProducer; i++) b.publish("jobs", "p" + id, String.valueOf(i), 10_000); }));
        }
        for (Future<?> f : fs) f.get(60, TimeUnit.SECONDS);
        pool.shutdown();
        long deadline = System.currentTimeMillis() + 30_000;
        while (handled.get() < producers * perProducer && System.currentTimeMillis() < deadline) Thread.sleep(10);
        stop.set(true);
        for (Thread t : workers) t.join(5000);
        eq(producers * perProducer, handled.get(), "every message handled exactly once with no failures");
        for (int p = 0; p < producers; p++) {
            List<Integer> seq = seen.get("p" + p);
            List<Integer> expected = new ArrayList<>();
            for (int i = 0; i < perProducer; i++) expected.add(i);
            eq(expected, new ArrayList<>(seq), "producer " + p + " order survives three workers");
        }
    }

    static void mqFailureRedelivers() throws Exception {
        B_mq.Broker b = new B_mq.Broker();
        b.createTopic("t", 2, 100); b.subscribe("t", "g");
        for (int i = 0; i < 20; i++) b.publish("t", "k" + (i % 4), "v" + i, 10);
        ConcurrentHashMap<String, AtomicInteger> deliveries = new ConcurrentHashMap<>();
        AtomicBoolean failedOnce = new AtomicBoolean();
        AtomicBoolean stop = new AtomicBoolean();
        List<Thread> ts = B_mq.Workers.start(b, "t", "g", 2, m -> {
            deliveries.computeIfAbsent(m.value(), k -> new AtomicInteger()).incrementAndGet();
            if (m.value().equals("v7") && failedOnce.compareAndSet(false, true)) throw new RuntimeException("boom");
        }, stop);
        long deadline = System.currentTimeMillis() + 10_000;
        while ((deliveries.size() < 20 || deliveries.get("v7").get() < 2) && System.currentTimeMillis() < deadline) Thread.sleep(10);
        stop.set(true);
        for (Thread t : ts) t.join(5000);
        eq(20, deliveries.size(), "no message lost after a handler failure");
        yes(deliveries.get("v7").get() >= 2, "the failed message was delivered again");
    }

    // ---------------------------------------------------------------- notifications
    static void notifDemo() {
        eq(List.of("#1 SENT [EMAIL:FAILED, SMS:SENT]", "#2 SENT [EMAIL:FAILED, SMS:SENT]", "#3 THROTTLED [EMAIL:FAILED, SMS:THROTTLED]",
                   "email attempts=9 sleeps=[100, 200, 100, 200, 100, 200]", "sms got [+91-00000: Hi Asha, your code is 481, +91-00000: Hi Asha, your code is 482]"),
           B_notif.demo(), "notification demo transcript");
    }

    static B_notif.User user(String id, List<B_notif.Kind> order, Set<String> muted) {
        return new B_notif.User(id, "Asha", Map.of(B_notif.Kind.EMAIL, "e-" + id, B_notif.Kind.SMS, "s-" + id, B_notif.Kind.PUSH, "p-" + id), order, muted);
    }

    static void notifBehaviours() {
        eq("Hi Asha, code 7!", B_notif.render("Hi {{ name }}, code {{code}}!", Map.of("name", "Asha", "code", "7")), "render fills placeholders");
        eq("no placeholders", B_notif.render("no placeholders", Map.of()), "render plain text");
        throwsOn(IllegalArgumentException.class, () -> B_notif.render("x {{code}}", Map.of()), "missing variable");
        throwsOn(IllegalArgumentException.class, () -> B_notif.render("x {{code", Map.of("code", "1")), "unclosed placeholder");

        long[] now = {0};
        List<Long> sleeps = new ArrayList<>();
        B_notif.FakeSender email = new B_notif.FakeSender(B_notif.Kind.EMAIL, 2);     // fails twice, then works
        B_notif.FakeSender sms = new B_notif.FakeSender(B_notif.Kind.SMS, 0);
        B_notif.FakeSender push = new B_notif.FakeSender(B_notif.Kind.PUSH, 0);
        B_notif.NotificationService svc = new B_notif.NotificationService();
        svc.register(new B_notif.RetrySender(email, 3, 100, sleeps::add));
        svc.register(new B_notif.RateLimitedSender(sms, 2, 1000, () -> now[0]));
        svc.register(push);
        svc.addTemplate("hi", "Hello {{name}}");
        svc.addUser(user("u1", List.of(B_notif.Kind.EMAIL, B_notif.Kind.SMS), Set.of("promo")));
        svc.addUser(user("u2", List.of(B_notif.Kind.SMS, B_notif.Kind.PUSH), Set.of()));
        svc.addUser(new B_notif.User("u3", "Bo", Map.of(B_notif.Kind.PUSH, "p-u3"), List.of(B_notif.Kind.EMAIL, B_notif.Kind.SMS, B_notif.Kind.PUSH), Set.of()));

        B_notif.Outcome o = svc.notify("u1", "alert", "hi", Map.of());
        eq(B_notif.Result.SENT, o.result(), "retry recovers the primary channel");
        eq(B_notif.Kind.EMAIL, o.via(), "no fallback needed after retry works");
        eq(3, email.attempts, "two failures then success = three attempts");
        eq(List.of(100L, 200L), sleeps, "exponential backoff delays");
        eq(List.of("e-u1: Hello Asha"), email.sent, "template rendered with the user's name");

        B_notif.Outcome muted = svc.notify("u1", "promo", "hi", Map.of());
        eq(B_notif.Result.SKIPPED, muted.result(), "muted category skipped");
        eq(3, email.attempts, "muted sends nothing");

        for (int i = 0; i < 2; i++) eq(B_notif.Result.SENT, svc.notify("u2", "a", "hi", Map.of()).result(), "u2 within limit " + i);
        B_notif.Outcome throttled = svc.notify("u2", "a", "hi", Map.of());
        eq(B_notif.Result.THROTTLED, throttled.result(), "third in the window is throttled");
        eq(0, push.sent.size(), "throttled does not fall back to push");
        now[0] = 1000;                                          // window slides: old timestamps (t=0) are out
        eq(B_notif.Result.SENT, svc.notify("u2", "a", "hi", Map.of()).result(), "limit frees after the window");
        eq(B_notif.Result.SENT, svc.notify("u1", "alert", "hi", Map.of()).result(), "limits are per user");

        B_notif.Outcome none = svc.notify("u3", "a", "hi", Map.of());
        eq(B_notif.Result.SENT, none.result(), "channel without an address or sender is skipped");
        eq(B_notif.Kind.PUSH, none.via(), "u3 only has push");
        eq(List.of("PUSH:SENT"), none.trail(), "trail shows only channels actually tried");

        B_notif.FakeSender dead1 = new B_notif.FakeSender(B_notif.Kind.EMAIL, 99), dead2 = new B_notif.FakeSender(B_notif.Kind.SMS, 99);
        B_notif.NotificationService down = new B_notif.NotificationService();
        down.register(dead1); down.register(dead2);
        down.addTemplate("hi", "Hello {{name}}");
        down.addUser(user("u9", List.of(B_notif.Kind.EMAIL, B_notif.Kind.SMS), Set.of()));
        B_notif.Outcome failed = down.notify("u9", "a", "hi", Map.of());
        eq(B_notif.Result.FAILED, failed.result(), "every channel down");
        eq(List.of("EMAIL:FAILED", "SMS:FAILED"), failed.trail(), "both channels tried in order");
        throwsOn(IllegalArgumentException.class, () -> down.notify("ghost", "a", "hi", Map.of()), "unknown user");
        throwsOn(IllegalArgumentException.class, () -> down.notify("u9", "a", "nope", Map.of()), "unknown template");
        throwsOn(IllegalArgumentException.class, () -> down.notify("u9", "a", "hi2", Map.of()), "unknown template again");
        down.addTemplate("needs", "code {{code}}");
        throwsOn(IllegalArgumentException.class, () -> down.notify("u9", "a", "needs", Map.of()), "missing variable rejected");
        eq(1, dead1.attempts, "render failures happen before any channel is tried");
    }

    static void notifDecoratorOrder() {
        long[] now = {0};
        // Correct: RateLimit(Retry(raw)). One notification = one quota unit, however many retries.
        B_notif.FakeSender dead = new B_notif.FakeSender(B_notif.Kind.EMAIL, 99);
        B_notif.Sender good = new B_notif.RateLimitedSender(new B_notif.RetrySender(dead, 2, 1, ms -> {}), 2, 60_000, () -> now[0]);
        eq(B_notif.Result.FAILED, good.send(new B_notif.Delivery("u", "a", "b")), "first notification fails after its retries");
        eq(B_notif.Result.FAILED, good.send(new B_notif.Delivery("u", "a", "b")), "second still gets to try");
        eq(B_notif.Result.THROTTLED, good.send(new B_notif.Delivery("u", "a", "b")), "third is throttled");
        eq(4, dead.attempts, "two notifications x two attempts");

        // Wrong: Retry(RateLimit(raw)). Retries spend quota.
        B_notif.FakeSender dead2 = new B_notif.FakeSender(B_notif.Kind.EMAIL, 99);
        B_notif.Sender bad = new B_notif.RetrySender(new B_notif.RateLimitedSender(dead2, 2, 60_000, () -> now[0]), 3, 1, ms -> {});
        eq(B_notif.Result.THROTTLED, bad.send(new B_notif.Delivery("u", "a", "b")), "one notification exhausts the quota and hits the limit");
        eq(2, dead2.attempts, "only two real attempts happened before the third was refused");
        eq(B_notif.Result.THROTTLED, bad.send(new B_notif.Delivery("u", "a", "b")), "the user is now locked out for the whole window");
        eq(2, dead2.attempts, "and nothing more was even tried");
    }
}
