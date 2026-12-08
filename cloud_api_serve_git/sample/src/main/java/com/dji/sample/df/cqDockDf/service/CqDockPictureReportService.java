package com.dji.sample.df.cqDockDf.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.df.framework.config.VTaskConfig;
import com.df.framework.utils.HttpUtils;
import com.df.server.config.AnalyseStandardConfig;
import com.df.server.dto.robotDog.AnalyseImageInfo;
import com.df.server.dto.robotDog.AnalyseParamsRecReq;
import com.df.server.dto.robotDog.AnalyseParamsReq;
import com.df.server.dto.robotDog.TaskInfo;
import com.df.server.service.his.impl.HisExePointAnalyseServiceImpl;
import com.dji.sample.center.entity.UniPoint;
import com.dji.sample.center.utils.DateUtils;
import com.dji.sample.center.utils.ftp.FtpUtils;
import com.dji.sample.center.v2022.command.base.PatrolHostCommand;
import com.dji.sample.center.v2022.command.upload.PatrolResultItem;
import com.dji.sample.center.v2022.handler.PatrolHostSocketClient;
import com.dji.sample.df.cqDockDf.config.CqDockProperties;
import com.dji.sample.df.cqDockDf.dao.CqDockTaskPictureMapper;
import com.dji.sample.df.cqDockDf.dao.CqDockTaskRecordMapper;
import com.dji.sample.df.cqDockDf.model.dto.CqApiResponse;
import com.dji.sample.df.cqDockDf.model.entity.CqDockTaskPictureEntity;
import com.dji.sample.df.cqDockDf.model.entity.CqDockTaskRecordEntity;
import com.dji.sample.df.substationDf.dao.UniPointMapper2;
import com.dji.sample.df.temperatureMeasurementDF.modol.TemResultEntity;
import com.dji.sample.df.temperatureMeasurementDF.service.TemMeasureService;
import com.dji.sample.df.windDf.config.FjFileConfig;
import com.dji.sample.df.windDf.utils.FileNameUtils;
import com.google.common.collect.Lists;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import com.google.common.util.concurrent.Striped;
import java.util.concurrent.locks.Lock;

/**
 * 重庆EUA图片处理：EUA任务完成后查图落库 -> 原图先 FTP 上传并 Type=61 上报上级巡视系统
 * -> 后续分析成功后按张增量上报分析图/测温结果。
 */
@Slf4j
@Service
public class CqDockPictureReportService {

    // Shared by manual sync, polling and MQTT; bounded instance-owned locks, not task state.
    private final Striped<Lock> taskLocks = Striped.lock(256);

    public Lock taskLock(String euaTaskId, String businessId) {
        return taskLocks.get(StringUtils.hasText(euaTaskId) ? euaTaskId : "business:" + businessId);
    }

    public void syncResults(CqDockTaskRecordEntity record, Runnable reportCompleted) {
        syncResults(record, !Objects.equals(record.getReportToPatrol(), 0), reportCompleted);
    }

    public void syncResults(CqDockTaskRecordEntity record, boolean reportToPatrol, Runnable reportCompleted) {
        Lock lock = taskLocks.get(record.getEuaTaskId());
        if (!lock.tryLock()) throw new IllegalStateException("此任务正在同步图片，请稍后重试");
        try {
            requireReportRecord(record.getBusinessId(), record.getEuaTaskId());
            if (!reportToPatrol) {
                fetchSaveAndAnalyseOnly(record.getBusinessId(), record.getTaskName(), record.getEuaTaskId(), true);
            } else {
                fetchSaveAndReport(record.getBusinessId(), record.getTaskName(), record.getEuaTaskId(), true);
            }
            if (hasAnalysisFailures(record.getBusinessId(), record.getEuaTaskId())) {
                throw new IllegalStateException("人工同步已逐张尝试，" + analysisSummary(record.getBusinessId(), record.getEuaTaskId()));
            }
            reportCompleted.run();
        } finally {
            lock.unlock();
        }
    }

    private static final com.fasterxml.jackson.databind.ObjectReader POINT_SNAPSHOT_READER =
            new com.fasterxml.jackson.databind.ObjectMapper()
                    .readerFor(com.fasterxml.jackson.databind.JsonNode.class)
                    .with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    /**
     * 图片类型：可见光
     */
    private static final int POINT_TYPE_VISIBLE = 0;
    /**
     * 图片类型：红外
     */
    private static final int POINT_TYPE_INFRARED = 1;
    /**
     * 分析状态
     */
    private static final int ANALYSIS_PENDING = 0;
    private static final int ANALYSIS_DONE = 1;
    private static final int ANALYSIS_FAILED = 2;
    private static final int ANALYSIS_INFRARED_DONE = 3;

    @Autowired
    private CqDockApiService cqDockApiService;
    @Autowired
    private CqDockInfraredMockScenario infraredMockScenario;
    @Autowired
    private CqDockTaskPictureMapper cqDockTaskPictureMapper;
    @Autowired
    private CqDockTaskRecordMapper cqDockTaskRecordMapper;
    @Autowired
    private PatrolHostSocketClient patrolHostSocketClient;
    @Autowired
    private CqDockProperties cqDockProperties;
    @Autowired
    private UniPointMapper2 uniPointMapper2;
    @Autowired
    private TemMeasureService temMeasureService;
    @Autowired
    private HisExePointAnalyseServiceImpl hisExePointAnalyseServiceImpl;
    @Autowired
    private AnalyseStandardConfig analyseStandardConfig;
    @Autowired
    private VTaskConfig vTaskConfig;
    @Autowired
    private HttpUtils httpUtils;
    @Autowired
    private FjFileConfig fjFileConfig;
    @Autowired
    private com.dji.sample.df.centerOrdinary.dao.CenterOrdinaryTaskMapper centerPatrolTasks;
    @Autowired
    private com.dji.sample.df.cqDockDf.dao.CqEuaPlanMapper cqEuaPlanMapper;
    @Value("${server.port}")
    private String serverPort;

    /**
     * 终态任务轮询图片；传输完成后才落库、下载、分析和上报。
     */
    public boolean fetchSaveAndReport(String taskCode, String taskName, String euaTaskId) {
        return fetchSaveAndReport(taskCode, taskName, euaTaskId, false);
    }

    private boolean fetchSaveAndReport(String taskCode, String taskName, String euaTaskId, boolean manual) {
        Lock lock = taskLocks.get(euaTaskId);
        lock.lock();
        try {
        CqDockTaskRecordEntity record = requireReportRecord(taskCode, euaTaskId);
        if (Objects.equals(record.getReportToPatrol(), 0)) {
            return fetchSaveAndAnalyseOnly(taskCode, taskName, euaTaskId, manual);
        }
//      获取并本地保存图片
        if (fetchAndSavePictures(taskCode, taskName, euaTaskId, manual) < 0) return false;
//      原图先统一上报，避免分析服务异常导致上级完全收不到图片
        reportOriginalPictures(taskCode, taskName, euaTaskId);
//      后续分析结果按张增量上报
        startAnalysisAndReport(taskCode, taskName, euaTaskId);
        return true;
        } finally { lock.unlock(); }
    }

    /**
     * 平台内EUA计划入口：HTTP查图 -> 落库+本地保存 -> 可见光分析/红外测温，不向上级巡视系统上报Type=61。
     */
    public boolean fetchSaveAndAnalyseOnly(String taskCode, String taskName, String euaTaskId) {
        return fetchSaveAndAnalyseOnly(taskCode, taskName, euaTaskId, false);
    }

    private boolean fetchSaveAndAnalyseOnly(String taskCode, String taskName, String euaTaskId, boolean manual) {
        Lock lock = taskLocks.get(euaTaskId);
        lock.lock();
        try {
        requireReportRecord(taskCode, euaTaskId);
        if (fetchAndSavePictures(taskCode, taskName, euaTaskId, manual) < 0) return false;
        startAnalysisOnly(taskCode, euaTaskId);
        return true;
        } finally { lock.unlock(); }
    }

