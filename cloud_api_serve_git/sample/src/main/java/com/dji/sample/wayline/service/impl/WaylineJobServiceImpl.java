package com.dji.sample.wayline.service.impl;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.df.framework.redis.RedisUtils;
import com.dji.sample.component.mqtt.model.EventsReceiver;
import com.dji.sample.component.redis.RedisConst;
import com.dji.sample.component.redis.RedisOpsUtils;
import com.dji.sample.component.websocket.model.BizCodeEnum;
import com.dji.sample.component.websocket.service.IWebSocketMessageService;
import com.dji.sample.manage.model.enums.UserTypeEnum;
import com.dji.sample.df.electricInspectionDf.dao.PubWaylineJobPlanDfMapper;
import com.dji.sample.df.electricInspectionDf.model.PubWaylineJobPlanDfEntity;
import com.dji.sample.df.electricInspectionDf.model.PlanWaylineStepEntity;
import com.dji.sample.df.windDf.dao.FanWaylinePointsMapper;
import com.dji.sample.df.windDf.model.entity.FanWaylinePoints;
import com.dji.sample.manage.model.dto.DeviceDTO;
import com.dji.sample.manage.service.IDeviceRedisService;
import com.dji.sample.manage.service.IDeviceService;
import com.dji.sample.media.model.MediaFileCountDTO;
import com.dji.sample.media.service.IFileService;
import com.dji.sample.media.dao.IFileMapper;
import com.dji.sample.wayline.dao.IWaylineJobMapper;
import com.dji.sample.wayline.model.dto.WaylineJobDTO;
import com.dji.sample.wayline.model.entity.WaylineJobEntity;
import com.dji.sample.wayline.model.enums.WaylineJobStatusEnum;
import com.dji.sample.wayline.model.param.CreateJobParam;
import com.dji.sample.wayline.service.IWaylineFileService;
import com.dji.sample.wayline.service.IWaylineJobService;
import com.dji.sample.wayline.service.IWaylineRedisService;
import com.dji.sdk.cloudapi.device.DeviceTypeEnum;
import com.dji.sdk.cloudapi.device.DockDronePayload;
import com.dji.sdk.cloudapi.device.DockModeCodeEnum;
import com.dji.sdk.cloudapi.device.DroneModeCodeEnum;
import com.dji.sdk.cloudapi.device.OsdDock;
import com.dji.sdk.cloudapi.device.OsdCamera;
import com.dji.sdk.cloudapi.device.OsdDockDrone;
import com.dji.sdk.cloudapi.device.PayloadIndex;
import com.dji.sdk.cloudapi.device.ThermalPaletteStyleEnum;
import com.dji.sdk.cloudapi.property.PropertySetEnum;
import com.dji.sdk.cloudapi.property.ThermalCurrentPaletteStyleSet;
import com.dji.sdk.cloudapi.property.api.AbstractPropertyService;
import com.dji.sdk.common.SDKManager;
import com.dji.sdk.mqtt.property.PropertySetReplyResultEnum;
import com.dji.sdk.cloudapi.wayline.*;
import com.dji.sdk.common.Pagination;
import com.dji.sdk.common.PaginationData;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import javax.annotation.Resource;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * @author sean
 * @version 1.1
 * @date 2022/6/1
 */
@Service
@Transactional
@Slf4j
public class WaylineJobServiceImpl implements IWaylineJobService {

    private static final String WAYLINE_DOCK_FALLBACK_PREFIX = "wayline:dock_fallback:";

    private static final int DOCK_FALLBACK_PROGRESS_THRESHOLD = 90;

    private static final long DOCK_FALLBACK_CONFIRM_MILLIS = 100_000L;

    /** Camera types that can show the ironbow palette. */
    private static final java.util.List<DeviceTypeEnum> IRONBOW_CAPABLE = java.util.List.of(
            DeviceTypeEnum.M4TD_CAMERA, DeviceTypeEnum.M3TD_CAMERA, DeviceTypeEnum.M30T_CAMERA,
            DeviceTypeEnum.M30_OR_M3T_CAMERA, DeviceTypeEnum.H20T, DeviceTypeEnum.H20N,
            DeviceTypeEnum.XT2, DeviceTypeEnum.XTS);

    @Autowired
    private IWaylineJobMapper mapper;

    @Autowired
    private IWaylineFileService waylineFileService;

    @Autowired
    private IDeviceService deviceService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private IFileService fileService;

    @Autowired
    private IFileMapper fileMapper;

    @Autowired
    private IDeviceRedisService deviceRedisService;

    @Autowired
    private IWaylineRedisService waylineRedisService;

