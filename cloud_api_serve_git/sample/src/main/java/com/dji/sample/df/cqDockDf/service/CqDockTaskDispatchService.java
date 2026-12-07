package com.dji.sample.df.cqDockDf.service;

import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dji.sample.center.entity.UniPoint;
import com.dji.sample.df.cqDockDf.dao.CqDockTaskRecordMapper;
import com.dji.sample.df.cqDockDf.model.dto.CqApiResponse;
import com.dji.sample.df.cqDockDf.model.dto.CqAssignTaskRequest;
import com.dji.sample.df.cqDockDf.model.dto.CqDockTaskDispatchResult;
import com.dji.sample.df.cqDockDf.model.entity.CqDockTaskRecordEntity;
import com.dji.sample.df.substationDf.dao.UniPointMapper2;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.annotation.Resource;
import java.util.Date;
import java.util.Objects;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;

@Slf4j
@Service
public class CqDockTaskDispatchService {

    @Resource
    private UniPointMapper2 uniPointMapper2;

    @Resource
    private CqDockApiService cqDockApiService;

    @Resource
    private CqDockTaskRecordMapper cqDockTaskRecordMapper;

    @Resource
    private CqDockTaskStatusHandler cqDockTaskStatusHandler;

    @Resource
    private CqEuaRoutePointService cqEuaRoutePointService;
    @Resource
    private CqDockInfraredMockScenario infraredMockScenario;
    @Resource
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    public CqDockTaskDispatchResult dispatchPlanPoints(String snapshot, String subCode, String expectedRouteId,
                                                       String expectedRouteName, String taskCode,
                                                       String taskName, String fixedStartTime) {
        CqEuaRoutePointService.Selection selection = cqEuaRoutePointService.resolveSnapshot(
                snapshot, subCode, expectedRouteId, expectedRouteName);
        List<String> codes = cqEuaRoutePointService.parseCodes(selection.getPointCodes());
        return dispatchByPoints(String.join(",", codes), subCode, taskCode, taskName, fixedStartTime,
                false, expectedRouteId);
    }

    public CqDockTaskDispatchResult dispatchByBay(String bayId, String taskCode, String taskName,
                                                  String fixedStartTime, boolean reportToPatrol) {
        return dispatchByBay(bayId, taskCode, taskName, fixedStartTime, reportToPatrol, null);
    }

    /** Controller/legacy直传统一进入记录化派发，禁止绕过本地记录直接调用下级。 */
    public CqApiResponse dispatchDirect(CqAssignTaskRequest incoming) {
        if (incoming == null || !StringUtils.hasText(incoming.getBusinessId())
                || !StringUtils.hasText(incoming.getRouteId())) {
            throw new IllegalArgumentException("businessId和routeId不能为空");
        }
        CqDockTaskRecordEntity record = saveTaskRecord(incoming.getBusinessId(), incoming.getTaskName(), null,
                incoming.getRouteId(), null, null, "待下发", null, false, false, null, null);
        String euaBusinessId = ensureEuaBusinessId(record);
        CqAssignTaskRequest request = new CqAssignTaskRequest();
        request.setTaskName(incoming.getTaskName());
        request.setBusinessId(euaBusinessId);
        request.setRouteId(incoming.getRouteId());
        request.setDeviceIdList(incoming.getDeviceIdList());
        log.info("EUA直传统一派发: taskCode={}, euaBusinessId={}, recordId={}",
                record.getBusinessId(), euaBusinessId, record.getId());
        CqApiResponse response = sendOnce(record, request);
        boolean success = response != null && (Boolean.TRUE.equals(response.getSuccess()) || Objects.equals(response.getCode(), 200));
        String euaTaskId = extractEuaTaskId(response);
        updateTaskRecord(record, response, success, euaTaskId, response == null ? "EUA接口无响应" : response.getMsg());
        if (success) {
            cqDockTaskStatusHandler.startMonitoring(record.getId(), record.getBusinessId(), record.getTaskName(),
                    euaBusinessId, euaTaskId, null, false);
            log.info("EUA直传下发成功: taskCode={}, euaBusinessId={}, recordId={}, euaTaskId={}",
                    record.getBusinessId(), euaBusinessId, record.getId(), euaTaskId);
        } else {
            log.warn("EUA直传下发失败: taskCode={}, euaBusinessId={}, recordId={}, euaTaskId={}, msg={}",
                    record.getBusinessId(), euaBusinessId, record.getId(), euaTaskId,
                    response == null ? null : response.getMsg());
        }
        return response;
    }

