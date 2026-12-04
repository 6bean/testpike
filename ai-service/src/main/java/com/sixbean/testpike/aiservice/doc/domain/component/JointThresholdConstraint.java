package com.sixbean.testpike.aiservice.doc.domain.component;

/**
 * One deterministic numeric bound parsed out of an acceptance rule, e.g.
 * "no more than 5 seconds" becomes a MAX bound of 5 with unit s. The joint
 * consistency scanner compares these bounds across member documents of a
 * document set; only fully parsed (family, unit, value) triples take part,
 * free text never does — that keeps the conflict account deterministic
 * instead of model-judged.
 */
record JointThresholdConstraint(String family, String unit, double value, String expression) {
}
