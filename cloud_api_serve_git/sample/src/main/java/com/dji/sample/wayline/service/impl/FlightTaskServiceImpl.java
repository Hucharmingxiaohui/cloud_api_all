package com.dji.sample.wayline.service.impl;

import com.df.framework.redis.RedisUtils;
import com.df.framework.utils.HttpUtils;
import com.df.server.mapper.uni.UniPointMapper;
import com.df.server.service.his.impl.HisUniTaskItemPointsServiceImpl;
import com.dji.sample.common.error.CommonErrorEnum;
import com.dji.sample.common.model.CustomClaim;
import com.dji.sample.component.mqtt.model.EventsReceiver;
import com.dji.sample.component.redis.RedisConst;
import com.dji.sample.component.redis.RedisOpsUtils;
import com.dji.sample.component.websocket.service.IWebSocketMessageService;
import com.dji.sample.df.electricInspectionDf.model.PubWaylineJobPlanDfEntity;
import com.dji.sample.df.frogJumpDf.model.dto.FrogJumpExecuteParam;
import com.dji.sample.df.frogJumpDf.service.FrogJumpExecuteService;
import com.dji.sample.df.uavCommonHandleDf.handler.JobControlHandler;
import com.dji.sample.manage.model.dto.DeviceDTO;
import com.dji.sample.manage.service.IDeviceRedisService;
import com.dji.sample.manage.service.IDroneBatteryGuardService;
import com.dji.sample.media.model.MediaFileCountDTO;
import com.dji.sample.media.service.IMediaRedisService;
import com.dji.sample.wayline.model.dto.ConditionalWaylineJobKey;
import com.dji.sample.wayline.model.dto.WaylineBreakPointDTO;
import com.dji.sample.wayline.model.dto.WaylineJobDTO;
import com.dji.sample.wayline.model.dto.WaylineTaskConditionDTO;
import com.dji.sample.wayline.model.enums.WaylineErrorCodeEnum;
import com.dji.sample.wayline.model.enums.WaylineJobStatusEnum;
import com.dji.sample.wayline.model.param.CreateJobParam;
import com.dji.sample.wayline.model.param.UpdateJobParam;
import com.dji.sample.wayline.service.IFlightTaskService;
import com.dji.sample.wayline.service.IWaylineFileService;
import com.dji.sample.wayline.service.IWaylineJobService;
import com.dji.sample.wayline.service.IWaylineRedisService;
import com.dji.sdk.cloudapi.device.ExitWaylineWhenRcLostEnum;
import com.dji.sdk.cloudapi.media.UploadFlighttaskMediaPrioritize;
import com.dji.sdk.cloudapi.media.api.AbstractMediaService;
import com.dji.sdk.cloudapi.wayline.*;
import com.dji.sdk.cloudapi.wayline.api.AbstractWaylineService;
import com.dji.sdk.common.HttpResultResponse;
import com.dji.sdk.common.SDKManager;
import com.dji.sdk.mqtt.MqttReply;
import com.dji.sdk.mqtt.events.TopicEventsRequest;
import com.dji.sdk.mqtt.events.TopicEventsResponse;
import com.dji.sdk.mqtt.requests.TopicRequestsRequest;
import com.dji.sdk.mqtt.requests.TopicRequestsResponse;
import com.dji.sdk.mqtt.services.ServicesReplyData;
import com.dji.sdk.mqtt.services.TopicServicesResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.messaging.MessageHeaders;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.annotation.Resource;
import java.net.URL;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * @author sean
 * @version 1.1
 * @date 2022/6/9
 */
@Service
@Slf4j
public class FlightTaskServiceImpl extends AbstractWaylineService implements IFlightTaskService {
    @org.springframework.beans.factory.annotation.Autowired
    private com.dji.sample.df.centerOrdinary.dao.CenterOrdinaryTaskMapper centerOrdinaryTasks;
    @Autowired
    private com.dji.sample.df.constructionDf.ConstructionPlanGuard constructionPlanGuard;

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private IWebSocketMessageService websocketMessageService;

    @Autowired
    private IWaylineJobService waylineJobService;

    @Autowired
    private IDeviceRedisService deviceRedisService;

    @Autowired
    private IDroneBatteryGuardService droneBatteryGuardService;

    @Autowired
    private MissionThermalPaletteService missionThermalPaletteService;

    @Autowired
    private IWaylineRedisService waylineRedisService;

    @Autowired
    private IMediaRedisService mediaRedisService;

    @Autowired
    private IWaylineFileService waylineFileService;

    @Autowired
    private FrogJumpExecuteService frogJumpExecuteService;

    @Autowired
    private SDKWaylineService abstractWaylineService;

    @Autowired
    @Qualifier("mediaServiceImpl")
    private AbstractMediaService abstractMediaService;

    @Autowired
    UniPointMapper uniPointMapper;

    @Autowired
    HisUniTaskItemPointsServiceImpl hisUniTaskItemPointsService;

    @Resource
    private RedisUtils redisUtils;

    @Autowired
    private HttpUtils httpUtils;
    @Value("${ue.switch}")
    private String ueSwitch;
    @Value("${ue.stateUrl}")
    private String ueStateUrl;


