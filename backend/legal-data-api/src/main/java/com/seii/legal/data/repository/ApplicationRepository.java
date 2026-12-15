package com.seii.legal.data.repository;

import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.AccountApplication;
import com.seii.legal.data.entity.ApprovalRecord;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ApplicationRepository {
    String save(AccountApplication application);

    Optional<AccountApplication> findById(String applicationId);

    PageResult<AccountApplication> findPending(IdentityType approverIdentity, SystemType system, int page, int size);

    /**
     * 按状态读取账号申请；{@code status} 为 {@code null} 时返回全部状态。
     */
    default PageResult<AccountApplication> findApplications(IdentityType approverIdentity, SystemType system,
                                                             ApplicationStatus status, int page, int size) {
        if (status == null || status == ApplicationStatus.PENDING) {
            return findPending(approverIdentity, system, page, size);
        }
        return new PageResult<>(List.of(), 0L, page, size);
    }

    /**
     * 读取已处理（非待审批）的账号申请，供教学管理员查看审批历史。
     */
    default PageResult<AccountApplication> findProcessed(IdentityType approverIdentity, SystemType system,
                                                          int page, int size) {
        return new PageResult<>(List.of(), 0L, page, size);
    }

    /**
     * 查询同一登录名是否已有待审批申请，用于阻止重复提交。
     */
    Optional<AccountApplication> findPendingByAccount(String account);

    /**
     * 按登录名查询最近一次申请（任意状态），用于申请人自查审批结果。
     */
    Optional<AccountApplication> findLatestByAccount(String account);

    void updateStatus(String applicationId, ApplicationStatus status, String approverId, LocalDateTime time, String note);

    void saveApproval(ApprovalRecord record);

    List<ApprovalRecord> findApprovals(String applicationId);

    /** 新单位审批 / 单位管理员审批队列。 */
    default PageResult<AccountApplication> findGovernanceApplications(String unitMode, String unitId,
                                                                       ApplicationStatus status, int page, int size) {
        return new PageResult<>(List.of(), 0, page, size);
    }

    default Optional<AccountApplication> findPendingNewUnit(String nameNorm) {
        return Optional.empty();
    }

    default boolean existsPendingDuplicate(String unitMode, String unitId, String nameNorm,
                                           IdentityType identity, String studentNo, String teacherNo, String name) {
        return false;
    }

    default void completeGovernanceReview(String applicationId, ApplicationStatus status, String approverId,
                                          LocalDateTime time, String note, String loginName,
                                          String createdUnitId, String createdAccountId,
                                          String deliverySecret) {
        updateStatus(applicationId, status, approverId, time, note);
    }

    default void clearDeliverySecretByAccount(String accountId) {
    }
}
