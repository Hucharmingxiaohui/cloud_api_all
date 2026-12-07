package com.dji.sample.df.cqDockDf.service;

import com.alibaba.fastjson.JSONObject;
import com.df.framework.redis.RedisUtils;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dji.sample.center.config.CenterNormalConfig;
import com.dji.sample.center.v2022.command.base.PatrolHostCommand;
import com.dji.sample.center.v2022.command.upload.PatrolStatusItem;
import com.dji.sample.center.v2022.handler.PatrolHostSocketClient;
import com.dji.sample.df.cqDockDf.dao.CqEuaPlanMapper;
import com.dji.sample.df.cqDockDf.dao.CqDockTaskRecordMapper;
import com.dji.sample.df.cqDockDf.model.entity.CqDockTaskRecordEntity;
import com.dji.sample.df.cqDockDf.model.dto.CqApiResponse;
import com.dji.sample.df.cqDockDf.model.entity.CqEuaPlanEntity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Slf4j
@Component
public class CqDockTaskStatusHandler {

    private static final String MONITOR_SET = "eua_task_status_monitor:set";
    private static final String MONITOR_HASH = "eua_task_status_monitor:hash";

    @Autowired
    private RedisUtils redisUtils;
    @Autowired
    private CqDockApiService cqDockApiService;
    @Autowired
    private CqDockPictureReportService cqDockPictureReportService;
    @Autowired
    private CqEuaPlanMapper cqEuaPlanMapper;
    @Autowired
    private PatrolHostSocketClient patrolHostSocketClient;
    @Autowired
    private CenterNormalConfig centerConfig;
    @Autowired
    private CqDockTaskRecordMapper cqDockTaskRecordMapper;
    @Autowired
    private com.dji.sample.df.centerOrdinary.dao.CenterOrdinaryTaskMapper centerPatrolTasks;
    @Autowired
    private org.springframework.beans.factory.ObjectProvider<com.dji.sample.df.cqDockDf.controller.CqDockMockController> mockController;

    public String syncResults(Long recordId) {
        CqDockTaskRecordEntity record = recordId == null ? null : cqDockTaskRecordMapper.selectById(recordId);
        boolean linkedPatrol = record != null && "PATROL".equals(record.getTaskSource()) && record.getPlanId() != null;
        return syncResults(record, !linkedPatrol && record != null && !Objects.equals(record.getReportToPatrol(), 0), !linkedPatrol);
    }

    private String syncResults(CqDockTaskRecordEntity record, boolean reportToPatrol, boolean legacy) {
        if (record == null || !Objects.equals(record.getSuccess(), 1)
                || !StringUtils.hasText(record.getBusinessId()) || !StringUtils.hasText(record.getEuaTaskId())) {
            throw new IllegalArgumentException("任务记录不存在或未成功下发，不能同步结果");
        }
        java.util.concurrent.locks.Lock lock = cqDockPictureReportService.taskLock(record.getEuaTaskId(), record.getBusinessId());
        lock.lock();
        try {
        if (cqDockTaskRecordMapper.selectById(record.getId()) == null) {
            throw new IllegalArgumentException("任务已删除，不能同步结果");
        }
        if (reportToPatrol && !StringUtils.hasText(record.getSubCode())) {
            throw new IllegalStateException("任务缺少原始站点Code，请核实原报文后补录，不能同步结果");
        }
        CqApiResponse response = cqDockApiService.taskStatus(record.getEuaTaskId());
        if (response == null || Boolean.FALSE.equals(response.getSuccess())
                || (response.getCode() != null && !Objects.equals(response.getCode(), 200))
                || !(Boolean.TRUE.equals(response.getSuccess()) || Objects.equals(response.getCode(), 200))) {
            throw new IllegalStateException("EUA任务状态查询失败，请稍后重试");
        }
        JSONObject data = response.getData();
        if (data == null || !record.getEuaTaskId().equals(data.getString("taskId"))) {
            throw new IllegalStateException("EUA任务状态返回的taskId缺失或不匹配，请核实任务");
        }
        String state = data.getString("status");
        if (state == null || !state.matches("[0-6]")) {
            throw new IllegalStateException("EUA任务状态无效，请稍后重试或核实EUA响应");
        }
        if (!"1".equals(state)) {
            String[] labels = {"待执行", "已完成", "执行中", "失败", "已下发待执行", "暂停", "终止"};
            throw new IllegalStateException("任务是" + labels[Integer.parseInt(state)] + "状态，暂时不能同步结果");
        }
        Runnable completed = () -> {
            if (reportToPatrol) {
                sendTaskStatus(record.getBusinessId(), record.getTaskName(), record.getEuaTaskId(),
                        "1", 100, null, "1", record.getSubCode());
            }
        };
        if (legacy) cqDockPictureReportService.syncResults(record, completed);
        else cqDockPictureReportService.syncResults(record, reportToPatrol, completed);
        return "已提交同步，已有图片记录和本地原图复用，重新分析；可见光分析结果等待回调";
        } finally { lock.unlock(); }
    }

