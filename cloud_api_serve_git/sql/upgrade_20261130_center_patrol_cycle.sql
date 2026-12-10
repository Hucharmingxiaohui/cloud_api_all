-- 人工备份、审核后停全部旧实例执行；应用不自动执行。前置20261124及其前置迁移。
-- MySQL 5.7/8.0；可重跑。DDL隐式提交，先新增计划级唯一键，再移除旧跨中心限制。
-- 上级立即消息以SendCode/ReceiveCode/Type/Code/Command/Time哈希幂等：
-- 重发必须保留原Time；同秒同身份两条真实命令不可区分，按一条处理。
-- 缺Time或SendCode的周期立即请求拒绝，不以永久锁模拟幂等。
-- DISPATCHING/UNKNOWN阻断同计划后续领取，人工核验真实飞行后才可处理状态，禁止直接重置重飞。
-- 兼容 Navicat 等按分号拆分的客户端：不使用 DELIMITER 和存储过程，整段复制执行即可，可重复执行。
-- 库名不写死，依赖当前连接选中的库。

-- 1. df_center_patrol_plan 新增周期字段
SET @sql = (SELECT IF(COUNT(*)=0,
  'ALTER TABLE df_center_patrol_plan ADD COLUMN schedule_mode VARCHAR(16) NULL',
  'SELECT ''schedule_mode 已存在''')
  FROM information_schema.columns
 WHERE table_schema=DATABASE() AND table_name='df_center_patrol_plan' AND column_name='schedule_mode');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*)=0,
  'ALTER TABLE df_center_patrol_plan ADD COLUMN rule_summary VARCHAR(1024) NULL',
  'SELECT ''rule_summary 已存在''')
  FROM information_schema.columns
 WHERE table_schema=DATABASE() AND table_name='df_center_patrol_plan' AND column_name='rule_summary');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*)=0,
  'ALTER TABLE df_center_patrol_plan ADD COLUMN frozen_json LONGTEXT NULL',
  'SELECT ''frozen_json 已存在''')
  FROM information_schema.columns
 WHERE table_schema=DATABASE() AND table_name='df_center_patrol_plan' AND column_name='frozen_json');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*)=0,
  'ALTER TABLE df_center_patrol_plan ADD COLUMN next_time BIGINT NULL',
  'SELECT ''next_time 已存在''')
  FROM information_schema.columns
 WHERE table_schema=DATABASE() AND table_name='df_center_patrol_plan' AND column_name='next_time');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. 任务表现有索引调整
-- 复合索引在 information_schema.statistics 中按列返回多行，只能用 EXISTS 判断
SET @sql = (SELECT IF(EXISTS(SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='df_center_ordinary_task' AND index_name='uk_center_patrol_occurrence'),
  'SELECT ''uk_center_patrol_occurrence 已存在''',
  'ALTER TABLE df_center_ordinary_task ADD UNIQUE KEY uk_center_patrol_occurrence (upper_plan_id, scheduled_time)'));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(EXISTS(SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='df_center_ordinary_task' AND index_name='uk_center_ordinary_identity'),
  'ALTER TABLE df_center_ordinary_task DROP INDEX uk_center_ordinary_identity',
  'SELECT ''uk_center_ordinary_identity 不存在，跳过'''));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3. 上级立即命令幂等表
CREATE TABLE IF NOT EXISTS df_center_patrol_command (
 plan_id BIGINT NOT NULL,
 command_key CHAR(64) COLLATE ascii_bin NOT NULL,
 execution_id BIGINT NOT NULL,
 PRIMARY KEY(plan_id,command_key),
 KEY idx_patrol_command_execution(execution_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 4. 仅补列表摘要，不改执行状态，不迁移旧Redis，不补飞；快照在新周期101验收后冻结。
UPDATE df_center_patrol_plan p JOIN df_center_ordinary_task t ON t.id=p.execution_id
 SET p.schedule_mode='FIXED', p.next_time=IF(p.isenable=0 AND t.status='SCHEDULED',t.scheduled_time,NULL)
 WHERE p.schedule_mode IS NULL;

-- 5. 执行结果自检
SHOW COLUMNS FROM df_center_patrol_plan LIKE '%_mode';
SHOW COLUMNS FROM df_center_patrol_plan LIKE 'rule_summary';
SHOW COLUMNS FROM df_center_patrol_plan LIKE 'frozen_json';
SHOW COLUMNS FROM df_center_patrol_plan LIKE 'next_time';
SHOW TABLES LIKE 'df_center_patrol_command';
