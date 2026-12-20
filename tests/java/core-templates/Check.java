import java.util.*;

// One check per template in src/dsa-lessons/core-templates.mdx: the shapes the learner memorises must be right.
public class Check {
    static int checks = 0;

    static void eq(Object expected, Object actual, String what) {
        checks++;
        if (!Objects.deepEquals(expected, actual))
            throw new AssertionError(what + ": expected " + show(expected) + " but got " + show(actual));
    }
    static String show(Object o) {
        return o instanceof int[] a ? Arrays.toString(a) : o instanceof int[][] a ? Arrays.deepToString(a) : String.valueOf(o);
    }
    static ListNode list(int... vals) {
        ListNode dummy = new ListNode(0), tail = dummy;
        for (int v : vals) { tail.next = new ListNode(v); tail = tail.next; }
        return dummy.next;
    }
    static List<Integer> values(ListNode n) {
        List<Integer> out = new ArrayList<>();
        for (; n != null; n = n.next) out.add(n.val);
        return out;
    }

    public static void main(String[] args) {
        eq(new int[] { 0, 1 }, new B_twoPointers().twoSumSorted(new int[] { 2, 7, 11, 15 }, 9), "two pointers: pair found");
        eq(new int[] { -1, -1 }, new B_twoPointers().twoSumSorted(new int[] { 1, 2, 3 }, 7), "two pointers: no pair");

        eq(3, new B_slidingWindow().longestUnique("abcabcbb"), "sliding window");
        eq(1, new B_slidingWindow().longestUnique("bbbb"), "sliding window: all same");
        eq(0, new B_slidingWindow().longestUnique(""), "sliding window: empty");

        eq(2, new B_prefixHash().subarraySum(new int[] { 1, 1, 1 }, 2), "prefix + hash");
        eq(3, new B_prefixHash().subarraySum(new int[] { 1, -1, 0 }, 0), "prefix + hash: negatives and zero");

        eq(new int[] { 1, 1, 4, 2, 1, 1, 0, 0 }, new B_monoStack().dailyTemperatures(new int[] { 73, 74, 75, 71, 69, 72, 76, 73 }), "monotonic stack");

        B_linkedList ll = new B_linkedList();
        eq(List.of(3, 2, 1), values(ll.reverse(list(1, 2, 3))), "reverse list");
        eq(null, ll.reverse(null), "reverse empty list");
        eq(false, ll.hasCycle(list(1, 2, 3)), "no cycle");
        ListNode loop = list(1, 2, 3);
        loop.next.next.next = loop.next;
        eq(true, ll.hasCycle(loop), "cycle");
        eq(List.of(1, 1, 2, 3, 4, 4), values(ll.merge(list(1, 2, 4), list(1, 3, 4))), "merge two lists");

        eq(4, new B_searchAnswer().minEatingSpeed(new int[] { 3, 6, 7, 11 }, 8), "search on answer");
        eq(30, new B_searchAnswer().minEatingSpeed(new int[] { 30, 11, 23, 4, 20 }, 5), "search on answer: tight hours");

        eq(5, new B_topK().kthLargest(new int[] { 3, 2, 1, 5, 6, 4 }, 2), "kth largest");

        eq(new int[][] { { 1, 6 }, { 8, 10 }, { 15, 18 } }, new B_intervals().merge(new int[][] { { 8, 10 }, { 1, 3 }, { 2, 6 }, { 15, 18 } }), "merge intervals");
        eq(new int[][] { { 1, 5 } }, new B_intervals().merge(new int[][] { { 1, 4 }, { 4, 5 } }), "merge intervals: touching");

        TreeNode tree = new TreeNode(1, new TreeNode(2, new TreeNode(4), new TreeNode(5)), new TreeNode(3));
        B_trees trees = new B_trees();
        eq(3, trees.diameter(tree), "diameter");
        eq(0, trees.diameter(null), "diameter: empty tree");
        eq(List.of(List.of(1), List.of(2, 3), List.of(4, 5)), trees.levelOrder(tree), "level order");
        eq(List.of(), trees.levelOrder(null), "level order: empty tree");

        B_graphs graphs = new B_graphs();
        eq(3, graphs.numIslands(new char[][] { "11000".toCharArray(), "11000".toCharArray(), "00100".toCharArray(), "00011".toCharArray() }), "islands");
        eq(true, graphs.canFinish(2, new int[][] { { 1, 0 } }), "topo sort: possible");
        eq(false, graphs.canFinish(2, new int[][] { { 1, 0 }, { 0, 1 } }), "topo sort: cycle");

        List<List<Integer>> subsets = new B_backtracking().subsets(new int[] { 1, 2, 3 });
        eq(8, subsets.size(), "subsets: count");
        eq(8, new HashSet<>(subsets).size(), "subsets: all distinct");
        eq(true, subsets.contains(List.of()) && subsets.contains(List.of(1, 2, 3)) && subsets.contains(List.of(1, 3)), "subsets: members");

        B_dp dp = new B_dp();
        eq(12, dp.rob(new int[] { 2, 7, 9, 3, 1 }), "house robber");
        eq(0, dp.rob(new int[] {}), "house robber: no houses");
        eq(3, dp.coinChange(new int[] { 1, 2, 5 }, 11), "coin change");
        eq(-1, dp.coinChange(new int[] { 2 }, 3), "coin change: impossible");
        eq(0, dp.coinChange(new int[] { 1 }, 0), "coin change: zero");

        System.out.println("OK core-templates: " + checks + " checks passed");
    }
}