    public String syncResultsAndReport(Long recordId) {
        CqDockTaskRecordEntity record = recordId == null ? null : cqDockTaskRecordMapper.selectById(recordId);
        if (record == null || !"PATROL".equals(record.getTaskSource()) || record.getPlanId() == null
                || !Objects.equals(record.getReportToPatrol(), 1)) {
            throw new IllegalArgumentException("仅上级巡视任务支持结果同步上报");
        }
        return syncResults(record, true, false);
    }

    public void startMonitoring(String taskCode, String taskName, String euaTaskId, String fixedStartTime) {
        startMonitoring(taskCode, taskName, euaTaskId, fixedStartTime, true);
    }

    public void startMonitoring(String taskCode, String taskName, String euaTaskId, String fixedStartTime, boolean reportToPatrol) {
        startMonitoring(null, taskCode, taskName, null, euaTaskId, fixedStartTime, reportToPatrol);
    }

    public void startMonitoring(Long recordId, String taskCode, String taskName, String euaBusinessId,
                                String euaTaskId, String fixedStartTime, boolean reportToPatrol) {
        if (!StringUtils.hasText(euaTaskId)) {
            log.warn("EUA任务下发成功但未返回taskId，无法启动状态查询: taskCode={}", taskCode);
            return;
        }
        Map<String, String> detail = new HashMap<>();
        String monitorKey = recordId == null ? taskCode : "record:" + recordId;
        detail.put("taskCode", taskCode);
        detail.put("taskName", taskName);
        detail.put("recordId", recordId == null ? "" : String.valueOf(recordId));
        detail.put("euaBusinessId", euaBusinessId == null ? "" : euaBusinessId);
        detail.put("euaTaskId", euaTaskId);
        detail.put("fixedStartTime", fixedStartTime);
        detail.put("reportToPatrol", String.valueOf(reportToPatrol));
        detail.put("lastState", "");
        detail.put("lastProgress", "");
        redisUtils.sSet(MONITOR_SET, monitorKey);
        redisUtils.add(MONITOR_HASH + ":" + monitorKey, detail);
        redisUtils.expire(MONITOR_HASH + ":" + monitorKey, 2 * 60 * 60L);
        log.info("开始监控EUA任务状态: taskCode={}, euaTaskId={}, reportToPatrol={}", taskCode, euaTaskId, reportToPatrol);
        try {
            Set<Object> taskCodes = redisUtils.members(MONITOR_SET);
            Map<Object, Object> storedDetail = redisUtils.getHashEntries(MONITOR_HASH + ":" + monitorKey);
            log.info("EUA任务状态监控已写入Redis: monitorSetSize={}, taskCode={}, detailKeys={}",
                    taskCodes == null ? 0 : taskCodes.size(), taskCode, storedDetail == null ? null : storedDetail.keySet());
        } catch (Exception e) {
            log.warn("EUA任务状态监控写入后读取Redis确认失败: taskCode={}", taskCode, e);
        }
    }

