-- 先执行本升级，再部署包含 eua_business_id 读写逻辑的新包；可重复执行。
-- 历史记录保持 NULL，不补号、不改号、不自动重发；仅在实际新执行调用下级前生成并持久化。
SET @cq_eua_business_id_ddl = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE df_cq_dock_task_record ADD COLUMN eua_business_id VARCHAR(64) NULL COMMENT ''EUA下级HTTP出站businessId；本地business_id保持原上级关联号'' AFTER business_id',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'df_cq_dock_task_record'
      AND COLUMN_NAME = 'eua_business_id'
);
PREPARE cq_eua_business_id_stmt FROM @cq_eua_business_id_ddl;
EXECUTE cq_eua_business_id_stmt;
DEALLOCATE PREPARE cq_eua_business_id_stmt;

-- 领取状态也必须先上线；NULL明确隔离历史记录，不补发。
SET @cq_eua_dispatch_ddl = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE df_cq_dock_task_record ADD COLUMN eua_dispatch_started TINYINT NULL COMMENT ''NULL历史；0未调用；1已领取含UNKNOWN，禁止重发'' AFTER eua_business_id',
        'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'df_cq_dock_task_record'
      AND COLUMN_NAME = 'eua_dispatch_started'
);
PREPARE cq_eua_dispatch_stmt FROM @cq_eua_dispatch_ddl;
EXECUTE cq_eua_dispatch_stmt;
DEALLOCATE PREPARE cq_eua_dispatch_stmt;