    public CqDockTaskDispatchResult dispatchByBay(String bayId, String taskCode, String taskName,
                                                  String fixedStartTime, boolean reportToPatrol, String subCode) {
        subCode = StringUtils.hasText(subCode) ? subCode.trim() : null;
        if (reportToPatrol && subCode == null) {
            return CqDockTaskDispatchResult.failed(taskCode, taskName, bayId, null, "上级EUA任务缺少站点Code(subCode)，拒绝下发");
        }
        log.info("开始执行EUA任务: taskCode={}, bayId={}, taskName={}, fixedStartTime={}, reportToPatrol={}",
                taskCode, bayId, taskName, fixedStartTime, reportToPatrol);
        String routeId = resolveRouteId(bayId);
        log.info("EUA任务匹配航线: taskCode={}, bayId={}, routeId={}", taskCode, bayId, routeId);
        if (!StringUtils.hasText(routeId)) {
            String msg = "未在df_uni_point中匹配到航线";
            saveTaskRecord(taskCode, taskName, bayId, null, null, null, msg, null, false, reportToPatrol, null, subCode);
            return CqDockTaskDispatchResult.failed(taskCode, taskName, bayId, null, msg);
        }

        CqDockTaskRecordEntity record = saveTaskRecord(taskCode, taskName, bayId, routeId, null, null,
                "待下发", null, false, reportToPatrol, null, subCode);
        String euaBusinessId = ensureEuaBusinessId(record);
        CqAssignTaskRequest request = new CqAssignTaskRequest();
        request.setTaskName(taskName);
        request.setBusinessId(euaBusinessId);
        request.setRouteId(routeId);
        log.info("EUA任务准备调用下级任务下发: taskCode={}, bayId={}, routeId={}, request={}",
                taskCode, bayId, routeId, JSONObject.toJSONString(request));

        infraredMockScenario.validateDispatch(routeId, subCode);
        CqApiResponse response = sendOnce(record, request);
        boolean success = response != null && (Boolean.TRUE.equals(response.getSuccess()) || Objects.equals(response.getCode(), 200));
        String euaTaskId = extractEuaTaskId(response);
        String msg = response == null ? "EUA接口无响应" : response.getMsg();
        updateTaskRecord(record, response, success, euaTaskId, msg);

        CqDockTaskDispatchResult result = new CqDockTaskDispatchResult();
        result.setSuccess(success);
        result.setTaskCode(taskCode);
        result.setTaskName(taskName);
        result.setBayId(bayId);
        result.setRouteId(routeId);
        result.setEuaTaskId(euaTaskId);
        result.setResponseCode(response == null ? null : response.getCode());
        result.setResponseMsg(msg);

        if (success) {
            log.info("EUA任务下发成功: taskCode={}, euaBusinessId={}, bayId={}, routeId={}, euaTaskId={}, reportToPatrol={}",
                    taskCode, euaBusinessId, bayId, routeId, euaTaskId, reportToPatrol);
            cqDockTaskStatusHandler.startMonitoring(record.getId(), taskCode, taskName, euaBusinessId, euaTaskId, fixedStartTime, reportToPatrol);
        } else {
            log.error("EUA任务下发失败: taskCode={}, bayId={}, routeId={}, code={}, msg={}",
                    taskCode, bayId, routeId, response == null ? null : response.getCode(), msg);
        }
        return result;
    }

    public String resolveRouteId(String bayId) {
        if (!StringUtils.hasText(bayId)) {
            return null;
        }
        return uniPointMapper2.selectList(new LambdaQueryWrapper<UniPoint>()
                        .eq(UniPoint::getBayId, bayId)
                        .isNotNull(UniPoint::getWaylineId))
                .stream()
                .map(UniPoint::getWaylineId)
                .filter(StringUtils::hasText)
                .distinct()
                .findFirst()
                .orElse(null);
    }

    public String validatePointDispatch(String pointCodes, String subCode) {
        if (!StringUtils.hasText(subCode)) {
            throw new IllegalArgumentException("上级EUA任务缺少站点Code(subCode)，拒绝下发");
        }
        List<String> codes = normalizePointCodes(pointCodes);
        resolvePointRoute(codes, subCode.trim());
        return String.join(",", codes);
    }

