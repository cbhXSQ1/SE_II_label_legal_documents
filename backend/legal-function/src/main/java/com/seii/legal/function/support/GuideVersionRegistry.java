package com.seii.legal.function.support;

import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.repository.GuideRepository;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * 指南版本生命周期注册表：统一“当前生效版本”的判定与版本解析，避免各页面各取一套规则。
 *
 * <p>状态语义：
 * <ul>
 *   <li>ACTIVE：当前生效版本，可被新任务、新材料、新练习引用；</li>
 *   <li>AVAILABLE：历史遗留的可用版本，语义等同 ACTIVE，仅用于兼容旧数据；</li>
 *   <li>ARCHIVED：已归档版本，不可再被新对象引用，但旧任务/材料按自身 guide_reference 或
 *       task.guideVersion 仍可解析读取。</li>
 * </ul>
 * 当前生效版本 = 导入时间最新的 ACTIVE（没有 ACTIVE 时退化为最新的 AVAILABLE），
 * 不新增表、不强制迁移历史数据。
 */
@Component
public class GuideVersionRegistry {

    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_AVAILABLE = "AVAILABLE";
    public static final String STATUS_ARCHIVED = "ARCHIVED";

    private final GuideRepository guideRepository;

    public GuideVersionRegistry(GuideRepository guideRepository) {
        this.guideRepository = guideRepository;
    }

    /** 全部可选版本：指南目录没有全局默认版本，所有导入版本都可用于新对象选择。 */
    public List<GuideVersion> available() {
        return all();
    }

    /** 全部版本，按导入时间倒序，供版本管理展示。 */
    public List<GuideVersion> all() {
        List<GuideVersion> versions = guideRepository.findAll();
        return versions == null ? List.of() : sortByRecency(versions);
    }

    /** 按版本号解析，兼容读取已归档版本；不存在时给出明确业务错误。 */
    public GuideVersion resolve(String version) {
        if (version == null || version.isBlank()) {
            throw new BusinessException("指南版本不能为空");
        }
        String normalized = version.trim();
        return guideRepository.findVersion(normalized)
                .orElseThrow(() -> new BusinessException("指南版本 " + normalized + " 不存在"));
    }

    public Optional<GuideVersion> find(String version) {
        if (version == null || version.isBlank()) {
            return Optional.empty();
        }
        return guideRepository.findVersion(version.trim());
    }

    public static boolean isSelectable(GuideVersion version) {
        return isStatus(version, STATUS_ACTIVE) || isStatus(version, STATUS_AVAILABLE);
    }

    public static boolean isArchived(GuideVersion version) {
        return isStatus(version, STATUS_ARCHIVED);
    }

    /** 版本展示名：仓库没有单独的 name 字段，这里用版本号派生稳定展示名，不伪造指南内容。 */
    public static String displayName(GuideVersion version) {
        return version == null || version.version() == null ? "" : "指南 " + version.version();
    }

    private static boolean isStatus(GuideVersion version, String status) {
        return version != null && version.status() != null
                && status.equals(version.status().trim().toUpperCase(Locale.ROOT));
    }

    private static List<GuideVersion> sortByRecency(List<GuideVersion> versions) {
        return versions.stream()
                .filter(version -> version != null && version.version() != null)
                .sorted(GuideVersionRegistry::compareRecency)
                .toList();
    }

    private static int compareRecency(GuideVersion left, GuideVersion right) {
        LocalDateTime leftAt = left.importedAt();
        LocalDateTime rightAt = right.importedAt();
        if (leftAt == null && rightAt != null) {
            return 1;
        }
        if (leftAt != null && rightAt == null) {
            return -1;
        }
        if (leftAt != null) {
            int byTime = rightAt.compareTo(leftAt);
            if (byTime != 0) {
                return byTime;
            }
        }
        return Comparator.nullsFirst(Comparator.<String>naturalOrder())
                .compare(right.version(), left.version());
    }
}
