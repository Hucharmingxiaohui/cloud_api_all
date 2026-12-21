package com.dji.sample.df.electricInspectionDf.service;

import com.dji.sample.common.model.CustomClaim;
import com.dji.sample.df.electricInspectionDf.model.PlanWaylineStepEntity;
import com.dji.sample.df.electricInspectionDf.model.PubWaylineJobPlanDfEntity;
import com.dji.sample.wayline.model.entity.WaylineJobEntity;
import com.dji.sdk.common.HttpResultResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 子航线结束后推进多航线计划。
 * 成功完成时检查机场电量是否达标，未达标则原地等待充电；
 * 失败或中断时跳过当前航线，直接执行下一条。
 */
@Slf4j
@Service
public class PlanWaylineAdvanceService {

    /** 充电等待的轮询间隔：机场电量上报有延迟，无需过于频繁。 */
    private static final long ADVANCE_POLL_MILLIS = 30_000L;

    @Autowired
    private PlanWaylineSequenceService sequenceService;

    /** expressPlan 在本类中只用于下发下一条航线；用 @Lazy 断开与计划的循环引用。 */
    @Lazy
    @Autowired
    private PubWaylineJobPlanDfService planService;

    @Lazy
    @Autowired
    private com.dji.sample.df.uavCommonHandleDf.service.impl.PlanRunReportTaskService planRunReportTaskService;

    /**
     * 作业结束时调用。非多航线计划直接返回。
     * @param jobId 刚结束的作业
     * @param success 本条航线是否正常完成
     * @param reason 失败原因，成功时传 null
     */
    public void onJobFinished(String jobId, boolean success, String reason) {
        PlanWaylineStepEntity step = sequenceService.stepOfJob(jobId);
        if (step == null) {
            return;
        }
        String planId = step.getPlanId();
        sequenceService.finishStep(step, success, reason);
        log.info("多航线计划推进: planId={}, seq={}, success={}, reason={}",
                planId, step.getSeq(), success, reason);
        List<PlanWaylineStepEntity> steps = sequenceService.steps(planId);
        if (sequenceService.runnableStepsFinished(steps)) {
            log.info("多航线计划全部航线已结束: planId={}", planId);
            generatePlanReport(planId, currentRunId(steps));
            return;
        }
        // 本步结束后立即检查一次，电量已达标则无需等待下一轮轮询
        PubWaylineJobPlanDfEntity plan = sequenceService.plan(planId);
        if (plan != null) {
            tryAdvance(plan);
        }
    }

    /**
     * 充电等待轮询：机场充电到阈值后自动下发下一条航线。
     */
    @Scheduled(fixedDelay = ADVANCE_POLL_MILLIS)
    public void pollAdvance() {
        List<PubWaylineJobPlanDfEntity> plans = sequenceService.plansWaitingAdvance();
        for (PubWaylineJobPlanDfEntity plan : plans) {
            try {
                tryAdvance(plan);
            } catch (Exception e) {
                log.error("多航线计划推进异常: planId={}", plan.getPlanId(), e);
            }
        }
    }

    /**
     * 由定时任务轮询：机场已充电到阈值时下发下一条航线。
     * 只有存在待执行航线、且当前没有正在执行的航线时才推进。
     */
    public void tryAdvance(PubWaylineJobPlanDfEntity plan) {
        String planId = plan.getPlanId();
        // 计划必须已经开始执行过（至少有一条航线跑过或正在跑），否则不能替用户点执行
        boolean started = sequenceService.steps(planId).stream()
                .anyMatch(s -> PlanWaylineStepEntity.IN_PROGRESS.equals(s.getStatus())
                        || PlanWaylineStepEntity.SUCCESS.equals(s.getStatus())
                        || PlanWaylineStepEntity.FAILED.equals(s.getStatus()));
        if (!started) {
            return;
        }
        PlanWaylineStepEntity next = sequenceService.nextPending(planId);
        if (next == null) {
            return;
        }
        boolean running = sequenceService.steps(planId).stream()
                .anyMatch(s -> PlanWaylineStepEntity.IN_PROGRESS.equals(s.getStatus()));
        if (running) {
            // 已过截止时间：让当前这条飞完，但不再下发后续航线
            if (sequenceService.pastDailyDeadline(java.time.LocalDateTime.now())) {
                holdRemaining(plan);
            }
            return;
        }
        // 夜间禁飞：超过截止时间不再下发新航线，剩余航线挂起，避免无人值守夜航
        if (sequenceService.pastDailyDeadline(java.time.LocalDateTime.now())) {
            holdRemaining(plan);
            return;
        }
        int threshold = sequenceService.batteryThreshold(plan);
        if (!sequenceService.batteryReady(plan.getDockSn(), threshold)) {
            log.info("多航线计划等待机场充电: planId={}, dockSn={}, 阈值={}%", planId, plan.getDockSn(), threshold);
            return;
        }
        log.info("机场电量已达标，下发下一条航线: planId={}, seq={}, fileId={}", planId, next.getSeq(), next.getFileId());
        // 复用立即执行链路：建 job、下发、启动监控的行为与手动执行完全一致
        CustomClaim claim = new CustomClaim();
        claim.setWorkspaceId(plan.getWorkspaceId());
        claim.setUsername(plan.getUsername());
        try {
            HttpResultResponse response = planService.expressPlan(claim, plan, plan.getName());
            if (response.getCode() != HttpResultResponse.CODE_SUCCESS) {
                log.error("多航线计划下发下一条航线失败: planId={}, seq={}, message={}",
                        planId, next.getSeq(), response.getMessage());
            }
        } catch (Exception e) {
            log.error("多航线计划下发下一条航线异常: planId={}, seq={}", planId, next.getSeq(), e);
        }
    }

