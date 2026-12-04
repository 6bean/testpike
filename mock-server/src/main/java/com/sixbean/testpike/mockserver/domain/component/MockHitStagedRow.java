package com.sixbean.testpike.mockserver.domain.component;

import com.sixbean.testpike.common.mq.MockHitRowMessage;

/**
 * One buffered ledger row together with the routing handle it was served under.
 * <p>In multi-space mode the handle cannot be re-read at flush time: whichever
 * space the rule loader refreshed last would own every hit from every space.
 * The row therefore carries its own handle from the servlet thread that served
 * it; a null handle means the caller had none and the recorder's default
 * supplier decides when the batch is built.
 */
public record MockHitStagedRow(MockHitRowMessage row, String spaceKey) {
}
