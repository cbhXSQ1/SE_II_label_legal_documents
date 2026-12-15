package com.seii.legal.data.mysql;

import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.Unit;
import com.seii.legal.data.repository.DataConflictException;
import com.seii.legal.data.repository.UnitRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcUnitRepository implements UnitRepository {

    private static final RowMapper<Unit> UNIT = (rs, index) -> new Unit(
            rs.getString("unit_id"),
            rs.getString("name"),
            rs.getString("name_norm"),
            rs.getString("code"),
            rs.getString("status"),
            rs.getString("admin_account_id"),
            rs.getString("created_from_application_id"),
            rs.getObject("created_at", LocalDateTime.class),
            rs.getObject("updated_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;

    public JdbcUnitRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Unit> findById(String unitId) {
        if (unitId == null || unitId.isBlank()) return Optional.empty();
        return jdbc.query("SELECT * FROM unit WHERE unit_id=?", UNIT, unitId).stream().findFirst();
    }

    @Override
    public Optional<Unit> findByNameNorm(String nameNorm) {
        if (nameNorm == null || nameNorm.isBlank()) return Optional.empty();
        return jdbc.query("SELECT * FROM unit WHERE name_norm=?", UNIT, nameNorm).stream().findFirst();
    }

    @Override
    public List<Unit> findActive() {
        return jdbc.query("SELECT * FROM unit WHERE status='ACTIVE' ORDER BY name, unit_id", UNIT);
    }

    @Override
    public PageResult<Unit> search(String keyword, String status, int page, int size) {
        String query = keyword == null ? "" : keyword.trim();
        String statusFilter = status == null || status.isBlank() ? null : status.trim().toUpperCase();
        return JdbcRows.page(jdbc, UNIT, """
                unit WHERE (INSTR(name, ?) > 0 OR INSTR(code, ?) > 0)
                AND (? IS NULL OR status=?)
                """, "created_at DESC, unit_id DESC", page, size,
                query, query, statusFilter, statusFilter);
    }

    @Override
    public String save(Unit unit) {
        String id = JdbcRows.id(unit.unitId());
        try {
            jdbc.update("""
                    INSERT INTO unit
                        (unit_id, name, name_norm, code, status, admin_account_id,
                         created_from_application_id, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, unit.name(), unit.nameNorm(), unit.code(),
                    unit.status() == null ? Unit.STATUS_ACTIVE : unit.status(),
                    unit.adminAccountId(), unit.createdFromApplicationId(),
                    unit.createdAt(), unit.updatedAt());
            return id;
        } catch (DuplicateKeyException duplicate) {
            throw new DataConflictException("单位名称或编码已存在");
        }
    }

    @Override
    public void updateAdmin(String unitId, String adminAccountId, LocalDateTime time) {
        int changed = jdbc.update("UPDATE unit SET admin_account_id=?, updated_at=? WHERE unit_id=?",
                adminAccountId, time, unitId);
        if (changed == 0) throw new DataConflictException("单位不存在");
    }

    @Override
    public void updateStatus(String unitId, String status, LocalDateTime time) {
        int changed = jdbc.update("UPDATE unit SET status=?, updated_at=? WHERE unit_id=?",
                status, time, unitId);
        if (changed == 0) throw new DataConflictException("单位不存在");
    }
}
