-- 人工备份、审核后执行；应用不自动执行 DDL。
-- 目标：一个计划可以包含多条航线，按 seq 顺序依次执行。
-- 每条航线仍对应一个独立的 wayline_job，图片、进度、续飞逻辑保持不变；
-- 本表只记录"计划 -> 航线 -> 作业"的次序关系，供计划级调度和报告聚合使用。
-- 兼容 Navicat：不使用 DELIMITER 和存储过程，可重复执行。

CREATE TABLE IF NOT EXISTS df_plan_wayline_step (
  id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  plan_id     VARCHAR(64)  NOT NULL COMMENT '计划ID，对应 pub_wayline_job_plan_df.plan_id',
  seq         INT          NOT NULL COMMENT '执行顺序，从1开始',
  file_id     VARCHAR(64)  NOT NULL COMMENT '航线文件ID',
  run_id      VARCHAR(64)  NULL COMMENT '本次执行批次ID，同一计划每次执行重新生成；重启前为空',
  job_id      VARCHAR(64)  NULL COMMENT '本次执行生成的作业ID，下发前为空',
  status      VARCHAR(16)  NOT NULL DEFAULT 'WAITING' COMMENT 'WAITING(未点执行)/PENDING(已授权待下发)/IN_PROGRESS/SUCCESS/FAILED/SKIPPED',
  message     VARCHAR(512) NULL COMMENT '失败或跳过原因',
  begin_time  BIGINT       NULL COMMENT '本步开始时间',
  end_time    BIGINT       NULL COMMENT '本步结束时间',
  create_time BIGINT       NOT NULL COMMENT '创建时间',
  update_time BIGINT       NOT NULL COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_step_plan_seq (plan_id, seq),
  KEY idx_step_job (job_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='多航线计划的航线执行步骤';

-- 已建过旧版表时补 run_id 列；执行前先确认列不存在，避免重复执行报错
SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'df_plan_wayline_step' AND COLUMN_NAME = 'run_id');
SET @ddl = IF(@col_exists = 0,
  'ALTER TABLE df_plan_wayline_step ADD COLUMN run_id VARCHAR(64) NULL COMMENT ''本次执行批次ID，同一计划每次执行重新生成'' AFTER file_id',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SHOW CREATE TABLE df_plan_wayline_step;