    /**
     * MQTT主动推送链路：只入库和下载到本地，分析上报统一走主动查图链路。
     */
    public void saveMqttPicture(String topic, JSONObject picture) {
        String euaTaskId = firstText(picture, "taskId", "euaTaskId", "eua_task_id");
        if (!StringUtils.hasText(euaTaskId)) {
            log.warn("EUA MQTT图片推送缺少taskId，忽略: topic={}", topic);
            return;
        }

        Lock lock = taskLocks.get(euaTaskId);
        lock.lock();
        try {
        CqDockTaskRecordEntity record = findTaskRecord(euaTaskId);
        if (record == null) {
            log.warn("EUA MQTT图片任务记录不存在，忽略: topic={}, euaTaskId={}, kept=0, ignored=1", topic, euaTaskId);
            return;
        }
        String pushedBusinessId = firstText(picture, "businessId", "business_id");
        if (StringUtils.hasText(pushedBusinessId)
                && !Objects.equals(pushedBusinessId, record.getBusinessId())
                && !Objects.equals(pushedBusinessId, record.getEuaBusinessId())) {
            log.warn("EUA MQTT图片业务号与执行不匹配，拒绝跨任务写入: taskCode={}, euaBusinessId={}, euaTaskId={}, pushedBusinessId={}",
                    record.getBusinessId(), record.getEuaBusinessId(), euaTaskId, pushedBusinessId);
            return;
        }
        String taskCode = record.getBusinessId();
        String taskName = record.getTaskName();
        Set<String> allowedPointCodes = loadAllowedPointCodes(record);
        String pointId = firstText(picture, "pointId", "deviceId", "photoPointId");
        if (allowedPointCodes == null || !StringUtils.hasText(pointId) || !allowedPointCodes.contains(pointId.trim())) {
            log.warn("EUA MQTT图片不属于任务间隔，忽略: topic={}, taskCode={}, euaTaskId={}, bayId={}, pointId={}, kept=0, ignored=1",
                    topic, taskCode, euaTaskId, record.getBayId(), pointId);
            return;
        }
//      目前MQTT推送图片没有上报上级，只通过主动调用图片接口进行上报
        savePicture(taskCode, taskName, euaTaskId, picture, "mqtt");
        log.info("EUA MQTT图片已入库/本地保存: topic={}, taskCode={}, euaTaskId={}, pictureName={}, totalNum={}",
                topic, taskCode, euaTaskId, picture.getString("pictureName"), picture.getString("totalNum"));
        } finally { lock.unlock(); }
    }

    /**
     * 智能分析回调是否属于重庆EUA图片。
     */
    public boolean isCqAnalyseRequest(String requestId) {
        if (!StringUtils.hasText(requestId)) {
            return false;
        }
        Integer count = cqDockTaskPictureMapper.selectCount(new LambdaQueryWrapper<CqDockTaskPictureEntity>()
                .eq(CqDockTaskPictureEntity::getRequestId, requestId));
        return count != null && count > 0;
    }

    /**
     * 智能分析回调处理（可见光）：更新分析结果；成功返回分析图时单张增量上报。
     */
    public void handleAnalyseCallback(com.df.server.dto.robotDog.AnalyseParamsRecReq analyseParamsRecReq) {
        String requestId = analyseParamsRecReq.getRequestId();
        CqDockTaskPictureEntity row = cqDockTaskPictureMapper.selectOne(new LambdaQueryWrapper<CqDockTaskPictureEntity>()
                .eq(CqDockTaskPictureEntity::getRequestId, requestId)
                .last("LIMIT 1"));
        if (row == null) {
            log.warn("CQ分析回调未找到对应图片记录: requestId={}", requestId);
            return;
        }

        Lock lock = taskLocks.get(row.getEuaTaskId());
        lock.lock();
        try {
        // A manual resubmission may have replaced requestId while this callback waited.
        row = cqDockTaskPictureMapper.selectOne(new LambdaQueryWrapper<CqDockTaskPictureEntity>()
                .eq(CqDockTaskPictureEntity::getRequestId, requestId).last("LIMIT 1"));
        if (row == null) return;
        CqDockTaskRecordEntity callbackRecord = findTaskRecord(row.getEuaTaskId());
        if (callbackRecord == null || !Objects.equals(row.getBusinessId(), callbackRecord.getBusinessId())) return;
        if (!Objects.equals(row.getAnalysisStatus(), ANALYSIS_PENDING)) {
            log.info("CQ分析回调图片已有终态，忽略重复回调，不自动重试：requestId={}, status={}", requestId, row.getAnalysisStatus());
            return;
        }

        String code = "2002";
        String pointValUnit = "算法分析失败（没有分析结果）";
        String pointVal = "";
        String resImageUrl = "";
        List<AnalyseParamsRecReq.ResultList> resultsList = analyseParamsRecReq.getResultList();
        if (resultsList != null && !resultsList.isEmpty()) {
            AnalyseParamsRecReq.ResultList resultList = resultsList.get(0);
            if (resultList != null && resultList.getResults() != null) {
                List<AnalyseParamsRecReq.ResultList.Result> results = resultList.getResults();
                if (!results.isEmpty()) {
                    AnalyseParamsRecReq.ResultList.Result result = results.get(0);
                    code = result.getCode();
                    resImageUrl = result.getResImageUrl();
                    pointValUnit = result.getDesc();
                    if ("2002".equals(code)) {
                        pointValUnit = StringUtils.hasText(pointValUnit) ? "算法分析失败（" + pointValUnit + "）" : "算法分析失败";
                    }
                    if ("2001".equals(code)) {
                        pointValUnit = "图像数据错误";
                    }
                }
            }
        }
        if ("2000".equals(code)) {
            try {
                UniPoint uniPoint = resolveUniPoint(row);
                Integer pointAnalyseCategory = uniPoint == null ? null : uniPoint.getPointAnalyseCategory();
                java.util.HashMap<String, String> valueResultMap =
                        hisExePointAnalyseServiceImpl.updatePointVal(analyseParamsRecReq, pointAnalyseCategory);
                pointVal = valueResultMap.get("point_val");
                pointValUnit = valueResultMap.get("point_val_unit");
                resImageUrl = valueResultMap.get("resImageUrl");
            } catch (Exception e) {
                log.error("CQ可见光分析结果解析失败: requestId={}", requestId, e);
                code = "2002";
                pointValUnit = "分析结果解析失败（" + e.getMessage() + "）";
            }
        }

        boolean analyseOk = "2000".equals(code);
        row.setAnalysisImageUrl(StringUtils.hasText(resImageUrl) ? resImageUrl : null);
        if (analyseOk && StringUtils.hasText(resImageUrl)) {
            try {
                resolveAnalysisLocalImage(row.getBusinessId(), row);
            } catch (Exception e) {
                analyseOk = false;
                pointValUnit = "分析服务未生成或未上传结果图（" + e.getMessage() + "）";
                log.error("CQ可见光分析成功但结果图不可用: taskCode={}, euaTaskId={}, pictureName={}, resImageUrl={}",
                        row.getBusinessId(), row.getEuaTaskId(), row.getPictureName(), resImageUrl, e);
            }
        }
        row.setPointVal(pointVal);
        row.setPointValUnit(pointValUnit);
        row.setAnalysisStatus(analyseOk ? ANALYSIS_DONE : ANALYSIS_FAILED);
        row.setUpdateTime(new Date());
        cqDockTaskPictureMapper.updateById(row);
        log.info("CQ可见光分析回调完成: taskCode={}, euaTaskId={}, pictureName={}, code={}, resImageUrl={}",
                row.getBusinessId(), row.getEuaTaskId(), row.getPictureName(), code, resImageUrl);

        if (analyseOk && StringUtils.hasText(row.getAnalysisImageUrl()) && shouldReportToPatrol(row)) {
            reportSingleAnalysisResult(row);
        } else if (!analyseOk) {
            log.warn("CQ可见光分析失败，仅记录状态不再阻塞原图上报: taskCode={}, pictureName={}, pointValUnit={}",
                    row.getBusinessId(), row.getPictureName(), row.getPointValUnit());
        } else if (!shouldReportToPatrol(row)) {
            log.info("CQ平台内EUA任务可见光分析完成，不上报巡视: taskCode={}, pictureName={}", row.getBusinessId(), row.getPictureName());
        }
        } finally {
            try {
                if (row != null && Objects.equals(row.getAnalysisStatus(), ANALYSIS_FAILED)) recordCallbackFailure(row);
            } finally { lock.unlock(); }
        }
    }

