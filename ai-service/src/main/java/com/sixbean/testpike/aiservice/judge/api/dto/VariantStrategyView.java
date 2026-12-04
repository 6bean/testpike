package com.sixbean.testpike.aiservice.judge.api.dto;

/**
 * One catalog row as the run dialog sees it. {@code enabled} mirrors the
 * exact read the executor gate performs (fail-soft on the shipped default),
 * so the page never offers a strategy its own submit door would refuse.
 * {@code enabledKey} ships only for model legs and only so the on-screen
 * hint can name the parameter to reopen a switched-off strategy.
 */
public record VariantStrategyView(String code, String kind, String description,
                                  String enabledKey, boolean enabled) {
}