    public CqDockTaskDispatchResult dispatchByPoints(String pointCodes, String subCode, String taskCode,
                                                    String taskName, String fixedStartTime, boolean reportToPatrol) {
        return dispatchByPoints(pointCodes, subCode, taskCode, taskName, fixedStartTime, reportToPatrol, null);
    }

    private CqDockTaskDispatchResult dispatchByPoints(String pointCodes, String subCode, String taskCode,
                                                    String taskName, String fixedStartTime, boolean reportToPatrol,
                                                    String expectedRouteId) {
        return dispatchByPoints(pointCodes, subCode, taskCode, taskName, fixedStartTime, reportToPatrol,
                expectedRouteId, null, reportToPatrol ? "PATROL" : "PLATFORM");
    }

    public CqDockTaskDispatchResult dispatchLinkedPlan(String snapshot, String subCode, String routeId,
            String taskCode, String taskName, String fixedStartTime, Long planId, boolean patrol) {
        return dispatchByPoints(String.join(",", cqEuaRoutePointService.parseCodes(snapshot)), subCode,
                taskCode, taskName, fixedStartTime, patrol, routeId, planId, patrol ? "PATROL" : "PLATFORM");
    }

    public CqDockTaskRecordEntity preparePatrolPlan(com.dji.sample.df.cqDockDf.model.entity.CqEuaPlanEntity plan) {
        List<String> codes = cqEuaRoutePointService.parseCodes(plan.getPointCodes());
        if (!StringUtils.hasText(plan.getSubCode()) || !Objects.equals(plan.getRouteId(), resolvePointRoute(codes, plan.getSubCode()))) {
            throw new IllegalArgumentException("巡视计划站点或航线已变化，拒绝下发");
        }
        infraredMockScenario.validateDispatch(plan.getRouteId(), plan.getSubCode());
        return saveTaskRecord(plan.getPatrolTaskCode(), plan.getPlanName(), null, plan.getRouteId(), null, null,
                "下发准备已持久化；若进程中断请核实EUA接收情况，勿重复下发", null, false, true,
                plan.getPointCodes(), plan.getSubCode(), plan.getId(), "PATROL");
    }

    private CqDockTaskDispatchResult dispatchByPoints(String pointCodes, String subCode, String taskCode,
            String taskName, String fixedStartTime, boolean reportToPatrol, String expectedRouteId,
            Long planId, String taskSource) {
        subCode = StringUtils.hasText(subCode) ? subCode.trim() : null;
        if (reportToPatrol && subCode == null) {
            return CqDockTaskDispatchResult.failed(taskCode, taskName, null, null, "上级EUA任务缺少站点Code(subCode)，拒绝下发");
        }
        List<String> codes = normalizePointCodes(pointCodes);
        String snapshot = JSONObject.toJSONString(codes);
        String routeId;
        try {
            routeId = resolvePointRoute(codes, subCode);
            if (expectedRouteId != null) {
                if (!expectedRouteId.equals(routeId)) throw new IllegalArgumentException("计划航线ID已变化，请重新选择点位并保存");
            }
        } catch (IllegalArgumentException e) {
            saveTaskRecord(taskCode, taskName, null, null, null, null, e.getMessage(), null, false, reportToPatrol, snapshot, subCode, planId, taskSource);
            return CqDockTaskDispatchResult.failed(taskCode, taskName, null, null, e.getMessage());
        }
        infraredMockScenario.validateDispatch(routeId, subCode);
        CqDockTaskRecordEntity record = saveTaskRecord(taskCode, taskName, null, routeId, null, null,
                "待下发", null, false, reportToPatrol, snapshot, subCode, planId, taskSource);
        return assignPreparedRecord(record, fixedStartTime);
    }

