package com.dji.sample.df.cqDockDf.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.dji.sample.center.entity.UniPoint;
import com.dji.sample.df.cqDockDf.dao.CqDockTaskPictureMapper;
import com.dji.sample.df.cqDockDf.dao.CqDockTaskRecordMapper;
import com.dji.sample.df.cqDockDf.dao.CqEuaPlanMapper;
import com.dji.sample.df.cqDockDf.model.dto.CqDockTaskDispatchResult;
import com.dji.sample.df.cqDockDf.model.dto.CqEuaBayOption;
import com.dji.sample.df.cqDockDf.model.dto.CqEuaPlanAddRequest;
import com.dji.sample.df.cqDockDf.model.dto.CqEuaPlanPageRequest;
import com.dji.sample.df.cqDockDf.model.dto.CqEuaPlanUpdateRequest;
import com.dji.sample.df.cqDockDf.model.dto.CqEuaTaskPictureListRequest;
import com.dji.sample.df.cqDockDf.model.dto.CqEuaTaskRecordPageRequest;
import com.dji.sample.df.cqDockDf.model.entity.CqDockTaskPictureEntity;
import com.dji.sample.df.cqDockDf.model.entity.CqDockTaskRecordEntity;
import com.dji.sample.df.cqDockDf.model.entity.CqEuaPlanEntity;
import com.dji.sample.df.substationDf.dao.UniPointMapper2;
import com.dji.sample.df.windDf.config.FjFileConfig;
import com.dji.sample.df.windDf.utils.FileNameUtils;
import com.dji.sample.df.cqDockDf.config.CqDockProperties;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.Files;
import javax.annotation.Resource;
import org.springframework.context.annotation.Lazy;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Slf4j
@Service
public class CqEuaPlanService {

    @Resource @Lazy
    private com.dji.sample.df.centerOrdinary.CenterPatrolService centerPatrolService;
    @Resource private com.dji.sample.df.centerOrdinary.dao.CenterPatrolPlanMapper centerPlans;
    @Resource private com.dji.sample.df.centerOrdinary.dao.CenterOrdinaryTaskMapper centerTasks;
    @Resource @Lazy private CqEuaTaskDeleteService taskDeleteService;

    @Resource
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    @Resource
    private FjFileConfig fjFileConfig;

    @Resource
    private CqDockProperties cqDockProperties;

    @Resource
    private CqEuaPlanMapper cqEuaPlanMapper;

    @Resource
    private UniPointMapper2 uniPointMapper2;

    @Resource
    private CqDockTaskDispatchService cqDockTaskDispatchService;

    @Resource
    private CqDockTaskRecordMapper cqDockTaskRecordMapper;

    @Resource
    private CqDockTaskPictureMapper cqDockTaskPictureMapper;

    @Resource
    private CqEuaRoutePointService cqEuaRoutePointService;

    @Resource
    private CqDockPictureReportService pictureReportService;

    @Resource
    private com.dji.sample.wayline.dao.IWaylineFileMapper exportRoutes;

    @Resource
    private com.dji.sample.df.manageDf.dao.IWorkspaceMapperDf exportWorkspaces;

    static String beijingTime(Date date, String pattern) {
        SimpleDateFormat format = new SimpleDateFormat(pattern);
        format.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Shanghai"));
        return format.format(date);
    }

    static String platformTaskCode(Long planId, Date now) {
        return java.util.UUID.randomUUID().toString().replace("-", "");
    }

    public List<com.dji.sample.df.cqDockDf.model.dto.CqEuaPointOption> pointOptions() {
        return cqEuaRoutePointService.pointOptions();
    }

