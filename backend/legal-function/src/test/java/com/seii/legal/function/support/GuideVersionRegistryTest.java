package com.seii.legal.function.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.data.entity.GuideCatalog;
import com.seii.legal.data.entity.GuideTypeItem;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.ReadingRecord;
import com.seii.legal.data.repository.GuideRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class GuideVersionRegistryTest {

    private final FakeGuideRepository repository = new FakeGuideRepository();
    private final GuideVersionRegistry registry = new GuideVersionRegistry(repository);

    @Test
    void currentPrefersLatestActiveAndIgnoresArchived() {
        repository.all.add(guide("v1.1", "ARCHIVED", LocalDateTime.of(2026, 10, 1, 9, 0)));
        repository.all.add(guide("v1.2", "ACTIVE", LocalDateTime.of(2026, 11, 1, 9, 0)));
        repository.all.add(guide("v1.3", "ACTIVE", LocalDateTime.of(2026, 12, 1, 9, 0)));
        repository.available.addAll(List.of(
                repository.all.get(2), repository.all.get(1)));

        assertEquals("v1.3", registry.current().orElseThrow().version());
        assertTrue(registry.isCurrent("v1.3"));
        assertFalse(registry.isCurrent("v1.2"));
    }

    @Test
    void currentTreatsLegacyAvailableAsEffectiveWhenNoActiveExists() {
        repository.available.add(guide("v1.2", "AVAILABLE", LocalDateTime.of(2026, 11, 1, 9, 0)));

        assertEquals("v1.2", registry.current().orElseThrow().version());
    }

    @Test
    void currentIsEmptyWhenAllVersionsAreArchived() {
        repository.all.add(guide("v1.1", "ARCHIVED", LocalDateTime.of(2026, 10, 1, 9, 0)));

        assertTrue(registry.current().isEmpty());
        assertTrue(registry.available().isEmpty());
        assertEquals(1, registry.all().size());
        assertTrue(GuideVersionRegistry.isArchived(registry.all().get(0)));
    }

    @Test
    void resolveRejectsMissingVersionWithClearBusinessError() {
        repository.all.add(guide("v1.2", "ACTIVE", LocalDateTime.now()));

        BusinessException missing = assertThrows(BusinessException.class, () -> registry.resolve("v1.1"));
        assertEquals("指南版本 v1.1 不存在", missing.getMessage());
        assertThrows(BusinessException.class, () -> registry.resolve(" "));
        assertEquals("v1.2", registry.resolve(" v1.2 ").version());
    }

    @Test
    void archivedVersionRemainsResolvableForOldTasks() {
        repository.all.add(guide("v1.1", "ARCHIVED", LocalDateTime.of(2026, 10, 1, 9, 0)));

        GuideVersion resolved = registry.resolve("v1.1");

        assertEquals("v1.1", resolved.version());
        assertTrue(registry.find("v1.1").isPresent());
        assertTrue(registry.current().isEmpty());
    }

    @Test
    void availableKeepsRecencyOrderForSelectableVersions() {
        repository.available.add(guide("v1.2", "ACTIVE", LocalDateTime.of(2026, 11, 1, 9, 0)));
        repository.available.add(guide("v1.3", "ACTIVE", LocalDateTime.of(2026, 12, 1, 9, 0)));

        List<String> versions = registry.available().stream().map(GuideVersion::version).toList();

        assertEquals(List.of("v1.3", "v1.2"), versions);
    }

    private static GuideVersion guide(String version, String status, LocalDateTime importedAt) {
        return new GuideVersion(version, "全部任务", importedAt, "admin", status,
                List.of(new GuideTypeItem("IS", "争议焦点", "非命题")),
                List.of(), List.of(), GuideCatalog.diagramRules(), null);
    }

    private static final class FakeGuideRepository implements GuideRepository {
        private final List<GuideVersion> available = new ArrayList<>();
        private final List<GuideVersion> all = new ArrayList<>();

        @Override
        public Optional<GuideVersion> findVersion(String version) {
            return all.stream().filter(item -> item.version().equals(version)).findFirst();
        }

        @Override
        public List<GuideVersion> findAvailable() {
            return available;
        }

        @Override
        public List<GuideVersion> findAll() {
            return all;
        }

        @Override
        public String saveVersion(GuideVersion version) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveReference(String objectType, String objectId, String version) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<String> findReference(String objectType, String objectId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveReadingRecord(ReadingRecord record) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ReadingRecord> findReadingRecord(String userId, String version) {
            throw new UnsupportedOperationException();
        }
    }
}