    @Scheduled(initialDelay = 10, fixedRate = 5, timeUnit = TimeUnit.SECONDS)
    public void checkScheduledJob() {
        Object jobIdValue = RedisOpsUtils.zGetMin(RedisConst.WAYLINE_JOB_TIMED_EXECUTE);
        if (Objects.isNull(jobIdValue)) {
            return;
        }
        log.info("Check the timed tasks of the wayline. {}", jobIdValue);
        // format: {workspace_id}:{dock_sn}:{job_id}
        String[] jobArr = String.valueOf(jobIdValue).split(RedisConst.DELIMITER);
        double time = RedisOpsUtils.zScore(RedisConst.WAYLINE_JOB_TIMED_EXECUTE, jobIdValue);
        long now = System.currentTimeMillis();
        int offset = 30_000;

        // Expired tasks are deleted directly.
        if (time < now - offset) {
            RedisOpsUtils.zRemove(RedisConst.WAYLINE_JOB_TIMED_EXECUTE, jobIdValue);
            waylineJobService.updateJob(WaylineJobDTO.builder()
                    .jobId(jobArr[2])
                    .status(WaylineJobStatusEnum.FAILED.getVal())
                    .executeTime(LocalDateTime.now())
                    .completedTime(LocalDateTime.now())
                    .code(HttpStatus.SC_REQUEST_TIMEOUT).build());
            return;
        }

        if (now <= time && time <= now + offset) {
            try {
                this.executeFlightTask(jobArr[0], jobArr[2]);
            } catch (Exception e) {
                log.info("The scheduled task delivery failed.");
                waylineJobService.updateJob(WaylineJobDTO.builder()
                        .jobId(jobArr[2])
                        .status(WaylineJobStatusEnum.FAILED.getVal())
                        .executeTime(LocalDateTime.now())
                        .completedTime(LocalDateTime.now())
                        .code(HttpStatus.SC_INTERNAL_SERVER_ERROR).build());
            } finally {
                RedisOpsUtils.zRemove(RedisConst.WAYLINE_JOB_TIMED_EXECUTE, jobIdValue);
            }
        }
    }

    @Scheduled(initialDelay = 10, fixedRate = 5, timeUnit = TimeUnit.SECONDS)
    public void prepareConditionJob() {
        Optional<ConditionalWaylineJobKey> jobKeyOpt = waylineRedisService.getNearestConditionalWaylineJob();
        if (jobKeyOpt.isEmpty()) {
            return;
        }
        ConditionalWaylineJobKey jobKey = jobKeyOpt.get();
        log.info("Check the conditional tasks of the wayline. {}", jobKey.toString());
        // format: {workspace_id}:{dock_sn}:{job_id}
        double time = waylineRedisService.getConditionalWaylineJobTime(jobKey);
        long now = System.currentTimeMillis();
        // prepare the task one day in advance.
        int offset = 86_400_000;

        if (now + offset < time) {
            return;
        }

        WaylineJobDTO job = WaylineJobDTO.builder()
                .jobId(jobKey.getJobId())
                .status(WaylineJobStatusEnum.FAILED.getVal())
                .executeTime(LocalDateTime.now())
                .completedTime(LocalDateTime.now())
                .code(HttpStatus.SC_INTERNAL_SERVER_ERROR).build();
        try {
            Optional<WaylineJobDTO> waylineJobOpt = waylineRedisService.getConditionalWaylineJob(jobKey.getJobId());
            if (waylineJobOpt.isEmpty()) {
                job.setCode(CommonErrorEnum.REDIS_DATA_NOT_FOUND.getCode());
                waylineJobService.updateJob(job);
                waylineRedisService.removePrepareConditionalWaylineJob(jobKey);
                return;
            }
            WaylineJobDTO waylineJob = waylineJobOpt.get();

            HttpResultResponse result = this.publishOneFlightTask(waylineJob);
            waylineRedisService.removePrepareConditionalWaylineJob(jobKey);

            if (HttpResultResponse.CODE_SUCCESS == result.getCode()) {
                return;
            }

            // If the end time is exceeded, no more retries will be made.
            waylineRedisService.delConditionalWaylineJob(jobKey.getJobId());
            if (waylineJob.getEndTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() - RedisConst.WAYLINE_JOB_BLOCK_TIME * 1000 < now) {
                return;
            }

            // Retry if the end time has not been exceeded.
            this.retryPrepareJob(jobKey, waylineJob);

        } catch (Exception e) {
            log.info("Failed to prepare the conditional task.");
            waylineJobService.updateJob(job);
        }

    }

    /**
     * For immediate tasks, the server time shall prevail.
     * @param param
     */
    private void fillImmediateTime(CreateJobParam param) {
//        if (TaskTypeEnum.IMMEDIATE != param.getTaskType()) {
//            return;
//        }
        long now = System.currentTimeMillis() / 1000;
        param.setTaskDays(List.of(now));
        param.setTaskPeriods(List.of(List.of(now)));
    }


    private void addConditions(WaylineJobDTO waylineJob, CreateJobParam param, Long beginTime, Long endTime) {
        if (TaskTypeEnum.CONDITIONAL != param.getTaskType()) {
            return;
        }

        Integer requestedBattery = param.getMinBatteryCapacity();
        Integer readyBattery = requestedBattery == null ? 65 : Math.max(65, requestedBattery);
        waylineJob.setConditions(
                WaylineTaskConditionDTO.builder()
                        .executableConditions(Objects.nonNull(param.getMinStorageCapacity()) ?
                                new ExecutableConditions().setStorageCapacity(param.getMinStorageCapacity()) : null)
                        .readyConditions(new ReadyConditions()
                                .setBatteryCapacity(readyBattery)
                                .setBeginTime(beginTime)
                                .setEndTime(endTime))
                        .build());

        waylineRedisService.setConditionalWaylineJob(waylineJob);
        // key: wayline_job_condition, value: {workspace_id}:{dock_sn}:{job_id}
        boolean isAdd = waylineRedisService.addPrepareConditionalWaylineJob(waylineJob);
        if (!isAdd) {
            throw new RuntimeException("Failed to create conditional job.");
        }
    }

