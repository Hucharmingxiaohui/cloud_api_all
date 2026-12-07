package com.dji.sample.df.cqDockDf.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

@Data
@TableName("df_cq_dock_task_record")
public class CqDockTaskRecordEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("plan_id")
    private Long planId;

    @TableField("task_source")
    private String taskSource;

    /** 上级下发任务业务ID，用于和EUA任务建立映射关系 */
//  对应的其实是巡视的计划编码plan_no
    @TableField("business_id")
    private String businessId;

    /** EUA下级HTTP出站businessId；不改变本地/上级关联的businessId。 */
    @TableField("eua_business_id")
    private String euaBusinessId;

    /** NULL为旧记录；0尚未调用；1已领取调用（含结果不确定），禁止自动重发。 */
    @TableField("eua_dispatch_started")
    private Integer euaDispatchStarted;

    /** 接收任务时的上级Code快照；历史NULL不可从配置或点位反推。 */
    @TableField("sub_code")
    private String subCode;

    @TableField("task_name")
    private String taskName;

    @TableField(exist = false)
    private String planName;

    @TableField("bay_id")
    private String bayId;

    /** 上级点位任务的精确JSON快照；NULL保留历史/平台间隔过滤语义。 */
    @TableField("point_codes")
    private String pointCodes;

    @TableField("route_id")
    private String routeId;

    /** EUA平台返回的任务ID，后续查询任务状态、结果时使用 */
    @TableField("eua_task_id")
    private String euaTaskId;

    @TableField("response_code")
    private Integer responseCode;

    @TableField("response_msg")
    private String responseMsg;

    @TableField("success")
    private Integer success;

    @TableField("raw_response")
    private String rawResponse;

    /** 是否向上级巡视系统上报状态和图片：1上报 0不上报 */
    @TableField("report_to_patrol")
    private Integer reportToPatrol;

    @TableField("create_time")
    @com.fasterxml.jackson.annotation.JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private Date createTime;

    @TableField("update_time")
    @com.fasterxml.jackson.annotation.JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Shanghai")
    private Date updateTime;

    @TableField(exist = false) private boolean canDelete;
    @TableField(exist = false) private String deleteBlockedReason;
}
