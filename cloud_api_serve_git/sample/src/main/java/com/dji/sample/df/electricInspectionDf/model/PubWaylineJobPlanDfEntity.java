package com.dji.sample.df.electricInspectionDf.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.alibaba.fastjson.JSON;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import org.hibernate.validator.constraints.Range;
import javax.persistence.Transient;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

@Data
@TableName("pub_wayline_job_plan_df")
public class PubWaylineJobPlanDfEntity  implements Serializable {
    @TableField(exist = false)
    @JsonIgnore
    private Long centerOrdinaryTaskId;
    @TableId(type = IdType.AUTO) // MyBatis-Plus注解，指定主键字段及其生成策略
    private Integer id; // 主键id

    @TableField("plan_id") // MyBatis-Plus注解，指定数据库字段名
    private String planId; // 计划ID

    @TableField("sub_code") // MyBatis-Plus注解，指定数据库字段名
    private String subCode; // 变电站编码

    @TableField("major") // MyBatis-Plus注解，指定数据库字段名
    private String major; // 专业

    @TableField("plan_source") // MyBatis-Plus注解，指定数据库字段名
    private String planSource; // 计划来源

    @TableField("name") // MyBatis-Plus注解，指定数据库字段名
    private String name; // 任务名称

    @TableField("file_id") // MyBatis-Plus注解，指定数据库字段名
    private String fileId; // 文件ID

    @TableField("dock_sn") // MyBatis-Plus注解，指定数据库字段名
    private String dockSn; // 机场序列号

    @TableField("workspace_id") // MyBatis-Plus注解，指定数据库字段名
    private String workspaceId; // 工作空间ID

    @TableField("task_type") // MyBatis-Plus注解，指定数据库字段名
    private Integer taskType; // 任务类型{"0":"立即任务","1":"定时任务","2":"条件任务"}

    @TableField("wayline_type") // MyBatis-Plus注解，指定数据库字段名
    private Integer waylineType; // 航线类型 WAYPOINT(0, "waypoint"),MAPPING_2D(1, "mapping2d"),MAPPING_3D(2, "mapping3d"),MAPPING_STRIP(3, "mappingStrip");

    @TableField("username") // MyBatis-Plus注解，指定数据库字段名
    private String username; // 创建者用户名

    @TableField("begin_time") // MyBatis-Plus注解，指定数据库字段名
    private Long beginTime; // 计划开始时间

    @TableField("end_time") // MyBatis-Plus注解，指定数据库字段名
    private Long endTime; // 计划结束时间

    @TableField("execute_time")//开始飞行时间点
    private Long executeTime;

    @TableField("completed_time")//结束飞行时间点
    private Long completedTime;

    @TableField("rth_altitude") // MyBatis-Plus注解，指定数据库字段名
    private Integer rthAltitude; // 返航高度

    @TableField("out_of_control") // MyBatis-Plus注解，指定数据库字段名
    private Integer outOfControl; // 越控行为

    @TableField("create_time") // MyBatis-Plus注解，指定数据库字段名
    private Long createTime; // 创建时间

    @TableField("update_time") // MyBatis-Plus注解，指定数据库字段名
    private Long updateTime; // 更新时间

    @TableField("parent_id") // MyBatis-Plus注解，指定数据库字段名
    private String parentId; // 父ID

    @TableField("enable_status") // MyBatis-Plus注解，指定数据库字段名
    private Integer enableStatus; // 启用状态

    @TableField("plan_priority") // MyBatis-Plus注解，指定数据库字段名
    private Integer planPriority; // 计划优先级

    @TableField("task_days") // MyBatis-Plus注解，指定数据库字段名
    private String taskDays;

    @TableField("task_periods") // MyBatis-Plus注解，指定数据库字段名
    private String taskPeriods;

    @Range(min = 50, max = 90)
    @TableField("min_battery_capacity")
    private Integer minBatteryCapacity;

    @TableField("min_storage_capacity")
    private Integer minStorageCapacity;

    @TableField("wayline_point_pos") // 航点预置位号
    private String waylinePointPos;

    @TableField("fan_name")
    private String fanName;//风机名称

    @TableField("fan_id")
    private String fanId;//风机id

    @TableField("poi_id")
    private String poiId;//兴趣点id

    @TableField("solar_panel_id")
    @JsonAlias("solar_panel_id")
    private String solarPanelId;//光伏板区域id