    @Autowired
    private AbstractPropertyService abstractPropertyService;


    @Autowired
    private IWebSocketMessageService webSocketMessageService;

    @Autowired
    PubWaylineJobPlanDfMapper pubWaylineJobPlanDfMapper;

    @Resource
    RedisUtils redisUtils;

    @Autowired
    FanWaylinePointsMapper fanWaylinePointsMapper;

    @Autowired
    private com.dji.sample.df.electricInspectionDf.dao.PlanWaylineStepMapper planWaylineStepMapper;

    private Optional<WaylineJobDTO> insertWaylineJob(WaylineJobEntity jobEntity) {
        int id = mapper.insert(jobEntity);
        if (id <= 0) {
            return Optional.empty();
        }
        return Optional.ofNullable(this.entity2Dto(jobEntity));
    }

    @Override
    public Optional<WaylineJobDTO> createWaylineJob(CreateJobParam param, String workspaceId, String username, Long beginTime, Long endTime) {
        if (Objects.isNull(param)) {
            return Optional.empty();
        }
//      获取计划的总点位数
        PubWaylineJobPlanDfEntity pubWaylineJobPlanDfEntity = pubWaylineJobPlanDfMapper.selectOne(new LambdaQueryWrapper<PubWaylineJobPlanDfEntity>()
                .eq(PubWaylineJobPlanDfEntity::getPlanId, param.getPlanId()));
//        String[] split = pubWaylineJobPlanDfEntity.getWaylinePointPos().split(",");
        // Immediate tasks, allocating time on the backend.
        WaylineJobEntity jobEntity = WaylineJobEntity.builder()
                .name(param.getName())
                .dockSn(param.getDockSn())
                .fileId(param.getFileId())
                .username(username)
                .workspaceId(workspaceId)
                .jobId(UUID.randomUUID().toString())
                .beginTime(beginTime)
                .endTime(endTime)
                .status(WaylineJobStatusEnum.PENDING.getVal())
                .taskType(param.getTaskType().getType())
                .waylineType(param.getWaylineType().getValue())
                .outOfControlAction(param.getOutOfControlAction().getAction())
                .rthAltitude(param.getRthAltitude())
                .mediaCount(0)
                .frogJumpMode(Boolean.TRUE.equals(param.getFrogJumpMode()))
                .planId(param.getPlanId())
                .fanName(param.getFanName())
//                .allPointCnt(split.length)
                .build();
//        redisUtils.set("jobId",jobEntity.getJobId());
        return insertWaylineJob(jobEntity);
    }

    @Override
    public Optional<WaylineJobDTO> createWaylineJob2(CreateJobParam param, String workspaceId, String username, Long beginTime, Long endTime) {
        if (Objects.isNull(param)) {
            return Optional.empty();
        }
//      获取计划的总点位数
        PubWaylineJobPlanDfEntity pubWaylineJobPlanDfEntity = pubWaylineJobPlanDfMapper.selectOne(new LambdaQueryWrapper<PubWaylineJobPlanDfEntity>()
                .eq(PubWaylineJobPlanDfEntity::getPlanId, param.getPlanId()));
        // Immediate tasks, allocating time on the backend.

        WaylineJobEntity jobEntity = WaylineJobEntity.builder()
                .name(param.getName())
                .dockSn(param.getDockSn())
                .fileId(param.getFileId())
                .username(username)
                .workspaceId(workspaceId)
                .jobId(param.getPlanId())
                .beginTime(beginTime)
                .endTime(endTime)
                .status(WaylineJobStatusEnum.PENDING.getVal())
                .taskType(param.getTaskType().getType())
                .waylineType(param.getWaylineType().getValue())
                .outOfControlAction(param.getOutOfControlAction().getAction())
                .rthAltitude(param.getRthAltitude())
                .mediaCount(0)
                .frogJumpMode(Boolean.TRUE.equals(param.getFrogJumpMode()))
                .planId(param.getPlanId())
//                .allPointCnt(split.length)
                .build();

        return insertWaylineJob(jobEntity);
    }

    @Override
    public Optional<WaylineJobDTO> createWaylineJobByParent(String workspaceId, String parentId) {
        Optional<WaylineJobDTO> parentJobOpt = this.getJobByJobId(workspaceId, parentId);
        if (parentJobOpt.isEmpty()) {
            return Optional.empty();
        }
        WaylineJobEntity jobEntity = this.dto2Entity(parentJobOpt.get());
        jobEntity.setJobId(UUID.randomUUID().toString());
        jobEntity.setErrorCode(null);
        jobEntity.setCompletedTime(null);
        jobEntity.setExecuteTime(null);
        jobEntity.setStatus(WaylineJobStatusEnum.PENDING.getVal());
        jobEntity.setParentId(parentId);

        return this.insertWaylineJob(jobEntity);
    }

