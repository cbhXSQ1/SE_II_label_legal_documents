package com.seii.legal.data.mysql;

import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.security.AccountPasswords;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AccountChangeLog;
import com.seii.legal.data.entity.Role;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.DataConflictException;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import com.fasterxml.jackson.core.type.TypeReference;

@Repository
public class JdbcAccountRepository implements AccountRepository {
    private static final TypeReference<List<Role>> ROLE_LIST = new TypeReference<>() {};
    private static final RowMapper<Account> ACCOUNT = (rs, index) -> new Account(
            rs.getString("account_id"), rs.getString("login_name"), rs.getString("password_hash"),
            rs.getString("name"), rs.getString("unit"), AccountStatus.valueOf(rs.getString("status")),
            JsonLists.decode(rs.getString("roles"), ROLE_LIST),
            rs.getString("unit_id"),
            rs.getString("org_role") == null ? Account.ORG_ROLE_MEMBER : rs.getString("org_role"));

    private final JdbcTemplate jdbc;

    public JdbcAccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Account> findById(String accountId) {
        return jdbc.query("SELECT * FROM user_account WHERE account_id=?",
                ACCOUNT, accountId).stream().findFirst();
    }

    @Override
    public Optional<Account> findByAccountForUpdate(String account) {
        return jdbc.query("SELECT * FROM user_account WHERE login_name=? FOR UPDATE",
                ACCOUNT, account).stream().findFirst();
    }

    @Override
    public Optional<Account> findByAccount(String account) {
        return jdbc.query("SELECT * FROM user_account WHERE login_name=?",
                ACCOUNT, account).stream().findFirst();
    }

    @Override
    public Map<String, Account> findByIds(Collection<String> accountIds) {
        if (accountIds == null || accountIds.isEmpty()) {
            return Map.of();
        }
        List<String> ids = accountIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        return jdbc.query("SELECT * FROM user_account WHERE account_id IN (" + placeholders + ")",
                ACCOUNT, ids.toArray()).stream()
                .collect(java.util.stream.Collectors.toMap(
                        Account::accountId, account -> account, (left, right) -> left));
    }

    @Override
    public PageResult<Account> search(String keyword, int page, int size) {
        return search(keyword, (IdentityType) null, page, size);
    }

    @Override
    public PageResult<Account> search(String keyword, IdentityType identity, int page, int size) {
        String query = keyword == null ? "" : keyword;
        String code = identity == null ? null : identity.name();
        return JdbcRows.page(jdbc, ACCOUNT, """
                user_account WHERE (INSTR(login_name, ?) > 0 OR INSTR(name, ?) > 0)
                AND (? IS NULL OR JSON_CONTAINS(roles, JSON_OBJECT('code', ?)))
                """, "login_name, account_id", page, size, query, query, code, code);
    }

    @Override
    public PageResult<Account> searchEnabled(String keyword, IdentityType identity, int page, int size) {
        String query = keyword == null ? "" : keyword;
        String code = identity == null ? null : identity.name();
        return JdbcRows.page(jdbc, ACCOUNT, """
                user_account WHERE (INSTR(login_name, ?) > 0 OR INSTR(name, ?) > 0)
                AND status = 'ENABLED'
                AND (? IS NULL OR JSON_CONTAINS(roles, JSON_OBJECT('code', ?)))
                """, "login_name, account_id", page, size, query, query, code, code);
    }

    @Override
    public PageResult<Account> search(String keyword, AccountStatus status, int page, int size) {
        String query = keyword == null ? "" : keyword;
        String statusCode = status == null ? null : status.name();
        return JdbcRows.page(jdbc, ACCOUNT, """
                user_account WHERE (INSTR(login_name, ?) > 0 OR INSTR(name, ?) > 0)
                AND (? IS NULL OR status=?)
                """, "login_name, account_id", page, size, query, query, statusCode, statusCode);
    }

    @Override
    public PageResult<Account> searchTeaching(
            String keyword, AccountStatus status, String classId, int page, int size) {
        String query = keyword == null ? "" : keyword;
        String statusName = status == null ? null : status.name();
        String classFilter = classId == null || classId.isBlank() ? null : classId;
        return JdbcRows.page(jdbc, ACCOUNT, """
                user_account WHERE (INSTR(login_name, ?) > 0 OR INSTR(name, ?) > 0)
                AND (? IS NULL OR status = ?)
                AND (JSON_CONTAINS(roles, JSON_OBJECT('code', 'TEACHER', 'system', 'TEACHING'))
                    OR JSON_CONTAINS(roles, JSON_OBJECT('code', 'STUDENT', 'system', 'TEACHING')))
                AND (? IS NULL OR account_id IN (
                    SELECT student_id FROM class_membership WHERE class_id = ? AND left_at IS NULL))
                """, "login_name, account_id", page, size,
                query, query, statusName, statusName, classFilter, classFilter);
    }

