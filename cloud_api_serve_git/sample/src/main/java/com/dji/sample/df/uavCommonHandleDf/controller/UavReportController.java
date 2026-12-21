package com.dji.sample.df.uavCommonHandleDf.controller;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.df.framework.utils.ParamsUtils;
import com.df.framework.vo.Result;
import com.df.server.dto.HisUniTask.HisUniTaskParamsDTO;
import com.df.server.dto.HisUniTask.TaskReportDTO;
import com.dji.sample.df.substationDf.dao.UniPointMapper2;
import com.dji.sample.center.entity.UniPoint;
import com.dji.sample.component.oss.model.OssConfiguration;
import com.dji.sample.component.oss.service.impl.OssServiceContext;
import com.dji.sample.df.electricInspectionDf.dao.PubWaylineJobPlanDfMapper;
import com.dji.sample.df.electricInspectionDf.model.PubWaylineJobPlanDfEntity;
import com.dji.sample.df.electricInspectionDf.service.ReportService;
import com.dji.sample.df.electricInspectionDf.service.ResultService;
import com.dji.sample.df.mediaDf.dao.IFileMapperDf;
import com.dji.sample.df.mediaDf.model.MediaFileDTO;
import com.dji.sample.df.mediaDf.model.MediaFileEntity;
import com.dji.sample.df.mediaDf.service.IFileServiceDf;
import com.dji.sample.df.solarDf.dao.SolarPanelAreaMapper;
import com.dji.sample.df.solarDf.model.entity.GfPositionRequest;
import com.dji.sample.df.solarDf.model.entity.GfPositionResponse;
import com.dji.sample.df.solarDf.model.entity.SolarPanelArea;
import com.dji.sample.df.solarDf.service.GfReportService;
import com.dji.sample.df.uavCommonHandleDf.handler.PictureSaveHandler;
import com.dji.sample.df.uavCommonHandleDf.dao.DefectEntityMapper;
import com.dji.sample.wayline.service.IWaylineRedisService;
import com.dji.sample.df.windDf.dao.FanWaylinePointsMapper;
import com.dji.sample.df.windDf.config.FjFileConfig;
import com.dji.sample.df.uavCommonHandleDf.model.entity.AnalysisRequest;
import com.dji.sample.df.uavCommonHandleDf.model.entity.AnalysisResponse;
import com.dji.sample.df.uavCommonHandleDf.model.entity.DefectEntity;
import com.dji.sample.df.uavCommonHandleDf.model.entity.uavReportEntity;
import com.dji.sample.df.uavCommonHandleDf.dao.uavReportMapper;
import com.dji.sample.df.windDf.model.entity.FanWaylinePoints;
import com.dji.sample.df.uavCommonHandleDf.service.uavReportService;

import com.dji.sample.df.windDf.utils.ImageFileNameUtils;
import com.dji.sample.manage.dao.IDeviceMapper;
import com.dji.sample.manage.dao.IWorkspaceMapper;
import com.dji.sample.manage.model.entity.DeviceEntity;
import com.dji.sample.manage.model.entity.WorkspaceEntity;
import com.dji.sample.media.dao.IFileMapper;
import com.dji.sample.wayline.dao.IWaylineJobMapper;
import com.dji.sample.wayline.model.entity.WaylineJobEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;

import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;


import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpServletRequest;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.springframework.http.HttpHeaders;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@RestController
@RequestMapping("fjReport/api/v1/")
public class UavReportController {
    @org.springframework.beans.factory.annotation.Autowired
    private com.dji.sample.df.centerOrdinary.CenterOrdinaryTaskService centerOrdinaryTasks;

    private boolean isConstruction(WaylineJobEntity job) {
        if (job == null || job.getPlanId() == null) return false;
        PubWaylineJobPlanDfEntity plan = pubWaylineJobPlanDfMapper.selectOne(new LambdaQueryWrapper<PubWaylineJobPlanDfEntity>()
                .eq(PubWaylineJobPlanDfEntity::getPlanId, job.getPlanId()));
        return plan != null && com.dji.sample.df.constructionDf.ConstructionType.matches(plan.getPlanType());
    }

    private String buildReportFileName(String taskName, String jobId) {
        return taskName + "_" + jobId + ".docx";
    }

    private String resolveReportFilePath(String taskName, String jobId) {
        String newPath = fileConfig.getFileReportPath() + "/" + buildReportFileName(taskName, jobId);
        File newFile = new File(newPath);
        if (newFile.exists()) {
            return newPath;
        }
        return fileConfig.getFileReportPath() + "/" + taskName + ".docx";
    }

    @Autowired
    ReportService reportService;
    @Autowired
    private uavReportService uavReportService;
    @Autowired
    private GfReportService gfReportService;
    @Autowired
    private FjFileConfig fileConfig;
    @Autowired
    private PictureSaveHandler pictureSaveHandler;
    @Autowired
    IFileMapperDf iFileMapperDf;
    @Autowired
    IWaylineJobMapper waylineJobMapper;
    @Autowired
    private IWaylineRedisService waylineRedisService;
    @Autowired
    FanWaylinePointsMapper  fanWaylinePointsMapper;
    @Autowired
    PubWaylineJobPlanDfMapper pubWaylineJobPlanDfMapper;
    @Autowired
    private IDeviceMapper deviceMapper;
//  OssServiceContext还是IOssService需要区分
    @Autowired
    private OssServiceContext ossService;
    @Autowired
    IFileMapper fileMapper;
    @Autowired
    private IWorkspaceMapper workspaceMapper;
    @Autowired
    private ResultService resultService;
    @Autowired
    private IFileServiceDf fileService;
    @Autowired
    UniPointMapper2 uniPointMapper2;
    @Autowired
    SolarPanelAreaMapper solarPanelAreaMapper;
    @Autowired
    DefectEntityMapper defectEntityMapper;

    @Autowired
    private uavReportMapper uavReportMapper;

    @Autowired
    private com.dji.sample.df.electricInspectionDf.service.PlanWaylineSequenceService planWaylineSequenceService;