    public List<WaylineJobDTO> getJobsByConditions(String workspaceId, Collection<String> jobIds, WaylineJobStatusEnum status) {
        return mapper.selectList(
                new LambdaQueryWrapper<WaylineJobEntity>()
                        .eq(WaylineJobEntity::getWorkspaceId, workspaceId)
                        .eq(Objects.nonNull(status), WaylineJobEntity::getStatus, status.getVal())
                        .and(!CollectionUtils.isEmpty(jobIds),
                                wrapper -> jobIds.forEach(id -> wrapper.eq(WaylineJobEntity::getJobId, id).or())))
                .stream()
                .map(this::entity2Dto)
                .collect(Collectors.toList());
    }

    @Override
    public boolean applyPendingThermalPalette(String dockSn) {
        Object pending = RedisOpsUtils.get(RedisConst.THERMAL_PALETTE_PENDING_PREFIX + dockSn);
        if (!(pending instanceof String)) {
            return true;
        }
        Optional<OsdDockDrone> osdOpt = deviceRedisService.getDeviceOnline(dockSn)
                .map(DeviceDTO::getChildDeviceSn)
                .flatMap(droneSn -> deviceRedisService.getDeviceOsd(droneSn, OsdDockDrone.class));
        if (osdOpt.isEmpty()) {
            return false;
        }
        try {
            return applyThermalPalette(dockSn, osdOpt.get(), (String) pending);
        } catch (RuntimeException ex) {
            log.warn("Pending thermal palette failed; dock={}: {}", dockSn, ex.getMessage());
            return false;
        }
    }

    /**
     * Applies the palette requested while the aircraft was powered off as soon as the drone OSD shows
     * the infrared camera, so the state is ready for the next task.
     */
    public void applyPendingThermalPalette(OsdDockDrone osd, String dockSn) {
        Object pending = RedisOpsUtils.get(RedisConst.THERMAL_PALETTE_PENDING_PREFIX + dockSn);
        if (!(pending instanceof String) || osd == null) {
            return;
        }
        String position = ((String) pending).split(":")[0];
        boolean cameraOnline = Stream.concat(
                        osd.getCameras() == null ? Stream.<PayloadIndex>empty() : osd.getCameras().stream()
                                .filter(Objects::nonNull).map(OsdCamera::getPayloadIndex),
                        osd.getPayloads() == null ? Stream.<PayloadIndex>empty() : osd.getPayloads().stream()
                                .filter(Objects::nonNull).map(DockDronePayload::getPayloadIndex))
                .filter(Objects::nonNull)
                .anyMatch(index -> String.valueOf(index.getPosition().getPosition()).equals(position));
        if (!cameraOnline) {
            return;
        }
        try {
            applyThermalPalette(dockSn, osd, (String) pending);
        } catch (RuntimeException ex) {
            log.warn("Pending thermal palette failed on OSD; dock={}: {}", dockSn, ex.getMessage());
        }
    }

    /**
     * Sends the stored palette once the infrared camera position is reported by the aircraft.
     * The palette is kept when the camera cannot be located yet, so a later task can still use it.
     */
    private boolean applyThermalPalette(String dockSn, OsdDockDrone osd, String pending) {
        String[] parts = pending.split(":");
        if (parts.length != 2) {
            RedisOpsUtils.del(RedisConst.THERMAL_PALETTE_PENDING_PREFIX + dockSn);
            return true;
        }
        Optional<PayloadIndex> thermal = Stream.concat(
                        osd.getCameras() == null ? Stream.<PayloadIndex>empty() : osd.getCameras().stream()
                                .filter(Objects::nonNull).map(OsdCamera::getPayloadIndex),
                        osd.getPayloads() == null ? Stream.<PayloadIndex>empty() : osd.getPayloads().stream()
                                .filter(Objects::nonNull).map(DockDronePayload::getPayloadIndex))
                .filter(Objects::nonNull)
                .filter(index -> IRONBOW_CAPABLE.contains(index.getType()))
                .filter(index -> String.valueOf(index.getPosition().getPosition()).equals(parts[0]))
                .findFirst();
        if (thermal.isEmpty()) {
            log.info("Thermal palette kept; infrared camera {} not reported yet, dock={}", parts[0], dockSn);
            return false;
        }
        PropertySetReplyResultEnum ack = abstractPropertyService.propertySet(
                SDKManager.getDeviceSDK(dockSn), PropertySetEnum.THERMAL_CURRENT_PALETTE_STYLE,
                new ThermalCurrentPaletteStyleSet().setPayloadIndex(thermal.get())
                        .setThermalCurrentPaletteStyle(ThermalPaletteStyleEnum.find(Integer.parseInt(parts[1]))));
        if (PropertySetReplyResultEnum.SUCCESS != ack) {
            log.warn("Pending thermal palette not applied; dock={}, ack={}", dockSn, ack);
            return false;
        }
        RedisOpsUtils.del(RedisConst.THERMAL_PALETTE_PENDING_PREFIX + dockSn);
        return true;
    }

