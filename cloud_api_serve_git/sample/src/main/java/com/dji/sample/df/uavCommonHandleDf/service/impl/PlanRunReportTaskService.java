package com.dji.sample.df.uavCommonHandleDf.service.impl;

import com.df.framework.redis.RedisUtils;
import com.dji.sample.df.electricInspectionDf.service.PlanWaylineSequenceService;
import com.dji.sample.wayline.model.entity.WaylineJobEntity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 多航线“本次执行”汇总报告的生成任务。
 * 报告要把多条航线的图片逐张写入 Excel，红外图还要逐张测温，耗时较长，
 * 因此生成放在后台线程执行，接口立即返回受理结果，前端再按状态查询和下载。
 */
@Slf4j
@Service
public class PlanRunReportTaskService {

    public static final String STATUS_GENERATING = "GENERATING";
    public static final String STATUS_SUCCESS = "SUCCESS";
    public static final String STATUS_FAILED = "FAILED";

    private static final String KEY_PREFIX = "plan_run_report:";
    private static final String FIELD_STATUS = "status";
    private static final String FIELD_MESSAGE = "message";
    private static final String FIELD_TIME = "time";
    /** 生成任务本身不需要过期，但避免残留键长期占用；一天后自然清理 */
    private static final long KEY_TTL_SECONDS = 24 * 60 * 60L;

    @Autowired
    private RedisUtils redisUtils;

    @Autowired
    private PlanWaylineSequenceService sequenceService;

    @Autowired
    private CollectionXlsReportService collectionXlsReportService;

    /** 单线程串行生成：同一时刻只跑一份报告，避免并发读图把磁盘和测温服务压满。 */
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "plan-run-report");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * 受理一次生成请求。已有任务在跑时直接返回“生成中”，不重复排队。
     * @return 是否受理（true 表示已开始或已在生成）
     */
    public synchronized boolean submit(String runId) {
        String key = KEY_PREFIX + runId;
        String current = statusOf(runId);
        if (STATUS_GENERATING.equals(current)) {
            return true;
        }
        // 本次执行已结束且报告已存在时无需重新生成，直接标记成功供前端下载
        if (!sequenceService.runStillRunning(runId)
                && Files.isRegularFile(collectionXlsReportService.runReportPath(runId))) {
            write(key, STATUS_SUCCESS, "报告已存在");
            return true;
        }
        write(key, STATUS_GENERATING, "正在生成报告");
        executor.submit(() -> generate(runId, key));
        return true;
    }

    /**
     * 查询生成状态：GENERATING / SUCCESS / FAILED，未生成过时返回空串。
     */
    public String statusOf(String runId) {
        Object value = redisUtils.get(KEY_PREFIX + runId);
        if (value == null) {
            return "";
        }
        String text = value.toString();
        // 状态以 "STATUS|message" 形式存数组，便于一次读取同时拿到提示文案
        int split = text.indexOf('|');
        return split < 0 ? text : text.substring(0, split);
    }

    /** 最近一次生成的状态说明，用于前端提示失败原因。 */
    public String messageOf(String runId) {
        Object value = redisUtils.get(KEY_PREFIX + runId);
        if (value == null) {
            return "";
        }
        String text = value.toString();
        int split = text.indexOf('|');
        return split < 0 ? "" : text.substring(split + 1);
    }

    /** 报告文件是否已可下载。 */
    public boolean reportReady(String runId) {
        String status = statusOf(runId);
        if (STATUS_GENERATING.equals(status)) {
            return false;
        }
        // 状态缺失（如服务重启后 Redis 丢失）但文件已存在时同样可下载
        return Files.isRegularFile(collectionXlsReportService.runReportPath(runId));
    }

    private void write(String key, String status, String message) {
        redisUtils.set(key, status + "|" + (message == null ? "" : message));
        redisUtils.expire(key, KEY_TTL_SECONDS);
    }

    private void generate(String runId, String key) {
        try {
            List<WaylineJobEntity> jobs = sequenceService.runJobs(runId);
            if (jobs.isEmpty()) {
                write(key, STATUS_FAILED, "本次执行没有可汇总的作业");
                return;
            }
            Path path = collectionXlsReportService.generateForJobs(jobs, jobs.get(0).getUsername(),
                    collectionXlsReportService.runReportPath(runId));
            write(key, STATUS_SUCCESS, path.getFileName().toString());
            log.info("多航线本次执行汇总报告生成完成: runId={}, 作业数={}", runId, jobs.size());
        } catch (IllegalArgumentException e) {
            log.warn("多航线汇总报告生成被拒绝: runId={}, 原因={}", runId, e.getMessage());
            write(key, STATUS_FAILED, e.getMessage());
        } catch (Exception e) {
            log.error("多航线汇总报告生成异常: runId={}", runId, e);
            write(key, STATUS_FAILED, "报告生成失败，请重试");
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
