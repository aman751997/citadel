import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

// Exercises every compiled design in src/lld-lessons/mc-money-and-marketplace.mdx:
// the wallet (demo output, retries, key reuse, overdraft leaves no trace, validation, an 8-thread storm in both
// directions that must finish, keep the total constant and sum the ledger to zero), the order book (demo trades,
// price-time priority, resting-price execution, partial fills, market orders, cancel, a random-order invariant
// check that the book never crosses and quantity is conserved) and cab booking (nearest match, fare and surge
// maths, the ride state table, cancel and complete freeing the driver, threads racing for one driver).
public class Check {
    static int checks = 0;

    static void eq(Object expected, Object actual, String what) {
        checks++;
        if (!Objects.equals(expected, actual))
            throw new AssertionError(what + ": expected <" + expected + "> but got <" + actual + ">");
    }
    static void yes(boolean condition, String what) { eq(true, condition, what); }
    static void throwsOn(Class<? extends Throwable> type, Runnable r, String what) {
        checks++;
        try { r.run(); } catch (Throwable t) {
            if (type.isInstance(t)) return;
            throw new AssertionError(what + ": threw " + t + " instead of " + type.getSimpleName());
        }
        throw new AssertionError(what + ": did not throw " + type.getSimpleName());
    }

    public static void main(String[] args) throws Exception {
        walletBasics();
        walletRetries();
        walletValidation();
        walletStorm();
        walletOppositeDirections();
        walletSameKeyThreads();
        bookDemo();
        bookPriority();
        bookPartialAndMarket();
        bookCancel();
        bookRandom();
        cabDemo();
        cabMatching();
        cabStateMachine();
        cabFreesDriver();
        cabRaceOneDriver();
        cabRaceManyDrivers();
        System.out.println("OK mc-money-and-marketplace: " + checks + " checks passed");
    }

    // ------------------------------------------------------------------ wallet
    static B_wallet.Wallet funded(long each, String... ids) {
        B_wallet.Wallet w = new B_wallet.Wallet();
        for (String id : ids) { w.open(id); w.addMoney("seed-" + id, id, each); }
        return w;
    }

    static void walletBasics() {
        eq(List.of("asha=37950 ravi=12050", "ledger sum=0", "top-up 50000 -> 50000", "transfer -12050 -> 37950"),
           B_wallet.walletDemo(), "wallet demo output");
        B_wallet.Wallet w = funded(10_000, "a", "b");
        eq(10_000L, w.balance("a"), "top-up credits");
        eq(-20_000L, w.balance(B_wallet.Wallet.BANK), "BANK mirrors the top-ups");
        eq(0L, w.totalBalance(), "everything sums to zero");
        eq(0L, w.ledgerSum(), "ledger sums to zero");
    }

    static void walletRetries() {
        B_wallet.Wallet w = funded(10_000, "a", "b");
        B_wallet.Transfer t1 = w.transfer("k1", "a", "b", 3_000);
        B_wallet.Transfer t2 = w.transfer("k1", "a", "b", 3_000);
        yes(t1 == t2, "retry returns the same receipt");
        eq(7_000L, w.balance("a"), "debited once");
        eq(13_000L, w.balance("b"), "credited once");
        eq(2, w.statement("a").size(), "top-up and one transfer only");
        throwsOn(IllegalStateException.class, () -> w.transfer("k1", "a", "b", 3_001), "same key, other amount");
        throwsOn(IllegalStateException.class, () -> { w.open("c"); w.transfer("k1", "a", "c", 3_000); }, "same key, other receiver");
        w.transfer("k1", "b", "a", 1_000);                    // keys are per sender: b can use "k1" freely
        eq(8_000L, w.balance("a"), "same key text from another sender is a different payment");

        int before = w.statement("a").size();
        throwsOn(B_wallet.InsufficientFundsException.class, () -> w.transfer("big", "a", "b", 1_000_000), "overdraft");
        eq(before, w.statement("a").size(), "overdraft leaves no entry on the sender");
        eq(8_000L, w.balance("a"), "overdraft leaves the balance");
        eq(0L, w.ledgerSum(), "ledger still zero");
        List<B_wallet.Entry> stmt = w.statement("a");
        eq(w.balance("a"), stmt.get(stmt.size() - 1).balanceAfter(), "statement ends on the balance");
        long running = 0;
        for (B_wallet.Entry e : stmt) { running += e.delta(); eq(running, e.balanceAfter(), "running balance"); }
    }

