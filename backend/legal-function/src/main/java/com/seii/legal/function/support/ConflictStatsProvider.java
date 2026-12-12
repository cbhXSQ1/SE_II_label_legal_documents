package com.seii.legal.function.support;

import com.seii.legal.data.entity.AnnotationTask;

/** 任务进度与裁定页共用的冲突统计口径。 */
public interface ConflictStatsProvider {

    ConflictStats documentStats(AnnotationTask task, String documentId);

    record ConflictStats(int total, int decided, int pending, int expertPending) {
        public static ConflictStats empty() {
            return new ConflictStats(0, 0, 0, 0);
        }
    }
}