    private void recordCallbackFailure(CqDockTaskPictureEntity row) {
        CqDockTaskRecordEntity record = findTaskRecord(row.getEuaTaskId());
        if (record == null || !Objects.equals(record.getBusinessId(), row.getBusinessId())) return;
        String message = "EUA可见光回调处理失败，不自动重试、不重新下发；" + analysisSummary(row.getBusinessId(), row.getEuaTaskId());
        centerPatrolTasks.euaPictureFailure(record.getId(), row.getEuaTaskId(), message);
        cqEuaPlanMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<com.dji.sample.df.cqDockDf.model.entity.CqEuaPlanEntity>()
                .eq(com.dji.sample.df.cqDockDf.model.entity.CqEuaPlanEntity::getLastTaskCode, row.getBusinessId())
                .set(com.dji.sample.df.cqDockDf.model.entity.CqEuaPlanEntity::getLastExecuteStatus, 0)
                .set(com.dji.sample.df.cqDockDf.model.entity.CqEuaPlanEntity::getLastExecuteMsg, message)
                .set(com.dji.sample.df.cqDockDf.model.entity.CqEuaPlanEntity::getUpdateTime, new Date()));
        log.warn("CQ可见光回调失败已记录，保留图片失败状态供人工同步重试：taskCode={}, euaTaskId={}", row.getBusinessId(), row.getEuaTaskId());
    }

    public boolean hasAnalysisFailures(String taskCode, String euaTaskId) {
        return analysisRows(taskCode, euaTaskId).stream()
                .anyMatch(row -> Objects.equals(row.getAnalysisStatus(), ANALYSIS_FAILED));
    }

    private List<CqDockTaskPictureEntity> analysisRows(String taskCode, String euaTaskId) {
        return cqDockTaskPictureMapper.selectList(new LambdaQueryWrapper<CqDockTaskPictureEntity>()
                .eq(CqDockTaskPictureEntity::getBusinessId, taskCode).eq(CqDockTaskPictureEntity::getEuaTaskId, euaTaskId));
    }

    public String analysisSummary(String taskCode, String euaTaskId) {
        List<CqDockTaskPictureEntity> rows = analysisRows(taskCode, euaTaskId);
        long failed = rows.stream().filter(r -> Objects.equals(r.getAnalysisStatus(), ANALYSIS_FAILED)).count();
        long pending = rows.stream().filter(r -> Objects.equals(r.getAnalysisStatus(), ANALYSIS_PENDING) && StringUtils.hasText(r.getRequestId())).count();
        return (failed > 0 ? "图片处理失败数量=" + failed + "；" : "图片处理未记录失败；")
                + "等待可见光回调数量=" + pending + "（提交不代表分析成功）";
    }

    private int fetchAndSavePictures(String taskCode, String taskName, String euaTaskId) {
        return fetchAndSavePictures(taskCode, taskName, euaTaskId, false);
    }

    private int fetchAndSavePictures(String taskCode, String taskName, String euaTaskId, boolean manual) {
        CqApiResponse response = cqDockApiService.pictureList(euaTaskId);
        if (response == null || Boolean.FALSE.equals(response.getSuccess())
                || (response.getCode() != null && !Objects.equals(response.getCode(), 200))
                || !(Boolean.TRUE.equals(response.getSuccess()) || Objects.equals(response.getCode(), 200))) {
            log.warn("EUA图片列表获取失败: taskCode={}, euaTaskId={}, msg={}", taskCode, euaTaskId, response == null ? null : response.getMsg());
            if (manual) throw new IllegalStateException("EUA图片列表查询失败，请稍后重试");
            return -1;
        }
        JSONObject data = response.getData();
        if (data == null || !euaTaskId.equals(data.getString("taskId"))) {
            log.warn("EUA图片列表taskId缺失或不匹配: expected={}, actual={}",
                    euaTaskId, data == null ? null : data.getString("taskId"));
            if (manual) throw new IllegalStateException("EUA图片列表taskId缺失或不匹配，请核实任务");
            return -1;
        }
        if (!"2".equals(data.getString("status"))) {
            if (manual) throw new IllegalStateException("图片传输中，请稍后重试");
            return -1;
        }
        if (!(data.get("pictureList") instanceof JSONArray)) {
            throw new IllegalArgumentException("EUA pictureList必须是数组");
        }
        List<JSONObject> pictures = extractPictures(response.getData());
        if (pictures.isEmpty()) {
            log.info("EUA图片列表为空: taskCode={}, euaTaskId={}", taskCode, euaTaskId);
            if (manual) throw new IllegalStateException("任务已完成，但EUA未返回图片，请核实任务图片和传输状态");
            return 0;
        }
        CqDockTaskRecordEntity record = StringUtils.hasText(taskCode) && StringUtils.hasText(euaTaskId)
                ? cqDockTaskRecordMapper.selectOne(new LambdaQueryWrapper<CqDockTaskRecordEntity>()
                .eq(CqDockTaskRecordEntity::getBusinessId, taskCode)
                .eq(CqDockTaskRecordEntity::getEuaTaskId, euaTaskId)
                .last("LIMIT 1")) : null;
        Set<String> allowedPointCodes = loadAllowedPointCodes(record);
        if (manual && (allowedPointCodes == null || allowedPointCodes.isEmpty())) {
            throw new IllegalStateException("任务点位快照或间隔点位缺失/无效，不能匹配图片，请核实任务点位");
        }
        if (allowedPointCodes == null) {
            String bayId = record == null ? null : record.getBayId();
            log.warn("EUA图片间隔过滤失败，忽略本次列表: taskCode={}, euaTaskId={}, bayId={}, reason={}, kept=0, ignored={}",
                    taskCode, euaTaskId, bayId, record == null ? "任务记录不存在" : "任务间隔为空", pictures.size());
            return -1;
        }
        if (allowedPointCodes.isEmpty()) {
            String bayId = record.getBayId();
            log.warn("EUA图片间隔无有效点位，忽略本次列表: taskCode={}, euaTaskId={}, bayId={}, kept=0, ignored={}",
                    taskCode, euaTaskId, bayId, pictures.size());
            return -1;
        }
        int count = 0;
        int kept = 0;
        List<CqDockTaskPictureEntity> saved = new ArrayList<>();
        Set<String> identities = new HashSet<>();
        for (JSONObject picture : pictures) {
            String pointId = firstText(picture, "pointId", "deviceId", "photoPointId");
            if (!StringUtils.hasText(pointId) || !allowedPointCodes.contains(pointId.trim())) {
                continue;
            }
            kept++;
            parsePointType(picture);
            if (manual && !StringUtils.hasText(firstText(picture, "id", "pictureId", "photoId"))) {
                throw new IllegalStateException("EUA图片缺少图片ID，不能安全重复同步，请核实图片接口");
            }
            String identity = firstText(picture, "id", "pictureId", "photoId");
            if (StringUtils.hasText(identity) && !identities.add(identity)) continue;
//          保存图片
            CqDockTaskPictureEntity row = savePicture(taskCode, taskName, euaTaskId, picture, "http");
            if (row != null) {
                saved.add(row);
                count++;
            } else {
                return -1;
            }
        }
        log.info("EUA图片间隔过滤完成: taskCode={}, euaTaskId={}, bayId={}, kept={}, ignored={}",
                taskCode, euaTaskId, record.getBayId(), kept, pictures.size() - kept);
        if (manual && saved.isEmpty()) {
            throw new IllegalStateException("任务已完成，但没有匹配任务点位的图片；请核实EUA pictureList.pointId及任务点位快照，不能按名称猜测点位");
        }
        // Only reset after every selected original is safely available. Old callbacks use the old requestId.
        if (manual) {
            for (CqDockTaskPictureEntity row : saved) {
                if (resolveUniPoint(row) == null) {
                    throw new IllegalStateException("任务图片点位不存在：pointId=" + row.getPointId() + "，请核实点位表");
                }
            }
            for (CqDockTaskPictureEntity row : saved) {
                cqDockTaskPictureMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<CqDockTaskPictureEntity>()
                        .eq(CqDockTaskPictureEntity::getId, row.getId())
                        .set(CqDockTaskPictureEntity::getAnalysisStatus, ANALYSIS_PENDING)
                        .set(CqDockTaskPictureEntity::getRequestId, null)
                        .set(CqDockTaskPictureEntity::getUpdateTime, new Date()));
            }
        }
        return count;
    }

    private Set<String> loadAllowedPointCodes(CqDockTaskRecordEntity record) {
        if (record == null) {
            return null;
        }
        if (record.getPointCodes() != null) {
            try {
                com.fasterxml.jackson.databind.JsonNode parsed = POINT_SNAPSHOT_READER.readValue(record.getPointCodes());
                if (parsed == null || !parsed.isArray()) {
                    return Collections.emptySet();
                }
                Set<String> snapshot = new HashSet<>();
                for (com.fasterxml.jackson.databind.JsonNode code : parsed) {
                    if (!code.isTextual() || !StringUtils.hasText(code.textValue())) {
                        return Collections.emptySet();
                    }
                    snapshot.add(code.textValue().trim());
                }
                return snapshot;
            } catch (java.io.IOException | RuntimeException e) {
                log.warn("EUA任务点位快照无效，拒绝接收图片: taskCode={}, euaTaskId={}", record.getBusinessId(), record.getEuaTaskId());
                return Collections.emptySet();
            }
        }
        if (!StringUtils.hasText(record.getBayId())) {
            return null;
        }
        Set<String> allowedPointCodes = new HashSet<>();
        List<UniPoint> bayPoints = uniPointMapper2.selectList(new LambdaQueryWrapper<UniPoint>()
                .eq(UniPoint::getBayId, record.getBayId()));
        for (UniPoint point : bayPoints) {
            if (StringUtils.hasText(point.getPointCode())) {
                allowedPointCodes.add(point.getPointCode().trim());
            }
        }
        return allowedPointCodes;
    }

    /**
     * 分析调度：红外同步测温，可见光提交智能分析服务等回调；无待分析项时直接上报。
     */
    private void startAnalysisAndReport(String taskCode, String taskName, String euaTaskId) {
        startAnalysis(taskCode, taskName, euaTaskId, true);
    }

    private void startAnalysisOnly(String taskCode, String euaTaskId) {
        startAnalysis(taskCode, null, euaTaskId, false);
    }

    private void startAnalysis(String taskCode, String taskName, String euaTaskId, boolean reportToPatrol) {
//      查询到此任务数据库里的图片
        List<CqDockTaskPictureEntity> rows = cqDockTaskPictureMapper.selectList(new LambdaQueryWrapper<CqDockTaskPictureEntity>()
                .eq(CqDockTaskPictureEntity::getBusinessId, taskCode)
                .eq(CqDockTaskPictureEntity::getEuaTaskId, euaTaskId));
        if (rows.isEmpty()) {
            log.warn("CQ无图片可分析上报: taskCode={}, euaTaskId={}", taskCode, euaTaskId);
            return;
        }
        int pendingCallback = 0;
        int failedCount = 0;
        List<String> failedNames = new ArrayList<>();
        for (CqDockTaskPictureEntity row : rows) {
            // 已有终态的行（重复触发/断点续跑）跳过
            if (Objects.equals(row.getAnalysisStatus(), ANALYSIS_DONE)
                    || Objects.equals(row.getAnalysisStatus(), ANALYSIS_FAILED)
                    || Objects.equals(row.getAnalysisStatus(), ANALYSIS_INFRARED_DONE)
                    || (Objects.equals(row.getAnalysisStatus(), ANALYSIS_PENDING) && StringUtils.hasText(row.getRequestId()))) {
                continue;
            }
            try {
                UniPoint uniPoint = resolveUniPoint(row);
                if (uniPoint == null) {
                    markAnalysisFailed(row, "未在点位表中匹配到点位(point_code=" + row.getPointId() + ")");
                    throw new IllegalStateException("未匹配到EUA点位");
                }
                if (row.getPointType() != null && row.getPointType() == POINT_TYPE_INFRARED) {
//                  红外图片测温
                    measureInfrared(row, reportToPatrol);
                } else {
//                  可见光图片对接分析
                    row.setAnalysisReportToPatrol(reportToPatrol ? 1 : 0);
                    if (submitVisibleAnalysis(row, uniPoint, taskName, euaTaskId)) {
                        pendingCallback++;
                    }
                }
            } catch (Exception e) {
                markAnalysisFailed(row, e.getMessage());
                log.error("CQ图片分析调度失败: taskCode={}, pictureName={}", taskCode, row.getPictureName(), e);
                failedCount++;
                if (failedNames.size() < 5) {
                    String name = String.valueOf(row.getPictureName());
                    failedNames.add(name.length() > 80 ? name.substring(0, 80) + "…" : name);
                }
            }
        }
        if (failedCount > 0) {
            String summary = "EUA图片分析调度失败：失败数量=" + failedCount + "，图片=" + failedNames
                    + (failedCount > failedNames.size() ? "（仅列前5张）" : "");
            log.error("CQ图片分析批次处理完成，存在失败: taskCode={}, euaTaskId={}, 待回调数量={}, {}",
                    taskCode, euaTaskId, pendingCallback, summary);
            log.warn("CQ图片已逐张尝试，失败项不自动重试，批次不再抛异常触发轮询重做：taskCode={}", taskCode);
        }
        if (pendingCallback == 0) {
            log.info("CQ无待回调可见光图片，原图已先行上报，分析成功项已按张增量上报: taskCode={}, euaTaskId={}", taskCode, euaTaskId);
        } else {
            log.info("CQ图片已提交智能分析，等待回调: taskCode={}, euaTaskId={}, 待回调数量={}", taskCode, euaTaskId, pendingCallback);
        }
    }

    /**
     * pointId 即 df_uni_point.point_code。
     */
    private UniPoint resolveUniPoint(CqDockTaskPictureEntity row) {
        if (!StringUtils.hasText(row.getPointId())) {
            return null;
        }
        CqDockTaskRecordEntity record = findTaskRecord(row.getEuaTaskId());
        LambdaQueryWrapper<UniPoint> query = new LambdaQueryWrapper<UniPoint>()
                .eq(UniPoint::getPointCode, row.getPointId().trim());
        if (record != null && StringUtils.hasText(record.getSubCode())) {
            query.eq(UniPoint::getSubCode, record.getSubCode());
        }
        return uniPointMapper2.selectOne(query.last("LIMIT 1"));
    }

    /**
     * 红外：复用测温服务的全图测温，支持SDK和CLI，不依赖点位红外坐标。
     */
    private void measureInfrared(CqDockTaskPictureEntity row, boolean reportToPatrol) {
        log.info("CQ红外调用全图测温服务，无预设温度、不读取点位坐标：taskCode={}, pointCode={}, imagePath={}",
                row.getBusinessId(), row.getPointId(), row.getLocalPath());
        TemResultEntity temResult = temMeasureService.measureWholeImage(row.getLocalPath());
        if (temResult.getError() != null) {
            throw new IllegalStateException("红外测温失败：" + temResult.getError());
        }
        row.setPointVal("最高温度：" + temResult.getMax_tem() + ",最低温度：" + temResult.getMin_tem() + ",平均温度：" + temResult.getAverage_tem());
        row.setPointValUnit("最高温度：" + temResult.getMax_tem() + ",最低温度：" + temResult.getMin_tem() + ",平均温度：" + temResult.getAverage_tem());
        row.setAnalysisStatus(ANALYSIS_INFRARED_DONE);
        row.setUpdateTime(new Date());
        cqDockTaskPictureMapper.updateById(row);
        log.info("CQ红外测温完成: taskCode={}, pictureName={}, pointVal={}", row.getBusinessId(), row.getPictureName(), row.getPointVal());
        if (reportToPatrol) {
            reportSingleAnalysisResult(row);
        } else {
            log.info("CQ平台内EUA任务红外测温完成，不上报巡视: taskCode={}, pictureName={}", row.getBusinessId(), row.getPictureName());
        }
    }

    private boolean shouldReportToPatrol(CqDockTaskPictureEntity row) {
        if (Objects.equals(row.getAnalysisReportToPatrol(), 0)) return false;
        CqDockTaskRecordEntity record = findTaskRecord(row.getEuaTaskId());
        return record != null && Objects.equals(record.getBusinessId(), row.getBusinessId())
                && !Objects.equals(record.getReportToPatrol(), 0);
    }

    /**
     * 可见光：提交智能分析服务，等 /picAnalyseRetNotify 回调。
     */
    private boolean submitVisibleAnalysis(CqDockTaskPictureEntity row, UniPoint uniPoint, String taskName, String euaTaskId) {
        if (!StringUtils.hasText(row.getLocalPath()) || !new File(row.getLocalPath()).exists()) {
            markAnalysisFailed(row, "本地图片不存在，无法送分析: " + row.getLocalPath());
            throw new IllegalStateException("本地图片不存在");
        }
        String requestId = UUID.randomUUID().toString();
        // EUA使用点位编码，objectId 后缀 _2 表示无人机；回调按requestId关联图片。
        AnalyseParamsReq analyseParamsReq = new AnalyseParamsReq();
        analyseParamsReq.setObjectId(uniPoint.getPointCode() + "_2");
        // 分析服务按 FTP 根目录的相对路径读取图片，需去掉 /ftpdir/admin_files 前缀（与 electricInspection 一致）
        analyseParamsReq.setImagePathListByStandard(Lists.newArrayList(toAnalysisRelativePath(row.getLocalPath())), analyseStandardConfig.isDocument57());
        String pointAnalyseType = uniPoint.getPointAnalyseType();
        if (StringUtils.hasText(pointAnalyseType)) {
            analyseParamsReq.setTypeList(java.util.Arrays.asList(pointAnalyseType.split(",")));
        }
        List<AnalyseParamsReq> analyseParamsReqList = new ArrayList<>();
        analyseParamsReqList.add(analyseParamsReq);
        AnalyseImageInfo analyseImageInfo = new AnalyseImageInfo();
        analyseImageInfo.setRequestId(requestId);
        analyseImageInfo.setAnalyseParamsReqList(analyseParamsReqList);
        analyseImageInfo.setTaskInfo(new TaskInfo(uniPoint.getSubCode(), euaTaskId, taskName, null, null));
        row.setRequestId(requestId);
//      开始图片表都设置为待分析状态
        row.setAnalysisStatus(ANALYSIS_PENDING);
        row.setUpdateTime(new Date());
        cqDockTaskPictureMapper.updateById(row);
        sendAnalyse(analyseImageInfo);
        return true;
    }

    private void sendAnalyse(AnalyseImageInfo analyseImageInfo) {
        String analyseUrl = vTaskConfig.getAnalyseUrl();
        String analyseResultIp = vTaskConfig.getLocalIp();
        String analyseResultPort = serverPort;
        java.util.Map<String, Object> params = new java.util.HashMap<>();
        params.put("requestId", analyseImageInfo.getRequestId());
        params.put("requestHostIp", analyseResultIp);
        params.put("requestHostPort", analyseResultPort);
        params.put("objectList", analyseImageInfo.getAnalyseParamsReqList());
        try {
            log.info("【CQ_发送智能分析】 请求url：{}，请求：{}", analyseUrl, JSONObject.toJSONString(params));
            httpUtils.sendPostJson(analyseUrl, JSONObject.toJSONString(params));
        } catch (Exception e) {
            log.error("【CQ_发送智能分析请求】异常！ {}", e.getMessage());
            throw new IllegalStateException("发送智能分析失败", e);
        }
    }

    /**
     * 去掉 FTP 根目录前缀（/ftpdir/admin_files），转成分析服务可读取的相对路径。
     */
    private String toAnalysisRelativePath(String localPath) {
        String ftpRoot = fjFileConfig.getRecfilePath();
        if (StringUtils.hasText(ftpRoot) && localPath.startsWith(ftpRoot)) {
            String relative = localPath.substring(ftpRoot.length());
            return relative.startsWith("/") ? relative : "/" + relative;
        }
        return localPath;
    }

    private void markAnalysisFailed(CqDockTaskPictureEntity row, String msg) {
        row.setAnalysisStatus(ANALYSIS_FAILED);
        row.setPointValUnit(msg);
        row.setUpdateTime(new Date());
        cqDockTaskPictureMapper.updateById(row);
    }

    /**
     * 原图先统一上传 FTP 并上报巡视上级；reportStatus 仅标记原图上报状态。
     */
    private void reportOriginalPictures(String taskCode, String taskName, String euaTaskId) {
        CqDockTaskRecordEntity record = requireReportRecord(taskCode, euaTaskId);
        if (Objects.equals(record.getReportToPatrol(), 0)) return;
        final String subCode = record.getSubCode();
        List<CqDockTaskPictureEntity> rows = cqDockTaskPictureMapper.selectList(new LambdaQueryWrapper<CqDockTaskPictureEntity>()
                .eq(CqDockTaskPictureEntity::getBusinessId, taskCode)
                .eq(CqDockTaskPictureEntity::getEuaTaskId, euaTaskId));
        if (rows.isEmpty()) {
            return;
        }
        boolean allReported = rows.stream().allMatch(row -> Objects.equals(row.getReportStatus(), 1));
        if (allReported) {
            return;
        }

        List<PatrolResultItem> items = new ArrayList<>();
        List<CqDockTaskPictureEntity> reportedRows = new ArrayList<>();
        for (CqDockTaskPictureEntity row : rows) {
            if (Objects.equals(row.getReportStatus(), 1)) {
                continue;
            }
            try {
                String fileType = row.getPointType() != null && row.getPointType() == POINT_TYPE_INFRARED ? "1" : "2";
                String originalFtpPath = uploadPicture(taskCode, row.getLocalPath());
                items.add(buildResultItem(taskCode, taskName, euaTaskId, row, fileType, originalFtpPath));
                row.setFtpPath(originalFtpPath);
                reportedRows.add(row);
            } catch (Exception e) {
                row.setReportStatus(2);
                row.setReportMsg("原图上报失败：" + e.getMessage());
                row.setUpdateTime(new Date());
                cqDockTaskPictureMapper.updateById(row);
                log.error("CQ原图上报失败: taskCode={}, pictureName={}", taskCode, row.getPictureName(), e);
                throw new IllegalStateException("EUA原图上报失败", e);
            }
        }

        if (items.isEmpty()) {
            log.info("CQ无待上报原图: taskCode={}, euaTaskId={}", taskCode, euaTaskId);
            return;
        }
        sendPatrolResultItems(items, subCode);
        log.info("CQ原图统一上报完成: taskCode={}, euaTaskId={}, 图片数={}, item数={}",
                taskCode, euaTaskId, rows.size(), items.size());

        Date now = new Date();
        for (CqDockTaskPictureEntity row : reportedRows) {
            row.setReportStatus(1);
            row.setReportMsg("原图上报成功");
            row.setUpdateTime(now);
            cqDockTaskPictureMapper.updateById(row);
        }
    }

    /**
     * 分析成功后单张增量上报：可见光上报分析图，红外上报原图并携带测温结果。
     */
    private void reportSingleAnalysisResult(CqDockTaskPictureEntity row) {
        try {
            CqDockTaskRecordEntity record = requireReportRecord(row.getBusinessId(), row.getEuaTaskId());
            if (Objects.equals(record.getReportToPatrol(), 0)) return;
            final String subCode = record.getSubCode();
            String fileType = row.getPointType() != null && row.getPointType() == POINT_TYPE_INFRARED ? "1" : "2";
            String filePath;
            if (row.getPointType() != null && row.getPointType() == POINT_TYPE_INFRARED) {
                filePath = StringUtils.hasText(row.getFtpPath()) ? row.getFtpPath() : uploadPicture(row.getBusinessId(), row.getLocalPath());
            } else {
                String analysisLocalPath = resolveAnalysisLocalImage(row.getBusinessId(), row);
                filePath = uploadPicture(row.getBusinessId(), analysisLocalPath);
            }
            PatrolResultItem item = buildResultItem(row.getBusinessId(), row.getTaskName(), row.getEuaTaskId(), row, fileType, filePath);
            item.setValue(defaultText(row.getPointVal()));
            item.setValue_unit(defaultText(Objects.equals(row.getPointType(), POINT_TYPE_INFRARED)
                    ? row.getPointVal() : row.getPointValUnit()));
            sendPatrolResultItems(Lists.newArrayList(item), subCode);
            log.info("CQ分析结果增量上报完成: taskCode={}, euaTaskId={}, pictureName={}, filePath={}",
                    row.getBusinessId(), row.getEuaTaskId(), row.getPictureName(), filePath);
        } catch (Exception e) {
            row.setAnalysisStatus(ANALYSIS_FAILED);
            row.setPointValUnit("分析结果图上报失败（" + e.getMessage() + "）");
            row.setReportMsg("原图已上报，分析结果图上报失败：" + e.getMessage());
            row.setUpdateTime(new Date());
            cqDockTaskPictureMapper.updateById(row);
            log.error("CQ分析结果增量上报失败: taskCode={}, pictureName={}", row.getBusinessId(), row.getPictureName(), e);
            throw new IllegalStateException("EUA分析结果上报失败", e);
        }
    }

    private CqDockTaskRecordEntity requireReportRecord(String taskCode, String euaTaskId) {
        CqDockTaskRecordEntity record = findTaskRecord(euaTaskId);
        if (record == null || !Objects.equals(taskCode, record.getBusinessId())
                || !Objects.equals(euaTaskId, record.getEuaTaskId())) {
            throw new IllegalStateException("EUA任务历史不完整，缺少匹配任务记录及原始站点Code，拒绝上报");
        }
        if (!Objects.equals(record.getReportToPatrol(), 0) && !StringUtils.hasText(record.getSubCode())) {
            throw new IllegalStateException("EUA任务历史不完整，缺少原始站点Code，拒绝上报；请核实原报文后人工补录");
        }
        return record;
    }

    private void sendPatrolResultItems(List<PatrolResultItem> items, String subCode) {
        PatrolHostCommand commandData = patrolHostSocketClient.getBaseCommand("61", "", subCode);
        commandData.addItems(items);
        if (!patrolHostSocketClient.sendCommand(commandData, PatrolResultItem.class)) {
            throw new IllegalStateException("EUA巡视结果发送失败");
        }
    }

    /**
     * 可见光分析图为 URL 时先下载到本地；为本地/共享路径或 FTP 根目录相对路径时直接使用。
     */
    private String resolveAnalysisLocalImage(String taskCode, CqDockTaskPictureEntity row) throws Exception {
        String urlOrPath = row.getAnalysisImageUrl();
        if (!StringUtils.hasText(urlOrPath)) {
            throw new IllegalArgumentException("分析结果图地址为空");
        }
        File file = new File(urlOrPath);
        if (file.exists()) {
            return file.getAbsolutePath();
        }

        String relativePath = normalizeAnalysisRelativePath(urlOrPath);
        if (StringUtils.hasText(relativePath)) {
            File relativeFile = new File(fjFileConfig.getRecfilePath(), relativePath.startsWith("/") ? relativePath.substring(1) : relativePath);
            if (relativeFile.exists()) {
                return relativeFile.getAbsolutePath();
            }
            throw new IllegalStateException("分析结果图相对路径未找到本地文件: resImageUrl=" + urlOrPath
                    + ", localPath=" + relativeFile.getAbsolutePath());
        }

        Path dir = Paths.get(cqDockProperties.getPictureLocalPath(), taskCode, "analysis");
        Files.createDirectories(dir);
        String name = FileNameUtils.convertChineseToPinyinInitials(
                StringUtils.hasText(row.getPictureName()) ? row.getPictureName() : UUID.randomUUID().toString());
        String analysisName = name.contains(".") ? name.replaceAll("(\\.[^.]+)$", "_analysis$1") : name + "_analysis.jpg";
        Path target = dir.resolve(analysisName);
        try (InputStream inputStream = new URL(urlOrPath).openStream();
             java.io.FileOutputStream outputStream = new FileOutputStream(target.toFile())) {
            byte[] buffer = new byte[8192];
            int len;
            while ((len = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, len);
            }
        }
        return target.toAbsolutePath().toString();
    }

    private String normalizeAnalysisRelativePath(String urlOrPath) {
        String value = urlOrPath.trim().replace('\\', '/');
        if (value.startsWith("http://") || value.startsWith("https://")) {
            return null;
        }
        String ftpRoot = fjFileConfig.getRecfilePath();
        if (StringUtils.hasText(ftpRoot)) {
            String normalizedFtpRoot = ftpRoot.replace('\\', '/');
            if (!normalizedFtpRoot.endsWith("/")) {
                normalizedFtpRoot = normalizedFtpRoot + "/";
            }
            if (value.startsWith(normalizedFtpRoot)) {
                return "/" + value.substring(normalizedFtpRoot.length());
            }
        }
        while (value.startsWith("//")) {
            value = value.substring(1);
        }
        return value.startsWith("/") ? value : null;
    }

    private PatrolResultItem buildResultItem(String taskCode, String taskName, String euaTaskId,
                                             CqDockTaskPictureEntity entity, String fileType, String filePath) {
        PatrolResultItem item = new PatrolResultItem();
        item.setPatroldevice_name("EUA平台无人机");
        item.setPatroldevice_code("--");
        item.setTask_name(taskName);
        item.setTask_code(taskCode);
        item.setDevice_name(com.dji.sample.center.utils.StationDeviceName.format(defaultText(entity.getPointName()), entity.getPointType()));
        item.setDevice_id(defaultText(entity.getPointId()));
        item.setValue(defaultText(entity.getPointVal()));
        item.setValue_unit(defaultText(Objects.equals(entity.getPointType(), POINT_TYPE_INFRARED)
                ? entity.getPointVal() : entity.getPointValUnit()));
        item.setUnit("");
        item.setTime(DateUtils.getNowDateTimeStr());
        item.setRecognition_type("");
        item.setFile_path(filePath);
        item.setFile_type(fileType);
        item.setRectangle("");
        item.setTask_patrolled_id(euaTaskId);
        item.setObj_id("---");
        item.setValid("1");
        return item;
    }

    private List<JSONObject> extractPictures(JSONObject data) {
        if (data == null) {
            return Collections.emptyList();
        }
        JSONArray array = data.getJSONArray("pictureList");
        if (array == null) {
            array = data.getJSONArray("list");
        }
        if (array == null) {
            array = data.getJSONArray("records");
        }
        if (array == null) {
            return Collections.emptyList();
        }
        List<JSONObject> result = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            if (!(array.get(i) instanceof JSONObject)) throw new IllegalArgumentException("EUA图片项必须是对象");
            result.add(array.getJSONObject(i));
        }
        return result;
    }

    /**
     * 落库 + 下载本地（不含上报，上报统一在分析完成后执行）。
     */
    private CqDockTaskPictureEntity savePicture(String taskCode, String taskName, String euaTaskId,
                                                JSONObject picture, String source) {
        Integer pointType = parsePointType(picture);
        String pictureId = firstText(picture, "id", "pictureId", "photoId");
        String pictureUrl = firstText(picture, "pictureUrl", "url", "fileUrl", "path");
        String pictureName = firstText(picture, "pictureName", "fileName", "name");
        String providedName = pictureName;
        if (StringUtils.hasText(pictureName)) pictureName = safePictureName(pictureName);

        CqDockTaskPictureEntity entity = findPicture(taskCode, euaTaskId, pictureName, pictureId, pictureUrl);
        Date now = new Date();
        boolean isNew = false;

        if (entity == null) {
            entity = new CqDockTaskPictureEntity();
            entity.setBusinessId(taskCode);
            entity.setEuaTaskId(euaTaskId);
            entity.setReportStatus(0);
            entity.setCreateTime(now);
            isNew = true;
        }
        if (StringUtils.hasText(taskName)) {
            entity.setTaskName(taskName);
        }
        if (StringUtils.hasText(pictureId)) {
            entity.setPictureId(pictureId);
        }
        if (StringUtils.hasText(pictureName)) {
            entity.setPictureName(pictureName);
        }
        if (StringUtils.hasText(pictureUrl)) {
            entity.setPictureUrl(pictureUrl);
        }
        String pointId = firstText(picture, "pointId", "deviceId", "photoPointId");
        String pointName = firstText(picture, "pointName", "deviceName", "photoPointName");
        if (StringUtils.hasText(pointId)) {
            entity.setPointId(pointId.trim());
        }
        if (Objects.equals(pointType, POINT_TYPE_INFRARED)) {
            entity.setPointId(resolveInfraredPointId(pointId));
        }
        if (!StringUtils.hasText(pointName) || pointType == null) {
            UniPoint point = resolveUniPoint(entity);
            if (point == null) {
                throw new IllegalStateException("EUA图片缺少名称或类型且本地点位不存在：pointId=" + entity.getPointId());
            }
            if (!StringUtils.hasText(pointName)) {
                pointName = point.getPointName();
                if (!StringUtils.hasText(pointName)) {
                    throw new IllegalStateException("EUA图片本地点位名称为空：pointId=" + entity.getPointId());
                }
            }
            if (pointType == null) {
                pointType = point.getPicType();
                if (!Objects.equals(pointType, POINT_TYPE_VISIBLE) && !Objects.equals(pointType, POINT_TYPE_INFRARED)) {
                    throw new IllegalStateException("EUA图片本地点位picType缺失或无效：pointId=" + entity.getPointId());
                }
            }
        }
        entity.setPointName(pointName);
        // EUA photoStorage：1可见光、2红外；内部仍使用0/1。
        entity.setPointType(pointType);
        entity.setRawData(picture.toJSONString());
        entity.setUpdateTime(now);

        if (isNew) {
            cqDockTaskPictureMapper.insert(entity);
        } else {
            cqDockTaskPictureMapper.updateById(entity);
        }
//      存数据库及保存本地
        try {
            if (!StringUtils.hasText(entity.getLocalPath()) || !Files.isRegularFile(Paths.get(entity.getLocalPath()))
                    || Files.size(Paths.get(entity.getLocalPath())) == 0) {
                entity.setLocalPath(downloadPicture(pictureId, pictureUrl, taskCode, providedName, euaTaskId));
                entity.setPictureName(Paths.get(entity.getLocalPath()).getFileName().toString());
            }
            if (!Objects.equals(entity.getReportStatus(), 1)) {
                entity.setReportStatus(0);
                entity.setReportMsg(source + "已入库并保存本地，待分析");
            }
        } catch (Exception e) {
            entity.setReportStatus(2);
            entity.setReportMsg("EUA图片下载或校验失败");
            log.warn("EUA图片处理失败: source={}, taskCode={}, euaTaskId={}, pictureId={}, pointId={}, pictureName={}, type={}",
                    source, taskCode, euaTaskId, pictureId, entity.getPointId(), pictureName,
                    e.getClass().getSimpleName(), e);
            cqDockTaskPictureMapper.updateById(entity);
            throw new IllegalStateException("EUA图片保存失败", e);
        }
        entity.setUpdateTime(new Date());
        cqDockTaskPictureMapper.updateById(entity);
        return entity;
    }

    private Integer parsePointType(JSONObject picture) {
        String value = picture.getString("photoStorage");
        if (value == null) return null;
        if ("1".equals(value)) return POINT_TYPE_VISIBLE;
        if ("2".equals(value)) return POINT_TYPE_INFRARED;
        throw new IllegalArgumentException("未知EUA photoStorage: " + value);
    }

    private String resolveInfraredPointId(String visiblePointId) {
        if (!StringUtils.hasText(visiblePointId)) throw new IllegalStateException("EUA红外图片缺少可见光点位ID，无法匹配红外点位");
        List<UniPoint> direct = uniPointMapper2.selectList(new LambdaQueryWrapper<UniPoint>()
                .eq(UniPoint::getPointCode, visiblePointId.trim()).eq(UniPoint::getPicType, POINT_TYPE_INFRARED));
        if (direct.size() == 1 && StringUtils.hasText(direct.get(0).getPointCode())) {
            log.info("EUA红外图片直接使用下级给出的红外点位ID: pointId={}", visiblePointId);
            return direct.get(0).getPointCode().trim();
        }
        List<UniPoint> sources = uniPointMapper2.selectList(new LambdaQueryWrapper<UniPoint>()
                .eq(UniPoint::getPointCode, visiblePointId.trim()).eq(UniPoint::getPicType, POINT_TYPE_VISIBLE));
        UniPoint visible = sources.size() == 1 ? sources.get(0) : null;
        String waylineId = visible == null ? null : visible.getWaylineId();
        if (visible == null || !StringUtils.hasText(waylineId)) {
            log.warn("EUA红外点位匹配失败：可见光pointId={}，航线={}，未伪用可见光ID", visiblePointId, waylineId);
            throw new IllegalStateException("EUA红外图片未匹配到同航线红外点位");
        }
        waylineId = waylineId.trim();
        List<UniPoint> infrared = uniPointMapper2.selectList(new LambdaQueryWrapper<UniPoint>()
                .eq(UniPoint::getWaylineId, waylineId).eq(UniPoint::getSubCode, visible.getSubCode())
                .eq(UniPoint::getPicType, POINT_TYPE_INFRARED));
        List<UniPoint> matches = infrared.stream().filter(p -> StringUtils.hasText(visible.getWaylinePointPos())
                && visible.getWaylinePointPos().equals(p.getWaylinePointPos())).collect(Collectors.toList());
        if (!StringUtils.hasText(visible.getWaylinePointPos()) && StringUtils.hasText(visible.getPointName())) {
            matches = infrared.stream().filter(p -> visible.getPointName().equals(p.getPointName())
                    && (!StringUtils.hasText(visible.getWaylinePointName())
                    || visible.getWaylinePointName().equals(p.getWaylinePointName()))).collect(Collectors.toList());
        }
        if (matches.size() > 1) {
            matches = matches.stream().filter(p -> samePointIdentity(visible, p)).collect(Collectors.toList());
        }
        if (matches.size() != 1 || !StringUtils.hasText(matches.get(0).getPointCode())) {
            log.warn("EUA红外点位匹配失败：可见光pointId={}，航线={}，航点={}，候选数={}，拒绝错误关联",
                    visiblePointId, waylineId, visible.getWaylinePointPos(), matches.size());
            throw new IllegalStateException("EUA红外图片未唯一匹配到同航线红外点位");
        }
        String infraredPointId = matches.get(0).getPointCode().trim();
        log.info("EUA红外点位匹配成功：原pointId={}，红外pointId={}，航线={}，航点={}", visiblePointId,
                infraredPointId, waylineId, visible.getWaylinePointPos());
        return infraredPointId;
    }

    private boolean samePointIdentity(UniPoint visible, UniPoint infrared) {
        boolean compared = false;
        String[] visibleValues = {visible.getPointName(), visible.getWaylinePointName(), visible.getBayId(),
                visible.getDeviceId(), visible.getComponentId(), visible.getMaterialId(), visible.getSysCode()};
        String[] infraredValues = {infrared.getPointName(), infrared.getWaylinePointName(), infrared.getBayId(),
                infrared.getDeviceId(), infrared.getComponentId(), infrared.getMaterialId(), infrared.getSysCode()};
        for (int i = 0; i < visibleValues.length; i++) {
            if (StringUtils.hasText(visibleValues[i])) {
                compared = true;
                if (!visibleValues[i].equals(infraredValues[i])) return false;
            }
        }
        return compared;
    }

    private CqDockTaskPictureEntity findPicture(String taskCode, String euaTaskId, String pictureName, String pictureId, String pictureUrl) {
        LambdaQueryWrapper<CqDockTaskPictureEntity> wrapper = new LambdaQueryWrapper<CqDockTaskPictureEntity>()
                .eq(CqDockTaskPictureEntity::getBusinessId, taskCode)
                .eq(CqDockTaskPictureEntity::getEuaTaskId, euaTaskId);
        if (StringUtils.hasText(pictureId)) {
            wrapper.eq(CqDockTaskPictureEntity::getPictureId, pictureId);
        } else if (StringUtils.hasText(pictureName)) {
            wrapper.eq(CqDockTaskPictureEntity::getPictureName, pictureName);
        } else {
            wrapper.eq(CqDockTaskPictureEntity::getPictureUrl, pictureUrl);
        }
        return cqDockTaskPictureMapper.selectOne(wrapper.last("LIMIT 1"));
    }

    private CqDockTaskRecordEntity findTaskRecord(String euaTaskId) {
        if (!StringUtils.hasText(euaTaskId)) {
            return null;
        }
        return cqDockTaskRecordMapper.selectOne(new LambdaQueryWrapper<CqDockTaskRecordEntity>()
                .eq(CqDockTaskRecordEntity::getEuaTaskId, euaTaskId));
    }

    private String downloadPicture(String pictureId, String pictureUrl, String taskCode, String pictureName, String euaTaskId) throws Exception {
        Path root = Paths.get(cqDockProperties.getPictureLocalPath()).toAbsolutePath().normalize();
        if (!StringUtils.hasText(taskCode) || taskCode.contains("/") || taskCode.contains("\\")
                || taskCode.contains(":") || taskCode.equals(".") || taskCode.equals(".."))
            throw new IllegalArgumentException("EUA任务路径无效");
        Path dir = root.resolve(taskCode).resolve(UUID.nameUUIDFromBytes(
                euaTaskId.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString()).normalize();
        Files.createDirectories(dir);
        if (!dir.toRealPath().startsWith(root.toRealPath())) throw new IllegalArgumentException("EUA任务路径无效");
        setFtpAccess(dir.getParent(), 02770);
        setFtpAccess(dir, 02770);
        Path part = Files.createTempFile(dir, ".eua-", ".part");
        try {
            String headerName;
            try (java.io.OutputStream output = Files.newOutputStream(part)) {
                if (infraredMockScenario.ownsTask(euaTaskId)) {
                    // A registered task, not an ID prefix alone, owns these fixture bytes.
                    JSONArray fixtures = infraredMockScenario.pictures(euaTaskId);
                    boolean belongs = fixtures.stream().anyMatch(p -> pictureId != null && pictureId.equals(((JSONObject) p).getString("id")));
                    if (!belongs) throw new IllegalArgumentException("场景图片与任务不匹配");
                    headerName = infraredMockScenario.download(pictureId, output);
                } else if (infraredMockScenario.ownsPicture(pictureId)) {
                    throw new IllegalArgumentException("场景图片与任务不匹配");
                } else if (StringUtils.hasText(pictureId)) {
                    headerName = cqDockApiService.downloadFile(pictureId, output);
                } else {
                    if (!StringUtils.hasText(pictureUrl)) throw new IllegalArgumentException("EUA图片标识为空");
                    headerName = cqDockApiService.downloadLegacyPicture(pictureUrl, output);
                }
            }
            validateImage(part);
            setFtpAccess(part, 0640);
            String name = StringUtils.hasText(pictureName) ? pictureName : headerName;
            if (!StringUtils.hasText(name)) name = UUID.randomUUID() + ".jpg";
            // A real picture ID, not pointId or a shared camera filename, owns the file.
            String prefix = StringUtils.hasText(pictureId)
                    ? UUID.nameUUIDFromBytes(pictureId.getBytes(java.nio.charset.StandardCharsets.UTF_8)) + "_" : "";
            Path target = dir.resolve(prefix + safePictureName(name));
            Files.move(part, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            log.info("EUA图片已保存并完成适用的FTPS权限处理: taskCode={}, pictureId={}, path={}",
                    taskCode, pictureId, target);
            return target.toAbsolutePath().toString();
        } finally { Files.deleteIfExists(part); }
    }

    private void setFtpAccess(Path path, int mode) throws java.io.IOException {
        if (path.getFileSystem().supportedFileAttributeViews().contains("unix")) {
            // 与已确认的FTPS容器GID一致；目录setgid使分析图继承共享组。
            Files.setAttribute(path, "unix:gid", 1000, java.nio.file.LinkOption.NOFOLLOW_LINKS);
            Files.setAttribute(path, "unix:mode", mode, java.nio.file.LinkOption.NOFOLLOW_LINKS);
        }
    }

    private String safePictureName(String name) {
        String value = name.replace('\\', '/');
        value = value.substring(value.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}<>:\"|?*]", "_")
                .replaceAll("[. ]+$", "");
        if (!StringUtils.hasText(value) || value.equals(".") || value.equals("..")) value = "picture.jpg";
        if (value.matches("(?i)^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\..*)?$")) value = "_" + value;
        if (value.length() > 180) value = value.substring(value.length() - 180);
        return value;
    }

    private void validateImage(Path file) throws java.io.IOException {
        if (Files.size(file) == 0 || Files.size(file) > CqDockApiService.MAX_DOWNLOAD_BYTES)
            throw new java.io.IOException("EUA图片大小无效");
        try (javax.imageio.stream.ImageInputStream input = javax.imageio.ImageIO.createImageInputStream(file.toFile())) {
            java.util.Iterator<javax.imageio.ImageReader> readers = javax.imageio.ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new java.io.IOException("EUA图片格式无效：文件头=" + fileHeadHex(file));
            javax.imageio.ImageReader reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!"JPEG".equalsIgnoreCase(format) && !"PNG".equalsIgnoreCase(format))
                    throw new java.io.IOException("EUA仅支持JPEG/PNG图片");
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > 200_000_000L)
                    throw new java.io.IOException("EUA图片尺寸无效");
                javax.imageio.ImageReadParam param = reader.getDefaultReadParam();
                int sample = Math.max(1, (int) Math.ceil(Math.max(width, height) / 1024.0));
                param.setSourceSubsampling(sample, sample, 0, 0);
                final boolean[] warning = {false};
                reader.addIIOReadWarningListener((source, message) -> warning[0] = true);
                java.awt.image.BufferedImage image = reader.read(0, param);
                if (image == null || warning[0]) throw new java.io.IOException("EUA图片数据不完整");
                image.flush();
            } finally { reader.dispose(); }
        }
    }

    private static String fileHeadHex(Path file) {
        byte[] head = new byte[16];
        try (java.io.InputStream input = Files.newInputStream(file, java.nio.file.StandardOpenOption.READ)) {
            int count = input.read(head);
            if (count <= 0) return "<空文件>";
            StringBuilder value = new StringBuilder(count * 2);
            for (int i = 0; i < count; i++) value.append(String.format("%02X", head[i] & 0xFF));
            return value.toString();
        } catch (Exception e) {
            return "<读取失败:" + e.getClass().getSimpleName() + ">";
        }
    }

    private String uploadPicture(String taskCode, String localPath) {
        String destDir = "/" + taskCode;
        File localFile = new File(localPath);
        if (!localFile.exists()) {
            throw new IllegalStateException("EUA图片本地文件不存在: " + localPath);
        }
        String destName = FileNameUtils.convertChineseToPinyinInitials(localFile.getName());
        // 本地联调开关：无中心FTP环境时跳过真实上传，保证 Type=61 上报链路可验证
        if (Boolean.TRUE.equals(cqDockProperties.getMockSkipFtp())) {
            return String.format("/mockftp/%s/%s", destDir, destName);
        }
        Boolean uploaded = FtpUtils.getInstance().uploadFileToCenterNormal(localFile, destDir, destName);
        if (!Boolean.TRUE.equals(uploaded)) {
            throw new IllegalStateException("EUA图片FTP上传失败: " + localPath);
        }
        return String.format("%s/%s", destDir, destName);
    }

    private String firstText(JSONObject object, String... keys) {
        if (object == null) {
            return null;
        }
        for (String key : keys) {
            String value = object.getString(key);
            if (StringUtils.hasText(value)) {
                return value;
            }
        }
        return null;
    }

    private String defaultText(String value) {
        return value == null ? "" : value;
    }

    private String buildPictureName(String pictureUrl, String pictureId) {
        if (StringUtils.hasText(pictureUrl)) {
            String path = pictureUrl.split("\\?", 2)[0];
            int index = path.lastIndexOf('/');
            if (index >= 0 && index < path.length() - 1) {
                return path.substring(index + 1);
            }
        }
        return StringUtils.hasText(pictureId) ? pictureId + ".jpg" : System.currentTimeMillis() + ".jpg";
    }
}
