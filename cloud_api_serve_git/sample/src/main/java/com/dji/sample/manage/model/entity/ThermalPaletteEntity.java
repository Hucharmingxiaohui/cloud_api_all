package com.dji.sample.manage.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 红外相机调色盘设置记录，无人机未开机时用于展示当前铁红开关状态。
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@TableName(value = "manage_thermal_palette")
public class ThermalPaletteEntity implements Serializable {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField(value = "workspace_id")
    private String workspaceId;

    @TableField(value = "device_sn")
    private String deviceSn;

    @TableField(value = "payload_index")
    private String payloadIndex;

    @TableField(value = "palette_style")
    private Integer paletteStyle;
}
