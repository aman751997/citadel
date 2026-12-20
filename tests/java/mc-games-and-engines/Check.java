import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;

// Exercises every compiled design in src/lld-lessons/mc-games-and-engines.mdx: tic-tac-toe counters against a
// full-board scan on random games; snake & ladder with scripted and seeded dice; chess geometry, blocking, pins,
// check, mate, stalemate and a perft count from the start position; the task scheduler with a manual clock and
// real worker threads (delay, fixed rate catch-up, cancel, wake-up for a sooner task, overlap skip, fixed delay).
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
    static void waitUntil(BooleanSupplier c, String what) throws Exception {
        for (int i = 0; i < 2500; i++) { if (c.getAsBoolean()) { checks++; return; } Thread.sleep(2); }
        throw new AssertionError("timed out waiting for " + what);
    }

    public static void main(String[] args) throws Exception {
        tttBasics();
        tttLines();
        tttRandomVsScan();
        tttUndo();
        snlBoard();
        snlScripted();
        snlSeeded();
        snlExtraTurn();
        chessGeometry();
        chessPawns();
        chessPinAndCheck();
        chessEndings();
        chessPerft();
        chessUnion();
        schedOnce();
        schedFixedRate();
        schedCancel();
        schedWake();
        schedErrorsAndOverlap();
        schedFixedDelay();
        schedClose();
        schedOrderAndThreads();
        System.out.println("OK mc-games-and-engines: " + checks + " checks passed");
    }

    // ------------------------------------------------------------ tic-tac-toe
    static void tttBasics() {
        eq("XXX\n.O.\n..O\nWON X", B_ttt.tttDemo(), "demo: X wins the top row");
        B_ttt.Game g = new B_ttt.Game(3);
        eq(B_ttt.Mark.X, g.turn(), "X first");
        g.play(1, 1);
        eq(B_ttt.Mark.O, g.turn(), "then O");
        throwsOn(IllegalArgumentException.class, () -> g.play(1, 1), "occupied");
        throwsOn(IllegalArgumentException.class, () -> g.play(3, 0), "off board row");
        throwsOn(IllegalArgumentException.class, () -> g.play(0, -1), "off board col");
        throwsOn(IllegalArgumentException.class, () -> new B_ttt.Game(2), "board too small");
        // draw: X O X / X O O / O X X
        B_ttt.Game d = new B_ttt.Game(3);
        int[][] script = {{0, 0}, {0, 1}, {0, 2}, {1, 1}, {1, 0}, {1, 2}, {2, 1}, {2, 0}, {2, 2}};
        B_ttt.Status last = null;
        for (int[] m : script) last = d.play(m[0], m[1]);
        eq(B_ttt.Status.DRAW, last, "full board without a line is a draw");
        eq(null, d.winner(), "no winner on a draw");
        throwsOn(IllegalStateException.class, () -> d.play(0, 0), "no play after the end");
    }

    static void tttLines() {
        for (int n : new int[]{3, 4, 5}) {
            for (int kind = 0; kind < 4; kind++) {          // 0 row, 1 column, 2 diagonal, 3 anti-diagonal
                List<int[]> line = new ArrayList<>(), others = new ArrayList<>();
                for (int i = 0; i < n; i++) line.add(kind == 0 ? new int[]{1, i} : kind == 1 ? new int[]{i, 1} : kind == 2 ? new int[]{i, i} : new int[]{i, n - 1 - i});
                Set<String> inLine = new HashSet<>();
                for (int[] sq : line) inLine.add(sq[0] + "," + sq[1]);
                for (int r = 0; r < n; r++) for (int c = 0; c < n; c++) if (!inLine.contains(r + "," + c)) others.add(new int[]{r, c});
                B_ttt.Game g = new B_ttt.Game(n);
                B_ttt.Status s = B_ttt.Status.IN_PROGRESS;
                for (int i = 0; i < n; i++) {
                    s = g.play(line.get(i)[0], line.get(i)[1]);
                    if (i < n - 1) eq(B_ttt.Status.IN_PROGRESS, g.play(others.get(i)[0], others.get(i)[1]), "O scatters, n-1 squares never make a line");
                }
                eq(B_ttt.Status.WON, s, "n=" + n + " line kind " + kind + " wins");
                eq(B_ttt.Mark.X, g.winner(), "X wins on kind " + kind);
            }
        }
    }

    static boolean scanWin(B_ttt.Mark[][] b, int n, B_ttt.Mark m) {
        for (int i = 0; i < n; i++) {
            boolean row = true, col = true;
            for (int j = 0; j < n; j++) { row &= b[i][j] == m; col &= b[j][i] == m; }
            if (row || col) return true;
        }
        boolean d = true, a = true;
        for (int i = 0; i < n; i++) { d &= b[i][i] == m; a &= b[i][n - 1 - i] == m; }
        return d || a;
    }

    static void tttRandomVsScan() {
        Random rnd = new Random(7);
        for (int game = 0; game < 500; game++) {
            int n = 3 + rnd.nextInt(3);
            B_ttt.Game g = new B_ttt.Game(n);
            B_ttt.Mark[][] mirror = new B_ttt.Mark[n][n];
            List<int[]> free = new ArrayList<>();
            for (int r = 0; r < n; r++) for (int c = 0; c < n; c++) free.add(new int[]{r, c});
            Collections.shuffle(free, rnd);
            B_ttt.Mark turn = B_ttt.Mark.X;
            B_ttt.Status expected = B_ttt.Status.IN_PROGRESS;
            int played = 0;
            for (int[] sq : free) {
                B_ttt.Status s = g.play(sq[0], sq[1]);
                mirror[sq[0]][sq[1]] = turn;
                played++;
                expected = scanWin(mirror, n, turn) ? B_ttt.Status.WON : played == n * n ? B_ttt.Status.DRAW : B_ttt.Status.IN_PROGRESS;
                if (s != expected) throw new AssertionError("game " + game + " move " + played + ": counters say " + s + ", scan says " + expected);
                if (expected != B_ttt.Status.IN_PROGRESS) break;
                turn = turn.other();
            }
            checks++;
        }
    }

    static void tttUndo() {
        B_ttt.Game g = new B_ttt.Game(3);
        g.play(0, 0); g.play(1, 0); g.play(0, 1); g.play(1, 1);
        eq(B_ttt.Status.WON, g.play(0, 2), "X completes the top row");
        g.undo();
        eq(B_ttt.Status.IN_PROGRESS, g.status(), "undo reopens the game");
        eq(null, g.winner(), "undo clears the winner");
        eq(B_ttt.Mark.X, g.turn(), "undo restores X's turn");
        eq("XX.\nOO.\n...\n", g.render(), "undo clears the square");
        eq(B_ttt.Status.IN_PROGRESS, g.play(2, 2), "a different move after undo");
        B_ttt.Game e = new B_ttt.Game(3);
        throwsOn(IllegalStateException.class, e::undo, "undo with nothing played");
    }

    // ------------------------------------------------------------ snake & ladder
    static void snlBoard() {
        throwsOn(IllegalArgumentException.class, () -> new B_snl.Board(20, Map.of(1, 5)), "no jump from square 1");
        throwsOn(IllegalArgumentException.class, () -> new B_snl.Board(20, Map.of(20, 5)), "no jump from the finish");
        throwsOn(IllegalArgumentException.class, () -> new B_snl.Board(20, Map.of(5, 5)), "jump to itself");
        throwsOn(IllegalArgumentException.class, () -> new B_snl.Board(20, Map.of(5, 21)), "jump off the board");
        throwsOn(IllegalArgumentException.class, () -> new B_snl.Board(20, Map.of(3, 9, 9, 2)), "chained jumps");
        B_snl.Board ok = new B_snl.Board(20, Map.of(2, 15, 18, 6));
        eq(15, ok.resolve(2), "ladder");
        eq(6, ok.resolve(18), "snake");
        eq(7, ok.resolve(7), "plain square");
        throwsOn(IllegalArgumentException.class, () -> new B_snl.SnakeAndLadder(ok, new B_snl.ScriptedDice(1), List.of(new B_snl.Player("A"))), "one player");
        throwsOn(IllegalArgumentException.class, () -> new B_snl.SnakeAndLadder(ok, new B_snl.ScriptedDice(1), List.of(new B_snl.Player("A"), new B_snl.Player("A"))), "duplicate players");
    }

    static void snlScripted() {
        List<String> demo = B_snl.snlDemo();
        eq(9, demo.size(), "demo turns");
        eq("Asha rolls 2: 0 -> 15 (ladder)", demo.get(0), "demo ladder");
        eq("Ben rolls 6: 0 -> 6", demo.get(1), "demo plain move");
        eq("Asha rolls 3: 15 -> 6 (snake)", demo.get(2), "demo snake");
        eq("Asha rolls 3: 17 -> 20 WINS", demo.get(8), "demo win");

        B_snl.Player a = new B_snl.Player("A"), b = new B_snl.Player("B");
        B_snl.Board board = new B_snl.Board(10, Map.of());
        B_snl.SnakeAndLadder g = new B_snl.SnakeAndLadder(board, new B_snl.ScriptedDice(6, 5, 6, 6), List.of(a, b));
        eq(a, g.play().player(), "A first");
        eq(b, g.play().player(), "then B");
        B_snl.Turn t = g.play();                               // A: 6 + 6 = 12 > 10, overshoot
        eq(a, t.player(), "A again");
        eq(6, t.to(), "overshoot keeps A on 6");
        eq(t.from(), t.to(), "no movement on overshoot");
        eq(Optional.empty(), g.winner(), "no winner yet");
        B_snl.Turn w = g.play();                               // B: 5 + 6 = 11 > 10, overshoot
        eq(5, g.positionOf(b), "overshoot keeps B on 5");
        throwsOn(ArrayIndexOutOfBoundsException.class, g::play, "scripted dice ran out (test guard)");

        B_snl.SnakeAndLadder h = new B_snl.SnakeAndLadder(new B_snl.Board(10, Map.of(4, 10)), new B_snl.ScriptedDice(4), List.of(a, b));
        B_snl.Turn win = h.play();
        yes(win.won(), "a ladder to the last square wins");
        eq(Optional.of(a), h.winner(), "winner recorded");
        throwsOn(IllegalStateException.class, h::play, "no play after a win");
    }

    static void snlSeeded() {
        B_snl.Player a = new B_snl.Player("A"), b = new B_snl.Player("B"), c = new B_snl.Player("C");
        Map<Integer, Integer> jumps = Map.of(4, 14, 9, 31, 17, 7, 28, 12, 62, 19, 80, 99, 95, 75, 98, 3);
        List<List<B_snl.Turn>> runs = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            B_snl.SnakeAndLadder g = new B_snl.SnakeAndLadder(new B_snl.Board(100, jumps), new B_snl.RandomDice(6, 42), List.of(a, b, c));
            runs.add(g.playToEnd(100000));
            yes(g.winner().isPresent(), "seeded game finishes");
        }
        eq(runs.get(0), runs.get(1), "same seed, same game");
        B_snl.SnakeAndLadder other = new B_snl.SnakeAndLadder(new B_snl.Board(100, jumps), new B_snl.RandomDice(6, 43), List.of(a, b, c));
        yes(!other.playToEnd(100000).equals(runs.get(0)), "different seed, different game");
        // invariants over many seeds: positions stay in range, turns rotate, the last turn is the win
        for (long seed = 0; seed < 200; seed++) {
            B_snl.SnakeAndLadder g = new B_snl.SnakeAndLadder(new B_snl.Board(100, jumps), new B_snl.RandomDice(6, seed), List.of(a, b, c));
            List<B_snl.Turn> log = g.playToEnd(100000);
            for (int i = 0; i < log.size(); i++) {
                B_snl.Turn t = log.get(i);
                yes(t.to() >= 0 && t.to() <= 100, "position in range");
                if (i < log.size() - 1) yes(log.get(i + 1).player().equals(List.of(a, b, c).get((i + 1) % 3)), "turn order rotates");
            }
            yes(log.get(log.size() - 1).won(), "last turn is the win");
        }
        B_snl.SnakeAndLadder capped = new B_snl.SnakeAndLadder(new B_snl.Board(100, jumps), new B_snl.RandomDice(6, 1), List.of(a, b));
        eq(5, capped.playToEnd(5).size(), "playToEnd honours its cap");
    }

    static void snlExtraTurn() {
        B_snl.Player a = new B_snl.Player("A"), b = new B_snl.Player("B");
        B_snl.Board board = new B_snl.Board(50, Map.of());
        B_snl.Dice dice = new B_snl.ScriptedDice(6, 6, 3, 2);
        B_snl.SnakeAndLadder g = new B_snl.SnakeAndLadder(board, dice, List.of(a, b), roll -> roll == 6);
        eq(a, g.play().player(), "A rolls a six");
        eq(a, g.play().player(), "A gets another turn");
        eq(a, g.play().player(), "and another after the second six; this one is a 3");
        eq(b, g.play().player(), "B finally plays");
        eq(15, g.positionOf(a), "A ended on 6 + 6 + 3");
    }

    // ------------------------------------------------------------ chess
    static Set<String> names(List<B_chess.Pos> ps) {
        Set<String> out = new TreeSet<>();
        for (B_chess.Pos p : ps) out.add(p.toString());
        return out;
    }
    static B_chess.Board boardWith(String... pieces) {          // "Ke1" = white king e1, "ke8" = black king e8
        B_chess.Board b = B_chess.Board.empty();
        for (String s : pieces) {
            B_chess.Color color = Character.isUpperCase(s.charAt(0)) ? B_chess.Color.WHITE : B_chess.Color.BLACK;
            B_chess.Kind kind = switch (Character.toUpperCase(s.charAt(0))) {
                case 'K' -> B_chess.Kind.KING; case 'Q' -> B_chess.Kind.QUEEN; case 'R' -> B_chess.Kind.ROOK;
                case 'B' -> B_chess.Kind.BISHOP; case 'N' -> B_chess.Kind.KNIGHT; default -> B_chess.Kind.PAWN;
            };
            b.put(B_chess.Pos.of(s.substring(1)), new B_chess.Piece(kind, color));
        }
        return b;
    }

    static void chessGeometry() {
        eq(new B_chess.Pos(6, 4), B_chess.Pos.of("e2"), "e2 is row 6, col 4");
        eq("e2", B_chess.Pos.of("e2").toString(), "square round trip");
        B_chess.Board std = B_chess.Board.standard();
        eq(Set.of("a3", "c3"), names(std.reachable(B_chess.Pos.of("b1"))), "knight b1 from the start");
        eq(Set.of(), names(std.reachable(B_chess.Pos.of("a1"))), "rook boxed in");
        eq(Set.of(), names(std.reachable(B_chess.Pos.of("c1"))), "bishop boxed in");
        eq(Set.of(), names(std.reachable(B_chess.Pos.of("d1"))), "queen boxed in");
        eq(Set.of(), names(std.reachable(B_chess.Pos.of("e1"))), "king boxed in");
        eq(Set.of(), names(std.reachable(B_chess.Pos.of("e4"))), "empty square has no moves");
        B_chess.Board lone = boardWith("Rd4");
        eq(14, lone.reachable(B_chess.Pos.of("d4")).size(), "rook on an empty board reaches 14");
        B_chess.Board blocked = boardWith("Rd4", "Pd6", "pd2", "Nb4", "ng4");
        eq(Set.of("d5", "d3", "d2", "c4", "e4", "f4", "g4"), names(blocked.reachable(B_chess.Pos.of("d4"))),
            "rook stops before own pieces and on first enemy");
        eq(Set.of("a3", "c3", "d2"), names(boardWith("Nb1").reachable(B_chess.Pos.of("b1"))), "knight on b1 of an empty board");
        eq(8, boardWith("Nd4").reachable(B_chess.Pos.of("d4")).size(), "knight in the centre has 8");
        eq(8, boardWith("Kd4").reachable(B_chess.Pos.of("d4")).size(), "king in the centre has 8");
        eq(3, boardWith("Ka1").reachable(B_chess.Pos.of("a1")).size(), "king in the corner has 3");
        eq(13, boardWith("Bd4").reachable(B_chess.Pos.of("d4")).size(), "bishop d4 has 13");
        eq(27, boardWith("Qd4").reachable(B_chess.Pos.of("d4")).size(), "queen d4 has 27");
        eq(Set.of("c2", "e2", "b3", "f3", "b5", "f5", "c6", "e6"), names(boardWith("Nd4", "nc2").reachable(B_chess.Pos.of("d4"))), "a knight jumps over pieces and captures");
    }

    static void chessPawns() {
        B_chess.Board std = B_chess.Board.standard();
        eq(Set.of("e3", "e4"), names(std.reachable(B_chess.Pos.of("e2"))), "white pawn from home");
        eq(Set.of("e6", "e5"), names(std.reachable(B_chess.Pos.of("e7"))), "black pawn from home");
        eq(Set.of("e4"), names(boardWith("Pe3").reachable(B_chess.Pos.of("e3"))), "pawn off home moves one");
        eq(Set.of(), names(boardWith("Pe3", "pe4").reachable(B_chess.Pos.of("e3"))), "pawn blocked head on");
        eq(Set.of("e3"), names(boardWith("Pe2", "pe4").reachable(B_chess.Pos.of("e2"))), "double step blocked at the second square");
        eq(Set.of(), names(boardWith("Pe2", "pe3").reachable(B_chess.Pos.of("e2"))), "double step blocked at the first square");
        eq(Set.of("e4", "d4", "f4"), names(boardWith("Pe3", "pd4", "pf4").reachable(B_chess.Pos.of("e3"))), "pawn captures diagonally");
        eq(Set.of("e4"), names(boardWith("Pe3", "Pd4", "Rf4").reachable(B_chess.Pos.of("e3"))), "pawn does not capture its own");
        eq(Set.of("e4"), names(boardWith("Pe3").reachable(B_chess.Pos.of("e3"))), "pawn does not move diagonally onto empty squares");
        eq(Set.of(), names(boardWith("Pe8").reachable(B_chess.Pos.of("e8"))), "a pawn on the last rank has no moves (no promotion in scope)");
    }

    static void chessPinAndCheck() {
        // white rook on e2 is pinned against the king on e1 by a black rook on e8
        B_chess.Board pin = boardWith("Ke1", "Re2", "re8", "ka8");
        eq(Set.of("e3", "e4", "e5", "e6", "e7", "e8"), names(pin.legalMoves(B_chess.Pos.of("e2"))), "a pinned rook may only move along the pin");
        eq(13, boardWith("Ke1", "Re2").legalMoves(B_chess.Pos.of("e2")).size(), "an unpinned rook on e2: 6 up the file, 7 along the rank");
        // a king may not walk into check
        B_chess.Board walk = boardWith("Ke1", "ra2", "kh8");
        eq(Set.of("d1", "f1"), names(walk.legalMoves(B_chess.Pos.of("e1"))), "king cannot step onto the rook's rank");
        yes(!pin.inCheck(B_chess.Color.WHITE), "pinned is not check");
        yes(boardWith("Ke1", "re8").inCheck(B_chess.Color.WHITE), "rook gives check along the file");
        yes(!boardWith("Ke1", "Pe2", "re8").inCheck(B_chess.Color.WHITE), "a blocker stops the check");
        yes(boardWith("Ke1", "pd2").inCheck(B_chess.Color.WHITE), "a black pawn attacks diagonally downward");
        yes(!boardWith("Ke1", "pe2").inCheck(B_chess.Color.WHITE), "a pawn does not attack straight ahead");
        // in check you must resolve it: only blocks, captures, or king moves
        B_chess.Board inCheck = boardWith("Ke1", "Rh2", "re8", "Ra7");
        eq(Set.of("e7"), names(inCheck.legalMoves(B_chess.Pos.of("a7"))), "the only rook move that blocks or takes: block on e7");
        eq(Set.of("e2"), names(inCheck.legalMoves(B_chess.Pos.of("h2"))), "the other rook can only block on e2");
    }

    static void chessEndings() {
        eq(B_chess.GameStatus.CHECKMATE, B_chess.chessDemo(), "fool's mate");
        B_chess.ChessGame g = new B_chess.ChessGame();
        eq(B_chess.GameStatus.ACTIVE, g.status(), "start is active");
        eq(20, countLegal(g, B_chess.Color.WHITE), "20 legal moves for white at the start");
        throwsOn(IllegalStateException.class, () -> g.move("e7", "e5"), "black cannot move first");
        throwsOn(IllegalArgumentException.class, () -> g.move("e4", "e5"), "no piece on e4");
        throwsOn(IllegalArgumentException.class, () -> g.move("e2", "e5"), "pawn cannot go three");
        throwsOn(IllegalArgumentException.class, () -> g.move("b1", "b3"), "knight cannot move like a pawn");
        g.move("e2", "e4");
        eq(B_chess.Color.BLACK, g.turn(), "turn passes");
        eq(20, countLegal(g, B_chess.Color.BLACK), "20 legal replies");
        // check
        B_chess.ChessGame c = new B_chess.ChessGame();
        for (String[] m : new String[][]{{"e2", "e4"}, {"f7", "f6"}, {"d1", "h5"}})
            c.move(m[0], m[1]);
        eq(B_chess.GameStatus.CHECK, c.status(), "queen on h5 gives check");
        throwsOn(IllegalArgumentException.class, () -> c.move("a7", "a6"), "must answer the check");
        c.move("g7", "g6");
        eq(B_chess.GameStatus.ACTIVE, c.status(), "check answered");
        // game over rejects moves
        B_chess.ChessGame mate = new B_chess.ChessGame();
        for (String[] m : new String[][]{{"f2", "f3"}, {"e7", "e5"}, {"g2", "g4"}, {"d8", "h4"}})
            mate.move(m[0], m[1]);
        throwsOn(IllegalStateException.class, () -> mate.move("a2", "a3"), "no moves after checkmate");
        // stalemate: black Ka8 to move, white Kb6 and Qc7
        B_chess.Board st = boardWith("ka8", "Kb6", "Qc7");
        yes(!st.inCheck(B_chess.Color.BLACK), "stalemate position: black is not in check");
        yes(!st.hasAnyLegalMove(B_chess.Color.BLACK), "stalemate position: black has no legal move");
        // the same with black to move through the game wrapper
        B_chess.ChessGame stalemate = new B_chess.ChessGame(boardWith("ka8", "Kb6", "Qc2"));
        stalemate.move("c2", "c7");
        eq(B_chess.GameStatus.STALEMATE, stalemate.status(), "stalemate is reported, not checkmate");
        throwsOn(IllegalStateException.class, () -> stalemate.move("a8", "a7"), "no moves after stalemate");
    }

    static int countLegal(B_chess.ChessGame g, B_chess.Color side) {
        if (g.turn() != side) throw new AssertionError("countLegal called for the side that is not to move");
        int n = 0;
        for (int r = 0; r < 8; r++) for (int c = 0; c < 8; c++) n += g.legalMoves("" + (char) ('a' + c) + (8 - r)).size();
        return n;
    }

    static long perft(B_chess.Board b, B_chess.Color side, int depth) {
        if (depth == 0) return 1;
        long total = 0;
        for (int r = 0; r < 8; r++) for (int c = 0; c < 8; c++) {
            B_chess.Pos from = new B_chess.Pos(r, c);
            B_chess.Piece p = b.at(from);
            if (p == null || p.color() != side) continue;
            for (B_chess.Pos to : b.legalMoves(from)) {
                B_chess.Piece captured = b.at(to);
                b.put(to, p); b.put(from, null);
                total += perft(b, side.other(), depth - 1);
                b.put(from, p); b.put(to, captured);
            }
        }
        return total;
    }

    static void chessPerft() {
        // known node counts from the start position; castling, en passant and promotion cannot occur this early
        eq(20L, perft(B_chess.Board.standard(), B_chess.Color.WHITE, 1), "perft 1");
        eq(400L, perft(B_chess.Board.standard(), B_chess.Color.WHITE, 2), "perft 2");
        eq(8902L, perft(B_chess.Board.standard(), B_chess.Color.WHITE, 3), "perft 3");
        eq(197281L, perft(B_chess.Board.standard(), B_chess.Color.WHITE, 4), "perft 4");
    }

    static void chessUnion() {
        B_chess.Movement archbishop = B_chess.Movements.union(
            B_chess.Movements.slide(B_chess.Movements.DIAG), B_chess.Movements.step(B_chess.Movements.JUMPS));
        int squares = 0;
        for (B_chess.Ray r : archbishop.rays(B_chess.Pos.of("d4"), B_chess.Color.WHITE)) squares += r.squares().size();
        eq(21, squares, "bishop + knight from d4: 13 + 8 squares");
    }

    // ------------------------------------------------------------ scheduler
    static void schedOnce() throws Exception {
        B_sched.ManualClock clock = new B_sched.ManualClock(1_000);
        try (B_sched.TaskScheduler s = new B_sched.TaskScheduler(clock, 2)) {
            AtomicInteger runs = new AtomicInteger();
            s.schedule(runs::incrementAndGet, Duration.ofMillis(100));
            eq(1, s.pending(), "one pending task");
            clock.advance(99); s.poke();
            Thread.sleep(40);
            eq(0, runs.get(), "not yet due at 99 ms");
            clock.advance(1); s.poke();
            waitUntil(() -> runs.get() == 1, "the one-shot to run");
            Thread.sleep(40);
            eq(1, runs.get(), "a one-shot runs once");
            eq(0, s.pending(), "nothing pending afterwards");
        }
        eq(List.of("tick", "tick", "once@100", "tick"), B_sched.schedDemo(), "demo order");
    }

    static void schedFixedRate() throws Exception {
        B_sched.ManualClock clock = new B_sched.ManualClock(0);
        try (B_sched.TaskScheduler s = new B_sched.TaskScheduler(clock, 1)) {
            AtomicInteger runs = new AtomicInteger();
            s.scheduleAtFixedRate(runs::incrementAndGet, Duration.ofMillis(40), Duration.ofMillis(40));
            clock.advance(120); s.poke();
            waitUntil(() -> runs.get() == 3, "three catch-up runs at 40, 80, 120");
            Thread.sleep(40);
            eq(3, runs.get(), "exactly three, no extra");
            eq(1, s.pending(), "the periodic task stays queued");
            throwsOn(IllegalArgumentException.class, () -> s.scheduleAtFixedRate(() -> {}, Duration.ZERO, Duration.ZERO), "zero period");
            throwsOn(IllegalArgumentException.class, () -> s.schedule(() -> {}, Duration.ofMillis(-1)), "negative delay");
            throwsOn(IllegalArgumentException.class, () -> s.scheduleWithFixedDelay(() -> {}, Duration.ZERO, Duration.ZERO), "zero delay");
        }
    }

    static void schedCancel() throws Exception {
        B_sched.ManualClock clock = new B_sched.ManualClock(0);
        try (B_sched.TaskScheduler s = new B_sched.TaskScheduler(clock, 2)) {
            AtomicInteger runs = new AtomicInteger();
            B_sched.Handle h = s.schedule(runs::incrementAndGet, Duration.ofMillis(50));
            eq(true, h.cancel(), "first cancel wins");
            eq(false, h.cancel(), "second cancel is harmless");
            yes(h.isCancelled(), "cancelled flag");
            eq(0, s.pending(), "cancelled tasks are not pending");
            clock.advance(100); s.poke();
            Thread.sleep(50);
            eq(0, runs.get(), "a cancelled task never runs");

            AtomicInteger ticks = new AtomicInteger();
            B_sched.Handle p = s.scheduleAtFixedRate(ticks::incrementAndGet, Duration.ofMillis(10), Duration.ofMillis(10));
            clock.advance(10); s.poke();
            waitUntil(() -> ticks.get() == 1, "first tick");
            p.cancel();
            clock.advance(100); s.poke();
            Thread.sleep(50);
            eq(1, ticks.get(), "cancel stops the series");

            AtomicInteger racers = new AtomicInteger();
            B_sched.Handle r = s.schedule(() -> {}, Duration.ofSeconds(60));
            ExecutorService pool = Executors.newFixedThreadPool(8);
            List<Future<?>> fs = new ArrayList<>();
            for (int i = 0; i < 8; i++) fs.add(pool.submit(() -> { if (r.cancel()) racers.incrementAndGet(); }));
            for (Future<?> f : fs) f.get();
            pool.shutdown();
            eq(1, racers.get(), "eight racing cancels: exactly one reports success");
        }
    }

    static void schedWake() throws Exception {
        // real clock: the worker sleeps on a task an hour away; a task 50 ms away must still run on time
        try (B_sched.TaskScheduler s = new B_sched.TaskScheduler(Clock.systemUTC(), 2)) {
            AtomicInteger far = new AtomicInteger(), near = new AtomicInteger();
            s.schedule(far::incrementAndGet, Duration.ofHours(1));
            Thread.sleep(80);                                   // let the worker settle into a long wait
            long start = System.nanoTime();
            s.schedule(near::incrementAndGet, Duration.ofMillis(50));
            waitUntil(() -> near.get() == 1, "the sooner task to wake a sleeping worker");
            long ms = (System.nanoTime() - start) / 1_000_000;
            yes(ms < 1500, "sooner task ran promptly (" + ms + " ms)");
            eq(0, far.get(), "the far task did not run");
            eq(1, s.pending(), "far task still pending");
        }
    }

    static void schedErrorsAndOverlap() throws Exception {
        B_sched.ManualClock clock = new B_sched.ManualClock(0);
        try (B_sched.TaskScheduler s = new B_sched.TaskScheduler(clock, 2)) {
            AtomicInteger attempts = new AtomicInteger();
            s.scheduleAtFixedRate(() -> { attempts.incrementAndGet(); throw new IllegalStateException("boom"); }, Duration.ofMillis(10), Duration.ofMillis(10));
            clock.advance(10); s.poke();
            waitUntil(() -> attempts.get() == 1, "first failing run");
            clock.advance(10); s.poke();
            waitUntil(() -> attempts.get() == 2, "the series survives a failure");
            waitUntil(() -> s.failures() == 2, "failures are counted");
        }
        try (B_sched.TaskScheduler s = new B_sched.TaskScheduler(clock, 3)) {
            AtomicInteger started = new AtomicInteger();
            CountDownLatch release = new CountDownLatch(1);
            s.scheduleAtFixedRate(() -> {
                started.incrementAndGet();
                try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }, Duration.ofMillis(10), Duration.ofMillis(10));
            clock.advance(30); s.poke();                        // three runs are due while the first is still going
            waitUntil(() -> started.get() >= 1, "the first run starts");
            Thread.sleep(100);
            eq(1, started.get(), "overlapping runs of one periodic task are skipped");
            release.countDown();
        }
    }

    static void schedFixedDelay() throws Exception {
        B_sched.ManualClock clock = new B_sched.ManualClock(0);
        try (B_sched.TaskScheduler s = new B_sched.TaskScheduler(clock, 1)) {
            AtomicInteger runs = new AtomicInteger();
            s.scheduleWithFixedDelay(runs::incrementAndGet, Duration.ZERO, Duration.ofMillis(50));
            waitUntil(() -> runs.get() == 1, "first run is due immediately");
            waitUntil(() -> s.pending() == 1, "next run queued after the first finished");
            clock.advance(49); s.poke();
            Thread.sleep(50);
            eq(1, runs.get(), "next run is 50 ms after the previous finished");
            clock.advance(1); s.poke();
            waitUntil(() -> runs.get() == 2, "second run");
            clock.advance(500); s.poke();                       // fixed delay never catches up
            waitUntil(() -> runs.get() == 3, "third run");
            Thread.sleep(60);
            eq(3, runs.get(), "a long gap yields one run, not a backlog");
        }
    }

    static void schedClose() throws Exception {
        B_sched.ManualClock clock = new B_sched.ManualClock(0);
        B_sched.TaskScheduler s = new B_sched.TaskScheduler(clock, 1);
        AtomicInteger runs = new AtomicInteger();
        s.schedule(runs::incrementAndGet, Duration.ofMillis(10));
        s.close();
        throwsOn(IllegalStateException.class, () -> s.schedule(() -> {}, Duration.ZERO), "schedule after close");
        clock.advance(100); s.poke();
        Thread.sleep(40);
        eq(0, runs.get(), "pending tasks are dropped on close");
        s.close();                                              // closing twice is harmless
        checks++;
    }

    static void schedOrderAndThreads() throws Exception {
        B_sched.ManualClock clock = new B_sched.ManualClock(0);
        try (B_sched.TaskScheduler s = new B_sched.TaskScheduler(clock, 1)) {
            List<Integer> order = Collections.synchronizedList(new ArrayList<>());
            for (int i = 0; i < 5; i++) { int id = i; s.schedule(() -> order.add(id), Duration.ofMillis(10)); }
            s.schedule(() -> order.add(-1), Duration.ofMillis(5));
            clock.advance(10); s.poke();
            waitUntil(() -> order.size() == 6, "six runs");
            eq(List.of(-1, 0, 1, 2, 3, 4), order, "earlier due first, then submission order");
        }
        try (B_sched.TaskScheduler s = new B_sched.TaskScheduler(Clock.systemUTC(), 4)) {
            int threads = 8, each = 100;
            AtomicInteger runs = new AtomicInteger();
            ExecutorService producers = Executors.newFixedThreadPool(threads);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<?>> fs = new ArrayList<>();
            for (int t = 0; t < threads; t++) fs.add(producers.submit(() -> {
                go.await();
                for (int i = 0; i < each; i++) s.schedule(runs::incrementAndGet, Duration.ofMillis(i % 7));
                return null;
            }));
            go.countDown();
            for (Future<?> f : fs) f.get();
            producers.shutdown();
            waitUntil(() -> runs.get() == threads * each, "all 800 concurrently scheduled tasks to run");
            eq(threads * each, runs.get(), "none lost, none duplicated");
        }
    }
}
