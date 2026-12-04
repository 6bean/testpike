package com.sixbean.testpike.core.repair.api.controller;

import com.sixbean.testpike.core.events.api.dto.TaskEventRow;
import com.sixbean.testpike.core.events.domain.component.TaskEventWindowReader;
import com.sixbean.testpike.core.repair.domain.component.RepairAnswerDoor;
import com.sixbean.testpike.core.repair.domain.service.ScriptRepairService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The repair panel on the case detail page has to show the question card the
 * repair loop parked on. The window it reads is the newest run of the repair
 * face for that case: the ask frame lands in the run it parked, the answer
 * frame in the next one, so the reader resolves the newest token itself and
 * the door only names the face and the case anchor.
 */
class ScriptRepairProcessEventsDoorTest {

    @Test
    void tailsTheRepairQuestionFaceOfTheCase() {
        ScriptRepairService service = mock(ScriptRepairService.class);
        RepairAnswerDoor answerDoor = mock(RepairAnswerDoor.class);
        TaskEventWindowReader reader = mock(TaskEventWindowReader.class);
        when(reader.sinceLatestRun(RepairAnswerDoor.JOB_KIND_STEPS_REPAIR, "42", 7L, 5))
                .thenReturn(List.of(new TaskEventRow(8L, "ask", "question", "{\"kind\":\"clarify-ask\"}", "")));

        ScriptRepairInternalController controller =
                new ScriptRepairInternalController(service, answerDoor, reader);
        List<TaskEventRow> rows = controller.processEvents(42L, 7L, 5).getData();

        assertEquals(1, rows.size());
        verify(reader).sinceLatestRun("steps-repair", "42", 7L, 5);
    }
}