    @Scheduled(fixedDelay = 5000)
    public void scanTaskStatus() {
        try {
            Set<Object> taskCodes = redisUtils.members(MONITOR_SET);
            if (taskCodes == null || taskCodes.isEmpty()) {
                return;
            }
            log.info("扫描EUA任务状态监控列表: count={}, taskCodes={}", taskCodes.size(), taskCodes);
            for (Object taskCodeObj : taskCodes) {
                if (taskCodeObj != null) {
                    processTaskStatus(taskCodeObj.toString());
                }
            }
        } catch (Exception e) {
            log.error("扫描EUA任务状态失败", e);
        }
    }

    private void processTaskStatus(String monitorKey) {
        Map<Object, Object> raw = redisUtils.getHashEntries(MONITOR_HASH + ":" + monitorKey);
        if (raw == null || raw.isEmpty()) {
            log.warn("EUA任务状态监控详情不存在，移除监控任务: monitorKey={}", monitorKey);
            redisUtils.remove(MONITOR_SET, monitorKey);
            return;
        }

        Map<String, String> detail = toStringMap(raw);
        String taskCode = detail.getOrDefault("taskCode", monitorKey);
        String euaTaskId = detail.get("euaTaskId");
        if (!StringUtils.hasText(euaTaskId)) {
            log.warn("EUA任务状态监控缺少euaTaskId，跳过本轮查询: taskCode={}, detail={}", taskCode, detail);
            return;
        }
        java.util.concurrent.locks.Lock lock = cqDockPictureReportService.taskLock(euaTaskId, taskCode);
        lock.lock();
        try {
            Long recordId = parseLong(detail.get("recordId"));
            if (recordId != null && cqDockTaskRecordMapper.selectCount(new LambdaQueryWrapper<CqDockTaskRecordEntity>()
                    .eq(CqDockTaskRecordEntity::getId, recordId)
                    .eq(CqDockTaskRecordEntity::getEuaTaskId, euaTaskId)) != 1) {
                removeMonitorKey(monitorKey);
                log.info("EUA监控任务记录不存在或不唯一，忽略旧监控：taskCode={}", taskCode);
                return;
            }
            redisUtils.expire(MONITOR_HASH + ":" + monitorKey, 2 * 60 * 60L);
            com.dji.sample.df.cqDockDf.controller.CqDockMockController mock = mockController == null ? null : mockController.getIfAvailable();
            if (mock != null && mock.isMissingInternalTask(euaTaskId)) {
                removeMonitorKey(monitorKey);
                log.warn("EUA内部mock任务重启后已失效，停止状态监控，不重新下发：taskCode={}, euaTaskId={}", taskCode, euaTaskId);
                return;
            }
            log.info("准备查询EUA任务状态: taskCode={}, euaTaskId={}, lastState={}, lastProgress={}",
                    taskCode, euaTaskId, detail.get("lastState"), detail.get("lastProgress"));
            CqApiResponse response = cqDockApiService.taskStatus(euaTaskId);
            if (response == null || Boolean.FALSE.equals(response.getSuccess())
                    || (response.getCode() != null && !Objects.equals(response.getCode(), 200))
                    || !(Boolean.TRUE.equals(response.getSuccess()) || Objects.equals(response.getCode(), 200))) {
                log.warn("EUA任务状态查询失败: taskCode={}, euaTaskId={}, msg={}", taskCode, euaTaskId, response == null ? null : response.getMsg());
                return;
            }

            JSONObject data = response.getData();
            if (data == null || !Objects.equals(euaTaskId, data.getString("taskId"))) {
                log.warn("EUA状态响应任务ID不匹配，忽略: taskCode={}, euaBusinessId={}, euaTaskId={}",
                        taskCode, detail.get("euaBusinessId"), euaTaskId);
                return;
            }
            String euaStatus = extractStatus(data);
            String mappedState = mapEuaState(euaStatus);
            if (mappedState == null) {
                log.warn("未知EUA任务状态，保留监控重试: taskCode={}, status={}", taskCode, euaStatus);
                return;
            }
            int progress = extractProgress(data, mappedState);
            CqDockTaskRecordEntity record = recordId == null
                    ? cqDockTaskRecordMapper.selectOne(new LambdaQueryWrapper<CqDockTaskRecordEntity>()
                    .eq(CqDockTaskRecordEntity::getBusinessId, taskCode).eq(CqDockTaskRecordEntity::getEuaTaskId, euaTaskId))
                    : cqDockTaskRecordMapper.selectOne(new LambdaQueryWrapper<CqDockTaskRecordEntity>()
                    .eq(CqDockTaskRecordEntity::getId, recordId).eq(CqDockTaskRecordEntity::getEuaTaskId, euaTaskId));
            if (record == null || !Objects.equals(taskCode, record.getBusinessId())
                    || !Objects.equals(euaTaskId, record.getEuaTaskId())) {
                log.warn("EUA任务历史不完整，缺少匹配的任务记录，跳过上报: taskCode={}, euaTaskId={}", taskCode, euaTaskId);
                return;
            }
            boolean reportToPatrol = !Objects.equals(record.getReportToPatrol(), 0);
            if (centerPatrolTasks.pendingEuaDispatch(record.getId()) > 0) {
                log.info("上级EUA执行关联尚未提交，保留状态监控等待下次处理，任务编码={}，执行ID={}", taskCode, euaTaskId);
                return;
            }
            com.dji.sample.df.centerOrdinary.CenterOrdinaryTaskEntity upper = centerPatrolTasks.findEuaRecord(record.getId());
            if (upper != null && (!Objects.equals(euaTaskId, upper.getEuaTaskId())
                    || !("DISPATCHED".equals(upper.getStatus()) || "COMPLETED".equals(upper.getStatus())
                    || "FAILED".equals(upper.getStatus())))) {
                log.info("上级EUA执行真实ID或下发状态尚未确认，保留监控延后处理，不重新下发: taskCode={}, euaRecordId={}, euaTaskId={}, upperStatus={}",
                        taskCode, record.getId(), euaTaskId, upper.getStatus());
                return;
            }
            if (reportToPatrol && !StringUtils.hasText(record.getSubCode())) {
                log.warn("EUA任务历史不完整，缺少原始站点Code，跳过Type41/61上报，需核实原报文后人工补录: taskCode={}, euaTaskId={}", taskCode, euaTaskId);
                return;
            }
            log.info("EUA任务状态查询结果: taskCode={}, euaTaskId={}, euaStatus={}, mappedState={}, progress={}, reportToPatrol={}, data={}",
                    taskCode, euaTaskId, euaStatus, mappedState, progress, reportToPatrol, data);
            if (reportToPatrol) {
                sendTaskStatus(taskCode, detail.get("taskName"), euaTaskId, mappedState, progress,
                        detail.get("fixedStartTime"), euaStatus, record.getSubCode());
            }
            log.info("准备更新EUA任务状态监控进度: taskCode={}, mappedState={}, progress={}", taskCode, mappedState, progress);
            redisUtils.addOneValue(MONITOR_HASH + ":" + monitorKey, "lastState", mappedState);
            redisUtils.addOneValue(MONITOR_HASH + ":" + monitorKey, "lastProgress", String.valueOf(progress));
            log.info("EUA任务状态监控进度更新完成: taskCode={}, mappedState={}, progress={}", taskCode, mappedState, progress);

            if (isTerminalEuaStatus(euaStatus)) {
                log.info("EUA任务进入终态处理: taskCode={}, euaTaskId={}, euaStatus={}, reportToPatrol={}",
                        taskCode, euaTaskId, euaStatus, reportToPatrol);
                boolean processed;
                if (reportToPatrol) {
                    processed = cqDockPictureReportService.fetchSaveAndReport(taskCode, detail.get("taskName"), euaTaskId);
                } else {
                    processed = cqDockPictureReportService.fetchSaveAndAnalyseOnly(taskCode, detail.get("taskName"), euaTaskId);
                }
                if (!processed) return;
                String analysis = cqDockPictureReportService.analysisSummary(taskCode, euaTaskId);
                boolean success = "1".equals(euaStatus) && !cqDockPictureReportService.hasAnalysisFailures(taskCode, euaTaskId);
                String message = "EUA执行终态=" + euaStatus + "；" + analysis;
                centerPatrolTasks.euaTerminal(record.getId(), euaTaskId,
                        success ? "COMPLETED" : "FAILED", message);
                if (!reportToPatrol || record.getPlanId() != null) {
                    updateEuaPlanExecuteStatus(record, success, message);
                }
                removeMonitorKey(monitorKey);
                log.info("EUA任务已结束，停止状态监控: taskCode={}, euaTaskId={}, euaStatus={}, state={}",
                        taskCode, euaTaskId, euaStatus, mappedState);
            }
        } catch (Exception e) {
            log.error("处理EUA任务状态失败: taskCode={}, euaTaskId={}", taskCode, euaTaskId, e);
        } finally { lock.unlock(); }
    }

