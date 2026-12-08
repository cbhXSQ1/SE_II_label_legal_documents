-- 任务流程配置：记录创建时选择的流程模板与仲裁要求，NULL 视为完整流程。
ALTER TABLE annotation_task
    ADD COLUMN workflow LONGTEXT NULL;
