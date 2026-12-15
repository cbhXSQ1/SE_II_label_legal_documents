package com.seii.legal.data.repository;

import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.GuideFaqDocument;
import java.util.Optional;

public interface GuideFaqRepository {
    PageResult<GuideFaqDocument> search(String keyword, String guideVersion, boolean includeDrafts, int page, int size);

    Optional<GuideFaqDocument> findById(String faqId);

    String save(GuideFaqDocument document);

    void update(GuideFaqDocument document);

    boolean delete(String faqId);
}
