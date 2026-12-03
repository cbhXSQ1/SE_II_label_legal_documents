package com.seii.legal.data.repository;

import com.seii.legal.data.entity.Document;

public class DuplicateDocumentException extends DataConflictException {
    private final Document existing;

    public DuplicateDocumentException(Document existing) {
        super("文书已经存在");
        this.existing = existing;
    }

    public Document existing() {
        return existing;
    }
}
