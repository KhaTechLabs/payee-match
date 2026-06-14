package com.khalabs.payeematch.core;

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
   * when the lengths alone rule a match out, and keeps three rows instead of a full table.
   */
  static int distance(String a, String b, int limit) {
    int n = a.length();
    int m = b.length();
    if (Math.abs(n - m) > limit) {
      return limit + 1;
    }
    if (n == 0) {
      return m;
    }
    if (m == 0) {
      return n;
    }
    int[] twoBack = new int[m + 1];
    int[] previous = new int[m + 1];
    int[] current = new int[m + 1];
    for (int j = 0; j <= m; j++) {
      previous[j] = j;
    }
    for (int i = 1; i <= n; i++) {
      current[0] = i;
      int rowMin = i;
      for (int j = 1; j <= m; j++) {
        int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
        int best = Math.min(Math.min(previous[j] + 1, current[j - 1] + 1), previous[j - 1] + cost);
        if (i > 1
            && j > 1
            && a.charAt(i - 1) == b.charAt(j - 2)
            && a.charAt(i - 2) == b.charAt(j - 1)) {
          best = Math.min(best, twoBack[j - 2] + 1);
        }
        current[j] = best;
        rowMin = Math.min(rowMin, best);
      }
      if (rowMin > limit) {
        return limit + 1;
      }
      int[] reuse = twoBack;
      twoBack = previous;
      previous = current;
      current = reuse;
    }
    return Math.min(previous[m], limit + 1);
  }
}
