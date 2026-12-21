package com.dji.sample.wayline.model.dto;

import com.dji.sdk.cloudapi.wayline.OutOfControlActionEnum;
import com.dji.sdk.cloudapi.wayline.TaskTypeEnum;
import com.dji.sdk.cloudapi.wayline.WaylineTypeEnum;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * @author sean
 * @version 1.1
 * @date 2022/6/1
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class WaylineJobDTO {

    private String jobId;

    private String jobName;

    @JsonProperty("plan_type")
    private Integer planType;

    private String fileId;

    private String fileName;

    private String dockSn;

    private String dockName;

    private String workspaceId;

    private WaylineTypeEnum waylineType;

    private TaskTypeEnum taskType;

    private LocalDateTime executeTime;

    private LocalDateTime beginTime;

    private LocalDateTime endTime;

    private LocalDateTime completedTime;

    private Integer status;

    private Integer progress;

    private String username;

    private Integer code;

    private Integer rthAltitude;

    private OutOfControlActionEnum outOfControlAction;

    private Integer mediaCount;

    @JsonProperty("frog_jump_mode")
    private Boolean frogJumpMode;

    private Integer uploadedCount;

    private Integer savedCount;

    private Boolean uploading;

    private WaylineTaskConditionDTO conditions;

    private String parentId;

    /** 多航线计划内的执行序号，从 1 开始；单航线任务为 null */
    @JsonProperty("plan_step_seq")
    private Integer planStepSeq;

    /** 多航线计划内的航线总数；单航线任务为 null */
    @JsonProperty("plan_step_total")
    private Integer planStepTotal;

    /** 本次执行批次ID，用于查看“本次执行”的完整报告；单航线任务为 null */
    @JsonProperty("plan_run_id")
    private String planRunId;

    /** 计划ID，多航线终止/恢复用 */
    @JsonProperty("plan_id")
    private String planId;

    /** 多航线是否处于用户终止后的挂起状态，true 时按钮显示“恢复任务” */
    @JsonProperty("plan_held")
    private Boolean planHeld;
}