    public CqDockTaskDispatchResult assignPreparedRecord(CqDockTaskRecordEntity record, String fixedStartTime) {
        CqDockTaskRecordEntity stored = record.getId() == null ? null : cqDockTaskRecordMapper.selectById(record.getId());
        if (stored == null) throw new IllegalStateException("EUA准备记录不存在，禁止下发");
        record = stored;
        if (!Objects.equals(record.getEuaDispatchStarted(), 0)) {
            CqDockTaskDispatchResult existing = new CqDockTaskDispatchResult();
            existing.setTaskCode(record.getBusinessId());
            existing.setTaskName(record.getTaskName());
            existing.setRouteId(record.getRouteId());
            existing.setEuaTaskId(record.getEuaTaskId());
            existing.setSuccess(Objects.equals(record.getSuccess(), 1));
            existing.setResponseCode(record.getResponseCode());
            existing.setResponseMsg("历史或已领取执行记录（含UNKNOWN），不改号、不重新下发；" + record.getResponseMsg());
            log.warn("EUA重复执行已隔离: taskCode={}, euaBusinessId={}, recordId={}, euaTaskId={}",
                    record.getBusinessId(), record.getEuaBusinessId(), record.getId(), record.getEuaTaskId());
            return existing;
        }
        String taskCode = record.getBusinessId();
        String taskName = record.getTaskName();
        String routeId = record.getRouteId();
        String snapshot = record.getPointCodes();
        boolean reportToPatrol = !Objects.equals(record.getReportToPatrol(), 0);
        CqAssignTaskRequest request = new CqAssignTaskRequest();
        request.setTaskName(taskName);
        String euaBusinessId = ensureEuaBusinessId(record);
        request.setBusinessId(euaBusinessId);
        request.setRouteId(routeId);
        CqApiResponse response;
        try {
            response = sendOnce(record, request);
        } catch (Exception e) {
            log.error("EUA点位任务下发未确认，禁止自动重发: taskCode={}, euaBusinessId={}, pointCodes={}", taskCode, euaBusinessId, snapshot, e);
            return CqDockTaskDispatchResult.failed(taskCode, taskName, null, routeId, e.getMessage());
        }
        boolean success = response != null && (Boolean.TRUE.equals(response.getSuccess()) || Objects.equals(response.getCode(), 200));
        String euaTaskId = extractEuaTaskId(response);
        String msg = response == null ? "EUA接口无响应" : response.getMsg();
        updateTaskRecord(record, response, success, euaTaskId, msg);
        CqDockTaskDispatchResult result = new CqDockTaskDispatchResult();
        result.setSuccess(success);
        result.setTaskCode(taskCode);
        result.setTaskName(taskName);
        result.setRouteId(routeId);
        result.setEuaTaskId(euaTaskId);
        result.setResponseCode(response == null ? null : response.getCode());
        result.setResponseMsg(msg);
        if (success) {
            cqDockTaskStatusHandler.startMonitoring(record.getId(), taskCode, taskName, euaBusinessId, euaTaskId, fixedStartTime, reportToPatrol);
        }
        return result;
    }

    private List<String> normalizePointCodes(String pointCodes) {
        Set<String> codes = new LinkedHashSet<>();
        if (pointCodes != null) {
            for (String code : pointCodes.split(",")) {
                if (StringUtils.hasText(code)) {
                    codes.add(code.trim());
                }
            }
        }
        return new ArrayList<>(codes);
    }

    private String resolvePointRoute(List<String> codes, String subCode) {
        if (codes.isEmpty()) {
            throw new IllegalArgumentException("EUA任务点位不能为空");
        }
        List<UniPoint> points = uniPointMapper2.selectList(new LambdaQueryWrapper<UniPoint>()
                .in(UniPoint::getPointCode, codes)
                .eq(StringUtils.hasText(subCode), UniPoint::getSubCode, subCode));
        Map<String, UniPoint> mappings = new HashMap<>();
        for (UniPoint point : points) {
            String code = point.getPointCode();
            if (mappings.putIfAbsent(code, point) != null) {
                throw new IllegalArgumentException("EUA点位映射不唯一: " + code);
            }
        }
        String route = null;
        for (String code : codes) {
            UniPoint point = mappings.get(code);
            if (point == null) {
                throw new IllegalArgumentException("EUA点位不存在: " + code);
            }
            if (!StringUtils.hasText(point.getWaylineId())) {
                throw new IllegalArgumentException("EUA点位未配置航线: " + code);
            }
            String pointRoute = point.getWaylineId().trim();
            if (route != null && !route.equals(pointRoute)) {
                throw new IllegalArgumentException("EUA任务所有点位必须属于同一航线");
            }
            route = pointRoute;
        }
        return route;
    }

