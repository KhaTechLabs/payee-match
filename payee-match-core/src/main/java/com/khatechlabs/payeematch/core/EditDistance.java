package com.khatechlabs.payeematch.core;

/**
 * Optimal-string-alignment (restricted Damerau-Levenshtein) distance.
 *
 * @author Navjyot Joshi
 */
final class EditDistance {

  private EditDistance() {}

  /** Exact distance. */
  static int distance(String a, String b) {
    return distance(a, b, Math.max(a.length(), b.length()));
  }

  /**
   * Distance, or {@code limit + 1} when the true distance exceeds {@code limit}. Gives up at once
   * when the lengths alone rule a match out, leaves out the letters both words start and end with,
   * and fills only the cells within {@code limit} of the diagonal, since no others can lead to a
   * distance within the limit.
   */
  static int distance(String a, String b, int limit) {
    int n = a.length();
    int m = b.length();
    if (Math.abs(n - m) > limit) {
      return limit + 1;
    }
    int start = 0;
    while (start < n && start < m && a.charAt(start) == b.charAt(start)) {
      start++;
    }
    // Equal letters at both ends can always be aligned with each other at no cost.
    while (n > start && m > start && a.charAt(n - 1) == b.charAt(m - 1)) {
      n--;
      m--;
    }
    n -= start;
    m -= start;
    if (n == 0 || m == 0) {
      return Math.min(Math.max(n, m), limit + 1);
    }
    int over = limit + 1;
    int width = m + 1;
    // Three rows in one array: two rows back, the previous row and the current row.
    int[] rows = new int[3 * width];
    int twoBack = 0;
    int previous = width;
    int current = 2 * width;
    for (int j = 0; j <= m; j++) {
      rows[previous + j] = Math.min(j, over);
    }
    for (int i = 1; i <= n; i++) {
      int from = Math.max(1, i - limit);
      int to = Math.min(m, i + limit);
      rows[current] = Math.min(i, over);
      if (from > 1) {
        rows[current + from - 1] = over;
      }
      char ai = a.charAt(start + i - 1);
      int rowMin = from == 1 ? rows[current] : over;
      for (int j = from; j <= to; j++) {
        char bj = b.charAt(start + j - 1);
        int cost = ai == bj ? 0 : 1;
        int best =
            Math.min(
                Math.min(rows[previous + j] + 1, rows[current + j - 1] + 1),
                rows[previous + j - 1] + cost);
        if (i > 1 && j > 1 && ai == b.charAt(start + j - 2) && a.charAt(start + i - 2) == bj) {
          best = Math.min(best, rows[twoBack + j - 2] + 1);
        }
        best = Math.min(best, over);
        rows[current + j] = best;
        rowMin = Math.min(rowMin, best);
      }
      if (to < m) {
        rows[current + to + 1] = over;
      }
      if (rowMin > limit) {
        return over;
      }
      int reuse = twoBack;
      twoBack = previous;
      previous = current;
      current = reuse;
    }
    return Math.min(rows[previous + m], over);
  }
}
