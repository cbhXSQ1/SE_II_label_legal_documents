package com.seii.legal.data.mysql;

import com.seii.legal.common.enums.ApplicationStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.common.security.AccountPasswords;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.AccountApplication;
import com.seii.legal.data.entity.ApprovalRecord;
import com.seii.legal.data.repository.ApplicationRepository;
import com.seii.legal.data.repository.DataConflictException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcApplicationRepository implements ApplicationRepository {
    private static RowMapper<AccountApplication> applicationRow(boolean includePassword) {
        return (rs, index) -> {
            String system = rs.getString("system_type");
            String identity = rs.getString("identity_type");
            return new AccountApplication(rs.getString("application_id"), rs.getString("login_name"),
                    includePassword ? rs.getString("password_hash") : null, rs.getString("name"), rs.getString("unit"),
                    system == null ? null : SystemType.valueOf(system), identity == null ? null : IdentityType.valueOf(identity),
                    ApplicationStatus.valueOf(rs.getString("status")), rs.getObject("applied_at", LocalDateTime.class),
                    rs.getString("approver_id"), rs.getObject("approved_at", LocalDateTime.class), rs.getString("note"));
        };
    }

    private final JdbcTemplate jdbc;

    public JdbcApplicationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String save(AccountApplication application) {
        String id = JdbcRows.id(application.applicationId());
        jdbc.update("""
                INSERT INTO account_application
                    (application_id, login_name, password_hash, name, unit, system_type, identity_type, status, applied_at, approver_id, approved_at, note)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                id, application.account(), AccountPasswords.encode(application.password()), application.name(),
                application.unit(), application.system() == null ? null : application.system().name(),
                application.identity() == null ? null : application.identity().name(),
                application.status() == null ? null : application.status().name(), application.appliedAt(),
                application.approverId(), application.approvedAt(), application.note());
        return id;
    }

    @Override
    public Optional<AccountApplication> findById(String applicationId) {
        return jdbc.query("SELECT * FROM account_application WHERE application_id=?",
                applicationRow(true), applicationId).stream().findFirst();
    }

    @Override
    public PageResult<AccountApplication> findPending(IdentityType approverIdentity, SystemType system, int page, int size) {
        return findApplications(approverIdentity, system, ApplicationStatus.PENDING, page, size);
    }

    @Override
    public PageResult<AccountApplication> findApplications(IdentityType approverIdentity, SystemType system,
                                                           ApplicationStatus status, int page, int size) {
        if (approverIdentity != IdentityType.ADMIN && approverIdentity != IdentityType.TEACHING_ADMIN) {
            return new PageResult<>(List.of(), 0, page, size);
        }
        String statusFilter = status == null ? null : status.name();
        String systemFilter = system == null ? null : system.name();
        return JdbcRows.page(jdbc, applicationRow(false), """
                account_application WHERE (? IS NULL OR status=?)
                AND (? IS NULL OR system_type=?)
                AND (?='ADMIN' OR system_type='TEACHING')
                """, "applied_at, application_id", page, size,
                statusFilter, statusFilter, systemFilter, systemFilter, approverIdentity.name());
    }

    @Override
    public PageResult<AccountApplication> findProcessed(IdentityType approverIdentity, SystemType system,
                                                        int page, int size) {
        if (approverIdentity != IdentityType.ADMIN && approverIdentity != IdentityType.TEACHING_ADMIN) {
            return new PageResult<>(List.of(), 0, page, size);
        }
        String systemFilter = system == null ? null : system.name();
        return JdbcRows.page(jdbc, applicationRow(false), """
                account_application WHERE status<>'PENDING'
                AND (? IS NULL OR system_type=?)
                AND (?='ADMIN' OR system_type='TEACHING')
                """, "applied_at, application_id", page, size,
                systemFilter, systemFilter, approverIdentity.name());
    }

    @Override
    public Optional<AccountApplication> findPendingByAccount(String account) {
        if (account == null || account.isBlank()) {
            return Optional.empty();
        }
        return jdbc.query("""
                        SELECT * FROM account_application
                        WHERE status='PENDING' AND login_name=?
                        ORDER BY applied_at DESC, application_id DESC LIMIT 1
                        """,
                applicationRow(false), account.trim()).stream().findFirst();
    }

    @Override
    public Optional<AccountApplication> findLatestByAccount(String account) {
        if (account == null || account.isBlank()) {
            return Optional.empty();
        }
        return jdbc.query("""
                        SELECT * FROM account_application
                        WHERE login_name=?
                        ORDER BY applied_at DESC, application_id DESC LIMIT 1
                        """,
                applicationRow(false), account.trim()).stream().findFirst();
    }

    @Override
    public void updateStatus(String applicationId, ApplicationStatus status, String approverId, LocalDateTime time, String note) {
        if (status == ApplicationStatus.PENDING) throw new IllegalArgumentException("请选择审批结果");
        int changed = jdbc.update("""
                UPDATE account_application SET status=?, approver_id=?, approved_at=?, note=?
                WHERE application_id=? AND status='PENDING'
                """, status.name(), approverId, time, note, applicationId);
        if (changed == 0) throw new DataConflictException("这条申请已经审批");
    }

    @Override
    public void saveApproval(ApprovalRecord record) {
        jdbc.update("""
                INSERT INTO approval_record
                    (approval_id, application_id, action, operator_id, changed_at, note)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                JdbcRows.id(record.approvalId()), record.applicationId(), record.action(), record.operatorId(),
                record.time(), record.note());
    }

    @Override
    public List<ApprovalRecord> findApprovals(String applicationId) {
        return jdbc.query("""
                SELECT approval_id, application_id, action, operator_id, changed_at, note
                FROM approval_record WHERE application_id=? ORDER BY changed_at, approval_id
                """, (rs, index) -> new ApprovalRecord(
                rs.getString("approval_id"), rs.getString("application_id"),
                rs.getString("action"), rs.getString("operator_id"),
                rs.getObject("changed_at", LocalDateTime.class), rs.getString("note")),
                applicationId);
    }
}