    public IPage<CqEuaPlanEntity> page(CqEuaPlanPageRequest request) {
        int page = request.getPage() == null || request.getPage() <= 0 ? 1 : request.getPage();
        int pageSize = request.getPageSize() == null || request.getPageSize() <= 0 ? 10 : request.getPageSize();
        LambdaQueryWrapper<CqEuaPlanEntity> wrapper = new LambdaQueryWrapper<CqEuaPlanEntity>()
                .like(StringUtils.hasText(request.getPlanName()), CqEuaPlanEntity::getPlanName, request.getPlanName())
                .like(StringUtils.hasText(request.getRouteName()), CqEuaPlanEntity::getRouteName, request.getRouteName())
                .orderByDesc(CqEuaPlanEntity::getCreateTime)
                .orderByDesc(CqEuaPlanEntity::getId);
        IPage<CqEuaPlanEntity> result = cqEuaPlanMapper.selectPage(new Page<>(page, pageSize), wrapper);
        List<String> taskCodes = result.getRecords().stream().map(CqEuaPlanEntity::getLastTaskCode)
                .filter(StringUtils::hasText).distinct().collect(Collectors.toList());
        if (!taskCodes.isEmpty()) {
            Map<String, String> names = new LinkedHashMap<>();
            cqDockTaskRecordMapper.selectList(new LambdaQueryWrapper<CqDockTaskRecordEntity>()
                    .in(CqDockTaskRecordEntity::getBusinessId, taskCodes)
                    .orderByDesc(CqDockTaskRecordEntity::getId))
                    .forEach(record -> names.putIfAbsent(record.getBusinessId(), record.getTaskName()));
            result.getRecords().forEach(plan -> plan.setLastTaskName(names.get(plan.getLastTaskCode())));
        }
        result.getRecords().forEach(this::populateSelection);
        result.getRecords().forEach(this::populateUpperView);
        return result;
    }

    private void populateUpperView(CqEuaPlanEntity plan) {
        if (!"PATROL".equals(plan.getPlanSource())) {
            plan.setCanDispatch(plan.getEnabled() == null || plan.getEnabled() == 1);
            plan.setCanDelete(true);
            return;
        }
        com.dji.sample.df.centerOrdinary.CenterOrdinaryTaskEntity frozen;
        try {
            List<com.dji.sample.df.centerOrdinary.CenterPatrolPlan> matches = centerPlans.findBySubAndTask(plan.getSubCode(), plan.getPatrolTaskCode());
            if (matches.size()!=1) return;
            frozen=centerPatrolService.requireEuaMappingForPage(plan,matches.get(0).getWorkspaceId());
        } catch (IllegalArgumentException e) { return; }
        com.dji.sample.df.centerOrdinary.CenterPatrolPlan upper = centerPlans.selectById(frozen.getUpperPlanId());
        plan.setUpperPlanId(upper.getId()); plan.setUpperState(upper.getIsenable()); plan.setExecutionId(upper.getExecutionId());
        plan.setScheduledTime(frozen.getScheduledTime());
        if (upper.getExecutionId() != null) {
            com.dji.sample.df.centerOrdinary.CenterOrdinaryTaskEntity task = centerTasks.selectById(upper.getExecutionId());
            if (task != null) { plan.setExecutionStatus(task.getStatus()); plan.setFixedStartTime(task.getFixedStartTime()); }
        }
        plan.setCanDispatch(centerPatrolService.canImmediate(upper));
        plan.setCanDelete(Integer.valueOf(0).equals(upper.getIsenable()));
    }

    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public CqEuaPlanEntity add(CqEuaPlanAddRequest request) {
        validatePlan(request.getPlanName(), request.getEnabled());
        CqEuaRoutePointService.Selection selection = cqEuaRoutePointService.resolveIds(request.getPointIds());
        Date now = new Date();
        CqEuaPlanEntity entity = new CqEuaPlanEntity();
        entity.setPlanSource("PLATFORM");
        entity.setPlanName(request.getPlanName().trim());
        applySelection(entity, selection);
        entity.setRemark(request.getRemark());
        entity.setEnabled(request.getEnabled() == null ? 1 : request.getEnabled());
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        cqEuaPlanMapper.insert(entity);
        return entity;
    }

    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public CqEuaPlanEntity update(CqEuaPlanUpdateRequest request) {
        if (request.getId() == null) {
            throw new IllegalArgumentException("计划ID不能为空");
        }
        CqEuaPlanEntity entity = cqEuaPlanMapper.selectById(request.getId());
        if (entity == null) {
            throw new IllegalArgumentException("计划不存在");
        }
        requirePlatformPlan(entity);
        validatePlan(request.getPlanName(), request.getEnabled());
        CqEuaRoutePointService.Selection selection = cqEuaRoutePointService.resolveIds(request.getPointIds());
        entity.setPlanName(request.getPlanName().trim());
        applySelection(entity, selection);
        entity.setRemark(request.getRemark());
        if (request.getEnabled() != null) {
            entity.setEnabled(request.getEnabled());
        }
        entity.setUpdateTime(new Date());
        cqEuaPlanMapper.updateById(entity);
        return entity;
    }

