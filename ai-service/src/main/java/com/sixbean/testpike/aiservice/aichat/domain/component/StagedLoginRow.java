package com.sixbean.testpike.aiservice.aichat.domain.component;

/**
 * Value-free metadata of one staged login-state row: the name the check list
 * addresses and the kind of material behind it ({@code cookie},
 * {@code header}, {@code local_storage}). The card needs the kind to say what a
 * tick authorises; the value never leaves core.
 */
public record StagedLoginRow(String name, String kind) {
}
