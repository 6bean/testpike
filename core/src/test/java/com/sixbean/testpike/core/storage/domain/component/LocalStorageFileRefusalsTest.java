package com.sixbean.testpike.core.storage.domain.component;

import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;

/**
 * Key-anchor contract for the local storage file refusals: an invalid key, an
 * escaping key and an expired link each carry a stable dictionary key and echo
 * the offending key as a positional value.
 */
class LocalStorageFileRefusalsTest {

    @Test
    void keyInvalidEchoesTheKey() {
        assertKey(LocalStorageFileRefusals.keyInvalid("/abs/escape"), "storage.file.key_invalid", "/abs/escape");
    }

    @Test
    void keyEscapedEchoesTheKey() {
        assertKey(LocalStorageFileRefusals.keyEscaped("../../etc/passwd"), "storage.file.key_escaped",
                "../../etc/passwd");
    }

    @Test
    void linkInvalidEchoesTheKey() {
        assertKey(LocalStorageFileRefusals.linkInvalid("3/recording/202609/ccdd3344-b.webm"),
                "storage.file.link_invalid", "3/recording/202609/ccdd3344-b.webm");
    }
}
