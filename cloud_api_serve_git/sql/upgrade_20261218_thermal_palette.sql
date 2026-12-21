-- 记录红外相机最近一次设置的调色盘样式，供无人机未开机时展示当前状态。
CREATE TABLE IF NOT EXISTS manage_thermal_palette (
  id varchar(64) NOT NULL COMMENT '主键',
  workspace_id varchar(64) NOT NULL COMMENT '工作空间 id',
  device_sn varchar(64) NOT NULL COMMENT '飞行器 sn',
  payload_index varchar(64) NOT NULL COMMENT '红外负载 payload_index',
  palette_style int NOT NULL COMMENT '调色盘样式：0 黑白，6 铁红',
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_thermal_palette (workspace_id, device_sn, payload_index)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
