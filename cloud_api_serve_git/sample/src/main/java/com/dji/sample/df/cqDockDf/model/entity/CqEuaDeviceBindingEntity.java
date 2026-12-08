package com.dji.sample.df.cqDockDf.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("df_cq_eua_device_binding")
public class CqEuaDeviceBindingEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String deviceType;
    private String deviceSn;
    private String stationCode;
}
