-- 人工备份、审核后停全部旧实例执行；应用不自动执行。前置20261124及其前置迁移。
-- MySQL 5.7/8.0；可重跑。DDL隐式提交，先新增计划级唯一键，再移除旧跨中心限制。
-- 上级立即消息以SendCode/ReceiveCode/Type/Code/Command/Time哈希幂等：
-- 重发必须保留原Time；同秒同身份两条真实命令不可区分，按一条处理。
-- 缺Time或SendCode的周期立即请求拒绝，不以永久锁模拟幂等。
-- DISPATCHING/UNKNOWN阻断同计划后续领取，人工核验真实飞行后才可处理状态，禁止直接重置重飞。
DROP PROCEDURE IF EXISTS migrate_center_patrol_cycle_20261130;
DELIMITER $$
CREATE PROCEDURE migrate_center_patrol_cycle_20261130()
BEGIN
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='df_center_patrol_plan' AND column_name='schedule_mode') THEN
  ALTER TABLE df_center_patrol_plan ADD COLUMN schedule_mode VARCHAR(16) NULL;
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='df_center_patrol_plan' AND column_name='rule_summary') THEN
  ALTER TABLE df_center_patrol_plan ADD COLUMN rule_summary VARCHAR(1024) NULL;
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='df_center_patrol_plan' AND column_name='frozen_json') THEN
  ALTER TABLE df_center_patrol_plan ADD COLUMN frozen_json LONGTEXT NULL;
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='df_center_patrol_plan' AND column_name='next_time') THEN
  ALTER TABLE df_center_patrol_plan ADD COLUMN next_time BIGINT NULL;
 END IF;
 IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='df_center_ordinary_task' AND index_name='uk_center_patrol_occurrence') THEN
  ALTER TABLE df_center_ordinary_task ADD UNIQUE KEY uk_center_patrol_occurrence(upper_plan_id,scheduled_time);
 END IF;
 IF EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='df_center_ordinary_task' AND index_name='uk_center_ordinary_identity') THEN
  ALTER TABLE df_center_ordinary_task DROP INDEX uk_center_ordinary_identity;
 END IF;
END$$
DELIMITER ;
CALL migrate_center_patrol_cycle_20261130();
DROP PROCEDURE migrate_center_patrol_cycle_20261130;
CREATE TABLE IF NOT EXISTS df_center_patrol_command (
 plan_id BIGINT NOT NULL,
 command_key CHAR(64) COLLATE ascii_bin NOT NULL,
 execution_id BIGINT NOT NULL,
 PRIMARY KEY(plan_id,command_key),
 KEY idx_patrol_command_execution(execution_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
-- 仅补列表摘要，不改执行状态，不迁移旧Redis，不补飞；快照在新周期101验收后冻结。
UPDATE df_center_patrol_plan p JOIN df_center_ordinary_task t ON t.id=p.execution_id
 SET p.schedule_mode='FIXED', p.next_time=IF(p.isenable=0 AND t.status='SCHEDULED',t.scheduled_time,NULL)
 WHERE p.schedule_mode IS NULL;