    private String extractEuaTaskId(CqApiResponse response) {
        if (response == null || response.getData() == null) {
            return null;
        }
        return response.getData().getString("taskId");
    }

    private String ensureEuaBusinessId(CqDockTaskRecordEntity record) {
        if (record.getId() == null || !StringUtils.hasText(record.getEuaBusinessId())) {
            throw new IllegalStateException("历史或未持久化EUA记录禁止补号、重新下发，请人工核验");
        }
        return record.getEuaBusinessId();
    }

    private CqApiResponse sendOnce(CqDockTaskRecordEntity record, CqAssignTaskRequest request) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("EUA准备事务尚未提交，禁止调用下级");
        }
        org.springframework.transaction.support.TransactionTemplate claim =
                new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        claim.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Boolean claimed = claim.execute(status -> cqDockTaskRecordMapper.claimDispatch(record.getId(),
                record.getEuaBusinessId()) == 1);
        if (!Boolean.TRUE.equals(claimed)) {
            throw new IllegalStateException("EUA记录已领取、历史或结果UNKNOWN，禁止重复下发，请人工核验");
        }
        log.info("EUA调用意图已提交，开始下发: taskCode={}, euaBusinessId={}, recordId={}",
                record.getBusinessId(), record.getEuaBusinessId(), record.getId());
        return cqDockApiService.assignTask(request);
    }

    private CqDockTaskRecordEntity saveTaskRecord(String taskCode, String taskName, String bayId, String routeId,
                                String euaTaskId, Integer responseCode, String responseMsg,
                                String rawResponse, boolean success, boolean reportToPatrol, String pointCodes, String subCode) {
        return saveTaskRecord(taskCode, taskName, bayId, routeId, euaTaskId, responseCode, responseMsg,
                rawResponse, success, reportToPatrol, pointCodes, subCode, null, reportToPatrol ? "PATROL" : "PLATFORM");
    }

    private CqDockTaskRecordEntity saveTaskRecord(String taskCode, String taskName, String bayId, String routeId,
            String euaTaskId, Integer responseCode, String responseMsg, String rawResponse, boolean success,
            boolean reportToPatrol, String pointCodes, String subCode, Long planId, String taskSource) {
        CqDockTaskRecordEntity record = new CqDockTaskRecordEntity();
        record.setPlanId(planId);
        record.setTaskSource(taskSource);
        record.setBusinessId(taskCode);
        record.setEuaBusinessId(taskCode != null && taskCode.matches("[0-9a-fA-F]{32}")
                ? taskCode : UUID.randomUUID().toString().replace("-", ""));
        record.setEuaDispatchStarted(0);
        record.setSubCode(subCode);
        record.setTaskName(taskName);
        record.setBayId(bayId);
        record.setPointCodes(pointCodes);
        record.setRouteId(routeId);
        record.setEuaTaskId(euaTaskId);
        record.setResponseCode(responseCode);
        record.setResponseMsg(responseMsg);
        record.setSuccess(success ? 1 : 0);
        record.setRawResponse(rawResponse);
        record.setReportToPatrol(reportToPatrol ? 1 : 0);
        Date now = new Date();
        record.setCreateTime(now);
        record.setUpdateTime(now);
        org.springframework.transaction.support.TransactionTemplate persistence =
                new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        persistence.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRED);
        Integer inserted = persistence.execute(status -> cqDockTaskRecordMapper.insert(record));
        if (inserted != 1) {
            throw new IllegalStateException("EUA任务记录保存失败");
        }
        return record;
    }

    private void updateTaskRecord(CqDockTaskRecordEntity accepted, CqApiResponse response, boolean success,
                                  String euaTaskId, String message) {
        CqDockTaskRecordEntity update = new CqDockTaskRecordEntity();
        update.setId(accepted.getId());
        update.setEuaTaskId(euaTaskId);
        update.setResponseCode(response == null ? null : response.getCode());
        update.setResponseMsg(message);
        update.setRawResponse(response == null ? null : response.getRawBody());
        update.setSuccess(success ? 1 : 0);
        update.setUpdateTime(new Date());
        if (cqDockTaskRecordMapper.updateById(update) != 1) {
            throw new IllegalStateException("EUA任务响应记录保存失败");
        }
    }
}