    @Override
    public HttpResultResponse publishFlightTask(CreateJobParam param, CustomClaim customClaim,PubWaylineJobPlanDfEntity pubWaylineJobPlanDfEntity) throws SQLException {
        fillImmediateTime(param);
        //设置空任务id进行上级查询20241204
        String job_id = "";
        for (Long taskDay : param.getTaskDays()) {
            LocalDate date = LocalDate.ofInstant(Instant.ofEpochSecond(taskDay), ZoneId.systemDefault());
            for (List<Long> taskPeriod : param.getTaskPeriods()) {
                long beginTime = LocalDateTime.of(date, LocalTime.ofInstant(Instant.ofEpochSecond(taskPeriod.get(0)), ZoneId.systemDefault()))
                        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                if(TaskTypeEnum.TIMED == param.getTaskType()){
                    beginTime = param.getBeginTime();
                }
                if (pubWaylineJobPlanDfEntity != null && pubWaylineJobPlanDfEntity.getCenterOrdinaryTaskId() != null) {
                    if (param.getBeginTime() == null) throw new SQLException("上级普通任务缺少固定执行时间");
                    beginTime = param.getBeginTime();
                }
                long endTime = taskPeriod.size() > 1 ?
                        LocalDateTime.of(date, LocalTime.ofInstant(Instant.ofEpochSecond(taskPeriod.get(1)), ZoneId.systemDefault()))
                                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() : beginTime;
                if (TaskTypeEnum.IMMEDIATE != param.getTaskType() &&TaskTypeEnum.TIMED != param.getTaskType() && endTime < System.currentTimeMillis()) {
                    continue;
                }

                Optional<WaylineJobDTO> waylineJobOpt = waylineJobService.createWaylineJob(param, customClaim.getWorkspaceId(), customClaim.getUsername(), beginTime, endTime);
                if (waylineJobOpt.isEmpty()) {
                    throw new SQLException("Failed to create wayline job.");
                }
                WaylineJobDTO waylineJob = waylineJobOpt.get();
                //20241204修改返回job_id
                job_id=waylineJob.getJobId();
                if (pubWaylineJobPlanDfEntity != null && pubWaylineJobPlanDfEntity.getCenterOrdinaryTaskId() != null
                        && centerOrdinaryTasks.bindJob(pubWaylineJobPlanDfEntity.getCenterOrdinaryTaskId(), job_id) != 1) {
                    throw new SQLException("上级普通任务新jobId持久化失败，尚未发布至设备");
                }
                constructionPlanGuard.attachJob(customClaim.getWorkspaceId(), job_id);
//              三维需要，跟三维发任务开始状态
                if ("true".equals(ueSwitch)){
                    Map<String, String> map = new HashMap<>();
                    map.put("taskId", job_id);
                    map.put("status", "start");
                    ObjectMapper mapper = new ObjectMapper();
                    String json = null;
                    try {
                        json = mapper.writeValueAsString(map);
                    } catch (JsonProcessingException e) {
                        throw new RuntimeException(e);
                    }
                    String s = httpUtils.sendPostJson(ueStateUrl, json);
                    System.out.println("收到UE返回参数:"+s);
                }

                // If it is a conditional task type, add conditions to the job parameters.
                addConditions(waylineJob, param, beginTime, endTime);

                HttpResultResponse response = this.publishOneFlightTask(waylineJob, param);
                if (HttpResultResponse.CODE_SUCCESS != response.getCode()) {
                    return response;
                }
            }
        }
        //20241204修改返回job_id
        return HttpResultResponse.success().setMessage(job_id);
    }


    public HttpResultResponse publishOneFlightTask(WaylineJobDTO waylineJob) throws SQLException {
        return publishOneFlightTask(waylineJob, null);
    }


