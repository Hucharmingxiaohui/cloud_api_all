package com.dji.sample.df.cqDockDf.controller;

import com.df.framework.vo.Result;
import com.dji.sample.df.cqDockDf.model.dto.CqEuaPlanAddRequest;
import com.dji.sample.df.cqDockDf.model.dto.CqEuaPlanExecuteRequest;
import com.dji.sample.df.cqDockDf.model.dto.CqEuaPlanPageRequest;
import com.dji.sample.df.cqDockDf.model.dto.CqEuaPlanUpdateRequest;
import com.dji.sample.df.cqDockDf.model.dto.CqEuaTaskPictureListRequest;
import com.dji.sample.df.cqDockDf.model.dto.CqEuaTaskRecordPageRequest;
import com.dji.sample.df.cqDockDf.service.CqEuaPlanService;
import com.dji.sample.df.cqDockDf.service.CqEuaTaskReportService;
import com.dji.sample.df.cqDockDf.service.CqDockTaskStatusHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.server.ResponseStatusException;

import javax.annotation.Resource;
import javax.servlet.http.HttpServletRequest;
import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/cqDock/eua/plan")
public class CqEuaPlanController {

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Result> handleTaskReportStatus(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatus())
                .body(Result.error(exception.getReason()));
    }

    @Resource
    private CqEuaPlanService cqEuaPlanService;

    @Resource
    private CqEuaTaskReportService cqEuaTaskReportService;

    @Resource
    private CqDockTaskStatusHandler cqDockTaskStatusHandler;

    @Resource
    private com.dji.sample.df.cqDockDf.service.CqEuaTaskDeleteService taskDeleteService;

    private String workspace(HttpServletRequest request) {
        com.dji.sample.common.model.CustomClaim claim=(com.dji.sample.common.model.CustomClaim)
                request.getAttribute(com.dji.sample.component.AuthInterceptor.TOKEN_CLAIM);
        if (claim==null || !org.springframework.util.StringUtils.hasText(claim.getWorkspaceId()))
            throw new ResponseStatusException(org.springframework.http.HttpStatus.UNAUTHORIZED,"请先登录工作空间");
        return claim.getWorkspaceId();
    }

    private List<Long> validIds(com.dji.sample.df.cqDockDf.model.dto.CqEuaIdsRequest request) {
        List<Long> ids=request==null?null:request.getIds();
        if (ids==null || ids.isEmpty() || ids.size()>100 || ids.contains(null)
                || ids.stream().anyMatch(id->id<=0) || ids.stream().distinct().count()!=ids.size())
            throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"ID列表必须为1..100个正数且不重复");
        return ids;
    }

    private com.dji.sample.df.cqDockDf.model.dto.CqEuaBatchResult batch(List<Long> ids, java.util.function.Consumer<Long> action) {
        List<Long> succeeded=new java.util.ArrayList<>();
        List<com.dji.sample.df.cqDockDf.model.dto.CqEuaBatchResult.Failure> failures=new java.util.ArrayList<>();
        for (Long id:ids) {
            try { action.accept(id); succeeded.add(id); }
            catch (IllegalArgumentException | IllegalStateException e) { failures.add(new com.dji.sample.df.cqDockDf.model.dto.CqEuaBatchResult.Failure(id,e.getMessage())); }
            catch (RuntimeException e) { failures.add(new com.dji.sample.df.cqDockDf.model.dto.CqEuaBatchResult.Failure(id,"操作失败")); log.error("EUA批量操作单条失败: id={}",id,e); }
        }
        com.dji.sample.df.cqDockDf.model.dto.CqEuaBatchResult data=new com.dji.sample.df.cqDockDf.model.dto.CqEuaBatchResult();
        data.setSucceededIds(succeeded); data.setFailures(failures); return data;
    }

    @PostMapping("/patrol-state")
    public Result patrolState(@RequestParam Long id,@RequestParam int state,javax.servlet.http.HttpServletRequest request) {
        try { cqEuaPlanService.changePatrolState(id,state,workspace(request)); return Result.success("状态已更新"); }
        catch (IllegalArgumentException e) { return Result.error(e.getMessage()); }
    }

    @PostMapping("/patrol-execute")
    public Result patrolExecute(@RequestBody CqEuaPlanExecuteRequest request,javax.servlet.http.HttpServletRequest http) {
        try {
            if (request==null || request.getPlanId()==null) return Result.error("计划ID不能为空");
            return Result.success(cqEuaPlanService.executePatrol(request.getPlanId(),request.getExecutionId(),workspace(http),request.getRequestId()));
        } catch (IllegalArgumentException | IllegalStateException e) { return Result.error(e.getMessage()); }
    }

    @PostMapping("/delete-batch")
    public Result deleteBatch(@RequestBody com.dji.sample.df.cqDockDf.model.dto.CqEuaIdsRequest request,
                              javax.servlet.http.HttpServletRequest http) {
        List<Long> ids=validIds(request); String workspace=workspace(http);
        return Result.success(batch(ids,id->cqEuaPlanService.delete(id,workspace)));
    }

    @PostMapping("/task-record/delete-batch")
    public Result deleteTaskRecordBatch(@RequestBody com.dji.sample.df.cqDockDf.model.dto.CqEuaIdsRequest request,
                                        javax.servlet.http.HttpServletRequest http) {
        List<Long> ids=validIds(request); String workspace=workspace(http);
        return Result.success(batch(ids,id->taskDeleteService.delete(id,workspace)));
    }

    @PostMapping("/task-record/delete")
    public Result deleteTaskRecord(@RequestParam Long id, javax.servlet.http.HttpServletRequest request) {
        String currentWorkspace=workspace(request);
        try {
            taskDeleteService.delete(id, currentWorkspace);
            return Result.success("本次执行及关联本地数据已删除；未停止下级任务");
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Result.error(e.getMessage());
        }
    }

    @PostMapping("/task-record/sync-results")
    public Result syncResults(@RequestParam Long id) {
        try {
            return Result.success(cqDockTaskStatusHandler.syncResults(id));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Result.error(e.getMessage());
        }
    }

    @PostMapping("/task-report/generate")
    public Result generateTaskReport(@RequestBody CqEuaTaskPictureListRequest request) {
        return Result.success(cqEuaTaskReportService.generate(request));
    }

    @PostMapping("/task-record/sync-results-and-report")
    public Result syncResultsAndReport(@RequestParam Long id) {
        try {
            return Result.success(cqDockTaskStatusHandler.syncResultsAndReport(id));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Result.error(e.getMessage());
        }
    }

    @GetMapping("/task-report/status")
    public Result taskReportStatus(@RequestParam(required = false) String businessId,
                                   @RequestParam(required = false) String euaTaskId) {
        return Result.success(cqEuaTaskReportService.status(reportRequest(businessId, euaTaskId)));
    }

    @GetMapping("/task-report/download")
    public ResponseEntity<org.springframework.core.io.Resource> downloadTaskReport(
            @RequestParam(required = false) String businessId,
            @RequestParam(required = false) String euaTaskId) {
        org.springframework.core.io.Resource file = cqEuaTaskReportService.download(reportRequest(businessId, euaTaskId));
        String fileName = file.getFilename();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.ms-excel"))
                .header("Content-Disposition", org.springframework.http.ContentDisposition.attachment()
                        .filename(fileName, java.nio.charset.StandardCharsets.UTF_8).build().toString())
                .header("Cache-Control", "private, no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(file);
    }

    private CqEuaTaskPictureListRequest reportRequest(String businessId, String euaTaskId) {
        CqEuaTaskPictureListRequest request = new CqEuaTaskPictureListRequest();
        request.setBusinessId(businessId);
        request.setEuaTaskId(euaTaskId);
        return request;
    }

    @PostMapping("/page")
    public Result page(@RequestBody CqEuaPlanPageRequest request) {
        return Result.success(cqEuaPlanService.page(request));
    }

    @PostMapping("/add")
    public Result add(@RequestBody CqEuaPlanAddRequest request) {
        try {
            return Result.success(cqEuaPlanService.add(request));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @PostMapping("/update")
    public Result update(@RequestBody CqEuaPlanUpdateRequest request) {
        try {
            return Result.success(cqEuaPlanService.update(request));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @PostMapping("/delete")
    public Result delete(@RequestParam Long id, javax.servlet.http.HttpServletRequest request) {
        try {
            cqEuaPlanService.delete(id,workspace(request));
            return Result.success("删除成功");
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @PostMapping("/execute")
    public Result execute(@RequestBody CqEuaPlanExecuteRequest request) {
        try {
            if (request.getPlanId()==null) return Result.error("计划ID不能为空");
            return Result.success(cqEuaPlanService.execute(request.getPlanId()));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @GetMapping("/bay-options")
    public Result bayOptions() {
        return Result.success(cqEuaPlanService.bayOptions());
    }

    @GetMapping("/point-options")
    public Result pointOptions() {
        return Result.success(cqEuaPlanService.pointOptions());
    }

    @PostMapping("/task-record/page")
    public Result taskRecordPage(@RequestBody CqEuaTaskRecordPageRequest request) {
        return Result.success(cqEuaPlanService.taskRecordPage(request));
    }

    @PostMapping("/task-picture/list")
    public Result taskPictureList(@RequestBody CqEuaTaskPictureListRequest request) {
        try {
            return Result.success(cqEuaPlanService.taskPictureList(request));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    @GetMapping("/task-picture/export")
    public void exportTaskPictures(@RequestParam(required = false) String businessId,
                                  @RequestParam(required = false) String euaTaskId,
                                  javax.servlet.http.HttpServletRequest request,
                                  javax.servlet.http.HttpServletResponse response) throws java.io.IOException {
        com.dji.sample.common.model.CustomClaim claim = (com.dji.sample.common.model.CustomClaim)
                request.getAttribute(com.dji.sample.component.AuthInterceptor.TOKEN_CLAIM);
        java.nio.file.Path zip = cqEuaPlanService.exportTaskPictures(reportRequest(businessId, euaTaskId),
                claim == null ? null : claim.getWorkspaceId());
        try {
            response.setContentType("application/zip");
            response.setHeader("Content-Disposition", "attachment; filename=\"eua-task-pictures.zip\"");
            response.setHeader("Cache-Control", "private, no-store");
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setContentLengthLong(java.nio.file.Files.size(zip));
            java.nio.file.Files.copy(zip, response.getOutputStream());
        } finally {
            try { java.nio.file.Files.deleteIfExists(zip); }
            catch (java.io.IOException e) { log.warn("EUA原图下载结束，临时ZIP清理失败", e); }
        }
    }

    @GetMapping("/task-picture/image")
    public ResponseEntity<org.springframework.core.io.Resource> taskPictureImage(@RequestParam Long id,
                                                    @RequestParam(defaultValue = "false") boolean analysis) throws java.io.IOException {
        org.springframework.core.io.Resource image = cqEuaPlanService.taskPictureImage(id, analysis);
        String type = java.nio.file.Files.probeContentType(image.getFile().toPath());
        MediaType mediaType = type != null && type.startsWith("image/")
                ? MediaType.parseMediaType(type) : MediaType.IMAGE_JPEG;
        return ResponseEntity.ok().contentType(mediaType)
                .header("Cache-Control", "private, no-store")
                .header("X-Content-Type-Options", "nosniff").body(image);
    }
}
