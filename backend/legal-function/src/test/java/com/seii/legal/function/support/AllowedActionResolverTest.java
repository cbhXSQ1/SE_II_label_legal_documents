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
    void managerCanRepublishWithdrawnTask() {
        List<String> actions = resolver.resolve(TaskStatus.WITHDRAWN, IdentityType.TASK_MANAGER);
        assertTrue(actions.contains("重新发布"));
        assertTrue(actions.contains("修改任务"));
        assertTrue(actions.contains("删除任务"));
        assertTrue(actions.contains("查看撤回原因"));
    }

    @Test
    void confirmedTaskOnlyOffersReadAndExport() {
        List<String> manager = resolver.resolve(TaskStatus.CONFIRMED, IdentityType.TASK_MANAGER);
        assertEquals(List.of("查看最终版本", "导出数据"), manager);
        assertEquals(List.of("查看最终版本"),
                resolver.resolve(TaskStatus.CONFIRMED, IdentityType.ANNOTATOR));
    }

    @Test
    void nullStatusOrIdentityReturnsEmpty() {
        assertEquals(List.of(), resolver.resolve(null, IdentityType.ARBITER));
        assertEquals(List.of(), resolver.resolve(TaskStatus.DRAFT, null));
    }
}