    @Override
    public Optional<WaylineJobDTO> getJobByJobId(String workspaceId, String jobId) {
        WaylineJobEntity jobEntity = mapper.selectOne(
                new LambdaQueryWrapper<WaylineJobEntity>()
                        .eq(WaylineJobEntity::getWorkspaceId, workspaceId)
                        .eq(WaylineJobEntity::getJobId, jobId));
        return Optional.ofNullable(entity2Dto(jobEntity));
    }

    @Override
    public Boolean updateJob(WaylineJobDTO dto) {
        return mapper.update(this.dto2Entity(dto),
                new LambdaUpdateWrapper<WaylineJobEntity>()
                        .eq(WaylineJobEntity::getJobId, dto.getJobId())) > 0;
    }

    @Override
    public PaginationData<WaylineJobDTO> getJobsByWorkspaceId(String workspaceId, long page, long pageSize, Map map) {
        // 构建查询条件
        LambdaQueryWrapper<WaylineJobEntity> queryWrapper = new LambdaQueryWrapper<WaylineJobEntity>()
                .eq(WaylineJobEntity::getWorkspaceId, workspaceId);
        // 动态添加 name 条件（模糊查询）
        if (map != null && map.containsKey("name")) {
            String name = map.get("name").toString().trim();
            if (com.dji.sample.center.utils.StringUtils.isNotBlank(name)) {
                queryWrapper.like(WaylineJobEntity::getName, name);
            }
        }
        if (map != null && map.containsKey("dockSn")) {
            String dockSn = map.get("dockSn") == null ? "" : map.get("dockSn").toString().trim();
            if (com.dji.sample.center.utils.StringUtils.isNotBlank(dockSn)) {
                queryWrapper.eq(WaylineJobEntity::getDockSn, dockSn);
            }
        }
        if (map != null && map.containsKey("waylineName")) {
            String waylineName = map.get("waylineName") == null ? "" : map.get("waylineName").toString().trim();
            if (com.dji.sample.center.utils.StringUtils.isNotBlank(waylineName)) {
                queryWrapper.apply("EXISTS (SELECT 1 FROM wayline_file f WHERE f.wayline_id = wayline_job.file_id " +
                        "AND f.workspace_id = wayline_job.workspace_id AND f.name LIKE {0})", "%" + waylineName + "%");
            }
        }
        if (map != null && map.containsKey("planName")) {
            String planName = map.get("planName") == null ? "" : map.get("planName").toString().trim();
            if (com.dji.sample.center.utils.StringUtils.isNotBlank(planName)) {
                queryWrapper.apply("EXISTS (SELECT 1 FROM pub_wayline_job_plan_df p WHERE p.plan_id = wayline_job.plan_id " +
                        "AND p.workspace_id = wayline_job.workspace_id AND p.name LIKE {0})", "%" + planName + "%");
            }
        }
        // 动态添加 taskType 条件（精确匹配）
        if (map != null && map.containsKey("taskType")) {
            String taskType = map.get("taskType").toString();
            if (com.dji.sample.center.utils.StringUtils.isNotBlank(taskType)) {
                queryWrapper.eq(WaylineJobEntity::getTaskType, taskType);
            }
        }
        // 动态添加 planType 条件：通过任务关联的计划 plan_id 过滤
        if (map != null && map.containsKey("planType")) {
            String planType = map.get("planType").toString();
            if (com.dji.sample.center.utils.StringUtils.isNotBlank(planType)) {
                queryWrapper.apply("EXISTS (SELECT 1 FROM pub_wayline_job_plan_df p WHERE p.plan_id = wayline_job.plan_id " +
                        "AND p.workspace_id = wayline_job.workspace_id AND p.plan_type = {0})", Integer.valueOf(planType));
            }
        }
        // 动态添加任务时间范围条件，按任务开始时间筛选
        if (map != null && map.containsKey("startTime")) {
            String startTime = map.get("startTime").toString();
            if (com.dji.sample.center.utils.StringUtils.isNotBlank(startTime)) {
                queryWrapper.ge(WaylineJobEntity::getBeginTime, parseQueryTime(startTime));
            }
        }
        if (map != null && map.containsKey("endTime")) {
            String endTime = map.get("endTime").toString();
            if (com.dji.sample.center.utils.StringUtils.isNotBlank(endTime)) {
                queryWrapper.le(WaylineJobEntity::getBeginTime, parseQueryTime(endTime));
            }
        }
        // 动态添加任务模式条件：0普通模式，1蛙跳模式
        if (map != null && map.containsKey("taskMode")) {
            String taskMode = map.get("taskMode").toString();
            if (com.dji.sample.center.utils.StringUtils.isNotBlank(taskMode)) {
                queryWrapper.eq(WaylineJobEntity::getFrogJumpMode, "1".equals(taskMode));
            }
        }
        // 排序
        queryWrapper.orderByDesc(WaylineJobEntity::getId);
        // 执行分页查询
        Page<WaylineJobEntity> pageData = mapper.selectPage(
                new Page<WaylineJobEntity>(page, pageSize),
                queryWrapper);

        List<WaylineJobDTO> records = pageData.getRecords()
                .stream()
                .map(this::entity2Dto)
                .collect(Collectors.toList());

        fillPlanStepInfo(records);

        return new PaginationData<WaylineJobDTO>(records,
                new Pagination(pageData.getCurrent(), pageData.getSize(), pageData.getTotal()));
    }