    public void removeMonitoring(String taskCode) {
        Set<Object> keys = redisUtils.members(MONITOR_SET);
        if (keys != null) for (Object key : keys) {
            Map<Object, Object> detail = redisUtils.getHashEntries(MONITOR_HASH + ":" + key);
            if (detail != null && Objects.equals(taskCode, detail.get("taskCode"))) removeMonitorKey(key.toString());
        }
        removeMonitorKey(taskCode);
    }

    public void removeMonitoring(Long recordId, String euaTaskId) {
        Set<Object> keys=redisUtils.members(MONITOR_SET);
        if (keys==null) return;
        for (Object key:keys) {
            Map<Object,Object> detail=redisUtils.getHashEntries(MONITOR_HASH+":"+key);
            if (detail!=null && Objects.equals(String.valueOf(recordId),Objects.toString(detail.get("recordId"),null))
                    && Objects.equals(euaTaskId,detail.get("euaTaskId"))) removeMonitorKey(key.toString());
        }
    }

    private void removeMonitorKey(String taskCode) {
        redisUtils.remove(MONITOR_SET, taskCode);
        redisUtils.delete(MONITOR_HASH + ":" + taskCode);
        Set<Object> members = redisUtils.members(MONITOR_SET);
        Map<Object, Object> detail = redisUtils.getHashEntries(MONITOR_HASH + ":" + taskCode);
        if ((members != null && members.contains(taskCode)) || (detail != null && !detail.isEmpty())) {
            throw new IllegalStateException("监控清理未确认，请重试删除");
        }
    }

