CREATE TABLE IF NOT EXISTS df_cq_eua_device_binding (
  id BIGINT NOT NULL AUTO_INCREMENT,
  device_type VARCHAR(16) NOT NULL COMMENT 'drone/dock',
  device_sn VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT 'EUA监控数据中的真实SN',
  station_code VARCHAR(128) NOT NULL COMMENT '绑定的变电站编码',
  PRIMARY KEY (id),
  UNIQUE KEY uk_eua_device_binding_type_sn (device_type, device_sn)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
