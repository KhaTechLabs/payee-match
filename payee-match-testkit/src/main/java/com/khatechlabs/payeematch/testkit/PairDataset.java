package com.khatechlabs.payeematch.testkit;

import java.util.List;

/**
 * A named collection of labelled pairs. Implement this to test on your own data.
 *
 * @author Navjyot Joshi
 */
public interface PairDataset {

  /** Short name used in reports and baseline files. */
  String name();

  /** Human-readable description of where the data comes from. */
  String provenance();

  /** All pairs, in a stable order. */
  List<LabeledPair> pairs();
}
