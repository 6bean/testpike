package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;

/**
 * Shared context + fixture base for the embedded-picture producer tests
 * (R40 single source, same posture as the ai-service image harness): the
 * Spring context flags, the collaborator rig wiring, a freshly tagged
 * fixture project, and the per-test sweep all live here once instead of
 * being re-declared per test class. Fixture projects are tracked on the
 * rig, so {@link #cleanFixtureProject()} (via {@code @AfterEach}) removes
 * exactly the rows the running test built — asset rows ride the
 * {@code tp_document} FK cascade (R37 baseline duty).
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false"})
abstract class EmbeddedImageParseTestBase {

    @Autowired
    protected DocumentExtractionTestRig rig;

    /** Opens one tagged fixture project and tracks it on the rig for cleanup. */
    protected long openProject(String prefix) {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        rig.projectId = rig.projectService.create(1L,
                new ProjectCreateInput(prefix + tag, tag, "zh-CN", "P1", null));
        return rig.projectId;
    }

    @AfterEach
    final void cleanFixtureProject() {
        // tp_document deletion cascades tp_document_image / tp_document_chunk.
        rig.cleanDocs();
    }
}