    public HttpResultResponse publishOneFlightTask(WaylineJobDTO waylineJob, CreateJobParam createJobParam) throws SQLException {

        boolean isOnline = deviceRedisService.checkDeviceOnline(waylineJob.getDockSn());
        if (!isOnline) {
            throw new RuntimeException("Dock is offline.");
        }

        if (TaskTypeEnum.IMMEDIATE == waylineJob.getTaskType()) {
            HttpResultResponse batteryCheck = droneBatteryGuardService.checkDockDroneBattery(waylineJob.getDockSn());
            if (batteryCheck.getCode() != HttpResultResponse.CODE_SUCCESS) return batteryCheck;
        }

        if (isFrogJumpMode(createJobParam)) {
            saveFrogJumpTaskPair(waylineJob, createJobParam);
        }

        if (TaskTypeEnum.IMMEDIATE == waylineJob.getTaskType() && !isFrogJumpMode(createJobParam)) {
            try {
                missionThermalPaletteService.powerOnBeforePrepare(waylineJob.getDockSn());
            } catch (RuntimeException ex) {
                waylineJobService.updateJob(WaylineJobDTO.builder()
                        .workspaceId(waylineJob.getWorkspaceId()).jobId(waylineJob.getJobId())
                        .executeTime(LocalDateTime.now()).completedTime(LocalDateTime.now())
                        .status(WaylineJobStatusEnum.FAILED.getVal()).build());
                log.error("Thermal palette power-on preflight failed; job={}, dock={}: {}",
                        waylineJob.getJobId(), waylineJob.getDockSn(), ex.getMessage(), ex);
                throw new IllegalStateException("Thermal palette preflight failed; flight was not prepared: "
                        + ex.getMessage(), ex);
            }
        }

        boolean isSuccess = isFrogJumpMode(createJobParam)
                ? this.prepareFrogJumpFlightTask(waylineJob, createJobParam)
                : this.prepareFlightTask(waylineJob);
        if (!isSuccess) {
            return HttpResultResponse.error("Failed to prepare job.");
        }

        // Issue an immediate task execution command.
        if (TaskTypeEnum.IMMEDIATE == waylineJob.getTaskType()) {
            if (isFrogJumpMode(createJobParam)) {
                HttpResultResponse frogJumpResult = executeFrogJumpTask(waylineJob, createJobParam);
                if (HttpResultResponse.CODE_SUCCESS != frogJumpResult.getCode()) {
                    return frogJumpResult;
                }
            } else {
                try {
                    if (!executeFlightTask(waylineJob.getWorkspaceId(), waylineJob.getJobId())) {
                        return HttpResultResponse.error("Failed to execute job.");
                    }
                } catch (BatteryRejectedException ex) {
                    return HttpResultResponse.error(ex.getMessage());
                }
            }
        }

        if (TaskTypeEnum.TIMED == waylineJob.getTaskType()) {
            // key: wayline_job_timed, value: {workspace_id}:{dock_sn}:{job_id}
            boolean isAdd = RedisOpsUtils.zAdd(RedisConst.WAYLINE_JOB_TIMED_EXECUTE,
                    waylineJob.getWorkspaceId() + RedisConst.DELIMITER + waylineJob.getDockSn() + RedisConst.DELIMITER + waylineJob.getJobId(),
                    waylineJob.getBeginTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
            if (!isAdd) {
                return HttpResultResponse.error("Failed to create scheduled job.");
            }
        }

        return HttpResultResponse.success();
    }

    private boolean isFrogJumpMode(CreateJobParam createJobParam) {
        return createJobParam != null && Boolean.TRUE.equals(createJobParam.getFrogJumpMode());
    }

    private HttpResultResponse executeFrogJumpTask(WaylineJobDTO waylineJob, CreateJobParam createJobParam) {
        FrogJumpExecuteParam param = new FrogJumpExecuteParam();
        param.setFlightId(waylineJob.getJobId());
        param.setTakeoffDockSn(waylineJob.getDockSn());
        param.setLandingDockSn(createJobParam.getLandingDockSn());
        param.setDroneSn(createJobParam.getFrogJumpDroneSn());
        return frogJumpExecuteService.execute(param);
    }

    private void saveFrogJumpTaskPair(WaylineJobDTO waylineJob, CreateJobParam createJobParam) {
        if (!StringUtils.hasText(createJobParam.getLandingDockSn())) {
            return;
        }
        RedisOpsUtils.setWithExpire(RedisConst.FROG_JUMP_TASK_PREFIX + waylineJob.getJobId(),
                waylineJob.getDockSn() + RedisConst.DELIMITER + createJobParam.getLandingDockSn(),
                FROG_JUMP_KEY_TTL_SECONDS);
        log.info("Frog jump task pair saved: flightId={}, takeoffDockSn={}, landingDockSn={}",
                waylineJob.getJobId(), waylineJob.getDockSn(), createJobParam.getLandingDockSn());
    }

    private Boolean prepareFrogJumpFlightTask(WaylineJobDTO waylineJob, CreateJobParam createJobParam) throws SQLException {
        if (!StringUtils.hasText(createJobParam.getLandingDockSn())) {
            throw new IllegalArgumentException("Landing dock sn is required for frog jump task.");
        }
        if (!deviceRedisService.checkDeviceOnline(createJobParam.getLandingDockSn())) {
            throw new RuntimeException("Landing dock is offline.");
        }
        boolean takeoffPrepared = prepareFlightTask(waylineJob, waylineJob.getDockSn(), "takeoffDock");
        if (!takeoffPrepared) {
            return false;
        }
        return prepareFlightTask(waylineJob, createJobParam.getLandingDockSn(), "landingDock");
    }

    private Boolean prepareFlightTask(WaylineJobDTO waylineJob) throws SQLException {
        return prepareFlightTask(waylineJob, waylineJob.getDockSn(), "dock");
    }

    private Boolean prepareFlightTask(WaylineJobDTO waylineJob, String targetDockSn, String targetName) throws SQLException {
        return prepareFlightTask(waylineJob, targetDockSn, targetName, null);
    }

    private Boolean prepareFlightTask(WaylineJobDTO waylineJob, String targetDockSn, String targetName,
                                      FlighttaskBreakPoint breakPoint) throws SQLException {
        // get wayline file
        Optional<GetWaylineListResponse> waylineFile = waylineFileService.getWaylineByWaylineId(waylineJob.getWorkspaceId(), waylineJob.getFileId());
        if (waylineFile.isEmpty()) {
            throw new SQLException("Wayline file doesn't exist.");
        }

        // get file url
        URL url = waylineFileService.getObjectUrl(waylineJob.getWorkspaceId(), waylineFile.get().getId());

        FlighttaskPrepareRequest flightTask = new FlighttaskPrepareRequest()
                .setFlightId(waylineJob.getJobId())
                .setExecuteTime(waylineJob.getBeginTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
                .setTaskType(waylineJob.getTaskType())
                .setWaylineType(waylineJob.getWaylineType())
                .setRthAltitude(waylineJob.getRthAltitude())
                .setOutOfControlAction(waylineJob.getOutOfControlAction())
                .setExitWaylineWhenRcLost(ExitWaylineWhenRcLostEnum.EXECUTE_RC_LOST_ACTION)
                .setWaylinePrecisionType(WaylinePrecisionTypeEnum.RTK)
                .setFile(new FlighttaskFile()
                        .setUrl(url.toString())
                        .setFingerprint(waylineFile.get().getSign()));
        // 断点续飞：携带断点信息，机场从断点位置继续执行
        if (Objects.nonNull(breakPoint)) {
            flightTask.setBreakPoint(breakPoint);
        }

        if (TaskTypeEnum.CONDITIONAL == waylineJob.getTaskType()) {
            if (Objects.isNull(waylineJob.getConditions())) {
                throw new IllegalArgumentException();
            }
            flightTask.setReadyConditions(waylineJob.getConditions().getReadyConditions());
            ReadyConditions ready = flightTask.getReadyConditions();
            if (ready == null) ready = new ReadyConditions();
            ready.setBatteryCapacity(ready.getBatteryCapacity() == null ? 65 : Math.max(65, ready.getBatteryCapacity()));
            flightTask.setReadyConditions(ready);
            flightTask.setExecutableConditions(waylineJob.getConditions().getExecutableConditions());
        }

        TopicServicesResponse<ServicesReplyData> serviceReply = abstractWaylineService.flighttaskPrepare(
                SDKManager.getDeviceSDK(targetDockSn), flightTask);
        log.info("Prepare task reply: flightId={}, targetName={}, targetDockSn={}, result={}",
                waylineJob.getJobId(), targetName, targetDockSn, serviceReply.getData().getResult());
        if (!serviceReply.getData().getResult().isSuccess()) {
            log.info("Prepare task ====> Error code: {}, targetDockSn={}", serviceReply.getData().getResult(), targetDockSn);
            waylineJobService.updateJob(WaylineJobDTO.builder()
                    .workspaceId(waylineJob.getWorkspaceId())
                    .jobId(waylineJob.getJobId())
                    .executeTime(LocalDateTime.now())
                    .status(WaylineJobStatusEnum.FAILED.getVal())
                    .completedTime(LocalDateTime.now())
                    .code(serviceReply.getData().getResult().getCode()).build());
            return false;
        }
        return true;
    }


    @Override
    public Boolean executeFlightTask(String workspaceId, String jobId) {
        constructionPlanGuard.beforeExecute(workspaceId, jobId);
        // get job
        Optional<WaylineJobDTO> waylineJob = waylineJobService.getJobByJobId(workspaceId, jobId);
        if (waylineJob.isEmpty()) {
            throw new IllegalArgumentException("Job doesn't exist.");
        }

        boolean isOnline = deviceRedisService.checkDeviceOnline(waylineJob.get().getDockSn());
        if (!isOnline) {
            throw new RuntimeException("Dock is offline.");
        }

        WaylineJobDTO job = waylineJob.get();

        try {
            missionThermalPaletteService.beforeExecute(job.getDockSn());
        } catch (RuntimeException ex) {
            waylineJobService.updateJob(WaylineJobDTO.builder()
                    .workspaceId(workspaceId).jobId(jobId)
                    .executeTime(LocalDateTime.now()).completedTime(LocalDateTime.now())
                    .status(WaylineJobStatusEnum.FAILED.getVal()).build());
            log.error("Thermal palette preflight failed; job={}, dock={}: {}", jobId, job.getDockSn(), ex.getMessage());
            throw new IllegalStateException("Thermal palette preflight failed; flight was not executed: " + ex.getMessage(), ex);
        }

        HttpResultResponse batteryCheck = droneBatteryGuardService.checkDockDroneBattery(job.getDockSn());
        if (batteryCheck.getCode() != HttpResultResponse.CODE_SUCCESS) {
            waylineJobService.updateJob(WaylineJobDTO.builder().jobId(jobId).workspaceId(workspaceId)
                    .executeTime(LocalDateTime.now()).completedTime(LocalDateTime.now())
                    .status(WaylineJobStatusEnum.FAILED.getVal()).build());
            throw new BatteryRejectedException(batteryCheck.getMessage());
        }
        TopicServicesResponse<ServicesReplyData> serviceReply = abstractWaylineService.flighttaskExecute(
                SDKManager.getDeviceSDK(job.getDockSn()), new FlighttaskExecuteRequest().setFlightId(jobId));
        if (!serviceReply.getData().getResult().isSuccess()) {
            log.info("Execute job ====> Error: {}", serviceReply.getData().getResult());
            waylineJobService.updateJob(WaylineJobDTO.builder()
                    .jobId(jobId)
                    .executeTime(LocalDateTime.now())
                    .status(WaylineJobStatusEnum.FAILED.getVal())
                    .completedTime(LocalDateTime.now())
                    .code(serviceReply.getData().getResult().getCode()).build());
            // The conditional task fails and enters the blocking status.
            if (TaskTypeEnum.CONDITIONAL == job.getTaskType()
                    && WaylineErrorCodeEnum.find(serviceReply.getData().getResult().getCode()).isBlock()) {
                waylineRedisService.setBlockedWaylineJob(job.getDockSn(), jobId);
            }
            return false;
        }

        redisUtils.set("jobId",jobId);
        redisUtils.set("isCenterTask","0");
//      这个地方要看下加startMonitoringTask的作用，和需要传什么id
        JobControlHandler.startMonitoringTask(jobId, job.getJobName());
        waylineJobService.updateJob(WaylineJobDTO.builder()
                .jobId(jobId)
                .executeTime(LocalDateTime.now())
                .status(WaylineJobStatusEnum.IN_PROGRESS.getVal())
                .build());
        waylineRedisService.setRunningWaylineJob(job.getDockSn(), EventsReceiver.<FlighttaskProgress>builder().bid(jobId).sn(job.getDockSn()).build());
        return true;
    }

    @Override
    public HttpResultResponse cancelFlightTask(String workspaceId, Collection<String> jobIds) {
        List<WaylineJobDTO> waylineJobs = waylineJobService.getJobsByConditions(workspaceId, jobIds, WaylineJobStatusEnum.PENDING);

        Set<String> waylineJobIds = waylineJobs.stream().map(WaylineJobDTO::getJobId).collect(Collectors.toSet());
        // Check if the task status is correct.
        boolean isErr = !jobIds.removeAll(waylineJobIds) || !jobIds.isEmpty() ;
        if (isErr) {
            throw new IllegalArgumentException("These tasks have an incorrect status and cannot be canceled. " + Arrays.toString(jobIds.toArray()));
        }

        // Group job id by dock sn.
        Map<String, List<String>> dockJobs = waylineJobs.stream()
                .collect(Collectors.groupingBy(WaylineJobDTO::getDockSn,
                        Collectors.mapping(WaylineJobDTO::getJobId, Collectors.toList())));
        dockJobs.forEach((dockSn, idList) -> this.publishCancelTask(workspaceId, dockSn, idList));
        return HttpResultResponse.success().setMessage(String.valueOf(jobIds));

    }

    @Override
    public void stopFlightTask(String workspaceId, String jobId) {
        Optional<WaylineJobDTO> waylineJob = waylineJobService.getJobByJobId(workspaceId, jobId);
        if (waylineJob.isEmpty()) {
            throw new IllegalArgumentException("Job doesn't exist.");
        }

        WaylineJobDTO job = waylineJob.get();
        WaylineJobStatusEnum statusEnum = WaylineJobStatusEnum.find(job.getStatus());
        if (WaylineJobStatusEnum.IN_PROGRESS != statusEnum && WaylineJobStatusEnum.PAUSED != statusEnum) {
            throw new IllegalArgumentException("Only executing or paused tasks can be stopped.");
        }

        String dockSn = job.getDockSn();
        if (!deviceRedisService.checkDeviceOnline(dockSn)) {
            throw new RuntimeException("Dock is offline.");
        }

        TopicServicesResponse<ServicesReplyData> serviceReply = abstractWaylineService.flighttaskStop(
                SDKManager.getDeviceSDK(dockSn), new FlighttaskStopRequest().setFlightId(jobId).setReason(0));
        if (!serviceReply.getData().getResult().isSuccess()) {
            log.info("Stop job ====> Error: {}", serviceReply.getData().getResult());
            throw new RuntimeException("Failed to stop the wayline job of " + dockSn);
        }

        waylineJobService.updateJob(WaylineJobDTO.builder()
                .workspaceId(workspaceId)
                .jobId(jobId)
                .status(WaylineJobStatusEnum.CANCEL.getVal())
                .completedTime(LocalDateTime.now())
                .build());
        waylineRedisService.delRunningWaylineJob(dockSn);
        waylineRedisService.delPausedWaylineJob(dockSn);
    }

    @Override
    public void stopDockRunningFlightTask(String dockSn) {
        if (!deviceRedisService.checkDeviceOnline(dockSn)) {
            throw new RuntimeException("Dock is offline.");
        }

        String flightId = waylineRedisService.getRunningWaylineJob(dockSn)
                .map(EventsReceiver::getBid)
                .filter(StringUtils::hasText)
                .orElse(null);
        if (flightId == null) {
            flightId = waylineRedisService.getPausedWaylineJobId(dockSn);
        }
        if (!StringUtils.hasText(flightId)) {
            flightId = getFrogJumpProgressFlightId(dockSn).orElse(null);
        }
        if (!StringUtils.hasText(flightId)) {
            throw new IllegalArgumentException("No running wayline job found for dock " + dockSn);
        }

        TopicServicesResponse<ServicesReplyData> serviceReply = abstractWaylineService.flighttaskStop(
                SDKManager.getDeviceSDK(dockSn), new FlighttaskStopRequest().setFlightId(flightId).setReason(0));
        if (!serviceReply.getData().getResult().isSuccess()) {
            log.info("Stop dock running job ====> Error: {}", serviceReply.getData().getResult());
            throw new RuntimeException("Failed to stop the wayline job of " + dockSn);
        }

        waylineRedisService.delRunningWaylineJob(dockSn);
        waylineRedisService.delPausedWaylineJob(dockSn);
    }

    /**
     * 蛙跳 Redis key 保留时长，与 SDKWaylineService 保持一致，防止旧任务 key 残留污染。
     */
    private static final long FROG_JUMP_KEY_TTL_SECONDS = 2 * 60 * 60L;

    private Optional<String> getFrogJumpProgressFlightId(String dockSn) {
        Set<String> keys = RedisOpsUtils.getAllKeys(RedisConst.FROG_JUMP_TASK_PREFIX + "progress" + RedisConst.DELIMITER + "*" + RedisConst.DELIMITER + dockSn);
        if (keys == null || keys.isEmpty()) {
            return Optional.empty();
        }
        // 可能存在旧任务残留的 progress key（无 TTL 时期写入），按最近上报时间取最新的 flightId，避免停止错任务
        String latestFlightId = null;
        long latestTime = Long.MIN_VALUE;
        for (String key : keys) {
            Object value = RedisOpsUtils.get(key);
            if (!(value instanceof FlighttaskProgress)) {
                continue;
            }
            FlighttaskProgress progress = (FlighttaskProgress) value;
            if (progress.getStatus() == null || progress.getStatus().isEnd() || progress.getExt() == null || !StringUtils.hasText(progress.getExt().getFlightId())) {
                continue;
            }
            String flightId = progress.getExt().getFlightId();
            Object pairValue = RedisOpsUtils.get(RedisConst.FROG_JUMP_TASK_PREFIX + flightId);
            if (pairValue == null) {
                continue;
            }
            String[] dockSns = String.valueOf(pairValue).split(RedisConst.DELIMITER);
            if (dockSns.length == 2 && (dockSn.equals(dockSns[0]) || dockSn.equals(dockSns[1]))) {
                Long progressTime = parseLong(RedisOpsUtils.get(RedisConst.FROG_JUMP_TASK_PREFIX + "progress_time" + RedisConst.DELIMITER + flightId + RedisConst.DELIMITER + dockSn));
                long time = progressTime == null ? 0L : progressTime;
                if (latestFlightId != null && time <= latestTime) {
                    continue;
                }
                latestFlightId = flightId;
                latestTime = time;
            }
        }
        if (latestFlightId != null) {
            log.info("Stop dock running job fallback to frog jump progress: dockSn={}, flightId={}", dockSn, latestFlightId);
            return Optional.of(latestFlightId);
        }
        return Optional.empty();
    }

    private Long parseLong(Object value) {
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        if (value instanceof String && !((String) value).isBlank()) {
            try {
                return Long.parseLong((String) value);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    public void publishCancelTask(String workspaceId, String dockSn, List<String> jobIds) {
        boolean isOnline = deviceRedisService.checkDeviceOnline(dockSn);
        if (!isOnline) {
            throw new RuntimeException("Dock is offline.");
        }

        TopicServicesResponse<ServicesReplyData> serviceReply = abstractWaylineService.flighttaskUndo(SDKManager.getDeviceSDK(dockSn),
                new FlighttaskUndoRequest().setFlightIds(jobIds));
        if (!serviceReply.getData().getResult().isSuccess()) {
            log.info("Cancel job ====> Error: {}", serviceReply.getData().getResult());
            throw new RuntimeException("Failed to cancel the wayline job of " + dockSn);
        }

        for (String jobId : jobIds) {
            waylineJobService.updateJob(WaylineJobDTO.builder()
                    .workspaceId(workspaceId)
                    .jobId(jobId)
                    .status(WaylineJobStatusEnum.CANCEL.getVal())
                    .completedTime(LocalDateTime.now())
                    .build());
            RedisOpsUtils.zRemove(RedisConst.WAYLINE_JOB_TIMED_EXECUTE, workspaceId + RedisConst.DELIMITER + dockSn + RedisConst.DELIMITER + jobId);
        }

    }

    @Override
    public void uploadMediaHighestPriority(String workspaceId, String jobId) {
        Optional<WaylineJobDTO> jobOpt = waylineJobService.getJobByJobId(workspaceId, jobId);
        if (jobOpt.isEmpty()) {
            throw new RuntimeException(CommonErrorEnum.ILLEGAL_ARGUMENT.getMessage());
        }

        String dockSn = jobOpt.get().getDockSn();
        String key = RedisConst.MEDIA_HIGHEST_PRIORITY_PREFIX + dockSn;
        if (RedisOpsUtils.checkExist(key) && jobId.equals(((MediaFileCountDTO) RedisOpsUtils.get(key)).getJobId())) {
            return;
        }

        TopicServicesResponse<ServicesReplyData> reply = abstractMediaService.uploadFlighttaskMediaPrioritize(
                SDKManager.getDeviceSDK(dockSn), new UploadFlighttaskMediaPrioritize().setFlightId(jobId));
        if (!reply.getData().getResult().isSuccess()) {
            throw new RuntimeException("Failed to set media job upload priority. Error: " + reply.getData().getResult());
        }
    }

    @Override
    public void updateJobStatus(String workspaceId, String jobId, UpdateJobParam param) {
        Optional<WaylineJobDTO> waylineJobOpt = waylineJobService.getJobByJobId(workspaceId, jobId);
        if (waylineJobOpt.isEmpty()) {
            throw new RuntimeException("The job does not exist.");
        }
        WaylineJobDTO waylineJob = waylineJobOpt.get();
        WaylineJobStatusEnum statusEnum = waylineJobService.getWaylineState(waylineJob.getDockSn());
        if (statusEnum.getEnd() || WaylineJobStatusEnum.PENDING == statusEnum) {
            throw new RuntimeException("The wayline job status does not match, and the operation cannot be performed.");
        }

        switch (param.getStatus()) {
            case PAUSE:
                pauseJob(workspaceId, waylineJob.getDockSn(), jobId, statusEnum);
                break;
            case RESUME:
                resumeJob(workspaceId, waylineJob.getDockSn(), jobId, statusEnum);
                break;
        }

    }

    private void pauseJob(String workspaceId, String dockSn, String jobId, WaylineJobStatusEnum statusEnum) {
        if (WaylineJobStatusEnum.PAUSED == statusEnum && jobId.equals(waylineRedisService.getPausedWaylineJobId(dockSn))) {
            waylineRedisService.setPausedWaylineJob(dockSn, jobId);
            return;
        }

        TopicServicesResponse<ServicesReplyData> reply = abstractWaylineService.flighttaskPause(SDKManager.getDeviceSDK(dockSn));
        if (!reply.getData().getResult().isSuccess()) {
            throw new RuntimeException("Failed to pause wayline job. Error: " + reply.getData().getResult());
        }
        waylineRedisService.delRunningWaylineJob(dockSn);
        waylineRedisService.setPausedWaylineJob(dockSn, jobId);
    }

    private void resumeJob(String workspaceId, String dockSn, String jobId, WaylineJobStatusEnum statusEnum) {
        Optional<EventsReceiver<FlighttaskProgress>> runningDataOpt = waylineRedisService.getRunningWaylineJob(dockSn);
        if (WaylineJobStatusEnum.IN_PROGRESS == statusEnum && jobId.equals(runningDataOpt.map(EventsReceiver::getSn).get())) {
            waylineRedisService.setRunningWaylineJob(dockSn, runningDataOpt.get());
            return;
        }
        TopicServicesResponse<ServicesReplyData> reply = abstractWaylineService.flighttaskRecovery(SDKManager.getDeviceSDK(dockSn));
        if (!reply.getData().getResult().isSuccess()) {
            throw new RuntimeException("Failed to resume wayline job. Error: " + reply.getData().getResult());
        }

        runningDataOpt.ifPresent(runningData -> waylineRedisService.setRunningWaylineJob(dockSn, runningData));
        waylineRedisService.delPausedWaylineJob(dockSn);
    }

    @Override
    public HttpResultResponse breakpointResume(String workspaceId, String jobId) {
        Optional<WaylineBreakPointDTO> breakpointOpt = waylineRedisService.getWaylineJobBreakpoint(jobId);
        if (breakpointOpt.isEmpty()) {
            return HttpResultResponse.error("该任务没有可续飞的断点信息。");
        }
        WaylineBreakPointDTO breakpoint = breakpointOpt.get();

        Optional<WaylineJobDTO> waylineJobOpt = waylineJobService.getJobByJobId(workspaceId, jobId);
        if (waylineJobOpt.isEmpty()) {
            return HttpResultResponse.error("任务不存在。");
        }
        WaylineJobDTO waylineJob = waylineJobOpt.get();
        String dockSn = waylineJob.getDockSn();

        if (!deviceRedisService.checkDeviceOnline(dockSn)) {
            return HttpResultResponse.error("机场离线，无法断点续飞。");
        }
        if (waylineRedisService.getRunningWaylineJob(dockSn).isPresent()) {
            return HttpResultResponse.error("机场正在执行其他航线任务，无法断点续飞。");
        }

        HttpResultResponse batteryCheck = droneBatteryGuardService.checkDockDroneBattery(dockSn);
        if (batteryCheck.getCode() != HttpResultResponse.CODE_SUCCESS) return batteryCheck;

        // 断点续飞媒体处理：
        // 1. 记录续飞前媒体总数作为基数，任务结束时累加，避免总数被续飞单趟计数覆盖
        waylineRedisService.setWaylineJobMediaBase(jobId, waylineJob.getMediaCount());
        // 2. 重置分析标记，续飞完成后重新保存并分析全部媒体（含断点前已拍照片）
        waylineJobService.updateJobIsAnalyzed(jobId, 0);

        // 沿用原任务 flightId，机场按断点继续执行；执行方式改为立即任务
        waylineJob.setTaskType(TaskTypeEnum.IMMEDIATE);
        waylineJob.setBeginTime(LocalDateTime.now());
        waylineJob.setExecuteTime(LocalDateTime.now());

        FlighttaskBreakPoint breakPoint = new FlighttaskBreakPoint()
                .setIndex(breakpoint.getIndex())
                .setState(BreakpointStateEnum.find(breakpoint.getState()))
                .setProgress(breakpoint.getProgress())
                .setWaylineId(breakpoint.getWaylineId());

        try {
            boolean prepared = this.prepareFlightTask(waylineJob, dockSn, "breakpointResume", breakPoint);
            if (!prepared) {
                return HttpResultResponse.error("断点续飞任务下发失败。");
            }
            if (!this.executeFlightTask(workspaceId, jobId)) {
                return HttpResultResponse.error("断点续飞任务执行命令下发失败。");
            }
        } catch (BatteryRejectedException e) {
            return HttpResultResponse.error(e.getMessage());
        } catch (SQLException e) {
            log.error("Breakpoint resume failed. jobId={}", jobId, e);
            return HttpResultResponse.error("断点续飞失败：" + e.getMessage());
        }

        // 续飞下发成功：任务回到执行中，并清掉上次中断遗留的错误码，完成后即为干净的成功记录
        waylineJobService.updateJob(WaylineJobDTO.builder()
                .jobId(jobId)
                .status(WaylineJobStatusEnum.IN_PROGRESS.getVal())
                .code(0)
                .build());

        // 续飞下发成功后清理断点，避免重复续飞
        waylineRedisService.delWaylineJobBreakpoint(jobId);
        return HttpResultResponse.success();
    }

    @Override
    public void retryPrepareJob(ConditionalWaylineJobKey jobKey, WaylineJobDTO waylineJob) {
        Optional<WaylineJobDTO> childJobOpt = waylineJobService.createWaylineJobByParent(jobKey.getWorkspaceId(), jobKey.getJobId());
        if (childJobOpt.isEmpty()) {
            log.error("Failed to create wayline job.");
            return;
        }

        WaylineJobDTO newJob = childJobOpt.get();
        newJob.setBeginTime(LocalDateTime.now().plusSeconds(RedisConst.WAYLINE_JOB_BLOCK_TIME));
        boolean isAdd = waylineRedisService.addPrepareConditionalWaylineJob(newJob);
        if (!isAdd) {
            log.error("Failed to create wayline job. {}", newJob.getJobId());
            return;
        }

        waylineJob.setJobId(newJob.getJobId());
        waylineRedisService.setConditionalWaylineJob(waylineJob);
    }

    private static class BatteryRejectedException extends RuntimeException {
        BatteryRejectedException(String message) { super(message); }
    }


    @Override
    public TopicEventsResponse<MqttReply> flighttaskReady(TopicEventsRequest<FlighttaskReady> response, MessageHeaders headers) {
        List<String> flightIds = response.getData().getFlightIds();

        log.info("ready task list：{}", Arrays.toString(flightIds.toArray()) );
        // Check conditional task blocking status.
        String blockedId = waylineRedisService.getBlockedWaylineJobId(response.getGateway());
        if (!StringUtils.hasText(blockedId)) {
            return null;
        }

        Optional<DeviceDTO> deviceOpt = deviceRedisService.getDeviceOnline(response.getGateway());
        if (deviceOpt.isEmpty()) {
            return null;
        }
        DeviceDTO device = deviceOpt.get();

        try {
            for (String jobId : flightIds) {
                boolean isExecute = this.executeFlightTask(device.getWorkspaceId(), jobId);
                if (!isExecute) {
                    return null;
                }
                Optional<WaylineJobDTO> waylineJobOpt = waylineRedisService.getConditionalWaylineJob(jobId);
                if (waylineJobOpt.isEmpty()) {
                    log.info("The conditional job has expired and will no longer be executed.");
                    return new TopicEventsResponse<>();
                }
                WaylineJobDTO waylineJob = waylineJobOpt.get();
                this.retryPrepareJob(new ConditionalWaylineJobKey(device.getWorkspaceId(), response.getGateway(), jobId), waylineJob);
                return new TopicEventsResponse<>();
            }
        } catch (Exception e) {
            log.error("Failed to execute conditional task.");
            e.printStackTrace();
        }
        return new TopicEventsResponse<>();
    }

    @Override
    public TopicEventsResponse<MqttReply> returnHomeInfo(TopicEventsRequest<ReturnHomeInfo> request, MessageHeaders headers) {
        return abstractWaylineService.returnHomeInfo(request, headers);
    }

    @Override
    public TopicEventsResponse<MqttReply> inFlighttaskProgress(TopicEventsRequest<InFlighttaskProgress> response, MessageHeaders headers) {
        return abstractWaylineService.inFlighttaskProgress(response, headers);
    }

    @Override
    public TopicRequestsResponse<MqttReply<FlighttaskResourceGetResponse>> flighttaskResourceGet(TopicRequestsRequest<FlighttaskResourceGetRequest> response, MessageHeaders headers) {
        return abstractWaylineService.flighttaskResourceGet(response, headers);
    }

    @Override
    public TopicRequestsResponse<MqttReply<FlighttaskProgressGetResponse>> flighttaskProgressGet(TopicRequestsRequest<FlighttaskProgressGetRequest> response, MessageHeaders headers) {
        return abstractWaylineService.flighttaskProgressGet(response, headers);
    }

}
