package com.sixbean.testpike.core.session.api.dto;

/**
 * Value-free metadata of one staged capture row: the name the check list
 * addresses and the kind of material behind it ({@code cookie},
 * {@code header}, {@code local_storage}). The draft emitter needs the kind so
 * a card row can say what it is; the value never rides this shape.
 */
public record CaptureStagedRowView(String name, String kind) {
}
