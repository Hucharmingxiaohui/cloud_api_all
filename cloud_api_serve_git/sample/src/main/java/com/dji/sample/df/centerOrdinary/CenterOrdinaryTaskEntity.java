package com.dji.sample.df.centerOrdinary;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

@Data
@TableName("df_center_ordinary_task")
public class CenterOrdinaryTaskEntity {
    public static final String KIND_SCHEDULED = "SCHEDULED";
    public static final String KIND_IMMEDIATE = "IMMEDIATE";

    private Long upperPlanId;
    /** SCHEDULED=定时安排，IMMEDIATE=手动立即执行；旧数据按SCHEDULED兼容。 */
    private String executionKind;
    /** 立即执行幂等键；定时安排为SCHEDULED:时间戳。 */
    private String requestKey;
    private Integer planType;
    private String workspaceId;
    @TableId(type = IdType.AUTO)
    private Long id;
    private String subCode;
    private String taskCode;
    private String taskName;
    private Long scheduledTime;
    private String fixedStartTime;
    private String status;
    private String routeId;
    private String planId;
    private String planConfig;
    private String jobId;
    private Long euaRecordId;
    private String euaTaskId;

    public String executionId() {
        return Integer.valueOf(5).equals(planType) ? euaTaskId : jobId;
    }
    private String pointCodes;
    private String pointSnapshot;
    private String resultSnapshot;
    private String message;
    private Long claimedTime;
    private String statusReportKey;
    private Long statusReportTime;
}
