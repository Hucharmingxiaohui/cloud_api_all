-- 人工备份、审核后停全部旧实例执行；应用不自动执行DDL。前置：upgrade_20261130_center_patrol_cycle.sql。
-- 目标：同一计划可多次立即执行；定时安排仍只保留一条，首次提前立即执行消费当天/当前定时点。
-- 立即执行记录与定时安排共用 df_center_ordinary_task，通过 execution_kind 和 request_key 区分。
-- request_key 为幂等键：定时安排使用 SCHEDULED:时间戳，立即执行使用上级命令哈希或本级请求ID。
-- 兼容 Navicat 等按分号拆分的客户端：不使用 DELIMITER 和存储过程，整段复制执行即可，可重复执行。

-- 直接在 Navicat 查询窗口全选执行，不需要 DELIMITER，也不会因为重复执行而中断。
-- 库名不写死，依赖当前连接选中的库。

-- 1. 新增列
SET @sql = (SELECT IF(COUNT(*)=0,
  'ALTER TABLE df_center_ordinary_task ADD COLUMN execution_kind VARCHAR(16) NOT NULL DEFAULT ''SCHEDULED'' AFTER upper_plan_id',
  'SELECT ''execution_kind 已存在''')
  FROM information_schema.columns
 WHERE table_schema=DATABASE() AND table_name='df_center_ordinary_task' AND column_name='execution_kind');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*)=0,
  'ALTER TABLE df_center_ordinary_task ADD COLUMN request_key VARCHAR(128) NULL AFTER execution_kind',
  'SELECT ''request_key 已存在''')
  FROM information_schema.columns
 WHERE table_schema=DATABASE() AND table_name='df_center_ordinary_task' AND column_name='request_key');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. 回填历史数据
UPDATE df_center_ordinary_task SET execution_kind='SCHEDULED' WHERE execution_kind IS NULL;
UPDATE df_center_ordinary_task SET request_key=CONCAT('SCHEDULED:',scheduled_time)
 WHERE request_key IS NULL AND upper_plan_id IS NOT NULL
   AND (execution_kind='SCHEDULED' OR execution_kind IS NULL);

-- 3. 建索引前查重：按唯一索引的真实列 (upper_plan_id, request_key) 分组。
--    同一计划的定时安排和多次立即执行共用一个 scheduled_time，按时间查重会误报，不能用来判断。
--    只要这里有结果就先停下来人工确认，否则第 4 步唯一索引会失败。
SELECT upper_plan_id, request_key, COUNT(*) cnt
  FROM df_center_ordinary_task
 WHERE upper_plan_id IS NOT NULL AND request_key IS NOT NULL
 GROUP BY upper_plan_id, request_key
HAVING cnt > 1;

-- 4. 替换旧唯一索引
-- 注意：复合索引在 information_schema.statistics 中按列返回多行，只能用 EXISTS 判断，不能用 COUNT(*)=1
SET @sql = (SELECT IF(EXISTS(SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='df_center_ordinary_task' AND index_name='uk_center_patrol_occurrence'),
  'ALTER TABLE df_center_ordinary_task DROP INDEX uk_center_patrol_occurrence',
  'SELECT ''uk_center_patrol_occurrence 不存在，跳过'''));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*)=0,
  'ALTER TABLE df_center_ordinary_task ADD UNIQUE KEY uk_center_patrol_request (upper_plan_id, request_key)',
  'SELECT ''uk_center_patrol_request 已存在''')
  FROM information_schema.statistics
 WHERE table_schema=DATABASE() AND table_name='df_center_ordinary_task' AND index_name='uk_center_patrol_request');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*)=0,
  'ALTER TABLE df_center_ordinary_task ADD KEY idx_center_patrol_run (upper_plan_id, execution_kind, status)',
  'SELECT ''idx_center_patrol_run 已存在''')
  FROM information_schema.statistics
 WHERE table_schema=DATABASE() AND table_name='df_center_ordinary_task' AND index_name='idx_center_patrol_run');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 5. 执行结果自检
SHOW COLUMNS FROM df_center_ordinary_task LIKE 'execution_kind';
SHOW COLUMNS FROM df_center_ordinary_task LIKE 'request_key';
SHOW INDEX FROM df_center_ordinary_task
 WHERE Key_name IN ('uk_center_patrol_request','idx_center_patrol_run');
