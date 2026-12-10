package com.dji.sample.wayline.controller;

import com.dji.sample.common.model.CustomClaim;
import com.dji.sample.wayline.model.dto.WaylineBreakPointDTO;
import com.dji.sample.wayline.model.dto.WaylineJobDTO;
import com.dji.sample.wayline.model.param.CreateJobParam;
import com.dji.sample.wayline.model.param.UpdateJobParam;
import com.dji.sample.wayline.service.IFlightTaskService;
import com.dji.sample.wayline.service.IWaylineJobService;
import com.dji.sample.wayline.service.IWaylineRedisService;
import com.dji.sdk.common.HttpResultResponse;
import com.dji.sdk.common.PaginationData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import javax.validation.Valid;
import java.sql.SQLException;
import java.util.Map;
import java.util.Set;

import static com.dji.sample.component.AuthInterceptor.TOKEN_CLAIM;

/**
 * @author sean
 * @version 1.1
 * @date 2022/6/1
 */
@RequestMapping("${url.wayline.prefix}${url.wayline.version}/workspaces")
@RestController
public class WaylineJobController {

    @Autowired
    private IWaylineJobService waylineJobService;

    @Autowired
    private IFlightTaskService flighttaskService;

    @Autowired
    private IWaylineRedisService waylineRedisService;

    /**
     * Create a wayline task for the Dock.
     * @param request
     * @param param
     * @param workspaceId
     * @return
     * @throws SQLException
     */
    @PostMapping("/{workspace_id}/flight-tasks")
    public HttpResultResponse createJob(HttpServletRequest request, @Valid @RequestBody CreateJobParam param,
                                        @PathVariable(name = "workspace_id") String workspaceId) throws SQLException {
        CustomClaim customClaim = (CustomClaim)request.getAttribute(TOKEN_CLAIM);
        customClaim.setWorkspaceId(workspaceId);
        System.out.println(param);


        return flighttaskService.publishFlightTask(param, customClaim,null);
    }

    /**
     * Apply the thermal palette requested while the aircraft was powered off, right after the
     * switch is toggled, so a wayline task can run with it without powering the aircraft on.
     */
    @PostMapping("/{workspace_id}/docks/{dock_sn}/thermal-palette/apply")
    public HttpResultResponse applyPendingThermalPalette(@PathVariable("workspace_id") String workspaceId,
                                                         @PathVariable("dock_sn") String dockSn) {
        return waylineJobService.applyPendingThermalPalette(dockSn)
                ? HttpResultResponse.success() : HttpResultResponse.error("设备未就绪，已保存设置，请稍后重试");
    }

    /**
     * Paginate through all jobs in this workspace.
     * @param page
     * @param pageSize
     * @param workspaceId
     * @return
     */
    @GetMapping("/{workspace_id}/jobs")
    public HttpResultResponse<PaginationData<WaylineJobDTO>> getJobs(@RequestParam(defaultValue = "1") Long page,
                                                                     @RequestParam(name = "page_size", defaultValue = "10") Long pageSize,
                                                                     @PathVariable(name = "workspace_id") String workspaceId,@RequestParam Map map) {
        PaginationData<WaylineJobDTO> data = waylineJobService.getJobsByWorkspaceId(workspaceId, page, pageSize,map);
        return HttpResultResponse.success(data);
    }

    /**
     * Send the command to cancel the jobs.
     * @param jobIds
     * @param workspaceId
     * @return
     * @throws SQLException
     */
    @DeleteMapping("/{workspace_id}/jobs")
    public HttpResultResponse publishCancelJob(@RequestParam(name = "job_id") Set<String> jobIds,
                                               @PathVariable(name = "workspace_id") String workspaceId) throws SQLException {
        flighttaskService.cancelFlightTask(workspaceId, jobIds);
        return HttpResultResponse.success();
    }

    @PostMapping("/{workspace_id}/jobs/{job_id}/stop")
    public HttpResultResponse stopJob(@PathVariable(name = "workspace_id") String workspaceId,
                                       @PathVariable(name = "job_id") String jobId) {
        flighttaskService.stopFlightTask(workspaceId, jobId);
        return HttpResultResponse.success();
    }

    @PostMapping("/{workspace_id}/docks/{dock_sn}/running-job/stop")
    public HttpResultResponse stopDockRunningJob(@PathVariable(name = "dock_sn") String dockSn) {
        flighttaskService.stopDockRunningFlightTask(dockSn);
        return HttpResultResponse.success();
    }

    /**
     * Set the media files for this job to upload immediately.
     * @param workspaceId
     * @param jobId
     * @return
     */
    @PostMapping("/{workspace_id}/jobs/{job_id}/media-highest")
    public HttpResultResponse uploadMediaHighestPriority(@PathVariable(name = "workspace_id") String workspaceId,
                                                         @PathVariable(name = "job_id") String jobId) {
        flighttaskService.uploadMediaHighestPriority(workspaceId, jobId);
        return HttpResultResponse.success();
    }

    @PutMapping("/{workspace_id}/jobs/{job_id}")
    public HttpResultResponse updateJobStatus(@PathVariable(name = "workspace_id") String workspaceId,
                                              @PathVariable(name = "job_id") String jobId,
                                              @Valid @RequestBody UpdateJobParam param) {
        flighttaskService.updateJobStatus(workspaceId, jobId, param);
        return HttpResultResponse.success();
    }

    /**
     * 查询任务的断点信息（断点续飞用），无断点时 data 为 null。
     */
    @GetMapping("/{workspace_id}/jobs/{job_id}/breakpoint")
    public HttpResultResponse<WaylineBreakPointDTO> getJobBreakpoint(@PathVariable(name = "workspace_id") String workspaceId,
                                                                     @PathVariable(name = "job_id") String jobId) {
        return HttpResultResponse.success(waylineRedisService.getWaylineJobBreakpoint(jobId).orElse(null));
    }

    /**
     * 断点续飞：按断点重新下发 flighttask_prepare + break_point 并立即执行。
     */
    @PostMapping("/{workspace_id}/jobs/{job_id}/breakpoint-resume")
    public HttpResultResponse breakpointResume(@PathVariable(name = "workspace_id") String workspaceId,
                                               @PathVariable(name = "job_id") String jobId) {
        return flighttaskService.breakpointResume(workspaceId, jobId);
    }
}
