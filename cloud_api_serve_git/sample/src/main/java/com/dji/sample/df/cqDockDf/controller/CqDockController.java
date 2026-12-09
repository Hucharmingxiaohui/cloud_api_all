package com.dji.sample.df.cqDockDf.controller;

import com.dji.sample.df.cqDockDf.model.dto.CqApiResponse;
import com.dji.sample.df.cqDockDf.model.dto.CqAssignTaskRequest;
import com.dji.sample.df.cqDockDf.model.dto.CqPictureReportTestRequest;
import com.dji.sample.df.cqDockDf.model.dto.CqTaskIdRequest;
import com.dji.sample.df.cqDockDf.service.CqDockApiService;
import com.dji.sample.df.cqDockDf.service.CqDockPictureReportService;
import com.dji.sample.df.cqDockDf.service.CqDockTaskDispatchService;
import com.dji.sample.center.v2022.command.control.CenterTaskCommandItem;
import com.dji.sample.df.centerOrdinary.CenterOrdinaryTaskEntity;
import com.dji.sample.df.centerOrdinary.CenterPatrolService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import java.util.Map;

/**
 * 重庆电力下级无人机平台对接接口（转发调用下级 HTTP）
 */
@Slf4j
@RestController
@RequestMapping("/api/cqDock")
public class CqDockController {

    @Resource
    private CqDockApiService cqDockApiService;

    @Resource
    private CqDockPictureReportService cqDockPictureReportService;

    @Resource
    private CenterPatrolService centerPatrolService;

    @Resource
    private CqDockTaskDispatchService cqDockTaskDispatchService;

    /**
     * 机场任务下发
     */
    @PostMapping("/task/assign")
    public CqApiResponse assignTask(@RequestBody CqAssignTaskRequest request) {
        log.info("[cq-dock] controller assignTask body={}", request);
        return cqDockTaskDispatchService.dispatchDirect(request);
    }

    /**
     * 图片列表获取
     */
    @PostMapping("/picture/list")
    public CqApiResponse pictureList(@RequestBody CqTaskIdRequest request) {
        log.info("[cq-dock] controller pictureList taskId={}", request.getTaskId());
        return cqDockApiService.pictureList(request.getTaskId());
    }

    /**
     * 任务状态查询
     */
    @PostMapping("/task/status")
    public CqApiResponse taskStatus(@RequestBody CqTaskIdRequest request) {
        log.info("[cq-dock] controller taskStatus taskId={}", request.getTaskId());
        return cqDockApiService.taskStatus(request.getTaskId());
    }

    /**
     * 手动测试EUA图片结果上报链路，不改变任务状态轮询等原有流程。
     */
    @PostMapping("/test/picture/report")
    public CqApiResponse testPictureReport(@RequestBody CqPictureReportTestRequest request) {
        log.info("[cq-dock] controller testPictureReport body={}", request);
        CqApiResponse response = new CqApiResponse();
        if (!StringUtils.hasText(request.getTaskCode()) || !StringUtils.hasText(request.getEuaTaskId())) {
            response.setCode(400);
            response.setSuccess(false);
            response.setMsg("taskCode和euaTaskId不能为空");
            return response;
        }
        boolean processed = cqDockPictureReportService.fetchSaveAndReport(
                request.getTaskCode(), request.getTaskName(), request.getEuaTaskId());
        response.setCode(200);
        response.setSuccess(true);
        com.alibaba.fastjson.JSONObject data = new com.alibaba.fastjson.JSONObject();
        data.put("processed", processed);
        data.put("pending", !processed);
        response.setData(data);
        response.setMsg(processed
                ? "EUA图片本次处理已触发，不代表异步分析及上报全部完成"
                : "EUA图片本次未处理完成，请检查传输状态或响应数据后重试");
        return response;
    }

    /**
     * 本地联调：模拟上级点位任务，pointCodes为逗号分隔的point_code，subCode为必填上级站点Code。
     */
    @PostMapping("/test/schedule-task")
    public CqApiResponse scheduleTask(@RequestBody Map<String, Object> params) {
        log.info("[cq-dock] controller scheduleTask body={}", params);
        CqApiResponse response = new CqApiResponse();
        String pointCodes = params.get("pointCodes") == null ? null : String.valueOf(params.get("pointCodes"));
        String subCode = params.get("subCode") == null ? null : String.valueOf(params.get("subCode"));
        String taskCode = params.get("taskCode") == null ? null : String.valueOf(params.get("taskCode"));
        String taskName = params.get("taskName") == null ? "本地联调EUA任务" : String.valueOf(params.get("taskName"));
        int delaySeconds = params.get("delaySeconds") == null ? 5 : Integer.parseInt(String.valueOf(params.get("delaySeconds")));
        delaySeconds = Math.max(5, delaySeconds);
        if (!StringUtils.hasText(pointCodes) || !StringUtils.hasText(taskCode) || !StringUtils.hasText(subCode)) {
            response.setCode(400);
            response.setSuccess(false);
            response.setMsg("pointCodes、subCode和taskCode不能为空");
            return response;
        }
        String centerCode = params.get("centerCode") == null ? "LOCAL" : String.valueOf(params.get("centerCode"));
        String fixedStartTime = java.time.LocalDateTime.now().plusSeconds(delaySeconds)
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        try {
            pointCodes = cqDockTaskDispatchService.validatePointDispatch(pointCodes, subCode);
            CenterTaskCommandItem command = new CenterTaskCommandItem();
            command.setType("101");
            command.setTask_code(taskCode);
            command.setTask_name(taskName);
            command.setDevice_level(3);
            command.setDevice_list(pointCodes);
            command.setFixed_start_time(fixedStartTime);
            command.setIsenable("0");
            CenterOrdinaryTaskEntity record = centerPatrolService.accept(command, subCode.trim(), centerCode);
            response.setCode(200);
            response.setSuccess(true);
            response.setMsg("已按上级下发路径持久化，计划ID=" + (record == null ? null : record.getUpperPlanId())
                    + "，执行ID=" + (record == null ? null : record.getId())
                    + "，可在EUA计划列表重复立即下发");
            return response;
        } catch (IllegalArgumentException | IllegalStateException e) {
            response.setCode(400);
            response.setSuccess(false);
            response.setMsg(e.getMessage());
            return response;
        }
    }
}
