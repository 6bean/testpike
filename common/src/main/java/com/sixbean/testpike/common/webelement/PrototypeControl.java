package com.sixbean.testpike.common.webelement;

/**
 * One control named by a prototype-picture summary card.
 *
 * @param identifier the ASCII control identifier the card names verbatim
 *                   (the future locator seed / citation anchor)
 * @param displayName the human-readable control name right before a
 *                    parenthesised identifier, null when the card line
 *                    carries none
 * @param kind the card's label word (field/control/button...), null for the
 *             parenthesised and camel-shaped forms
 */
public record PrototypeControl(String identifier, String displayName, String kind) {
}
