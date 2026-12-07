package com.seii.legal.function.support;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.TaskStatus;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AllowedActionResolverTest {

    private final AllowedActionResolver resolver = new AllowedActionResolver();

    @Test
    void managerCanExportConfirmedTask() {
        assertTrue(resolver.resolve(TaskStatus.CONFIRMED, IdentityType.TASK_MANAGER).contains("导出数据"));
    }

    @Test
    void arbiterCanConfirmStructuredTask() {
        assertTrue(resolver.resolve(TaskStatus.STRUCTURED_PENDING, IdentityType.ARBITER).contains("确认最终版本"));
    }

    @Test
    void annotatorHasNoActionOnWithdrawnTask() {
        assertEquals(List.of(), resolver.resolve(TaskStatus.WITHDRAWN, IdentityType.ANNOTATOR));
    }

    @Test
    void nullStatusOrIdentityReturnsEmpty() {
        assertEquals(List.of(), resolver.resolve(null, IdentityType.ARBITER));
        assertEquals(List.of(), resolver.resolve(TaskStatus.DRAFT, null));
    }
}