    /**
     * 只挂起后续航线，不干预正在执行的那一条：已起飞的航线继续飞完，之后不再下发新航线。
     * 用于夜间截止和用户手动终止。
     */
    public void holdRemaining(PubWaylineJobPlanDfEntity plan) {
        String planId = plan.getPlanId();
        int held = sequenceService.holdRemaining(planId);
        log.warn("多航线已挂起剩余航线: planId={}, 挂起数={}", planId, held);
    }

    /**
     * 计划内全部航线结束后，生成本次执行的 Excel 汇总报告，
     * 与普通计划任务“下载报告”使用同一套模板，区别只是把多条航线的图片汇总进一份。
     * 每次按当前批次已绑定的作业重新生成，避免沿用中途生成的旧报告。
     */
    private void generatePlanReport(String planId, String runId) {
        if (runId == null || runId.isEmpty()) {
            return;
        }
        List<WaylineJobEntity> jobs = sequenceService.runJobs(runId);
        if (jobs.isEmpty()) {
            log.warn("多航线计划没有可汇总的作业，跳过报告生成: planId={}, runId={}", planId, runId);
            return;
        }
        try {
            // 与手动点击“生成完整报告”走同一套后台生成任务，避免阻塞计划结束回调
            planRunReportTaskService.submit(runId);
            log.info("多航线本次执行汇总报告已提交生成: planId={}, runId={}, 作业数={}", planId, runId, jobs.size());
        } catch (Exception e) {
            // 生成失败不影响计划结束状态，用户可在任务列表手动重新生成
            log.error("多航线汇总报告提交生成失败: planId={}, runId={}", planId, runId, e);
        }
    }

    /**
     * 用户终止多航线：正在执行的航线继续飞完，后续航线挂起不再下发。
     */
    public HttpResultResponse terminate(String planId) {
        if (planId == null || planId.isEmpty()) {
            return HttpResultResponse.error("缺少计划标识");
        }
        PubWaylineJobPlanDfEntity plan = sequenceService.plan(planId);
        if (plan == null) {
            return HttpResultResponse.error("计划不存在");
        }
        holdRemaining(plan);
        List<PlanWaylineStepEntity> steps = sequenceService.steps(planId);
        boolean currentRunning = steps.stream()
                .anyMatch(s -> PlanWaylineStepEntity.IN_PROGRESS.equals(s.getStatus()));
        String currentRunId = currentRunId(steps);
        if (!currentRunning && currentRunId != null) {
            generatePlanReport(planId, currentRunId);
        }
        return HttpResultResponse.success("已终止，当前航线飞完后不再执行后续航线");
    }

    private String currentRunId(List<PlanWaylineStepEntity> steps) {
        return steps.stream().filter(s -> s.getRunId() != null && !s.getRunId().isEmpty())
                .map(PlanWaylineStepEntity::getRunId).findFirst().orElse(null);
    }

    /**
     * 用户恢复多航线：挂起的航线放回调度链，电量达标后继续下发。
     * 若已超过当天截止时间，仍然挂起，避免恢复后在夜间飞行。
     */
    public HttpResultResponse resume(String planId) {
        if (planId == null || planId.isEmpty()) {
            return HttpResultResponse.error("缺少计划标识");
        }
        if (sequenceService.pastDailyDeadline(java.time.LocalDateTime.now())) {
            return HttpResultResponse.error("已超过每日执行截止时间，今日不可恢复多航线任务");
        }
        int resumed = sequenceService.resumeHeld(planId);
        if (resumed == 0) {
            return HttpResultResponse.error("没有可恢复的航线");
        }
        log.info("多航线已恢复: planId={}, 恢复航线数={}", planId, resumed);
        // 立即尝试一次下发，电量不达标时由定时轮询继续等待
        PubWaylineJobPlanDfEntity plan = sequenceService.plan(planId);
        if (plan != null) {
            tryAdvance(plan);
        }
        return HttpResultResponse.success("已恢复，将按电量继续执行");
    }
}
