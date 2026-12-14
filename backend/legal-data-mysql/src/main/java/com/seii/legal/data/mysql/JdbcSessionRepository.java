package com.seii.legal.data.mysql;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.enums.SystemType;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.SessionRepository;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcSessionRepository implements SessionRepository {



    private final JdbcTemplate jdbc;

    public JdbcSessionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public String save(LoginUser user) {
        String system = user.system() == null ? null : user.system().name();
        String identity = user.identity() == null ? null : user.identity().name();
        var authorization = jdbc.query("""
                SELECT status, JSON_CONTAINS(roles, JSON_OBJECT('code', ?, 'system', ?)) AS has_role
                FROM user_account WHERE account_id=? FOR SHARE
                """, (rs, row) -> {
                    if (!"ENABLED".equals(rs.getString("status"))) throw new DataConflictException("账号已停用，请联系管理员");
                    return rs.getBoolean("has_role");
                }, identity, system, user.accountId()).stream().findFirst()
                .orElseThrow(() -> new DataConflictException("账号不存在"));
        if ((identity != null || system != null) && !authorization) throw new DataConflictException("账号没有该身份");
        if (user.credential() != null) {
            int count = jdbc.update("""
                    UPDATE login_session SET system_type=?, identity_type=?
                    WHERE token_hash=UNHEX(SHA2(?,256)) AND account_id=? AND expires_at>CURRENT_TIMESTAMP(6)
                    """, system, identity, user.credential(), user.accountId());
            if (count == 0) throw new DataConflictException("登录已失效，请重新登录");
            return user.credential();
        }
        String token = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO login_session(token_hash, account_id, system_type, identity_type, expires_at)
                VALUES (UNHEX(SHA2(?,256)), ?, ?, ?, ?)
                """, token, user.accountId(), system, identity, user.expiresAt());
        return token;
    }

    @Override
    public Optional<LoginUser> findByCredential(String credential) {
        return jdbc.query("""
                SELECT s.* FROM login_session s JOIN user_account a ON a.account_id=s.account_id
                WHERE s.token_hash=UNHEX(SHA2(?,256)) AND s.expires_at>CURRENT_TIMESTAMP(6) AND a.status='ENABLED'
                """, (rs, index) -> {
                    String system = rs.getString("system_type");
                    String identity = rs.getString("identity_type");
                    return new LoginUser(rs.getString("account_id"), system == null ? null : SystemType.valueOf(system),
                            identity == null ? null : IdentityType.valueOf(identity), credential,
                            rs.getObject("expires_at", LocalDateTime.class));
                }, credential).stream().findFirst();
    }

    @Override
    public void delete(String credential) {
        jdbc.update("DELETE FROM login_session WHERE token_hash=UNHEX(SHA2(?,256))", credential);
    }

    @Override
    public int deleteByAccount(String accountId) {
        return jdbc.update("DELETE FROM login_session WHERE account_id = ?", accountId);
    }

    @Override
    public int deleteExpired() {
        return jdbc.update("DELETE FROM login_session WHERE expires_at<=CURRENT_TIMESTAMP(6)");
    }
}
