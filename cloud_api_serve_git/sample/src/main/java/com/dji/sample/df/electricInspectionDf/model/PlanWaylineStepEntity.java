package com.dji.sample.df.electricInspectionDf.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 多航线计划中的一条航线。每条航线执行时生成独立的 wayline_job，
 * 本表只记录执行顺序与和作业的对应关系。
 */
@Data
@TableName("df_plan_wayline_step")
public class PlanWaylineStepEntity implements Serializable {

    /** 计划已创建但尚未点执行，调度器不得下发。 */
    public static final String WAITING = "WAITING";
    /** 已授权执行、等待下发（首条点立即执行时置位，后续由上一条结束时置位）。 */
    public static final String PENDING = "PENDING";
    public static final String IN_PROGRESS = "IN_PROGRESS";
    public static final String SUCCESS = "SUCCESS";
    public static final String FAILED = "FAILED";
    public static final String SKIPPED = "SKIPPED";
    /** 用户在多航线执行中途终止，后续航线暂停执行；恢复后回到 PENDING 继续调度。 */
    public static final String HOLD = "HOLD";

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("plan_id")
    private String planId;

    @TableField("seq")
    private Integer seq;

    @TableField("file_id")
    private String fileId;

    /** 本次执行批次ID；同一计划每次执行重新生成，用于把一次执行的多条航线归到一起。 */
    @TableField("run_id")
    private String runId;

    @TableField("job_id")
    private String jobId;

    @TableField("status")
    private String status;

    @TableField("message")
    private String message;

    @TableField("begin_time")
    private Long beginTime;

    @TableField("end_time")
    private Long endTime;

    @TableField("create_time")
    private Long createTime;

    @TableField("update_time")
    private Long updateTime;
}
