package com.seii.legal.data.repository;

import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.Unit;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface UnitRepository {
    Optional<Unit> findById(String unitId);

    Optional<Unit> findByNameNorm(String nameNorm);

    List<Unit> findActive();

    PageResult<Unit> search(String keyword, String status, int page, int size);

    String save(Unit unit);

    void updateAdmin(String unitId, String adminAccountId, LocalDateTime time);

    void updateStatus(String unitId, String status, LocalDateTime time);
}