    @TableField("orthophoto_id")
    @JsonAlias("orthophoto_id")
    private String orthophotoId;//正射图id
    @TableField("plan_type")
    private Integer planType;// 计划类型：0航点航线计划1风机计划2兴趣点环绕计划3普通航线计划4光伏计划

    @TableField("poi_orbit_num")
    private Integer poiOrbitNum;//兴趣点环绕数

    @TableField("strategy_type")
    private Integer strategyType;//策略类型：0普通1多机连续执行

    @Transient
    @TableField(exist = false)
    private String deviceList;

    @Transient
    @TableField(exist = false)
    private Integer deviceLevel;

    @Transient
    @TableField(exist = false)
    private List<String> fanIdList;

    @TableField("image_format")
    private String imageFormat;//照片类型

    @TableField("horizontal_lines")
    private Integer horizontalLines;//横向航线数

    @TableField("flight_altitude")
    private Double flightAltitude;//航线高度（米）

    @TableField("panel_heading")
    private Double panelHeading;//光伏板朝向

    @TableField("margin")
    private Double margin;//区域边距

    @TableField("points_per_line")
    private Integer pointsPerLine;//航线内点数

    @Transient
    @TableField(exist = false)
    private Double tiltAngle;//光伏板倾角，如果输入就按输入，如果不输入就查询数据库

    @Transient
    @TableField(exist = false)
    private String type;//自动生成航线还是自定义航线

    @Transient
    @TableField(exist = false)
    private Integer index;//0代表仅生成航线不保存计划 1代表生成航线

    @Transient
    @TableField(exist = false)
    @JsonAlias("inspectSupport")
    private Boolean inspectSupport;//可选支架巡检，不持久化

    @Transient
    @TableField(exist = false)
    @JsonAlias("inspectComponents")
    private Boolean inspectComponents;//可选组件巡检，不持久化

    @Transient
    @TableField(exist = false)
    @JsonAlias("supportRelAlt")
    private Double supportRelAlt;//支架航线相对板面高度，米

    @Transient
    @TableField(exist = false)
    @JsonAlias("supportPitch")
    private Double supportPitch;//支架云台俯仰角，度

    @Transient
    @TableField(exist = false)
    @JsonAlias("supportMargin")
    private Double supportMargin;//支架航线后向余量，米

    @Transient
    @TableField(exist = false)
    @JsonAlias({"accessory_device_ids", "accessoryDeviceIds"})
    private List<String> accessoryDeviceIds;//选中的附属设备ID（不持久化，合成同一条任务航线）

    @Transient
    @TableField(exist = false)
    @JsonAlias({"file_ids", "fileIds"})
    private List<String> fileIds;//多航线计划选中的航线列表，按顺序执行（不持久化，写入 df_plan_wayline_step）

    @Transient
    @TableField(exist = false)
    @JsonProperty("frog_jump_mode")
    private Boolean frogJumpMode;//是否蛙跳模式，不持久化

    @Transient
    @TableField(exist = false)
    @JsonProperty("landing_dock_sn")
    private String landingDockSn;//蛙跳降落机场，不持久化

    @Transient
    @TableField(exist = false)
    @JsonProperty("frog_jump_drone_sn")
    private String frogJumpDroneSn;//蛙跳无人机，不持久化

    @TableField(exist = false)
    private String areaConfigJson;//每个区域独立参数JSON（不持久化）

    @JsonIgnore
    public String getAreaConfigJson() {
        return areaConfigJson;
    }

    public void setAreaConfigJson(String areaConfigJson) {
        this.areaConfigJson = areaConfigJson;
    }

    public List<AreaConfig> getAreaConfigs() {
        if (this.areaConfigJson == null || this.areaConfigJson.isEmpty()) {
            return new ArrayList<>();
        }
        return JSON.parseArray(this.areaConfigJson, AreaConfig.class);
    }

    public void setAreaConfigs(List<AreaConfig> configs) {
        this.areaConfigJson = configs != null ? JSON.toJSONString(configs) : null;
    }

    @Data
    public static class AreaConfig {
        private String solarPanelId;
        private Double panelHeight;
        private Double flightAltitude;
        private Double panelHeading;
        private Double panelTilt;
        private Double margin;
        private Integer horizontalLines;
        private Integer pointsPerLine;
    }
}