    /**
     * 保存巡检图片并分析
     */
    @PostMapping("/pictureSave")
    public Result pictureSaveAndAnalysis(@RequestBody JSONObject jsonObject, HttpServletRequest httpRequest) throws Exception {
        String jobId = jsonObject.get("jobId").toString();
        WaylineJobEntity constructionCandidate = waylineJobMapper.selectOne(new LambdaQueryWrapper<WaylineJobEntity>().eq(WaylineJobEntity::getJobId, jobId));
        if (isConstruction(constructionCandidate)) return Result.warn("工地任务仅允许通过工地结果页手动提交分析");
        boolean fromJobMonitor = jsonObject.getBooleanValue("fromJobMonitor");
        if (centerOrdinaryTasks.findJob(jobId) != null) {
            return Result.analyzing("上级普通航线任务仅在媒体稳定后处理冻结选中点位，不执行全航线分析");
        }
        log.info("图片保存分析请求: jobId={}, fromJobMonitor={}, caller={}", jobId, fromJobMonitor,
                httpRequest == null ? "internal" : httpRequest.getRemoteAddr());
        WaylineJobEntity waylineJobEntity = waylineJobMapper.selectOne(new LambdaQueryWrapper<WaylineJobEntity>().eq(WaylineJobEntity::getJobId, jobId));
        if (Boolean.TRUE.equals(waylineJobEntity == null ? null : waylineJobEntity.getFrogJumpMode())
                && !fromJobMonitor && waylineJobEntity != null) {
            if (!Objects.equals(waylineJobEntity.getStatus(), 3)) {
                log.info("任务尚未完成，外部图片分析请求暂不执行: jobId={}, status={}", jobId, waylineJobEntity.getStatus());
                return Result.analyzing("任务尚未完成，请稍后尝试");
            }
            if (waylineJobEntity.getIsAnalyzed() == null) {
                log.info("任务已完成但媒体稳定等待未结束，外部图片分析请求暂不执行: jobId={}", jobId);
                return Result.analyzing("任务媒体仍在稳定等待，请稍后尝试");
            }
        }
        // 断点续飞媒体保护：
        // 1) 媒体基数存在 = 续飞媒体尚未传完（未收到 OK）
        // 2) 库内媒体数小于任务媒体总数 = 媒体仍在上传
        // 此窗口内的分析必然不全，且会把任务提前标记为已分析，导致媒体传齐后的全量重析被跳过，非监控调用统一拦截
        if (!fromJobMonitor && waylineJobEntity != null) {
            boolean resumeUploading = waylineRedisService.getWaylineJobMediaBase(jobId).isPresent();
            boolean mediaIncomplete = false;
            if (!resumeUploading && Objects.nonNull(waylineJobEntity.getMediaCount()) && waylineJobEntity.getMediaCount() > 0) {
                int dbMediaCount = iFileMapperDf.selectList(new LambdaQueryWrapper<MediaFileEntity>()
                        .eq(MediaFileEntity::getJobId, jobId)).size();
                mediaIncomplete = dbMediaCount < waylineJobEntity.getMediaCount();
            }
            if (resumeUploading || mediaIncomplete) {
                log.info("任务媒体尚未上传完成，外部图片分析请求暂不执行: jobId={}, resumeUploading={}, mediaCount={}",
                        jobId, resumeUploading, waylineJobEntity.getMediaCount());
                return Result.analyzing("任务媒体仍在上传，请稍后尝试");
            }
        }
        waylineJobEntity.setIsReported(0);
        waylineJobMapper.updateById(waylineJobEntity);
//      正在分析（实则是正在保存加分析）
        PubWaylineJobPlanDfEntity pubWaylineJobPlanDfEntity = pubWaylineJobPlanDfMapper.selectOne(new LambdaQueryWrapper<PubWaylineJobPlanDfEntity>()
                .eq(PubWaylineJobPlanDfEntity::getPlanId, waylineJobEntity.getPlanId()));
//      航点航线计划
        if(pubWaylineJobPlanDfEntity!=null && pubWaylineJobPlanDfEntity.getPlanType()==0){

            waylineJobEntity.setIsAnalyzed(2);
            waylineJobMapper.updateById(waylineJobEntity);
            Result<Map> result = pictureSaveHandler.pictureSave(jobId);
            if(result.getCode() == 0){
                Map data = result.getData();
                resultService.handleUavResult(data,"e3dea0f5-37f2-4d79-ae58-490af3228069",jobId);
                log.info("进行分析------");
                return Result.success("success");
            }
//          return Result.notfan("不是风机任务");
        }
//      普通计划直接保存
        if(pubWaylineJobPlanDfEntity!=null && pubWaylineJobPlanDfEntity.getPlanType()==3){
           waylineJobEntity.setIsAnalyzed(2);
           waylineJobMapper.updateById(waylineJobEntity);
           pictureSaveHandler.pictureSave(jobId);
           return Result.success("success");
        }
//      光伏计划先直接保存
        if(pubWaylineJobPlanDfEntity!=null && pubWaylineJobPlanDfEntity.getPlanType()==4){
            waylineJobEntity.setIsAnalyzed(2);
            waylineJobMapper.updateById(waylineJobEntity);
            Result result = pictureSaveHandler.pictureSave(jobId);
            if (result.getCode() == 0) {
                AnalysisRequest request = new AnalysisRequest();
                request.setFunction("defect_gfxj");
                request.setFile_path(fileConfig.getFilePictrueUrl() + jobId);
                // 动态生成文件名列表
                List<MediaFileEntity> mediaFileEntities = iFileMapperDf.selectList(new LambdaQueryWrapper<MediaFileEntity>().
                        eq(MediaFileEntity::getJobId, jobId).orderByAsc(MediaFileEntity::getId));
                List<String> fileNames = new ArrayList<>();
                for (MediaFileEntity mediaFileEntity : mediaFileEntities) {
                    String fileName = mediaFileEntity.getFileName();
                    fileNames.add(fileName);
                }
                request.setFile_name(ImageFileNameUtils.jpegToJpg(fileNames));
                log.info("光伏计划媒体文件为："+fileNames);
                log.info("光伏计划分析服务request为："+request);
                AnalysisResponse response = gfReportService.sendGfAnalysisRequest(request);
                if (response != null) {
                    System.out.println("分析结果: " + response);
                }
                gfReportService.processAndAddDefects(response, jobId);
 //             加一个组件定位接口调用
                GfPositionRequest gfPositionRequest = new GfPositionRequest();
//              传参赋值
                List<DefectEntity> defectEntities = defectEntityMapper.selectList(new LambdaQueryWrapper<DefectEntity>().eq(DefectEntity::getJobId, jobId));
                List<GfPositionRequest.Image> images = gfReportService.producePositionParam(defectEntities);
                String solarPanelId = pubWaylineJobPlanDfEntity.getSolarPanelId().split(",")[0];
                SolarPanelArea solarPanelArea = solarPanelAreaMapper.selectOne(new LambdaQueryWrapper<SolarPanelArea>()
                        .eq(SolarPanelArea::getId, solarPanelId));
                String orthophotoId = pubWaylineJobPlanDfEntity.getOrthophotoId();
                if (orthophotoId == null || orthophotoId.trim().isEmpty()) {
                    orthophotoId = solarPanelArea != null ? solarPanelArea.getOrthophotoId() : null;
                }
                if (solarPanelArea != null) {
                    for (GfPositionRequest.Image image : images) {
                        image.setAreaHeight(solarPanelArea.getAreaHeight());
                        image.setPanelHeight(solarPanelArea.getPanelHeight());
                    }
                }
                gfPositionRequest.setImages(images);
                gfPositionRequest.setInspectionId(jobId);
                gfPositionRequest.setOrthophotoId(orthophotoId);
                ObjectMapper objectMapper = new ObjectMapper();
                String actualJson = objectMapper.writeValueAsString(gfPositionRequest);
                System.out.println("光伏定位服务请求JSON为：" + actualJson);
//              发送请求
                GfPositionResponse gfPositionResponse = gfReportService.sendGfPositionRequest(gfPositionRequest);
                gfReportService.processAndUptDefects(gfPositionResponse, jobId);
//              分析完成
                waylineJobEntity.setIsAnalyzed(1);
                log.info(jobId+"光伏巡检图片分析完成。。。");
                waylineJobMapper.updateById(waylineJobEntity);
                return Result.success("success");
            }
            return Result.success("success");
        }
//      风机计划
        if(pubWaylineJobPlanDfEntity!=null && pubWaylineJobPlanDfEntity.getPlanType()==1){
            waylineJobEntity.setIsAnalyzed(2);
            waylineJobMapper.updateById(waylineJobEntity);
            Result result = pictureSaveHandler.pictureSave(jobId);
            if (result.getCode() == 0) {
                AnalysisRequest request = new AnalysisRequest();
                request.setFunction("defect_fjxj");
                request.setFile_path(fileConfig.getFilePictrueUrl() + jobId);
                // 动态生成文件名列表
                List<MediaFileEntity> mediaFileEntities = iFileMapperDf.selectList(new LambdaQueryWrapper<MediaFileEntity>().
                        eq(MediaFileEntity::getJobId, jobId).orderByAsc(MediaFileEntity::getId));

                FanWaylinePoints fanWaylinePoints = fanWaylinePointsMapper.selectOne(new LambdaQueryWrapper<FanWaylinePoints>()
                        .eq(FanWaylinePoints::getJobId, jobId));
                JSONArray jsonArray = new JSONArray();
                Integer jobType = fanWaylinePoints.getJobType();
                JSONArray djiPoints = JSON.parseArray(fanWaylinePoints.getDjiFanPoints());
                JSONArray videoPoints = JSON.parseArray(fanWaylinePoints.getVideoFanPoints());
                if(jobType==0){
                    jsonArray.addAll(djiPoints);
                }else if(jobType==1){
                    jsonArray.addAll(videoPoints);
                    jsonArray.addAll(djiPoints);
                }
                List<String> fileNames = uavReportService.generateFjFileNames(mediaFileEntities, jsonArray);
                log.info("风机计划媒体文件为："+fileNames);
                log.info("风机计划分析服务request为："+request);
                request.setFile_name(fileNames);
                AnalysisResponse response = uavReportService.sendFjAnalysisRequest(request);
                if (response != null) {
                    System.out.println("风机计划分析结果:" + response);
                }
                uavReportService.processAndAddDefects(response, jobId);
//              分析完成
                waylineJobEntity.setIsAnalyzed(1);
                log.info(jobId+"风机计划分析完成。。。");
                waylineJobMapper.updateById(waylineJobEntity);
                return Result.success("success");
            }
        }
        return Result.success("success");
    }