    static void walletValidation() {
        B_wallet.Wallet w = funded(100, "a", "b");
        throwsOn(IllegalArgumentException.class, () -> w.transfer("x", "a", "b", 0), "zero amount");
        throwsOn(IllegalArgumentException.class, () -> w.transfer("x", "a", "b", -5), "negative amount");
        throwsOn(IllegalArgumentException.class, () -> w.transfer("x", "a", "a", 5), "self transfer");
        throwsOn(NoSuchElementException.class, () -> w.transfer("x", "a", "ghost", 5), "unknown receiver");
        throwsOn(IllegalArgumentException.class, () -> w.transfer("x", B_wallet.Wallet.BANK, "a", 5), "BANK is internal");
        throwsOn(IllegalStateException.class, () -> w.open("a"), "duplicate account");
        throwsOn(IllegalStateException.class, () -> w.open(B_wallet.Wallet.BANK), "BANK is reserved");
    }

    static void walletStorm() throws Exception {
        String[] ids = {"a1", "a2", "a3", "a4", "a5", "a6"};
        B_wallet.Wallet w = funded(1_000_000, ids);
        int threads = 8, perThread = 20_000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        AtomicInteger ok = new AtomicInteger(), refused = new AtomicInteger();
        List<Future<?>> fs = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            final int seed = t;
            fs.add(pool.submit(() -> {
                Random r = new Random(seed);
                for (int i = 0; i < perThread; i++) {
                    String from = ids[r.nextInt(ids.length)], to = ids[r.nextInt(ids.length)];
                    if (from.equals(to)) continue;
                    try { w.transfer("s" + seed + "-" + i, from, to, 1 + r.nextInt(300_000)); ok.incrementAndGet(); }
                    catch (B_wallet.InsufficientFundsException e) { refused.incrementAndGet(); }
                }
            }));
        }
        for (Future<?> f : fs) f.get(20, TimeUnit.SECONDS);   // a deadlock shows up as a timeout here
        pool.shutdown();
        yes(ok.get() > 1000 && refused.get() > 0, "the storm both succeeded and hit overdrafts");
        eq(0L, w.totalBalance(), "total balance constant");
        eq(0L, w.ledgerSum(), "ledger sums to zero");
        long users = 0;
        for (String id : ids) {
            long b = w.balance(id);
            yes(b >= 0, "no negative balance " + id);
            users += b;
            long sum = 0;
            for (B_wallet.Entry e : w.statement(id)) sum += e.delta();
            eq(b, sum, "statement sums to balance " + id);
        }
        eq(6_000_000L, users, "user money is exactly what was added");
    }

    static void walletOppositeDirections() throws Exception {
        B_wallet.Wallet w = funded(10_000_000, "a", "b");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<?> f1 = pool.submit(() -> { for (int i = 0; i < 50_000; i++) w.transfer("p" + i, "a", "b", 1); });
        Future<?> f2 = pool.submit(() -> { for (int i = 0; i < 50_000; i++) w.transfer("q" + i, "b", "a", 1); });
        f1.get(20, TimeUnit.SECONDS);
        f2.get(20, TimeUnit.SECONDS);
        pool.shutdown();
        eq(10_000_000L, w.balance("a"), "equal and opposite flows cancel (a)");
        eq(10_000_000L, w.balance("b"), "equal and opposite flows cancel (b)");
    }

    static void walletSameKeyThreads() throws Exception {
        B_wallet.Wallet w = funded(10_000, "a", "b");
        int n = 16;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<B_wallet.Transfer>> fs = new ArrayList<>();
        for (int i = 0; i < n; i++) fs.add(pool.submit(() -> { go.await(); return w.transfer("same", "a", "b", 1_000); }));
        go.countDown();
        Set<String> ids = new HashSet<>();
        for (Future<B_wallet.Transfer> f : fs) ids.add(f.get(10, TimeUnit.SECONDS).id());
        pool.shutdown();
        eq(1, ids.size(), "16 concurrent retries produce one transfer id");
        eq(9_000L, w.balance("a"), "debited exactly once");
    }

    // -------------------------------------------------------------- order book
    static List<String> prices(List<B_book.Trade> ts) {
        List<String> out = new ArrayList<>();
        for (B_book.Trade t : ts) out.add(t.toString());
        return out;
    }

    static void bookDemo() {
        eq(List.of("buy 12 @102 -> [5@101, 3@101, 4@102]", "left on order 3: 6",
                   "market sell 10 -> [4@99]", "best bid=OptionalLong.empty ask=OptionalLong[102]"),
           B_book.bookDemo(), "book demo output");
    }

    static void bookPriority() {
        B_book.OrderBook b = new B_book.OrderBook();
        long o1 = b.limit(B_book.Side.SELL, 101, 5).orderId();
        long o2 = b.limit(B_book.Side.SELL, 101, 5).orderId();
        B_book.Placed buy = b.limit(B_book.Side.BUY, 101, 6);
        eq(List.of("5@101", "1@101"), prices(buy.trades()), "FIFO inside a price");
        eq(o1, buy.trades().get(0).sellId(), "oldest sell first");
        eq(o2, buy.trades().get(1).sellId(), "then the next");
        eq(4L, b.remaining(o2), "partially filled maker keeps its place and remainder");

        B_book.OrderBook c = new B_book.OrderBook();
        c.limit(B_book.Side.SELL, 102, 5);                    // earlier but worse
        c.limit(B_book.Side.SELL, 101, 5);                    // later but better
        B_book.Placed p = c.limit(B_book.Side.BUY, 105, 7);
        eq(List.of("5@101", "2@102"), prices(p.trades()), "better price beats earlier time, trades at resting price");
        eq(0L, c.remaining(p.orderId()), "buy fully filled, nothing rests");

        B_book.OrderBook d = new B_book.OrderBook();          // the sell side mirrors it
        d.limit(B_book.Side.BUY, 99, 5);
        d.limit(B_book.Side.BUY, 100, 5);
        eq(List.of("5@100", "1@99"), prices(d.limit(B_book.Side.SELL, 95, 6).trades()), "highest bid first");
    }

    static void bookPartialAndMarket() {
        B_book.OrderBook b = new B_book.OrderBook();
        b.limit(B_book.Side.SELL, 100, 4);
        B_book.Placed p = b.limit(B_book.Side.BUY, 100, 10);
        eq(List.of("4@100"), prices(p.trades()), "partial fill trades what is there");
        eq(6L, b.remaining(p.orderId()), "the remainder rests");
        eq(OptionalLong.of(100), b.bestBid(), "and becomes the best bid");
        eq(OptionalLong.empty(), b.bestAsk(), "ask side emptied, level removed");

        B_book.OrderBook c = new B_book.OrderBook();
        eq(OptionalLong.empty(), c.bestBid(), "empty book");
        eq(0, c.limit(B_book.Side.BUY, 99, 3).trades().size(), "no cross, no trade");
        c.limit(B_book.Side.SELL, 100, 3);
        eq(OptionalLong.of(99), c.bestBid(), "bid rests");
        eq(OptionalLong.of(100), c.bestAsk(), "ask rests");

        B_book.OrderBook m = new B_book.OrderBook();
        eq(0, m.market(B_book.Side.BUY, 5).trades().size(), "market into an empty book trades nothing");
        eq(OptionalLong.empty(), m.bestBid(), "and does not rest");
        m.limit(B_book.Side.SELL, 100, 2);
        m.limit(B_book.Side.SELL, 103, 2);
        B_book.Placed mk = m.market(B_book.Side.BUY, 10);
        eq(List.of("2@100", "2@103"), prices(mk.trades()), "market walks the levels");
        eq(0L, m.restingQty(), "unfilled market remainder is dropped");

        throwsOn(IllegalArgumentException.class, () -> m.limit(B_book.Side.BUY, 100, 0), "zero quantity");
        throwsOn(IllegalArgumentException.class, () -> m.limit(B_book.Side.BUY, 0, 1), "zero price");
    }

    static void bookCancel() {
        B_book.OrderBook b = new B_book.OrderBook();
        long a = b.limit(B_book.Side.BUY, 100, 5).orderId();
        long c = b.limit(B_book.Side.BUY, 100, 5).orderId();
        yes(b.cancel(a), "cancel a resting order");
        yes(!b.cancel(a), "cancel twice is false");
        yes(!b.cancel(9999), "cancel unknown is false");
        eq(List.of("5@100"), prices(b.limit(B_book.Side.SELL, 100, 9).trades()), "cancelled order is skipped");
        yes(!b.cancel(c), "cancel a filled order is false");
        eq(OptionalLong.empty(), b.bestBid(), "empty level removed");
        long lone = b.limit(B_book.Side.BUY, 90, 1).orderId();
        yes(b.cancel(lone), "cancel the only order at a level");
        eq(OptionalLong.empty(), b.bestBid(), "level removed after cancel");
    }

    static void bookRandom() {
        Random r = new Random(7);
        for (int round = 0; round < 200; round++) {
            B_book.OrderBook b = new B_book.OrderBook();
            long placedQty = 0, tradedQty = 0, cancelledQty = 0;
            List<Long> ids = new ArrayList<>();
            for (int i = 0; i < 60; i++) {
                B_book.Side side = r.nextBoolean() ? B_book.Side.BUY : B_book.Side.SELL;
                long qty = 1 + r.nextInt(20), px = 95 + r.nextInt(11);
                if (r.nextInt(8) == 0) {
                    B_book.Placed p = b.market(side, qty);
                    for (B_book.Trade t : p.trades()) tradedQty += t.qty();
                    placedQty += qty;
                    cancelledQty += qty - p.trades().stream().mapToLong(B_book.Trade::qty).sum();   // dropped remainder
                } else {
                    B_book.Placed p = b.limit(side, px, qty);
                    for (B_book.Trade t : p.trades()) {
                        tradedQty += t.qty();
                        yes(side == B_book.Side.BUY ? t.price() <= px : t.price() >= px, "never trades through the limit");
                    }
                    placedQty += qty;
                    ids.add(p.orderId());
                }
                if (r.nextInt(6) == 0 && !ids.isEmpty()) {
                    long id = ids.get(r.nextInt(ids.size()));
                    long rem = b.remaining(id);
                    if (b.cancel(id)) cancelledQty += rem;
                }
                OptionalLong bid = b.bestBid(), ask = b.bestAsk();
                if (bid.isPresent() && ask.isPresent()) yes(bid.getAsLong() < ask.getAsLong(), "book never crossed");
            }
            eq(placedQty, 2 * tradedQty + cancelledQty + b.restingQty(), "quantity is conserved (round " + round + ")");
        }
    }

    // ------------------------------------------------------------------- cab
    static class TestClock extends java.time.Clock {
        java.time.Instant now = java.time.Instant.parse("2026-03-13T09:00:00Z");
        void minutes(long m) { now = now.plusSeconds(m * 60); }
        public java.time.Instant instant() { return now; }
        public java.time.ZoneId getZone() { return java.time.ZoneOffset.UTC; }
        public java.time.Clock withZone(java.time.ZoneId z) { return this; }
    }

    static B_cab.Location at(double x, double y) { return new B_cab.Location(x, y); }

    static B_cab.CabService service(B_cab.MatchStrategy m, TestClock c) {
        return new B_cab.CabService(m, new B_cab.StandardFare(5_000, 1_200, 200), free -> free < 2 ? 1.5 : 1.0, c);
    }

    static void cabDemo() {
        eq(List.of("R1 -> d-near (surge 1.0)", "fare=14000", "state=COMPLETED driver now AVAILABLE"),
           B_cab.cabDemo(), "cab demo output");
    }

    static void cabMatching() {
        TestClock clock = new TestClock();
        B_cab.CabService svc = service(new B_cab.NearestFirst(10), clock);
        svc.register(new B_cab.Driver("far", at(8, 0), 5.0));
        svc.register(new B_cab.Driver("near", at(2, 0), 3.0));
        svc.register(new B_cab.Driver("tooFar", at(50, 0), 5.0));
        B_cab.Ride r1 = svc.request("u1", at(0, 0), at(1, 1));
        eq("near", r1.driver().id, "nearest driver wins");
        B_cab.Ride r2 = svc.request("u2", at(0, 0), at(1, 1));
        eq("far", r2.driver().id, "next nearest once the first is busy");
        throwsOn(B_cab.NoDriverException.class, () -> svc.request("u3", at(0, 0), at(1, 1)), "tooFar is outside the radius");
        eq(B_cab.RideState.CANCELLED, svc.ride("R3").state(), "the failed request ends CANCELLED");

        B_cab.CabService rated = service(new B_cab.RatedWithin(10), new TestClock());
        rated.register(new B_cab.Driver("near", at(1, 0), 3.0));
        rated.register(new B_cab.Driver("star", at(9, 0), 4.9));
        eq("star", rated.request("u", at(0, 0), at(1, 1)).driver().id, "rating strategy swaps in without touching the service");

        B_cab.Driver offline = new B_cab.Driver("off", at(0, 0), 5.0);
        B_cab.CabService svc2 = service(new B_cab.NearestFirst(10), new TestClock());
        svc2.register(offline);
        yes(offline.goOffline(), "go offline while free");
        throwsOn(B_cab.NoDriverException.class, () -> svc2.request("u", at(0, 0), at(1, 1)), "offline drivers are skipped");
    }

    static void cabStateMachine() {
        TestClock clock = new TestClock();
        B_cab.CabService svc = service(new B_cab.NearestFirst(10), clock);
        svc.register(new B_cab.Driver("d", at(1, 0), 4.0));
        B_cab.Ride r = svc.request("u", at(0, 0), at(5, 0));
        eq(1.5, r.surge, "one free driver: surge 1.5");
        throwsOn(IllegalStateException.class, () -> svc.complete(r.id, 5), "complete before start");
        svc.start(r.id);
        throwsOn(IllegalStateException.class, () -> svc.start(r.id), "start twice");
        throwsOn(IllegalStateException.class, () -> svc.cancel(r.id), "cannot cancel a started ride");
        clock.minutes(15);
        eq(21_000L, svc.complete(r.id, 5.0), "(5000 + 1200*5 + 200*15) * 1.5");
        eq(21_000L, r.fare(), "fare stored on the ride");
        throwsOn(IllegalStateException.class, () -> svc.complete(r.id, 5), "complete twice");
        throwsOn(IllegalStateException.class, () -> svc.cancel(r.id), "cancel after complete");

        B_cab.Ride bare = new B_cab.Ride("X", "u", at(0, 0), at(1, 1), 1.0);
        throwsOn(IllegalStateException.class, () -> bare.start(clock.instant()), "REQUESTED cannot start");
        throwsOn(IllegalStateException.class, () -> bare.complete(clock.instant(), 1, new B_cab.FlatFare(1)), "REQUESTED cannot complete");
        bare.cancel();
        throwsOn(IllegalStateException.class, () -> bare.assign(new B_cab.Driver("z", at(0, 0), 1)), "CANCELLED cannot be assigned");

        for (B_cab.RideState from : B_cab.RideState.values())
            for (B_cab.RideState to : B_cab.RideState.values()) {
                boolean legal = switch (from) {
                    case REQUESTED -> to == B_cab.RideState.ASSIGNED || to == B_cab.RideState.CANCELLED;
                    case ASSIGNED -> to == B_cab.RideState.STARTED || to == B_cab.RideState.CANCELLED;
                    case STARTED -> to == B_cab.RideState.COMPLETED;
                    default -> false;
                };
                eq(legal, from.canGoTo(to), "table " + from + " -> " + to);
            }

        TestClock c2 = new TestClock();
        B_cab.CabService flat = new B_cab.CabService(new B_cab.NearestFirst(10), new B_cab.FlatFare(30_000), free -> 2.0, c2);
        flat.register(new B_cab.Driver("d", at(0, 0), 4.0));
        B_cab.Ride f = flat.request("u", at(0, 0), at(1, 1));
        flat.start(f.id);
        c2.minutes(3);
        eq(30_000L, flat.complete(f.id, 1), "flat fare ignores surge: the strategy swaps");
    }

    static void cabFreesDriver() {
        TestClock clock = new TestClock();
        B_cab.CabService svc = service(new B_cab.NearestFirst(10), clock);
        B_cab.Driver d = new B_cab.Driver("d", at(1, 0), 4.0);
        svc.register(d);
        B_cab.Ride r = svc.request("u", at(0, 0), at(5, 0));
        eq(B_cab.DriverStatus.ON_RIDE, d.status(), "assigned driver is busy");
        svc.cancel(r.id);
        eq(B_cab.DriverStatus.AVAILABLE, d.status(), "cancel frees the driver");
        eq(B_cab.RideState.CANCELLED, r.state(), "ride cancelled");
        B_cab.Ride r2 = svc.request("u2", at(0, 0), at(5, 0));
        svc.start(r2.id);
        clock.minutes(10);
        svc.complete(r2.id, 5);
        eq(B_cab.DriverStatus.AVAILABLE, d.status(), "complete frees the driver");
        eq(at(5, 0), d.location(), "driver ends at the drop point");
        eq(1L, svc.freeDrivers(), "free drivers counted");
    }

    static void cabRaceOneDriver() throws Exception {
        for (int round = 0; round < 50; round++) {
            B_cab.CabService svc = service(new B_cab.NearestFirst(100), new TestClock());
            svc.register(new B_cab.Driver("only", at(1, 1), 4.0));
            int n = 60;
            ExecutorService pool = Executors.newFixedThreadPool(n);
            CountDownLatch go = new CountDownLatch(1);
            AtomicInteger assigned = new AtomicInteger(), none = new AtomicInteger();
            List<Future<?>> fs = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                final int rider = i;
                fs.add(pool.submit(() -> {
                    go.await();
                    try { svc.request("u" + rider, at(0, 0), at(2, 2)); assigned.incrementAndGet(); }
                    catch (B_cab.NoDriverException e) { none.incrementAndGet(); }
                    return null;
                }));
            }
            go.countDown();
            for (Future<?> f : fs) f.get(10, TimeUnit.SECONDS);
            pool.shutdown();
            eq(1, assigned.get(), "exactly one rider gets the only driver (round " + round + ")");
            eq(n - 1, none.get(), "everyone else is told no driver");
        }
    }

    static void cabRaceManyDrivers() throws Exception {
        B_cab.CabService svc = service(new B_cab.NearestFirst(1000), new TestClock());
        for (int i = 0; i < 20; i++) svc.register(new B_cab.Driver("d" + i, at(i, 0), 4.0));
        int riders = 100;
        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<B_cab.Ride>> fs = new ArrayList<>();
        for (int i = 0; i < riders; i++) {
            final int rider = i;
            fs.add(pool.submit(() -> {
                go.await();
                try { return svc.request("u" + rider, at(0, 0), at(2, 2)); } catch (B_cab.NoDriverException e) { return null; }
            }));
        }
        go.countDown();
        Set<String> drivers = new HashSet<>();
        int assigned = 0;
        for (Future<B_cab.Ride> f : fs) {
            B_cab.Ride r = f.get(10, TimeUnit.SECONDS);
            if (r != null) { assigned++; drivers.add(r.driver().id); }
        }
        pool.shutdown();
        eq(20, assigned, "assigned rides equal free drivers");
        eq(20, drivers.size(), "no driver used twice");
        eq(0L, svc.freeDrivers(), "all drivers busy");
    }
}