    private Map<String, String> toStringMap(Map<Object, Object> raw) {
        Map<String, String> result = new HashMap<>();
        for (Map.Entry<Object, Object> entry : raw.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                result.put(entry.getKey().toString(), entry.getValue().toString());
            }
        }
        return result;
    }

    private Long parseLong(String value) {
        try { return StringUtils.hasText(value) ? Long.valueOf(value) : null; }
        catch (NumberFormatException ignored) { return null; }
    }

    private void updateEuaPlanExecuteStatus(CqDockTaskRecordEntity record, boolean success, String message) {
        String taskCode = record.getBusinessId();
        if (!StringUtils.hasText(taskCode)) {
            return;
        }
        CqEuaPlanEntity plan = record.getPlanId() != null ? cqEuaPlanMapper.selectById(record.getPlanId())
                : cqEuaPlanMapper.selectOne(new LambdaQueryWrapper<CqEuaPlanEntity>()
                .eq(CqEuaPlanEntity::getLastTaskCode, taskCode)
                .last("LIMIT 1"));
        if (plan == null) {
            return;
        }
        cqEuaPlanMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<CqEuaPlanEntity>()
                .eq(CqEuaPlanEntity::getId, plan.getId())
                .eq(CqEuaPlanEntity::getLastTaskCode, taskCode)
                .set(CqEuaPlanEntity::getLastExecuteStatus, success ? 1 : 0)
                .set(CqEuaPlanEntity::getLastExecuteMsg, message)
                .set(CqEuaPlanEntity::getUpdateTime, new Date()));
    }

    private String extractStatus(JSONObject data) {
        if (data == null) {
            return null;
        }
        String status = data.getString("status");
        return status == null ? null : status.trim();
    }

    private int extractProgress(JSONObject data, String mappedState) {
        if ("1".equals(mappedState)) {
            return 100;
        }
        if ("2".equals(mappedState)) {
            return 10;
        }
        if ("3".equals(mappedState)|| "4".equals(mappedState)|| "5".equals(mappedState)|| "6".equals(mappedState)) {
            return 0;
        }
        return 0;
    }

    private String mapEuaState(String status) {
        if (!StringUtils.hasText(status)) {
            return null;
        }
        String value = status.trim();
        if ("0".equals(value)) {
            return "5";
        }
        if ("1".equals(value)) {
            return "1";
        }
        if ("2".equals(value)) {
            return "2";
        }
        if ("3".equals(value)) {
            return "6";
        }
        if ("4".equals(value)) {
            return "5";
        }
        if ("5".equals(value)) {
            return "3";
        }
        if ("6".equals(value)) {
            return "4";
        }
        return null;
    }

    private boolean isTerminalEuaStatus(String status) {
        if (!StringUtils.hasText(status)) {
            return false;
        }
        String value = status.trim();
        return "1".equals(value) || "3".equals(value) || "6".equals(value);
    }

    private void sendTaskStatus(String taskCode, String taskName, String euaTaskId, String mappedState,
                                int progress, String fixedStartTime, String euaStatus, String subCode) {
        PatrolStatusItem item = new PatrolStatusItem();
        item.setTask_patrolled_id(euaTaskId);
        item.setTask_name(taskName);
        item.setTask_code(taskCode);
        item.setTask_state(mappedState);
        item.setStart_time(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
        item.setPlan_start_time(fixedStartTime);
        item.setTask_progress(progress+"%");
        item.setTask_estimated_time(calculateEstimatedTime(progress));
        item.setDescription(buildDescription(mappedState, progress, euaStatus));

        List<PatrolStatusItem> items = new ArrayList<>();
        items.add(item);
        PatrolHostCommand commandData = new PatrolHostCommand();
        commandData.addItems(items);
        commandData.setSendCode(centerConfig.getStationCode());
        commandData.setReceiveCode(centerConfig.getServerCode());
        commandData.setType("41");
        commandData.setCode(subCode);
        boolean sendSuccess = patrolHostSocketClient.sendCommand(commandData, PatrolStatusItem.class);
        if (sendSuccess) {
            log.info("上报EUA任务状态成功: taskCode={}, euaTaskId={}, euaStatus={}, state={}, progress={}%",
                    taskCode, euaTaskId, euaStatus, mappedState, progress);
        } else {
            log.warn("上报EUA任务状态失败，TCP可能未连接: taskCode={}, euaTaskId={}, euaStatus={}, state={}, progress={}%",
                    taskCode, euaTaskId, euaStatus, mappedState, progress);
            throw new IllegalStateException("EUA任务状态上报失败，请检查上级连接后重试同步");
        }
    }

    private String buildDescription(String mappedState, int progress, String euaStatus) {
        if ("1".equals(mappedState)) {
            return "完成任务巡检";
        }
        if ("3".equals(mappedState)) {
            return "巡检任务已暂停";
        }
        if ("4".equals(mappedState)) {
            return "巡检任务已终止";
        }
        if ("5".equals(mappedState)) {
            if ("4".equals(euaStatus)) {
                return "巡检任务已下发到机场，待执行";
            }
            return "巡检任务待执行";
        }
        if ("6".equals(mappedState)) {
            return "巡检任务失败";
        }
        return "正在进行巡视，已完成" + progress + "%的巡视任务";
    }

    private String calculateEstimatedTime(int progress) {
        if (progress >= 100) {
            return "00:00:00";
        }
        int remainingSeconds = (int) ((100 - progress) / 100.0 * 25 * 60);
        return String.format("%02d:%02d:%02d", remainingSeconds / 3600,
                (remainingSeconds % 3600) / 60, remainingSeconds % 60);
    }
}