    public void delete(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("计划ID不能为空");
        }
        CqEuaPlanEntity plan = cqEuaPlanMapper.selectById(id);
        if (plan == null) return;
        if ("PATROL".equals(plan.getPlanSource())) throw new IllegalArgumentException("巡视计划请通过上级计划删除");
        requirePlatformPlan(plan); cqEuaPlanMapper.deleteById(id);
    }

    public void changePatrolState(Long id, int state, String workspace) {
        CqEuaPlanEntity plan = cqEuaPlanMapper.selectById(id);
        if (plan == null || !"PATROL".equals(plan.getPlanSource())) throw new IllegalArgumentException("巡视计划不存在");
        centerPatrolService.changeEua(plan,state,workspace);
    }

    public CqDockTaskDispatchResult executePatrol(Long id, Long expectedExecutionId, String workspace) {
        return executePatrol(id, expectedExecutionId, workspace, null);
    }

    public CqDockTaskDispatchResult executePatrol(Long id, Long expectedExecutionId, String workspace, String requestId) {
        CqEuaPlanEntity plan = cqEuaPlanMapper.selectById(id);
        if (plan == null || !"PATROL".equals(plan.getPlanSource())) throw new IllegalArgumentException("巡视计划不存在");
        com.dji.sample.df.centerOrdinary.CenterOrdinaryTaskEntity result = centerPatrolService.immediateEua(plan,expectedExecutionId,workspace,requestId);
        CqDockTaskDispatchResult response = new CqDockTaskDispatchResult();
        response.setTaskCode(result == null ? plan.getPatrolTaskCode() : result.getTaskCode());
        response.setTaskName(result == null ? plan.getPlanName() : result.getTaskName());
        response.setEuaTaskId(result == null ? null : result.getEuaTaskId()); response.setSuccess(result != null);
        response.setResponseMsg(result == null ? "立即下发未确认，禁止重复重试" : "已创建立即执行记录，按定时安排消费规则处理"); return response;
    }

    public void delete(Long id, String workspace) {
        CqEuaPlanEntity plan=id==null?null:cqEuaPlanMapper.selectById(id);
        if (plan==null) throw new IllegalArgumentException("计划不存在");
        if ("PATROL".equals(plan.getPlanSource())) {
            requireWorkspace(plan.getRouteId(),workspace);
            new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                List<com.dji.sample.df.centerOrdinary.CenterPatrolPlan> linked = centerPlans.findBySubAndTask(plan.getSubCode(),plan.getPatrolTaskCode());
                for (com.dji.sample.df.centerOrdinary.CenterPatrolPlan upper : linked) {
                    if (!Objects.equals(workspace,upper.getWorkspaceId())) throw new IllegalArgumentException("无工作空间权限");
                    centerPatrolService.change(upper.getId(),2,workspace);
                }
                if (cqEuaPlanMapper.deleteById(id)!=1) throw new IllegalStateException("删除失败");
            });
            log.info("EUA巡视计划已删除：planId={}，关联未开始安排已禁用",id);
            return;
        }
        requireWorkspace(plan.getRouteId(),workspace);
        delete(id);
    }

    void requireWorkspace(String routeId, String workspace) {
        if (!StringUtils.hasText(workspace)) throw new IllegalArgumentException("请先登录工作空间");
        List<com.dji.sample.wayline.model.entity.WaylineFileEntity> linked=StringUtils.hasText(routeId)?exportRoutes.selectList(
                new LambdaQueryWrapper<com.dji.sample.wayline.model.entity.WaylineFileEntity>()
                        .eq(com.dji.sample.wayline.model.entity.WaylineFileEntity::getWaylineId,routeId).last("LIMIT 2")):java.util.Collections.emptyList();
        if (!linked.isEmpty()) {
            if (linked.size()!=1 || !workspace.equals(linked.get(0).getWorkspaceId())) throw new IllegalArgumentException("无工作空间权限或航线归属不唯一");
        } else {
            List<com.dji.sample.df.manageDf.model.entity.WorkspaceEntity> available=exportWorkspaces.selectList(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<com.dji.sample.df.manageDf.model.entity.WorkspaceEntity>().last("LIMIT 2"));
            if (available.size()!=1 || !workspace.equals(available.get(0).getWorkspaceId())) throw new IllegalArgumentException("无工作空间权限或EUA归属不唯一");
        }
    }

    public CqDockTaskDispatchResult execute(Long planId) {
        if (planId == null) {
            throw new IllegalArgumentException("计划ID不能为空");
        }
        CqEuaPlanEntity plan = cqEuaPlanMapper.selectById(planId);
        if (plan == null) {
            throw new IllegalArgumentException("计划不存在");
        }
        requirePlatformPlan(plan);
        if (plan.getEnabled() != null && plan.getEnabled() == 0) {
            throw new IllegalArgumentException("计划已停用");
        }
        if (!StringUtils.hasText(plan.getPointCodes())) {
            throw new IllegalArgumentException("请重新选择点位并保存计划");
        }
        CqEuaRoutePointService.Selection selection = cqEuaRoutePointService.resolveSnapshot(
                plan.getPointCodes(), plan.getSubCode(), plan.getRouteId(), plan.getRouteName());
        Date now = new Date();
        String taskCode = platformTaskCode(plan.getId(), now);
        String taskName = plan.getPlanName() + "_" + beijingTime(now, "yyyyMMddHHmm");
        String fixedStartTime = beijingTime(now, "yyyy-MM-dd HH:mm:ss");
        return executeLinkedPlan(plan, selection.getPointCodes(), taskCode, taskName, fixedStartTime, false);
    }

    public CqDockTaskDispatchResult executePatrolPlan(CqEuaPlanEntity plan, String fixedStartTime) {
        return executePatrolPlan(plan, fixedStartTime, record -> { });
    }

    public CqDockTaskDispatchResult executePatrolPlan(CqEuaPlanEntity plan, String fixedStartTime,
            java.util.function.Consumer<CqDockTaskRecordEntity> bindPrepared) {
        return executePatrolPlan(plan, fixedStartTime, false, bindPrepared);
    }

    public CqDockTaskDispatchResult executePatrolPlan(CqEuaPlanEntity plan, String fixedStartTime, boolean repeated,
            java.util.function.Consumer<CqDockTaskRecordEntity> bindPrepared) {
        if (!"PATROL".equals(plan.getPlanSource()) || plan.getId() == null
                || !StringUtils.hasText(plan.getPatrolTaskCode())) {
            throw new IllegalArgumentException("巡视计划来源或原始任务编码无效");
        }
        org.springframework.transaction.support.TransactionTemplate preparation =
                new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        preparation.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // Claim and task intent must commit together, before the EUA HTTP endpoint can observe them.
        CqDockTaskRecordEntity prepared = preparation.execute(status -> {
            if (!repeated) {
                int claimed = cqEuaPlanMapper.update(null,
                        new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<CqEuaPlanEntity>()
                                .eq(CqEuaPlanEntity::getId, plan.getId())
                                .isNull(CqEuaPlanEntity::getLastTaskCode)
                                .set(CqEuaPlanEntity::getLastTaskCode, plan.getPatrolTaskCode())
                                .set(CqEuaPlanEntity::getLastExecuteStatus, 2)
                                .set(CqEuaPlanEntity::getLastExecuteMsg, "下发准备已持久化，请勿重复下发；中断后需核实EUA接收情况")
                                .set(CqEuaPlanEntity::getUpdateTime, new Date()));
                if (claimed != 1) return null;
            }
            CqDockTaskRecordEntity record = cqDockTaskDispatchService.preparePatrolPlan(plan);
            bindPrepared.accept(record);
            return record;
        });
        if (prepared == null) {
            CqEuaPlanEntity existing = cqEuaPlanMapper.selectById(plan.getId());
            CqDockTaskDispatchResult result = new CqDockTaskDispatchResult();
            result.setTaskCode(plan.getPatrolTaskCode());
            result.setTaskName(plan.getPlanName());
            result.setRouteId(plan.getRouteId());
            result.setEuaTaskId(existing == null ? null : existing.getLastEuaTaskId());
            result.setSuccess(existing != null && StringUtils.hasText(existing.getLastEuaTaskId()));
            result.setResponseMsg("巡视任务已接收，不重复下发");
            return result;
        }
        return executeLinkedPlan(plan, plan.getPointCodes(), plan.getPatrolTaskCode(), plan.getPlanName(), fixedStartTime, true, prepared);
    }

    private CqDockTaskDispatchResult executeLinkedPlan(CqEuaPlanEntity plan, String snapshot, String taskCode,
            String taskName, String fixedStartTime, boolean patrol) {
        return executeLinkedPlan(plan, snapshot, taskCode, taskName, fixedStartTime, patrol, null);
    }

    private CqDockTaskDispatchResult executeLinkedPlan(CqEuaPlanEntity plan, String snapshot, String taskCode,
            String taskName, String fixedStartTime, boolean patrol, CqDockTaskRecordEntity prepared) {
        java.util.concurrent.locks.Lock lock = pictureReportService.taskLock(null, taskCode);
        lock.lock();
        try {
        Date initiatedAt = prepared == null ? new Date() : prepared.getCreateTime();
        CqDockTaskDispatchResult result;
        try {
            result = prepared != null ? cqDockTaskDispatchService.assignPreparedRecord(prepared, fixedStartTime)
                    : cqDockTaskDispatchService.dispatchLinkedPlan(snapshot, plan.getSubCode(), plan.getRouteId(),
                    taskCode, taskName, fixedStartTime, plan.getId(), patrol);
        } catch (Exception e) {
            log.error("EUA计划执行异常: planId={}, taskCode={}", plan.getId(), taskCode, e);
            result = CqDockTaskDispatchResult.failed(taskCode, taskName, null, plan.getRouteId(), e.getMessage());
        }
        plan.setLastTaskCode(taskCode);
        plan.setLastEuaTaskId(result.getEuaTaskId());
        plan.setLastExecuteTime(initiatedAt);
        plan.setLastExecuteStatus(result.isSuccess() ? 2 : 0);
        plan.setLastExecuteMsg(result.getResponseMsg());
        plan.setUpdateTime(new Date());
        // Only write execution metadata: a concurrently edited selection must not be overwritten.
        int updated = cqEuaPlanMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<CqEuaPlanEntity>()
                .eq(CqEuaPlanEntity::getId, plan.getId())
                .set(CqEuaPlanEntity::getLastTaskCode, plan.getLastTaskCode())
                .set(CqEuaPlanEntity::getLastEuaTaskId, plan.getLastEuaTaskId())
                .set(CqEuaPlanEntity::getLastExecuteTime, plan.getLastExecuteTime())
                .set(CqEuaPlanEntity::getLastExecuteStatus, plan.getLastExecuteStatus())
                .set(CqEuaPlanEntity::getLastExecuteMsg, plan.getLastExecuteMsg())
                .set(CqEuaPlanEntity::getUpdateTime, plan.getUpdateTime()));
        if (updated != 1) throw new IllegalStateException("EUA计划执行结果保存失败，请核实飞行任务记录，勿重复下发");
        return result;
        } finally { lock.unlock(); }
    }

    private void requirePlatformPlan(CqEuaPlanEntity plan) {
        if ("PATROL".equals(plan.getPlanSource())) {
            throw new IllegalArgumentException("巡视任务计划保留原始下发快照，不允许手工执行、编辑或删除");
        }
    }

    public List<CqEuaBayOption> bayOptions() {
        List<UniPoint> points = uniPointMapper2.selectList(new LambdaQueryWrapper<UniPoint>()
                .isNotNull(UniPoint::getBayId)
                .isNotNull(UniPoint::getWaylineId)
                .orderByAsc(UniPoint::getBayName)
                .orderByAsc(UniPoint::getBayId));
        Map<String, CqEuaBayOption> optionMap = new LinkedHashMap<>();
        for (UniPoint point : points) {
            if (!StringUtils.hasText(point.getBayId()) || !StringUtils.hasText(point.getWaylineId())) {
                continue;
            }
            optionMap.computeIfAbsent(point.getBayId(), bayId -> {
                CqEuaBayOption option = new CqEuaBayOption();
                option.setBayId(bayId);
                option.setBayName(StringUtils.hasText(point.getBayName()) ? point.getBayName() : bayId);
                option.setRouteId(point.getWaylineId());
                return option;
            });
        }
        return new ArrayList<>(optionMap.values());
    }

    public IPage<CqDockTaskRecordEntity> taskRecordPage(CqEuaTaskRecordPageRequest request) {
        int page = request.getPage() == null || request.getPage() <= 0 ? 1 : request.getPage();
        int pageSize = request.getPageSize() == null || request.getPageSize() <= 0 ? 10 : request.getPageSize();
        String legacyPattern = "^EUA_PLAN_" + (request.getPlanId() == null ? "[0-9]+" : request.getPlanId()) + "_[A-Za-z0-9_-]+$";
        LambdaQueryWrapper<CqDockTaskRecordEntity> wrapper = new LambdaQueryWrapper<CqDockTaskRecordEntity>()
                .and(w -> w.and(linked -> linked.isNotNull(CqDockTaskRecordEntity::getPlanId)
                                .in(CqDockTaskRecordEntity::getTaskSource, "PLATFORM", "PATROL")
                                .eq(request.getPlanId() != null, CqDockTaskRecordEntity::getPlanId, request.getPlanId()))
                        .or(legacy -> legacy.isNull(CqDockTaskRecordEntity::getPlanId)
                                .eq(CqDockTaskRecordEntity::getTaskSource, "PLATFORM")
                                .eq(CqDockTaskRecordEntity::getReportToPatrol, 0)
                                .apply("business_id REGEXP {0}", legacyPattern)))
                .like(StringUtils.hasText(request.getTaskName()), CqDockTaskRecordEntity::getTaskName, request.getTaskName())
                .like(StringUtils.hasText(request.getEuaTaskId()), CqDockTaskRecordEntity::getEuaTaskId, request.getEuaTaskId())
                .orderByDesc(CqDockTaskRecordEntity::getCreateTime)
                .orderByDesc(CqDockTaskRecordEntity::getId);
        IPage<CqDockTaskRecordEntity> result = cqDockTaskRecordMapper.selectPage(new Page<>(page, pageSize), wrapper);
        Map<Long, List<CqDockTaskRecordEntity>> byPlan = new LinkedHashMap<>();
        for (CqDockTaskRecordEntity record : result.getRecords()) {
            if (record.getPlanId() != null) {
                byPlan.computeIfAbsent(record.getPlanId(), key -> new ArrayList<>()).add(record);
                continue;
            }
            String code = record.getBusinessId();
            if (code != null && code.matches("EUA_PLAN_[0-9]+_[0-9]+(?:_[0-9a-fA-F-]{36})?")) {
                try {
                    Long planId = Long.valueOf(code.split("_")[2]);
                    byPlan.computeIfAbsent(planId, key -> new ArrayList<>()).add(record);
                } catch (NumberFormatException ignored) {
                    // 非法历史编码不关联计划。
                }
            }
        }
        if (!byPlan.isEmpty()) {
            cqEuaPlanMapper.selectBatchIds(byPlan.keySet()).forEach(plan ->
                    byPlan.get(plan.getId()).forEach(record -> record.setPlanName(plan.getPlanName())));
        }
        result.getRecords().forEach(taskDeleteService::populateDeleteView);
        return result;
    }

    public List<CqDockTaskPictureEntity> taskPictureList(CqEuaTaskPictureListRequest request) {
        if (!StringUtils.hasText(request.getBusinessId()) && !StringUtils.hasText(request.getEuaTaskId())) {
            throw new IllegalArgumentException("任务编码或EUA任务ID不能为空");
        }
        LambdaQueryWrapper<CqDockTaskPictureEntity> wrapper = new LambdaQueryWrapper<CqDockTaskPictureEntity>()
                .eq(StringUtils.hasText(request.getBusinessId()), CqDockTaskPictureEntity::getBusinessId, request.getBusinessId())
                .eq(StringUtils.hasText(request.getEuaTaskId()), CqDockTaskPictureEntity::getEuaTaskId, request.getEuaTaskId())
                .orderByAsc(CqDockTaskPictureEntity::getPointId)
                .orderByAsc(CqDockTaskPictureEntity::getPictureId)
                .orderByAsc(CqDockTaskPictureEntity::getId);
        return cqDockTaskPictureMapper.selectList(wrapper);
    }

    public org.springframework.core.io.Resource taskPictureImage(Long id, boolean analysis) {
        CqDockTaskPictureEntity row = cqDockTaskPictureMapper.selectById(id);
        if (row == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "图片记录不存在");
        }
        return taskPictureResource(row, analysis);
    }

    private org.springframework.core.io.Resource taskPictureResource(CqDockTaskPictureEntity row, boolean analysis) {
        String storedPath = analysis ? row.getAnalysisImageUrl() : row.getLocalPath();
        if (!StringUtils.hasText(storedPath) || !StringUtils.hasText(fjFileConfig.getRecfilePath())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "图片尚未生成或不可用");
        }
        try {
            Path root = Paths.get(fjFileConfig.getRecfilePath()).toRealPath();
            String value = storedPath.replace('\\', '/');
            Path path;
            if (value.startsWith("http://") || value.startsWith("https://")) {
                // 复用回调下载的结果图，不代理远程URL，避免预览触发服务端任意请求。
                String name = FileNameUtils.convertChineseToPinyinInitials(row.getPictureName());
                String analysisName = name.contains(".") ? name.replaceAll("(\\.[^.]+)$", "_analysis$1") : name + "_analysis.jpg";
                path = Paths.get(cqDockProperties.getPictureLocalPath(), row.getBusinessId(), "analysis", analysisName);
            } else {
                Path stored = Paths.get(value);
                if (stored.isAbsolute() && stored.normalize().startsWith(root)) {
                    path = stored;
                } else if (analysis) {
                    path = root.resolve(value.replaceFirst("^/+", ""));
                } else {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "原图不在图片存储目录");
                }
            }
            path = path.toRealPath();
            if (!path.startsWith(root) || !Files.isRegularFile(path)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "图片路径无效");
            }
            return new FileSystemResource(path);
        } catch (java.io.IOException | java.nio.file.InvalidPathException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "图片文件不存在", e);
        }
    }

    public Path exportTaskPictures(CqEuaTaskPictureListRequest request, String workspace) {
        if (!StringUtils.hasText(workspace)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录工作空间");
        if (request == null || (!StringUtils.hasText(request.getBusinessId()) && !StringUtils.hasText(request.getEuaTaskId()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "任务编码或EUA任务ID不能为空");
        }
        List<CqDockTaskRecordEntity> records = cqDockTaskRecordMapper.selectList(new LambdaQueryWrapper<CqDockTaskRecordEntity>()
                .eq(StringUtils.hasText(request.getBusinessId()), CqDockTaskRecordEntity::getBusinessId, request.getBusinessId())
                .eq(StringUtils.hasText(request.getEuaTaskId()), CqDockTaskRecordEntity::getEuaTaskId, request.getEuaTaskId()));
        if (records.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "任务记录不存在");
        if (records.size() != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "任务标识不唯一");
        CqDockTaskRecordEntity record = records.get(0);
        if (!StringUtils.hasText(record.getBusinessId()) || (StringUtils.hasText(request.getEuaTaskId())
                && !java.util.Objects.equals(request.getEuaTaskId(), record.getEuaTaskId()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "任务编码与EUA任务ID不匹配");
        }
        List<com.dji.sample.wayline.model.entity.WaylineFileEntity> routes = StringUtils.hasText(record.getRouteId())
                ? exportRoutes.selectList(new LambdaQueryWrapper<com.dji.sample.wayline.model.entity.WaylineFileEntity>()
                .eq(com.dji.sample.wayline.model.entity.WaylineFileEntity::getWaylineId, record.getRouteId()).last("LIMIT 2"))
                : java.util.Collections.emptyList();
        if (!routes.isEmpty()) {
            if (routes.size() != 1 || !java.util.Objects.equals(workspace, routes.get(0).getWorkspaceId())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "任务航线归属不唯一或无工作空间权限");
            }
        } else {
            List<com.dji.sample.df.manageDf.model.entity.WorkspaceEntity> available = exportWorkspaces.selectList(
                    new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<com.dji.sample.df.manageDf.model.entity.WorkspaceEntity>().last("LIMIT 2"));
            if (available.size() != 1 || !java.util.Objects.equals(workspace, available.get(0).getWorkspaceId())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无EUA任务工作空间权限或归属不唯一");
            }
        }
        // 只查询本次执行全部图片，不接收页面筛选或分页条件。
        List<CqDockTaskPictureEntity> pictures = cqDockTaskPictureMapper.selectList(new LambdaQueryWrapper<CqDockTaskPictureEntity>()
                .eq(CqDockTaskPictureEntity::getBusinessId, record.getBusinessId())
                .eq(StringUtils.hasText(record.getEuaTaskId()), CqDockTaskPictureEntity::getEuaTaskId, record.getEuaTaskId())
                .orderByAsc(CqDockTaskPictureEntity::getId));
        if (pictures.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "本次任务暂无图片，无法导出");
        pictures = new ArrayList<>(pictures);
        pictures.sort(java.util.Comparator.comparing(CqDockTaskPictureEntity::getId));
        Path zip = null;
        Long pictureId = null;
        try {
            zip = Files.createTempFile("eua-pictures-", ".zip");
            java.util.Set<String> used = new java.util.HashSet<>();
            Map<String, Integer> counts = new LinkedHashMap<>();
            String folder = "task_" + record.getId() + "/";
            log.info("EUA开始导出任务全部原图：recordId={}，图片数={}", record.getId(), pictures.size());
            try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))) {
                out.putNextEntry(new java.util.zip.ZipEntry(folder));
                out.closeEntry();
                for (CqDockTaskPictureEntity picture : pictures) {
                    pictureId = picture.getId();
                    if (!StringUtils.hasText(picture.getPointId())) throw new ResponseStatusException(HttpStatus.CONFLICT, "图片缺少点位ID");
                    if (picture.getLocalPath() != null && picture.getLocalPath().matches("(?i)^https?://.*")) {
                        throw new ResponseStatusException(HttpStatus.CONFLICT, "原图必须是受控本地文件");
                    }
                    Path original = taskPictureResource(picture, false).getFile().toPath();
                    String originalName = original.getFileName().toString();
                    int dot = originalName.lastIndexOf('.');
                    String extension = dot >= 0 ? originalName.substring(dot) : "";
                    if (!extension.isEmpty() && !extension.matches("\\.[A-Za-z0-9]+")) throw new ResponseStatusException(HttpStatus.CONFLICT, "原图扩展名无效");
                    String point = picture.getPointId().replaceAll("[^\\p{L}\\p{N}_-]", "_");
                    if (point.length() > 120) point = point.substring(0, 120);
                    String name;
                    int number = counts.getOrDefault(point.toLowerCase(java.util.Locale.ROOT), 0);
                    // 与智能分析objectId的无人机后缀_2统一；额外序号仅用于同点位多图防重。
                    do { name = point + "_2" + (++number == 1 ? "" : "_" + number) + extension; }
                    while (!used.add(name.toLowerCase(java.util.Locale.ROOT)));
                    counts.put(point.toLowerCase(java.util.Locale.ROOT), number);
                    out.putNextEntry(new java.util.zip.ZipEntry(folder + name));
                    Files.copy(original, out);
                    out.closeEntry();
                }
            }
            log.info("EUA任务原图ZIP生成完成：recordId={}，图片数={}", record.getId(), pictures.size());
            return zip;
        } catch (java.io.IOException | RuntimeException e) {
            if (zip != null) {
                try { Files.deleteIfExists(zip); }
                catch (java.io.IOException cleanup) { log.warn("EUA导出失败后临时ZIP清理失败：recordId={}", record.getId(), cleanup); }
            }
            log.warn("EUA任务原图导出失败，未发送ZIP：recordId={}，pictureId={}", record.getId(), pictureId);
            String reason = e instanceof ResponseStatusException ? ((ResponseStatusException) e).getReason() : "原图读取或ZIP生成失败";
            throw new ResponseStatusException(HttpStatus.CONFLICT, "导出失败，图片记录ID=" + pictureId + "：" + reason + "，未导出任何图片", e);
        }
    }

    private void applySelection(CqEuaPlanEntity entity, CqEuaRoutePointService.Selection selection) {
        entity.setBayId(null);
        entity.setBayName(null);
        entity.setSubCode(selection.getSubCode());
        entity.setRouteId(selection.getRouteId());
        entity.setRouteName(selection.getRouteName());
        entity.setPointCodes(selection.getPointCodes());
        entity.setPointIds(selection.getPointIds());
        entity.setPointCount(selection.getPointIds().size());
        entity.setRequiresPointSelection(false);
    }

    private void populateSelection(CqEuaPlanEntity plan) {
        plan.setPointIds(new ArrayList<>());
        plan.setPointCount(0);
        plan.setRequiresPointSelection(true);
        if (!StringUtils.hasText(plan.getPointCodes())) return;
        if ("PATROL".equals(plan.getPlanSource())) {
            plan.setPointCount(cqEuaRoutePointService.parseCodes(plan.getPointCodes()).size());
            plan.setRequiresPointSelection(false);
            return;
        }
        try {
            plan.setPointCount(cqEuaRoutePointService.parseCodes(plan.getPointCodes()).size());
            CqEuaRoutePointService.Selection selection = cqEuaRoutePointService.resolveSnapshot(
                    plan.getPointCodes(), plan.getSubCode(), plan.getRouteId(), plan.getRouteName());
            plan.setPointIds(selection.getPointIds());
            plan.setRequiresPointSelection(false);
        } catch (IllegalArgumentException e) {
            log.warn("EUA计划需重新选点: planId={}, reason={}", plan.getId(), e.getMessage());
        }
    }

    private void validatePlan(String planName, Integer enabled) {
        if (!StringUtils.hasText(planName)) {
            throw new IllegalArgumentException("计划名称不能为空");
        }
        if (planName.trim().length() > 128) throw new IllegalArgumentException("计划名称不能超过128个字符");
        if (enabled != null && enabled != 0 && enabled != 1) throw new IllegalArgumentException("启用状态无效");
    }
}