    /**
     * 多航线计划的任务列表需要展示"第几条航线/共几条"。
     * 单航线计划不写 step 表，对应记录保持 null，前端按原有方式展示。
     */
    private void fillPlanStepInfo(List<WaylineJobDTO> records) {
        List<String> jobIds = records.stream()
                .map(WaylineJobDTO::getJobId)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
        if (jobIds.isEmpty()) {
            return;
        }
        List<PlanWaylineStepEntity> steps = planWaylineStepMapper.selectList(
                new LambdaQueryWrapper<PlanWaylineStepEntity>()
                        .in(PlanWaylineStepEntity::getJobId, jobIds));
        if (steps.isEmpty()) {
            return;
        }
        Map<String, Integer> totalByPlan = new HashMap<>();
        Map<String, Boolean> heldByPlan = new HashMap<>();
        for (PlanWaylineStepEntity step : planWaylineStepMapper.selectList(
                new LambdaQueryWrapper<PlanWaylineStepEntity>()
                        .in(PlanWaylineStepEntity::getPlanId,
                                steps.stream().map(PlanWaylineStepEntity::getPlanId)
                                        .distinct().collect(Collectors.toList())))) {
            totalByPlan.merge(step.getPlanId(), 1, Integer::sum);
            if (PlanWaylineStepEntity.HOLD.equals(step.getStatus())) {
                heldByPlan.put(step.getPlanId(), true);
            }
        }
        Map<String, PlanWaylineStepEntity> stepByJob = new HashMap<>();
        for (PlanWaylineStepEntity step : steps) {
            stepByJob.put(step.getJobId(), step);
        }
        for (WaylineJobDTO dto : records) {
            PlanWaylineStepEntity step = stepByJob.get(dto.getJobId());
            if (step != null) {
                dto.setPlanStepSeq(step.getSeq());
                dto.setPlanStepTotal(totalByPlan.get(step.getPlanId()));
                dto.setPlanRunId(step.getRunId());
                dto.setPlanId(step.getPlanId());
                dto.setPlanHeld(Boolean.TRUE.equals(heldByPlan.get(step.getPlanId())));
            }
        }
    }