    /**
     * 供任务监控器在进程内直接调用，保持原有调用方式。
     */
    public Result pictureSaveAndAnalysis(JSONObject jsonObject) throws Exception {
        return pictureSaveAndAnalysis(jsonObject, null);
    }

    @PostMapping("/syncOrdinaryImages")
    public Result syncOrdinaryImages(@RequestBody JSONObject body, HttpServletRequest request) {
        String jobId = body == null ? null : body.getString("jobId");
        if (jobId == null || !jobId.matches("[a-zA-Z0-9_-]+")) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "任务标识无效");
        }
        WaylineJobEntity job = waylineJobMapper.selectOne(new LambdaQueryWrapper<WaylineJobEntity>()
                .eq(WaylineJobEntity::getJobId, jobId));
        if (job == null) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "任务不存在");
        requireOrdinaryWorkspace(job, request);
        if (!isOrdinary(job)) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "仅普通航线任务支持同步图片结果");
        }
        try {
            return Result.success(pictureSaveHandler.syncOrdinaryImages(job));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        } catch (IOException e) {
            log.error("普通任务图片同步失败: jobId={}", jobId, e);
            return Result.error("图片同步失败，请重试");
        }
    }

    @GetMapping("/isAnalyzed")
    public Result isAnalyzed(@RequestParam String jobId) {
        WaylineJobEntity waylineJobEntity = waylineJobMapper.selectOne(new LambdaQueryWrapper<WaylineJobEntity>().eq(WaylineJobEntity::getJobId, jobId));
        if (isConstruction(waylineJobEntity)) return Result.success(5); // manual construction workflow; never auto-submit
        Integer isAnalyzed = waylineJobEntity.getIsAnalyzed();
        if(isAnalyzed == null){
            return Result.success(0);
        }else if(isAnalyzed == 1){
            return Result.success(1);
        }else if(isAnalyzed == 2){
            return Result.success(2);
        } else if (isAnalyzed == 3) {
//          不是风机任务，无需分析
            return Result.success(3);
        } else if (isAnalyzed == 4) {
//          还在保存截图文件
            return Result.success(4);
        }
        return Result.success(0);
    }


    /**
     * 巡视报告界面接口-巡视报告生成
     */
    @PostMapping("/createTaskReport")
    public Result createHisTaskReport(@RequestBody JSONObject jsonObject, HttpServletRequest request) {
        WaylineJobEntity job = waylineJobMapper.selectOne(new LambdaQueryWrapper<WaylineJobEntity>()
                .eq(WaylineJobEntity::getJobId, jsonObject.getString("jobId")));
        if (isOrdinary(job)) {
            requireOrdinaryWorkspace(job, request);
            com.dji.sample.common.model.CustomClaim claim = (com.dji.sample.common.model.CustomClaim) request.getAttribute(com.dji.sample.component.AuthInterceptor.TOKEN_CLAIM);
            return generateCollectionReport(job, claim.getUsername());
        }
        return createHisTaskReport(jsonObject);
    }

    /**
     * 多航线计划“本次执行”的汇总报告。
     * 与普通计划任务的“下载报告”一致，使用同一套 Excel 采集模板；
     * 区别只是把本次多条航线的图片汇总进同一份报告。
     * 生成耗时较长（逐张写图、红外逐张测温），因此受理后立即返回，前端通过状态接口确认结果。
     * 执行过程中随时可生成：只要本次执行还没结束，就按当前已飞航线的图片重新汇总。
     * @param jsonObject 需包含 runId
     */
    @PostMapping("/createPlanRunReport")
    public Result createPlanRunReport(@RequestBody JSONObject jsonObject) {
        String runId = jsonObject.getString("runId");
        if (runId == null || runId.isEmpty()) {
            return Result.warn("缺少执行批次标识");
        }
        List<WaylineJobEntity> jobs = planWaylineSequenceService.runJobs(runId);
        if (jobs.isEmpty()) {
            return Result.warn("本次执行没有可汇总的作业");
        }
        try {
            if (!planRunReportTaskService.submit(runId)) {
                return Result.warn("报告正在生成，请稍后再试");
            }
            return Result.success("已开始生成报告");
        } catch (IllegalArgumentException e) {
            return Result.warn(e.getMessage());
        }
    }

    /**
     * 查询本次执行汇总报告的生成状态。
     * status: GENERATING 生成中 / SUCCESS 可下载 / FAILED 失败 / 空串 尚未生成
     * @param runId 执行批次标识
     */
    @GetMapping("/planRunReportStatus")
    public Result planRunReportStatus(@RequestParam String runId) {
        if (runId == null || runId.isEmpty()) {
            return Result.warn("缺少执行批次标识");
        }
        java.util.Map<String, String> data = new java.util.HashMap<>();
        data.put("status", planRunReportTaskService.statusOf(runId));
        data.put("message", planRunReportTaskService.messageOf(runId));
        return Result.success(data);
    }

    /**
     * 下载某次执行批次的汇总报告（Excel）。
     */
    @GetMapping("/downloadPlanRunReport")
    public ResponseEntity<?> downloadPlanRunReport(@RequestParam String runId) throws Exception {
        // 报告文件可能正在写入，统一以状态为准，避免下载到写了一半的文件
        if (!planRunReportTaskService.reportReady(runId)) {
            // 业务拒绝用 200 + JSON，前端拦截器可直接展示提示，不产生协议层报错
            boolean generating = com.dji.sample.df.uavCommonHandleDf.service.impl.PlanRunReportTaskService
                    .STATUS_GENERATING.equals(planRunReportTaskService.statusOf(runId));
            return ResponseEntity.ok(generating
                    ? com.df.framework.vo.Result.warn("报告正在生成中，请稍候再下载")
                    : com.df.framework.vo.Result.warn("报告尚未生成，请先点击生成完整报告"));
        }
        Path path = collectionXlsReportService.runReportPath(runId).normalize();
        File file = path.toFile();
        if (!file.isFile()) {
            return ResponseEntity.notFound().build();
        }
        Resource resource = new UrlResource(file.toURI());
        String encodedFileName = new String(file.getName().getBytes("UTF-8"), "ISO-8859-1");
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + encodedFileName + "\"");
        return ResponseEntity.ok().headers(headers)
                .contentLength(file.length())
                .contentType(org.springframework.http.MediaType.parseMediaType("application/vnd.ms-excel"))
                .body(resource);
    }

    private boolean isOrdinary(WaylineJobEntity job) {
        if (job == null || job.getPlanId() == null) return false;
        PubWaylineJobPlanDfEntity plan = pubWaylineJobPlanDfMapper.selectOne(new LambdaQueryWrapper<PubWaylineJobPlanDfEntity>()
                .eq(PubWaylineJobPlanDfEntity::getPlanId, job.getPlanId()));
        return plan != null && Integer.valueOf(3).equals(plan.getPlanType());
    }

    private void requireOrdinaryWorkspace(WaylineJobEntity job, HttpServletRequest request) {
        com.dji.sample.common.model.CustomClaim claim = request == null ? null :
                (com.dji.sample.common.model.CustomClaim) request.getAttribute(com.dji.sample.component.AuthInterceptor.TOKEN_CLAIM);
        if (claim == null || claim.getWorkspaceId() == null || claim.getWorkspaceId().isBlank())
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录工作空间");
        if (!claim.getWorkspaceId().equals(job.getWorkspaceId()))
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "任务不存在");
    }

    private Path collectionReportPath(String jobId) {
        if (jobId == null || !jobId.matches("[a-zA-Z0-9_-]+")) throw new IllegalArgumentException("任务标识无效");
        return Paths.get(fileConfig.getFileReportPath()).resolve("collection_" + jobId + ".xls");
    }

    @Autowired
    private com.dji.sample.df.uavCommonHandleDf.service.impl.CollectionXlsReportService collectionXlsReportService;

    @Autowired
    private com.dji.sample.df.uavCommonHandleDf.service.impl.PlanRunReportTaskService planRunReportTaskService;

    private Result generateCollectionReport(WaylineJobEntity job, String operator) {
        try {
            Path path = collectionXlsReportService.generate(job, operator);
            java.util.Map<String, String> metadata = new java.util.HashMap<>();
            metadata.put("filename", path.getFileName().toString());
            metadata.put("contentType", "application/vnd.ms-excel");
            return Result.success(metadata);
        } catch (IllegalArgumentException e) { return Result.warn(e.getMessage()); }
    }

    @GetMapping(value = "/collectionReportPreview", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> collectionReportPreview(@RequestParam String jobId, HttpServletRequest request) {
        WaylineJobEntity job = waylineJobMapper.selectOne(new LambdaQueryWrapper<WaylineJobEntity>().eq(WaylineJobEntity::getJobId, jobId));
        if (!isOrdinary(job)) return ResponseEntity.notFound().build();
        requireOrdinaryWorkspace(job, request);
        try {
            return ResponseEntity.ok().header("Cache-Control", "no-store")
                    .header("Content-Security-Policy", "default-src 'none'; img-src data:; style-src 'unsafe-inline'")
                    .body(collectionXlsReportService.preview(jobId));
        } catch (IllegalArgumentException e) { return ResponseEntity.notFound().build(); }
    }

    public Result createHisTaskReport(JSONObject jsonObject) {
        WaylineJobEntity candidate = waylineJobMapper.selectOne(new LambdaQueryWrapper<WaylineJobEntity>()
                .eq(WaylineJobEntity::getJobId, jsonObject.getString("jobId")));
        if (isConstruction(candidate)) return Result.warn("工地报告服务尚未接入，请在工地任务结果中查看分析状态");
        if (isOrdinary(candidate)) {
            return generateCollectionReport(candidate, "未提供");
        }
        String jobId = jsonObject.get("jobId").toString();
        WaylineJobEntity waylineJobEntity = waylineJobMapper.selectOne(new LambdaQueryWrapper<WaylineJobEntity>().eq(WaylineJobEntity::getJobId, jobId));
        Integer isAnalyzed = waylineJobEntity.getIsAnalyzed();
        if(isAnalyzed == null){
            return Result.analyzing("巡检结果还在分析，请稍后尝试");
        }else {
            Integer isReported = waylineJobEntity.getIsReported();
            if(isReported == 1){
                return Result.duplicate("巡检结果已生成巡检报告，无需重复生成");
            }
        }
        int reportLockRows = waylineJobMapper.update(null, new LambdaUpdateWrapper<WaylineJobEntity>()
                .eq(WaylineJobEntity::getJobId, jobId)
                .ne(WaylineJobEntity::getIsReported, 1)
                .set(WaylineJobEntity::getIsReported, 1));
        if (reportLockRows == 0) {
            return Result.duplicate("巡检报告正在生成或已生成，请勿重复提交");
        }
        PubWaylineJobPlanDfEntity pubWaylineJobPlanDfEntity = pubWaylineJobPlanDfMapper.selectOne(new LambdaQueryWrapper<PubWaylineJobPlanDfEntity>()
                .eq(PubWaylineJobPlanDfEntity::getPlanId, waylineJobEntity.getPlanId()));
        Integer planType = pubWaylineJobPlanDfEntity.getPlanType();
        String reportId =null;
        if(planType==0){
//           航点航线任务生成报告
             log.info("生成航点航线任务报告...");
             reportId = uavReportService.createNewReport(jobId);
             uavReportService.genNormalPatrolTaskWordNew(reportId,jobId);
        }else if(planType==1){
//           风机任务生成报告
             log.info("生成风机任务报告...");
             reportId = uavReportService.createNewReport(jobId);
             uavReportService.genFjPatrolTaskWordNew(reportId,jobId);
        } else if (planType==4) {
//           光伏任务生成报告
            log.info("生成光伏任务报告...");
            reportId = uavReportService.createNewReport(jobId);
            uavReportService.genGfPatrolTaskWordNew(reportId,jobId);

        }

        return Result.success("reportId:"+reportId);
    }

//  删除报告，重新生成报告用，之前调用
    @GetMapping("deleteReport")
    public Result deleteReport(@RequestParam String jobId, HttpServletRequest request) {
        WaylineJobEntity waylineJobEntity = waylineJobMapper.selectOne(
                new LambdaQueryWrapper<WaylineJobEntity>()
                        .eq(WaylineJobEntity::getJobId, jobId)
        );
        if (isOrdinary(waylineJobEntity)) {
            requireOrdinaryWorkspace(waylineJobEntity, request);
            synchronized (collectionXlsReportService) {
                try {
                    Files.deleteIfExists(collectionReportPath(jobId));
                    return Result.success("采集报告已重置，原图不受影响");
                } catch (IOException e) {
                    return Result.error("报告重置失败，请稍后重试");
                }
            }
        }
        String taskName = waylineJobEntity.getName();
        boolean isFileDeleted = deleteReportFile(new File(fileConfig.getFileReportPath() + "/" + buildReportFileName(taskName, jobId)), taskName)
                | deleteReportFile(new File(fileConfig.getFileReportPath() + "/" + taskName + ".docx"), taskName);
        waylineJobEntity.setIsReported(0);
        waylineJobMapper.updateById(waylineJobEntity);
        if (isFileDeleted) {
            return Result.success("报告删除成功，可以重新生成");
        } else {
            return Result.error("报告删除失败，请检查文件是否存在");
        }
    }

    @GetMapping("/exportPic")
    public void exportPic(@RequestParam String jobId, HttpServletResponse response) throws Exception {
        List<MediaFileDTO> allFiles = fileService.getMediaDileByJobId3(jobId, "e3dea0f5-37f2-4d79-ae58-490af3228069");

        if (allFiles == null || allFiles.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            response.getWriter().write("未找到相关图片文件");
            return;
        }

        // 设置响应头
        String zipFileName = "exported_images_" + jobId + ".zip";
        response.setContentType("application/zip");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + zipFileName + "\"");

        try (ZipOutputStream zipOut = new ZipOutputStream(response.getOutputStream())) {
            for (MediaFileDTO mediaFileDTO : allFiles) {
                // 获取原始文件名
                String originalFileName = mediaFileDTO.getFileName();
                // 将.jpeg替换为.jpg
                String newFileName = originalFileName.replace(".jpeg", ".jpg");

                Integer pointPos = extractWaypointNumber(newFileName);
                String picType = extractTOrV(newFileName);
                WaylineJobEntity waylineJobEntity = waylineJobMapper.selectOne(new LambdaQueryWrapper<WaylineJobEntity>()
                        .eq(WaylineJobEntity::getJobId, jobId));
                UniPoint uniPoint = uniPointMapper2.selectOne(new LambdaQueryWrapper<UniPoint>()
                        .eq(UniPoint::getWaylineId, waylineJobEntity.getFileId())
                        .eq(UniPoint::getWaylinePointPos, pointPos)
                        .eq(UniPoint::getPicType,picType));
//                  对接分析服务唯一标识
                String regId=uniPoint.getPointCode()+picType;

                String filePictureUrl = fileConfig.getRecfilePath() + fileConfig.getRecfileNativePath() +
                        jobId + "/" + regId +"_" + newFileName;  // 注意：这里还是使用原始文件名读取文件

                File imageFile = new File(filePictureUrl);

                if (imageFile.exists() && imageFile.isFile()) {
                    // 创建ZIP条目，使用新的文件名
                    String entryName = regId + "_" + newFileName;
                    ZipEntry zipEntry = new ZipEntry(entryName);
                    zipEntry.setSize(imageFile.length());
                    zipEntry.setTime(imageFile.lastModified());
                    zipOut.putNextEntry(zipEntry);

                    // 将文件内容写入ZIP
                    try (FileInputStream fis = new FileInputStream(imageFile)) {
                        byte[] buffer = new byte[1024];
                        int len;
                        while ((len = fis.read(buffer)) > 0) {
                            zipOut.write(buffer, 0, len);
                        }
                    }
                    zipOut.closeEntry();
                } else {
                    // 可以记录日志，文件不存在
                    System.out.println("文件不存在: " + filePictureUrl);
                }
            }
            zipOut.finish();
        }
    }

    public Integer extractWaypointNumber(String fileName) {
        if (fileName == null || fileName.isEmpty()) {
            return null;
        }

        // 正则表达式：匹配"航点"后面的一个或多个数字
        // 注意：航点可能是中文，数字可能是一位或多位
        Pattern pattern = Pattern.compile("航点(\\d+)");
        Matcher matcher = pattern.matcher(fileName);

        if (matcher.find()) {
            try {
                return Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException e) {
                // 如果数字太大或格式错误，返回null
                return null;
            }
        }

        return null;
    }

    public static String extractTOrV(String fileName) {
        if (fileName == null || fileName.isEmpty()) {
            return null;
        }

        // 移除路径和扩展名，只获取文件名部分
        String nameWithoutPath = fileName.substring(fileName.lastIndexOf('/') + 1);
        nameWithoutPath = nameWithoutPath.substring(nameWithoutPath.lastIndexOf('\\') + 1);
        String nameWithoutExt = nameWithoutPath.split("\\.", 2)[0];

        // 方法1：使用正则表达式匹配_T_或_V_模式
        Pattern pattern = Pattern.compile("_(T|V)_");
        Matcher matcher = pattern.matcher(nameWithoutExt);

        if (matcher.find()) {
            return matcher.group(1);  // 直接返回字符串
        }
        return null;
    }


    /**
     * 删除报告文件
     */
    private boolean deleteReportFile(File reportFile, String fileName) {
        if (reportFile.exists()) {
            if (reportFile.delete()) {
                log.info("报告文件删除成功: {}", fileName);
                return true;
            } else {
                log.error("报告文件删除失败: {}", fileName);
                return false;
            }
        } else {
            log.warn("报告文件不存在: {}", fileName);
            return true; // 文件不存在也算删除成功
        }
    }

    @GetMapping("/download")
    public ResponseEntity<Resource> downloadFile(@RequestParam String jobId, HttpServletRequest request) {
        WaylineJobEntity candidate = waylineJobMapper.selectOne(new LambdaQueryWrapper<WaylineJobEntity>()
                .eq(WaylineJobEntity::getJobId, jobId));
        boolean ordinary = isOrdinary(candidate);
        if (ordinary) requireOrdinaryWorkspace(candidate, request);
        try {
            WaylineJobEntity waylineJobEntity = waylineJobMapper.selectOne(
                    new LambdaQueryWrapper<WaylineJobEntity>()
                            .eq(WaylineJobEntity::getJobId, jobId)
            );
            String name = waylineJobEntity.getName();
            String filePath = ordinary ? collectionReportPath(jobId).toString() : resolveReportFilePath(name, jobId);
            Path path = Paths.get(filePath).normalize();
            File file = path.toFile();

            if (!file.exists()) {
                return ResponseEntity.notFound().build();
            }

            if (!file.isFile()) {
                return ResponseEntity.badRequest().build();
            }

            Resource resource = new UrlResource(file.toURI());
            String contentType = ordinary ? "application/vnd.ms-excel" : Files.probeContentType(path);
            if (contentType == null) {
                contentType = "application/octet-stream";
            }

            String encodedFileName = new String(file.getName().getBytes("UTF-8"), "ISO-8859-1");

            HttpHeaders headers = new HttpHeaders();
            headers.add(HttpHeaders.CONTENT_DISPOSITION,
                    ordinary ? org.springframework.http.ContentDisposition.attachment().filename("采集报告_" + jobId + ".xls", java.nio.charset.StandardCharsets.UTF_8).build().toString()
                            : "attachment; filename=\"" + encodedFileName + "\"");
            headers.add(HttpHeaders.CONTENT_TYPE, contentType);
            headers.add(HttpHeaders.CONTENT_LENGTH, String.valueOf(file.length()));
            headers.add("Cache-Control", "no-cache, no-store, must-revalidate");
            headers.add("Pragma", "no-cache");
            headers.add("Expires", "0");

            return ResponseEntity.ok()
                    .headers(headers)
                    .contentLength(file.length())
                    .contentType(MediaType.parseMediaType(contentType))
                    .body(resource);
        } catch (Exception e) {
            log.error("文件下载失败: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();

        }
    }



    /**
     * 查看巡视报告
     */
    @PostMapping("/lookReport")
    public Result<TaskReportDTO> lookReport(@RequestBody HisUniTaskParamsDTO params) {
        ParamsUtils.isBlank(params, "taskPatrolledId");
        TaskReportDTO dto = reportService.lookReport(params);
        return Result.success(dto);
    }

    /**
     * 保存视频截图
     */
    @PostMapping("/savePic")
    public Result savePic(@RequestBody JSONObject jsonResponse) {
        log.info("收到风机不停机视频算法主动调用返回数据：" + jsonResponse);
        String jobId = jsonResponse.getString("jobId");
        WorkspaceEntity workspaceEntity = workspaceMapper.selectOne(new LambdaQueryWrapper<>());
        String workspaceId = workspaceEntity.getWorkspaceId();
        WaylineJobEntity waylineJobEntity = waylineJobMapper.selectOne(new LambdaQueryWrapper<WaylineJobEntity>().
                eq(WaylineJobEntity::getJobId, jobId));
        PubWaylineJobPlanDfEntity pubWaylineJobPlanDfEntity = pubWaylineJobPlanDfMapper.selectOne(new LambdaQueryWrapper<PubWaylineJobPlanDfEntity>()
                .eq(PubWaylineJobPlanDfEntity::getPlanId, waylineJobEntity.getPlanId()));
//              处理抓拍图片
                String filePath = jsonResponse.getString("file_path");
                JSONArray imageList = jsonResponse.getJSONArray("imageList");
                for (int i = 0; i < imageList.size(); i++) {
                    try {
                        File checkFile = new File(filePath + imageList.getString(i));
                        if (!checkFile.exists()) {
                            log.warn("文件不存在: {}", filePath + imageList.getString(i));
                            continue;  // 跳过这个文件
                        }
                        if (!checkFile.isFile()) {
                            log.warn("路径不是文件: {}", filePath + imageList.getString(i));
                            continue;
                        }
                        if (checkFile.length() == 0) {
                            log.warn("文件为空: {}", filePath + imageList.getString(i));
                            continue;
                        }
                        MultipartFile file = convert(checkFile);
                        // 先检查文件是否存在且是文件（不是目录）
                        log.info("风机不停机保存视频截图文件："+file.getOriginalFilename());
                        String ObjectKey= OssConfiguration.objectDirPrefix + "/" + jobId + "/" +file.getOriginalFilename();;
                        ossService.putObject(OssConfiguration.bucket, ObjectKey, file.getInputStream());
                        com.dji.sample.media.model.MediaFileEntity mediaFileEntity = new com.dji.sample.media.model.MediaFileEntity();
                        mediaFileEntity.setFileId(UUID.randomUUID().toString());
                        mediaFileEntity.setFileName(file.getOriginalFilename());
                        mediaFileEntity.setFilePath(OssConfiguration.objectDirPrefix + "/" + jobId);
                        mediaFileEntity.setObjectKey(ObjectKey);
                        mediaFileEntity.setJobId(jobId);
                        mediaFileEntity.setWorkspaceId(workspaceId);
                        DeviceEntity dockEntity = deviceMapper.selectOne(new LambdaQueryWrapper<DeviceEntity>().eq(DeviceEntity::getDeviceSn, pubWaylineJobPlanDfEntity.getDockSn()));
                        mediaFileEntity.setDrone(dockEntity.getDeviceSn());
//                     负载暂时不写
                        mediaFileEntity.setPayload(null);
                        mediaFileEntity.setIsOriginal(true);
                        log.info("风机不停机插入截图文件入库："+mediaFileEntity);
                        fileMapper.insert(mediaFileEntity);
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                }
                log.info("风机不停机（算法主动调用）开始执行保存点位逻辑...");
//              截图点位入库
                FanWaylinePoints fanWaylinePoints = fanWaylinePointsMapper.selectOne(new LambdaQueryWrapper<FanWaylinePoints>()
                        .eq(FanWaylinePoints::getJobId, jobId)
                        .orderByDesc(FanWaylinePoints::getId)
                        .last("LIMIT 1"));
                for (int i = 0; i < imageList.size(); i++) {
                    String fileName = imageList.getString(i);
                    imageList.set(i, fileName.replace(".jpg", ""));
                }
                JSONArray jsonArray = new JSONArray();
                String videoFanPoints = fanWaylinePoints.getVideoFanPoints();
                if (videoFanPoints != null) {
                    JSONArray videoPoints = JSON.parseArray(videoFanPoints);
                    jsonArray.addAll(videoPoints);
                    jsonArray.addAll(imageList);
                }else {
                    jsonArray.addAll(imageList);
                }
                fanWaylinePoints.setVideoFanPoints(jsonArray.toJSONString());
                fanWaylinePointsMapper.updateById(fanWaylinePoints);
//              保存job的保存标志位，正面保存完是1，反面保存完是2
                String segment = jsonResponse.getString("segment");
                if(segment.equals("front")){
                    waylineJobEntity.setIsSaved(1);
                    waylineJobMapper.updateById(waylineJobEntity);
                }else if(segment.equals("back")){
                    waylineJobEntity.setIsSaved(2);
                    waylineJobMapper.updateById(waylineJobEntity);
                }
                log.info("风机不停机（算法主动调用）执行保存点位逻辑结束");
           return Result.success("保存成功");
    }


    public static MultipartFile convert(File file) throws IOException {
        return new CustomMultipartFile(
                file.getName(), file
        );
    }

    static class CustomMultipartFile implements MultipartFile {
        private final String name;
        private final File file;
        private FileInputStream fis;

        public CustomMultipartFile(String name, File file) throws IOException {
            this.name = name;
            this.file = file;
            this.fis = new FileInputStream(file);
        }

        @Override public String getName() { return name; }
        @Override public String getOriginalFilename() { return name; }
        @Override public String getContentType() { return null; }
        @Override public boolean isEmpty() { return file.length() == 0; }
        @Override public long getSize() { return file.length(); }

        @Override
        public byte[] getBytes() throws IOException {
            return new byte[0];
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return fis; // 直接返回文件流
        }

        @Override
        public void transferTo(File dest) throws IOException {
            Files.copy(fis, dest.toPath());
        }
    }


    private static final long MAX_FOLDER_SIZE = 1024 * 1024 * 1024;
    private static final int MAX_FILE_COUNT = 10000;

    /**
     * 最直接的解决方案 - 使用HttpServletResponse直接写入
     * GET /api/files/download-folder?path=/home/user/documents
     */
    @GetMapping("/download-folder")
    public void downloadFolderAsZip(
            @RequestParam String jobId,
            HttpServletResponse response) throws IOException {
        String filePath = fileConfig.getFilePictrueUrl()+jobId;
        try {
            // 验证路径

            Path folderPath = validateAndResolvePath(filePath);

            if (!Files.exists(folderPath)) {
                sendJsonError(response, 404, "文件夹不存在: " + filePath);
                return;
            }

            if (!Files.isDirectory(folderPath)) {
                sendJsonError(response, 400, "路径不是文件夹: " + filePath);
                return;
            }

            // 检查大小
            FolderInfo folderInfo = calculateFolderInfo(folderPath);
            if (folderInfo.getFileCount() > MAX_FILE_COUNT) {
                sendJsonError(response, 413,
                        "文件夹包含文件过多，最多允许 " + MAX_FILE_COUNT + " 个文件");
                return;
            }

            if (folderInfo.getTotalSize() > MAX_FOLDER_SIZE) {
                sendJsonError(response, 413,
                        "文件夹太大，最大允许 " + formatFileSize(MAX_FOLDER_SIZE));
                return;
            }

            // 设置响应头
            String zipFileName = folderPath.getFileName() + ".zip";
            response.setContentType("application/zip");
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                    "attachment; filename=\"" + zipFileName + "\"");

            // 直接写入响应流
            try (ZipOutputStream zos = new ZipOutputStream(response.getOutputStream())) {
                zipFolderToStream(folderPath, folderPath.getFileName().toString(), zos);
                zos.finish();
            }

        } catch (InvalidPathException e) {
            sendJsonError(response, 400, "无效的路径格式: " + filePath);
        } catch (AccessDeniedException e) {
            sendJsonError(response, 403, "无权访问该文件夹: " + filePath);
        } catch (Exception e) {
            e.printStackTrace();
            sendJsonError(response, 500, "服务器内部错误: " + e.getMessage());
        }
    }

    /**
     * 发送JSON格式错误响应
     */
    private void sendJsonError(HttpServletResponse response, int status, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        PrintWriter writer = response.getWriter();
        writer.write("{\"success\":false,\"message\":\"" + message +
                "\",\"timestamp\":" + System.currentTimeMillis() + "}");
        writer.flush();
    }

    /**
     * 递归压缩文件夹到输出流
     */
    private void zipFolderToStream(Path sourcePath, String parentDir, ZipOutputStream zos)
            throws IOException {
        Files.walk(sourcePath)
                .filter(path -> !Files.isDirectory(path))
                .forEach(path -> {
                    try {
                        String zipPath = parentDir + "/" +
                                sourcePath.relativize(path).toString().replace("\\", "/");

                        ZipEntry zipEntry = new ZipEntry(zipPath);
                        zipEntry.setTime(Files.getLastModifiedTime(path).toMillis());
                        zos.putNextEntry(zipEntry);

                        try (InputStream is = Files.newInputStream(path)) {
                            byte[] buffer = new byte[8192];
                            int len;
                            while ((len = is.read(buffer)) > 0) {
                                zos.write(buffer, 0, len);
                            }
                        }

                        zos.closeEntry();
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
      }

        /**
         * 安全地验证和解析路径
         */
        private Path validateAndResolvePath(String userPath) throws IOException {
            // 解析路径
            Path requestedPath = Paths.get(userPath).normalize();

            // 防止路径遍历攻击
            if (requestedPath.toString().contains("..")) {
                throw new AccessDeniedException("路径包含非法字符");
            }
            return requestedPath;
        }

        /**
         * 计算文件夹信息
         */
        private FolderInfo calculateFolderInfo(Path folderPath) throws IOException {
            FolderInfo info = new FolderInfo();

            Files.walk(folderPath)
                    .forEach(path -> {
                        try {
                            if (Files.isRegularFile(path)) {
                                info.incrementFileCount();
                                info.addSize(Files.size(path));
                            }
                        } catch (IOException e) {
                            // 记录但继续处理其他文件
                            e.printStackTrace();
                        }
                    });

            return info;
        }

        private String formatFileSize(long size) {
            if (size < 1024) return size + " B";
            int exp = (int) (Math.log(size) / Math.log(1024));
            char unit = "KMGTPE".charAt(exp - 1);
            return String.format("%.2f %sB", size / Math.pow(1024, exp), unit);
        }

        /**
         * 文件夹信息类
         */
        private static class FolderInfo {
            private long fileCount = 0;
            private long totalSize = 0;

            public void incrementFileCount() {
                fileCount++;
            }

            public void addSize(long size) {
                totalSize += size;
            }

            public long getFileCount() {
                return fileCount;
            }

            public long getTotalSize() {
                return totalSize;
            }
        }


}


