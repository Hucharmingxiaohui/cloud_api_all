package com.dji.sample.df.centerOrdinary;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.dji.sample.center.config.SwitchConfig;
import com.dji.sample.center.v2022.command.base.PatrolHostCommand;
import com.dji.sample.center.v2022.command.upload.PatrolStatusItem;
import com.dji.sample.center.v2022.handler.PatrolHostSocketClient;
import com.dji.sample.df.centerOrdinary.dao.CenterOrdinaryTaskMapper;
import com.dji.sample.wayline.model.dto.WaylineJobDTO;
import com.dji.sample.wayline.model.entity.WaylineJobEntity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.text.SimpleDateFormat;
import java.util.*;

/** Type41 status only; never republishes a flight or resends media. */
@Slf4j
@Component
public class CenterOrdinaryStatusSender {
    static final int FLIGHT_PROGRESS_MAX = 50;
    static final long STATUS_REPORT_DEDUP_MILLIS = 5_000L;

    private final CenterOrdinaryTaskMapper tasks;
    private final PatrolHostSocketClient socket;
    private final SwitchConfig config;

    public CenterOrdinaryStatusSender(CenterOrdinaryTaskMapper tasks, PatrolHostSocketClient socket, SwitchConfig config) {
        this.tasks = tasks; this.socket = socket; this.config = config;
    }

    public void observed(CenterOrdinaryTaskEntity task, WaylineJobEntity job, WaylineJobDTO dto) {
        if (!"DISPATCHED".equals(task.getStatus())) return;
        String state;
        String description;
        Integer status = dto.getStatus();
        if (Integer.valueOf(1).equals(status)) { state = "5"; description = "已发布，待执行"; }
        else if (Integer.valueOf(2).equals(status)) { state = "2"; description = "正在执行普通采集"; }
        else if (Integer.valueOf(6).equals(status)) { state = "3"; description = "飞行已暂停"; }
        else if (Integer.valueOf(3).equals(status)) { state = "2"; description = "飞行结束，等待媒体稳定及选中点位结果上送"; }
        else return;
        int progress = observedProgress(dto);
        send(task, "flight:" + status, state, progress, description, job.getExecuteTime());
    }

    public void terminal(CenterOrdinaryTaskEntity task) {
        String status = task.getStatus();
        if (!Arrays.asList("COMPLETED", "FAILED", "CANCELLED", "EXPIRED", "UNKNOWN", "INCOMPLETE", "REPORT_UNKNOWN").contains(status)) return;
        if (isInternallyConsumedCancellation(status, task.getStatusReportKey())) return;
        String state = "COMPLETED".equals(status) ? "1" : "CANCELLED".equals(status) ? "4" : "6";
        send(task, status, state, "COMPLETED".equals(status) ? 100 : 0,
                status + ": " + Objects.toString(task.getMessage(), ""), null);
    }

    static int flightProgress(Integer progress) {
        return progress == null ? 0 : Math.min(FLIGHT_PROGRESS_MAX, Math.max(0, progress / 2));
    }

    static int observedProgress(WaylineJobDTO dto) {
        if (Integer.valueOf(3).equals(dto.getStatus())) return FLIGHT_PROGRESS_MAX;
        return flightProgress(dto.getProgress());
    }

    static boolean isInternallyConsumedCancellation(String status, String reportingKey) {
        return "CANCELLED".equals(status) && "CONSUMED".equals(reportingKey);
    }

    static long reserveStatusBefore(long now) {
        return now - STATUS_REPORT_DEDUP_MILLIS;
    }

    static int reportingProgress(int reported, int total) {
        if (total <= 0 || reported <= 0) return FLIGHT_PROGRESS_MAX;
        long bounded = Math.min(Math.max(reported, 0), total);
        return Math.min(99, FLIGHT_PROGRESS_MAX + (int) (50L * bounded / total));
    }

    static String reportingKey(int reported, int total) {
        return (total <= 0 ? 0 : Math.min(Math.max(reported, 0), total)) + "/" + total;
    }

    public void reporting(CenterOrdinaryTaskEntity task, int reported, int total) {
        if (!"DISPATCHED".equals(task.getStatus()) && !"REPORTING".equals(task.getStatus())) return;
        int progress = reportingProgress(reported, total);
        String counts = "选中点位已上送 " + reported + "/" + total;
        send(task, "reporting:" + reportingKey(reported, total), "2", progress,
                "正在上报选中点位结果", null, counts);
    }

    private void send(CenterOrdinaryTaskEntity task, String key, String state, int progress, String description, Long executeTime) {
        send(task, key, state, progress, description, executeTime, null);
    }

    private void send(CenterOrdinaryTaskEntity task, String key, String state, int progress, String description,
                      Long executeTime, String suppliedCounts) {
        if (task.getPlanType()!=null && task.getPlanType()==5) return; // EUA adapter owns its status/result protocol.
        long now = System.currentTimeMillis();
        try {
            if (tasks.reserveStatusReport(task.getId(), key, now, reserveStatusBefore(now)) != 1) return;
            Set<String> requested = new HashSet<>(JSON.parseArray(task.getPointCodes(), String.class));
            Set<String> reported = new HashSet<>();
            if (task.getResultSnapshot() != null) {
                for (JSONObject result : JSON.parseArray(task.getResultSnapshot(), JSONObject.class)) {
                    if (Boolean.TRUE.equals(result.getBoolean("reported")) && result.getJSONObject("point") != null) {
                        String code = result.getJSONObject("point").getString("pointCode");
                        if (requested.contains(code)) reported.add(code);
                    }
                }
            }
            PatrolStatusItem item = new PatrolStatusItem();
            item.setTask_code(task.getTaskCode()); item.setTask_name(task.getTaskName());
            item.setTask_patrolled_id(Objects.toString(task.getJobId(), ""));
            item.setTask_state(state); item.setPlan_start_time(task.getFixedStartTime());
            item.setStart_time(executeTime == null || executeTime <= 0 ? "" : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(executeTime)));
            item.setTask_progress(progress + "%"); item.setTask_estimated_time("1".equals(state) ? "00:00:00" : "");
            String counts = suppliedCounts == null ? "选中点位已上送 " + reported.size() + "/" + requested.size() : suppliedCounts;
            item.setDescription(description + "；" + counts);
            PatrolHostCommand command = socket.getBaseCommand("41", "", task.getSubCode());
            command.setCode(task.getSubCode());
            command.addItem(item);
            if (socket.sendCommand(command, PatrolStatusItem.class)) tasks.statusReported(task.getId(), key, now);
        } catch (Exception e) {
            log.warn("上级普通任务状态发送未确认，稍后仅重试状态: recordId={}", task.getId(), e);
        }
    }
}