    private Long parseQueryTime(String value) {
        try {
            return java.time.LocalDateTime.parse(value, java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                    .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        } catch (java.time.format.DateTimeParseException exception) {
            return Long.parseLong(value);
        }
    }

    private WaylineJobEntity dto2Entity(WaylineJobDTO dto) {
        WaylineJobEntity.WaylineJobEntityBuilder builder = WaylineJobEntity.builder();
        if (dto == null) {
            return builder.build();
        }
        if (Objects.nonNull(dto.getBeginTime())) {
            builder.beginTime(dto.getBeginTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        }
        if (Objects.nonNull(dto.getEndTime())) {
            builder.endTime(dto.getEndTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        }
        if (Objects.nonNull(dto.getExecuteTime())) {
            builder.executeTime(dto.getExecuteTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        }
        if (Objects.nonNull(dto.getCompletedTime())) {
            builder.completedTime(dto.getCompletedTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        }
        return builder.status(dto.getStatus())
                .mediaCount(dto.getMediaCount())
                .frogJumpMode(dto.getFrogJumpMode())
                .name(dto.getJobName())
                .errorCode(dto.getCode())
                .jobId(dto.getJobId())
                .fileId(dto.getFileId())
                .dockSn(dto.getDockSn())
                .workspaceId(dto.getWorkspaceId())
                .taskType(Optional.ofNullable(dto.getTaskType()).map(TaskTypeEnum::getType).orElse(null))
                .waylineType(Optional.ofNullable(dto.getWaylineType()).map(WaylineTypeEnum::getValue).orElse(null))
                .username(dto.getUsername())
                .rthAltitude(dto.getRthAltitude())
                .outOfControlAction(Optional.ofNullable(dto.getOutOfControlAction())
                        .map(OutOfControlActionEnum::getAction).orElse(null))
                .parentId(dto.getParentId())
                .build();
    }

    public WaylineJobStatusEnum getWaylineState(String dockSn) {
        Optional<DeviceDTO> dockOpt = deviceRedisService.getDeviceOnline(dockSn);
        if (dockOpt.isEmpty() || !StringUtils.hasText(dockOpt.get().getChildDeviceSn())) {
            return WaylineJobStatusEnum.UNKNOWN;
        }
        Optional<OsdDock> dockOsdOpt = deviceRedisService.getDeviceOsd(dockSn, OsdDock.class);
        Optional<OsdDockDrone> deviceOsdOpt = deviceRedisService.getDeviceOsd(dockOpt.get().getChildDeviceSn(), OsdDockDrone.class);
        if (dockOsdOpt.isEmpty() || deviceOsdOpt.isEmpty() || DockModeCodeEnum.WORKING != dockOsdOpt.get().getModeCode()) {
            return WaylineJobStatusEnum.UNKNOWN;
        }

        OsdDockDrone osdDevice = deviceOsdOpt.get();
        if (DroneModeCodeEnum.WAYLINE == osdDevice.getModeCode()
                || DroneModeCodeEnum.MANUAL == osdDevice.getModeCode()
                || DroneModeCodeEnum.TAKEOFF_AUTO == osdDevice.getModeCode()) {
            if (StringUtils.hasText(waylineRedisService.getPausedWaylineJobId(dockSn))) {
                return WaylineJobStatusEnum.PAUSED;
            }
            if (waylineRedisService.getRunningWaylineJob(dockSn).isPresent()) {
                return WaylineJobStatusEnum.IN_PROGRESS;
            }
        }
        return WaylineJobStatusEnum.UNKNOWN;
    }

    @Override
    public void updateJobIsAnalyzed(String jobId, Integer isAnalyzed) {
        if (!StringUtils.hasText(jobId)) {
            return;
        }
        WaylineJobEntity entity = mapper.selectOne(new LambdaQueryWrapper<WaylineJobEntity>()
                .eq(WaylineJobEntity::getJobId, jobId));
        if (Objects.isNull(entity)) {
            return;
        }
        entity.setIsAnalyzed(isAnalyzed);
        mapper.updateById(entity);
    }

    public WaylineJobDTO entity2Dto(WaylineJobEntity entity) {
        if (entity == null) {
            return null;
        }
//      此次任务进度大于90，无人机回巢60秒以上也判断为任务结束，兜底
        applyDockedSuccessFallback(entity);

//      如果是不停机巡检任务，已上传图片要加上
        int videoPointNum=0;
        FanWaylinePoints fanWaylinePoints = fanWaylinePointsMapper.selectOne(new LambdaQueryWrapper<FanWaylinePoints>()
                .eq(FanWaylinePoints::getJobId, entity.getJobId())
                .orderByDesc(FanWaylinePoints::getId)
                .last("LIMIT 1"));
        if(fanWaylinePoints!=null){
            Integer jobType = fanWaylinePoints.getJobType();
            if (jobType == 1 && fanWaylinePoints.getVideoFanPoints()!=null) {
//                videoPoints  可能是null
                JSONArray videoPoints = JSON.parseArray(fanWaylinePoints.getVideoFanPoints());
                videoPointNum = videoPoints.size();
            }
        }

        PubWaylineJobPlanDfEntity businessPlan = entity.getPlanId() == null ? null : pubWaylineJobPlanDfMapper.selectOne(
                new LambdaQueryWrapper<PubWaylineJobPlanDfEntity>()
                        .eq(PubWaylineJobPlanDfEntity::getPlanId, entity.getPlanId())
                        .eq(PubWaylineJobPlanDfEntity::getWorkspaceId, entity.getWorkspaceId()));
        WaylineJobDTO.WaylineJobDTOBuilder builder = WaylineJobDTO.builder()
                .planType(businessPlan == null ? null : businessPlan.getPlanType())
                .jobId(entity.getJobId())
                .jobName(entity.getName())
                .fileId(entity.getFileId())
                .fileName(waylineFileService.getWaylineByWaylineId(entity.getWorkspaceId(), entity.getFileId())
                        .orElse(new GetWaylineListResponse()).getName())
                .dockSn(entity.getDockSn())
                .dockName(deviceService.getDeviceBySn(entity.getDockSn())
                        .orElse(DeviceDTO.builder().build()).getNickname())
                .username(entity.getUsername())
                .workspaceId(entity.getWorkspaceId())
                .status(WaylineJobStatusEnum.IN_PROGRESS.getVal() == entity.getStatus() &&
                        entity.getJobId().equals(waylineRedisService.getPausedWaylineJobId(entity.getDockSn())) ?
                                WaylineJobStatusEnum.PAUSED.getVal() : entity.getStatus())
                .code(entity.getErrorCode())
                .beginTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(entity.getBeginTime()), ZoneId.systemDefault()))
                .endTime(Objects.nonNull(entity.getEndTime()) ?
                        LocalDateTime.ofInstant(Instant.ofEpochMilli(entity.getEndTime()), ZoneId.systemDefault()) : null)
                .executeTime(Objects.nonNull(entity.getExecuteTime()) ?
                        LocalDateTime.ofInstant(Instant.ofEpochMilli(entity.getExecuteTime()), ZoneId.systemDefault()) : null)
                .completedTime(WaylineJobStatusEnum.find(entity.getStatus()).getEnd() ?
                        LocalDateTime.ofInstant(Instant.ofEpochMilli(entity.getUpdateTime()), ZoneId.systemDefault()) : null)
                .taskType(TaskTypeEnum.find(entity.getTaskType()))
                .waylineType(WaylineTypeEnum.find(entity.getWaylineType()))
                .rthAltitude(entity.getRthAltitude())
                .outOfControlAction(OutOfControlActionEnum.find(entity.getOutOfControlAction()))
                .mediaCount(entity.getMediaCount())
                .frogJumpMode(Boolean.TRUE.equals(entity.getFrogJumpMode()))
                .savedCount(videoPointNum);

        if (Objects.nonNull(entity.getEndTime())) {
            builder.endTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(entity.getEndTime()), ZoneId.systemDefault()));
        }
        if (WaylineJobStatusEnum.IN_PROGRESS.getVal() == entity.getStatus()) {
            builder.progress(waylineRedisService.getRunningWaylineJob(entity.getDockSn())
                    .map(EventsReceiver::getOutput)
                    .map(FlighttaskProgress::getProgress)
                    .map(FlighttaskProgressData::getPercent)
                    .orElse(null));
        }

        // sync the number of media files
        String key = RedisConst.MEDIA_HIGHEST_PRIORITY_PREFIX + entity.getDockSn();
        String countKey = RedisConst.MEDIA_FILE_PREFIX + entity.getDockSn();
        Object mediaFileCount = RedisOpsUtils.hashGet(countKey, entity.getJobId());
        int dbUploadedSize = fileMapper.countUploadedFiles(entity.getWorkspaceId(), entity.getJobId());


        if (Objects.nonNull(mediaFileCount)) {
            int uploadedCount = dbUploadedSize + videoPointNum;
            syncUnderReportedMediaCount(entity, builder, uploadedCount);
            builder.uploadedCount(uploadedCount)
                    .uploading(RedisOpsUtils.checkExist(key) && entity.getJobId().equals(((MediaFileCountDTO)RedisOpsUtils.get(key)).getJobId()));
            return builder.build();
        }

        int uploadedSize = dbUploadedSize;
        syncUnderReportedMediaCount(entity, builder, uploadedSize);
        if (entity.getMediaCount() == 0) {
            return uploadedSize > 0 ? builder.uploadedCount(uploadedSize).build() : builder.build();
        }
        // All media for this job have been uploaded.
        if (uploadedSize >= entity.getMediaCount()) {
            return builder.uploadedCount(uploadedSize).build();
        }
        RedisOpsUtils.hashSet(countKey, entity.getJobId(),
                MediaFileCountDTO.builder()
                        .jobId(entity.getJobId())
                        .mediaCount(entity.getMediaCount())
                        .uploadedCount(uploadedSize).build());
        return builder.uploadedCount(uploadedSize).build();
    }

    private void syncUnderReportedMediaCount(WaylineJobEntity entity, WaylineJobDTO.WaylineJobDTOBuilder builder, int uploadedCount) {
        if (Objects.isNull(entity.getMediaCount()) || uploadedCount <= entity.getMediaCount()) {
            return;
        }
        boolean updated = this.updateJob(WaylineJobDTO.builder()
                .jobId(entity.getJobId())
                .mediaCount(uploadedCount)
                .build());
        if (updated) {
            log.info("媒体总数少报，已按实际上传数修正: jobId={}, 原总数={}, 实际上传={}",
                    entity.getJobId(), entity.getMediaCount(), uploadedCount);
            entity.setMediaCount(uploadedCount);
            builder.mediaCount(uploadedCount);
            // 修正结果同步推送前端，避免 OK 丢失等场景下媒体数/上传状态只能刷新页面才更新
            webSocketMessageService.sendBatch(entity.getWorkspaceId(), UserTypeEnum.WEB.getVal(),
                    BizCodeEnum.FILE_UPLOAD_CALLBACK.getCode(),
                    MediaFileCountDTO.builder().jobId(entity.getJobId())
                            .mediaCount(uploadedCount).uploadedCount(uploadedCount).build());
        }
    }

    private void applyDockedSuccessFallback(WaylineJobEntity entity) {
        if (WaylineJobStatusEnum.IN_PROGRESS.getVal() != entity.getStatus()
                || !StringUtils.hasText(entity.getDockSn())
                || !StringUtils.hasText(entity.getJobId())) {
            return;
        }

        String fallbackKey = WAYLINE_DOCK_FALLBACK_PREFIX + entity.getDockSn() + RedisConst.DELIMITER + entity.getJobId();
        Optional<EventsReceiver<FlighttaskProgress>> runningJobOpt = waylineRedisService.getRunningWaylineJob(entity.getDockSn());
        Integer progress = runningJobOpt
                .map(EventsReceiver::getOutput)
                .map(FlighttaskProgress::getProgress)
                .map(FlighttaskProgressData::getPercent)
                .orElse(null);
        Optional<OsdDock> dockOsdOpt = deviceRedisService.getDeviceOsd(entity.getDockSn(), OsdDock.class);

        if (Objects.isNull(progress)
                || progress < DOCK_FALLBACK_PROGRESS_THRESHOLD
                || dockOsdOpt.isEmpty()
                || !Boolean.TRUE.equals(dockOsdOpt.get().getDroneInDock())) {
            redisUtils.delete(fallbackKey);
            return;
        }

        long now = System.currentTimeMillis();
        Object firstDockedValue = redisUtils.get(fallbackKey);
        if (Objects.isNull(firstDockedValue)) {
            redisUtils.set(fallbackKey, String.valueOf(now));
            return;
        }

        long firstDockedTime;
        try {
            firstDockedTime = Long.parseLong(String.valueOf(firstDockedValue));
        } catch (NumberFormatException e) {
            redisUtils.set(fallbackKey, String.valueOf(now));
            return;
        }

        if (now - firstDockedTime < DOCK_FALLBACK_CONFIRM_MILLIS) {
            return;
        }

        // 断点仍存在说明任务实际是被打断的（中断终态事件丢失），标记为中断以保留断点续飞，不能误标完成
        boolean interruptedJob = waylineRedisService.getWaylineJobBreakpoint(entity.getJobId()).isPresent();
        WaylineJobStatusEnum fallbackStatus = interruptedJob ? WaylineJobStatusEnum.INTERRUPTED : WaylineJobStatusEnum.SUCCESS;
        boolean updated = this.updateJob(WaylineJobDTO.builder()
                .jobId(entity.getJobId())
                .status(fallbackStatus.getVal())
                .completedTime(LocalDateTime.now())
                .build());
        if (updated) {
            entity.setStatus(fallbackStatus.getVal());
            entity.setCompletedTime(now);
            entity.setUpdateTime(now);
            waylineRedisService.delRunningWaylineJob(entity.getDockSn());
            redisUtils.delete(fallbackKey);
            // OK 丢失场景：兜底判定任务终结时同样消费媒体基数，否则"续飞上传中"的外部分析拦截会一直生效
            if (!interruptedJob) {
                waylineRedisService.delWaylineJobMediaBase(entity.getJobId());
            }
            log.warn("Wayline job marked {} by docked fallback. jobId={}, dockSn={}, progress={}, dockedMillis={}",
                    fallbackStatus, entity.getJobId(), entity.getDockSn(), progress, now - firstDockedTime);
        }
    }
}
