package com.khatechlabs.payeematch.testkit;

import com.khatechlabs.payeematch.core.AccountType;

/**
 * One labelled comparison.
 *
 * @param id identifier unique within a dataset
 * @param submitted name as typed by the payer
 * @param registered name held by the bank
 * @param type account type (UNKNOWN is allowed)
 * @param country ISO country code selecting the rule pack
 * @param expectation what the correct answer is
 * @param category short mutation or scenario name, used to group results
 * @param origin naming-tradition group, used for the fairness comparison; may be empty
 * @param source where the pair comes from, for example {@code synthetic} or a dataset name
 *
 * @author Navjyot Joshi
 */
public record LabeledPair(
    String id,
    String submitted,
    String registered,
    AccountType type,
    String country,
    Expectation expectation,
    String category,
    String origin,
    String source) {}
