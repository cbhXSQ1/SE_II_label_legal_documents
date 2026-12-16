package com.seii.legal.data.repository;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AccountChangeLog;
import com.seii.legal.data.entity.Role;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface AccountRepository {
    Optional<Account> findById(String accountId);

    Optional<Account> findByAccount(String account);

    /**
     * 登录时按账号名锁定账号行，串行化同一账号的并发登录，保证单账号同一时间只有一个有效会话。
     * 默认实现兼容测试替身，MySQL 实现使用 {@code SELECT ... FOR UPDATE}。
     */
    default Optional<Account> findByAccountForUpdate(String account) {
        return findByAccount(account);
    }

    /** 批量读取账号，供列表/裁定循环一次解析姓名，避免 N+1。 */
    default java.util.Map<String, Account> findByIds(java.util.Collection<String> accountIds) {
        if (accountIds == null || accountIds.isEmpty()) {
            return java.util.Map.of();
        }
        java.util.Map<String, Account> result = new java.util.HashMap<>();
        for (String id : accountIds) {
            findById(id).ifPresent(account -> result.put(id, account));
        }
        return result;
    }

    PageResult<Account> search(String keyword, int page, int size);

    PageResult<Account> search(String keyword, IdentityType identity, int page, int size);

    /** 只返回启用账号，供选人接口使用，保证分页 total 与过滤后结果一致。 */
    default PageResult<Account> searchEnabled(String keyword, IdentityType identity, int page, int size) {
        return search(keyword, identity, page, size);
    }

    /**
     * 按关键词与账号状态分页查询；status 为 null 时返回全部状态。
     */
    default PageResult<Account> search(String keyword, AccountStatus status, int page, int size) {
        return search(keyword, page, size);
    }

    /**
     * 教学账号列表：先在 TEACHING 系统内筛选教师/学生，再分页，保证 total 为真实总数。
     * 默认实现供测试替身使用；生产实现应在数据库中完成过滤与分页。
     */
    default PageResult<Account> searchTeaching(
            String keyword, AccountStatus status, String classId, int page, int size) {
        PageResult<Account> all = search(keyword, 1, PageResult.MAX_SIZE);
        List<Account> matched = all.records().stream()
                .filter(item -> item.roles() != null && item.roles().stream()
                        .anyMatch(role -> role.system() == SystemType.TEACHING
                                && ("TEACHER".equalsIgnoreCase(role.code())
                                || "STUDENT".equalsIgnoreCase(role.code()))))
                .filter(item -> status == null || item.status() == status)
                .toList();
        int p = PageResult.normalizePage(page);
        int s = PageResult.normalizeSize(size);
        int from = Math.min((p - 1) * s, matched.size());
        int to = Math.min(from + s, matched.size());
        return new PageResult<>(matched.subList(from, to), matched.size(), p, s);
    }

    String save(Account account);

    /** 修改自己的显示名称与单位。 */
    default void updateProfile(String accountId, String name, String unit,
                               String operatorId, LocalDateTime time) {
    }

    void updateStatus(String accountId, AccountStatus status, String operatorId, LocalDateTime time);

    List<Role> findRoles(String accountId);

    void saveRoles(String accountId, List<Role> roles, String operatorId, LocalDateTime time);

    void saveChangeLog(AccountChangeLog log);

    /**
     * 重置账号密码并吊销现有登录会话。默认实现供测试替身使用；
     * 生产实现应在数据库中写入编码后的密码摘要。
     */
    default void updatePassword(String accountId, String password, String operatorId,
            LocalDateTime time) {
        throw new UnsupportedOperationException("当前账号仓储不支持重置密码");
    }

    /** 单位内成员列表（供单位管理员与总管理员查看）。 */
    default PageResult<Account> searchByUnit(String unitId, String keyword, AccountStatus status,
                                              int page, int size) {
        PageResult<Account> all = search(keyword, status, 1, PageResult.MAX_SIZE);
        List<Account> matched = all.records().stream()
                .filter(item -> unitId != null && unitId.equals(item.unitId()))
                .toList();
        int p = PageResult.normalizePage(page);
        int s = PageResult.normalizeSize(size);
        int from = Math.min((p - 1) * s, matched.size());
        int to = Math.min(from + s, matched.size());
        return new PageResult<>(matched.subList(from, to), matched.size(), p, s);
    }

    default List<Account> findByUnitId(String unitId) {
        return searchByUnit(unitId, null, null, 1, PageResult.MAX_SIZE).records();
    }

    default void updateOrgRole(String accountId, String orgRole, String operatorId, LocalDateTime time) {
    }

    default long countByUnitId(String unitId) {
        return findByUnitId(unitId).size();
    }

    /** 全局账号序号；生产实现由数据库自增序列保证唯一。 */
    default long nextLoginSequence() {
        return Math.abs(java.util.UUID.randomUUID().getMostSignificantBits());
    }
}