    @Override
    public String save(Account account) {
        String password = account.password();
        String verifier = AccountPasswords.isEncoded(password) ? password : AccountPasswords.encode(password);
        try {
            String id = JdbcRows.id(account.accountId());
            jdbc.update("""
                    INSERT INTO user_account
                        (account_id, login_name, password_hash, name, unit, status, roles, unit_id, org_role)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    id, account.account(), verifier, account.name(), account.unit(),
                    account.status() == null ? null : account.status().name(),
                    JsonLists.encode(account.roles() == null ? List.of() : account.roles()),
                    account.unitId(),
                    account.orgRole() == null ? Account.ORG_ROLE_MEMBER : account.orgRole());
            return id;
        } catch (DuplicateKeyException duplicate) {
            throw new DataConflictException("账号已经存在");
        }
    }

    @Override
    @Transactional
    public void updateProfile(String accountId, String name, String unit,
                              String operatorId, LocalDateTime time) {
        if (jdbc.update("UPDATE user_account SET name=?, unit=?, updated_by=?, updated_at=? WHERE account_id=?",
                name, unit, operatorId, time, accountId) == 0) {
            throw new DataConflictException("账号不存在");
        }
    }

    @Override
    @Transactional
    public void updateStatus(String accountId, AccountStatus status, String operatorId, LocalDateTime time) {
        if (jdbc.update("UPDATE user_account SET status=?, updated_by=?, updated_at=? WHERE account_id=?",
                status.name(), operatorId, time, accountId) == 0) throw new DataConflictException("账号不存在");
        if (status == AccountStatus.DISABLED) jdbc.update("DELETE FROM login_session WHERE account_id=?", accountId);
    }

    @Override
    public List<Role> findRoles(String accountId) {
        return findById(accountId).map(Account::roles).orElseGet(List::of);
    }

    @Override
    @Transactional
    public void saveRoles(String accountId, List<Role> roles, String operatorId, LocalDateTime time) {
        if (roles == null || roles.isEmpty()) throw new DataConflictException("账号至少要有一个角色");
        if (jdbc.update("UPDATE user_account SET roles=?, updated_by=?, updated_at=? WHERE account_id=?",
                JsonLists.encode(roles), operatorId, time, accountId) == 0) throw new DataConflictException("账号不存在");
        jdbc.update("""
                DELETE FROM login_session WHERE account_id=? AND identity_type IS NOT NULL
                AND NOT JSON_CONTAINS(?, JSON_OBJECT('code', identity_type, 'system', system_type))
                """, accountId, JsonLists.encode(roles));
    }

    @Override
    @Transactional
    public void updatePassword(String accountId, String password, String operatorId, LocalDateTime time) {
        String verifier = AccountPasswords.isEncoded(password) ? password : AccountPasswords.encode(password);
        if (jdbc.update("UPDATE user_account SET password_hash=?, updated_by=?, updated_at=? WHERE account_id=?",
                verifier, operatorId, time, accountId) == 0) {
            throw new DataConflictException("账号不存在");
        }
        // 密码变更后旧会话立即失效，审批交付的初始密码也不再有效。
        jdbc.update("DELETE FROM login_session WHERE account_id=?", accountId);
        jdbc.update("UPDATE account_application SET delivery_secret=NULL WHERE created_account_id=?", accountId);
    }

    @Override
    public PageResult<Account> searchByUnit(String unitId, String keyword, AccountStatus status,
                                            int page, int size) {
        String query = keyword == null ? "" : keyword.trim();
        String statusCode = status == null ? null : status.name();
        return JdbcRows.page(jdbc, ACCOUNT, """
                user_account WHERE unit_id = ?
                AND (INSTR(login_name, ?) > 0 OR INSTR(name, ?) > 0)
                AND (? IS NULL OR status=?)
                """, "login_name, account_id", page, size,
                unitId, query, query, statusCode, statusCode);
    }

    @Override
    public List<Account> findByUnitId(String unitId) {
        return jdbc.query("SELECT * FROM user_account WHERE unit_id=? ORDER BY login_name, account_id",
                ACCOUNT, unitId);
    }

    @Override
    public void updateOrgRole(String accountId, String orgRole, String operatorId, LocalDateTime time) {
        if (jdbc.update("UPDATE user_account SET org_role=?, updated_by=?, updated_at=? WHERE account_id=?",
                orgRole, operatorId, time, accountId) == 0) {
            throw new DataConflictException("账号不存在");
        }
    }

    @Override
    public long countByUnitId(String unitId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM user_account WHERE unit_id=?", Long.class, unitId);
        return count == null ? 0 : count;
    }

    @Override
    public long nextLoginSequence() {
        org.springframework.jdbc.support.GeneratedKeyHolder holder =
                new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection -> {
            java.sql.PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO account_login_sequence(created_at) VALUES (NOW(6))",
                    java.sql.Statement.RETURN_GENERATED_KEYS);
            return ps;
        }, holder);
        Number key = holder.getKey();
        if (key == null) throw new DataConflictException("账号序号生成失败");
        return key.longValue();
    }

    @Override
    public void saveChangeLog(AccountChangeLog log) {        jdbc.update("""
                INSERT INTO account_change_log
                    (account_id, before_roles, after_roles, before_status, after_status, operator_id, changed_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                log.accountId(), JsonLists.encode(log.beforeRoles()), JsonLists.encode(log.afterRoles()),
                log.beforeStatus() == null ? null : log.beforeStatus().name(),
                log.afterStatus() == null ? null : log.afterStatus().name(), log.operatorId(), log.time());
    }
}
