-- 人工备份、审核后停全部旧实例执行；应用不自动执行DDL。前置：upgrade_20261130_center_patrol_cycle.sql。
-- 目标：同一计划可多次立即执行；定时安排仍只保留一条，首次提前立即执行消费当天/当前定时点。
-- 立即执行记录与定时安排共用 df_center_ordinary_task，通过 execution_kind 和 request_key 区分。
-- request_key 为幂等键：定时安排使用 SCHEDULED:时间戳，立即执行使用上级命令哈希或本级请求ID。
DROP PROCEDURE IF EXISTS migrate_center_patrol_repeat_20261208;
DELIMITER $$
CREATE PROCEDURE migrate_center_patrol_repeat_20261208()
BEGIN
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='df_center_ordinary_task' AND column_name='execution_kind') THEN
  ALTER TABLE df_center_ordinary_task ADD COLUMN execution_kind VARCHAR(16) NOT NULL DEFAULT 'SCHEDULED' AFTER upper_plan_id;
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='df_center_ordinary_task' AND column_name='request_key') THEN
  ALTER TABLE df_center_ordinary_task ADD COLUMN request_key VARCHAR(128) NULL AFTER execution_kind;
 END IF;
 UPDATE df_center_ordinary_task SET execution_kind='SCHEDULED' WHERE execution_kind IS NULL;
 UPDATE df_center_ordinary_task SET request_key=CONCAT('SCHEDULED:',scheduled_time)
  WHERE request_key IS NULL AND upper_plan_id IS NOT NULL AND (execution_kind='SCHEDULED' OR execution_kind IS NULL);
 IF EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='df_center_ordinary_task' AND index_name='uk_center_patrol_occurrence') THEN
  ALTER TABLE df_center_ordinary_task DROP INDEX uk_center_patrol_occurrence;
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='df_center_ordinary_task' AND index_name='uk_center_patrol_request') THEN
  ALTER TABLE df_center_ordinary_task ADD UNIQUE KEY uk_center_patrol_request(upper_plan_id,request_key);
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='df_center_ordinary_task' AND index_name='idx_center_patrol_run') THEN
  ALTER TABLE df_center_ordinary_task ADD KEY idx_center_patrol_run(upper_plan_id,execution_kind,status);
 END IF;
END$$
DELIMITER ;
CALL migrate_center_patrol_repeat_20261208();
DROP PROCEDURE migrate_center_patrol_repeat_20261208;
