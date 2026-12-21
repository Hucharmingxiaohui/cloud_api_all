package com.dji.sample.df.electricInspectionDf.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dji.sample.df.electricInspectionDf.dao.PlanWaylineStepMapper;
import com.dji.sample.df.electricInspectionDf.dao.PubWaylineJobPlanDfMapper;
import com.dji.sample.df.electricInspectionDf.model.PlanWaylineStepEntity;
import com.dji.sample.df.electricInspectionDf.model.PubWaylineJobPlanDfEntity;
import com.dji.sample.manage.service.IDeviceRedisService;
import com.dji.sample.wayline.dao.IWaylineJobMapper;
import com.dji.sample.wayline.model.entity.WaylineJobEntity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 多航线计划的顺序调度。
 * 每条航线仍作为一个独立的 wayline_job 执行，本服务只负责：
 * 记录航线次序、在上一段结束后推进下一段、等待机场充电到阈值、全部结束后触发计划级报告。
 */
@Slf4j
@Service
public class PlanWaylineSequenceService {

    /** 子航线完成后，机场上报的无人机电量达到该值才继续下一段。 */
    private static final int DEFAULT_BATTERY_THRESHOLD = 90;

    @Autowired
    private PlanWaylineStepMapper stepMapper;

    @Autowired
    private PubWaylineJobPlanDfMapper planMapper;

    @Autowired
    private IWaylineJobMapper waylineJobMapper;

    @Autowired
    private IDeviceRedisService deviceRedisService;

    /** 多航线每天允许执行到该时间为止，之后不再下发新航线（夜间飞行风险高）。 */
    @org.springframework.beans.factory.annotation.Value("${multi-wayline.daily-deadline:18:00}")
    private String dailyDeadlineText;

    private java.time.LocalTime dailyDeadline = java.time.LocalTime.of(18, 0);

    @javax.annotation.PostConstruct
    void initDeadline() {
        try {
            dailyDeadline = java.time.LocalTime.parse(dailyDeadlineText.trim());
        } catch (Exception e) {
            log.warn("多航线截止时间配置无效，回退为 18:00: {}", dailyDeadlineText);
            dailyDeadline = java.time.LocalTime.of(18, 0);
        }
    }

    /**
     * 保存计划下的航线次序。只有多航线计划才写入，单航线计划保持原有执行路径。
     */
    public void saveSteps(String planId, List<String> fileIds) {
        long now = System.currentTimeMillis();
        int seq = 1;
        for (String fileId : fileIds) {
            PlanWaylineStepEntity step = new PlanWaylineStepEntity();
            step.setPlanId(planId);
            step.setSeq(seq++);
            step.setFileId(fileId);
            // 创建后仅登记顺序，必须等用户点执行才授权下发
            step.setStatus(PlanWaylineStepEntity.WAITING);
            step.setCreateTime(now);
            step.setUpdateTime(now);
            stepMapper.insert(step);
        }
    }

    public List<PlanWaylineStepEntity> steps(String planId) {
        return stepMapper.selectList(new LambdaQueryWrapper<PlanWaylineStepEntity>()
                .eq(PlanWaylineStepEntity::getPlanId, planId)
                .orderByAsc(PlanWaylineStepEntity::getSeq));
    }

    /** 是否是多航线计划。单航线计划不写入 step，保持原有单条执行行为。 */
    public boolean isMultiWayline(String planId) {
        Integer count = stepMapper.selectCount(new LambdaQueryWrapper<PlanWaylineStepEntity>()
                .eq(PlanWaylineStepEntity::getPlanId, planId));
        return count != null && count > 1;
    }

    /**
     * 第一个已授权、等待下发的步骤。
     * 若没有任何 PENDING（用户刚点了“立即执行”，或上一条从未跑过），
     * 则把序号最小的 WAITING 步骤授权为 PENDING 并返回；
     * 全部航线都已结束时返回 null，不会因为等待中的计划被错误下发。
     */
    public PlanWaylineStepEntity nextPending(String planId) {
        PlanWaylineStepEntity pending = stepMapper.selectOne(new LambdaQueryWrapper<PlanWaylineStepEntity>()
                .eq(PlanWaylineStepEntity::getPlanId, planId)
                .eq(PlanWaylineStepEntity::getStatus, PlanWaylineStepEntity.PENDING)
                .orderByAsc(PlanWaylineStepEntity::getSeq)
                .last("limit 1"));
        if (pending != null) {
            return pending;
        }
        return authorizeNext(planId);
    }

    /**
     * 把序号最小的 WAITING 步骤授权为 PENDING。
     * 只在“还没有任何 PENDING”时调用，保证多航线计划不会跳过前序航线。
     */
    private PlanWaylineStepEntity authorizeNext(String planId) {
        PlanWaylineStepEntity waiting = stepMapper.selectOne(new LambdaQueryWrapper<PlanWaylineStepEntity>()
                .eq(PlanWaylineStepEntity::getPlanId, planId)
                .eq(PlanWaylineStepEntity::getStatus, PlanWaylineStepEntity.WAITING)
                .orderByAsc(PlanWaylineStepEntity::getSeq)
                .last("limit 1"));
        if (waiting == null) {
            return null;
        }
        PlanWaylineStepEntity update = new PlanWaylineStepEntity();
        update.setId(waiting.getId());
        update.setStatus(PlanWaylineStepEntity.PENDING);
        update.setUpdateTime(System.currentTimeMillis());
        stepMapper.updateById(update);
        waiting.setStatus(PlanWaylineStepEntity.PENDING);
        return waiting;
    }

    /**
     * 重置计划为可再次执行的初始状态：所有步骤回到 WAITING 并清空上次的作业信息。
     * 用于“立即执行”时计划已全部跑完、需要整体重跑的场景。
     */
    public void resetToWaiting(String planId) {
        for (PlanWaylineStepEntity step : steps(planId)) {
            PlanWaylineStepEntity update = new PlanWaylineStepEntity();
            update.setId(step.getId());
            update.setStatus(PlanWaylineStepEntity.WAITING);
            update.setJobId("");
            update.setRunId("");
            update.setBeginTime(null);
            update.setEndTime(null);
            update.setMessage("");
            update.setUpdateTime(System.currentTimeMillis());
            stepMapper.updateById(update);
        }
    }

    /**
     * 为本次执行生成批次ID并写入计划下所有步骤，供“本次执行”统一查看报告。
     * 每次点“立即执行”都会生成新批次，旧批次的报告不受影响。
     */
    public String startRun(String planId) {
        String runId = java.util.UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        for (PlanWaylineStepEntity step : steps(planId)) {
            PlanWaylineStepEntity update = new PlanWaylineStepEntity();
            update.setId(step.getId());
            update.setRunId(runId);
            update.setUpdateTime(now);
            stepMapper.updateById(update);
        }
        return runId;
    }

    /**
     * 当前是否已有一次执行在推进：存在带 run_id 且不是终态的步骤，
     * 或存在 PENDING/IN_PROGRESS 的步骤。用于判断是否需要开启新批次。
     */
    public boolean hasActiveRun(String planId) {
        return steps(planId).stream().anyMatch(s ->
                PlanWaylineStepEntity.IN_PROGRESS.equals(s.getStatus())
                        || PlanWaylineStepEntity.PENDING.equals(s.getStatus()));
    }

    /**
     * 终止多航线计划的后续链路：把尚未下发的航线（WAITING/PENDING）挂起为 HOLD，
     * 调度器不会再推进它们。当前正在执行的航线由调用方单独停止。
     */
    public int holdRemaining(String planId) {
        int affected = 0;
        for (PlanWaylineStepEntity step : steps(planId)) {
            if (PlanWaylineStepEntity.WAITING.equals(step.getStatus())
                    || PlanWaylineStepEntity.PENDING.equals(step.getStatus())) {
                PlanWaylineStepEntity update = new PlanWaylineStepEntity();
                update.setId(step.getId());
                update.setStatus(PlanWaylineStepEntity.HOLD);
                update.setMessage("用户终止多航线执行，后续航线已挂起");
                update.setUpdateTime(System.currentTimeMillis());
                stepMapper.updateById(update);
                affected++;
            }
        }
        return affected;
    }

    /**
     * 恢复被终止的多航线链路：把 HOLD 恢复为 PENDING，重新进入调度。
     * 恢复后由调度器在机场电量达标时下发下一条。
     */
    public int resumeHeld(String planId) {
        int affected = 0;
        for (PlanWaylineStepEntity step : steps(planId)) {
            if (PlanWaylineStepEntity.HOLD.equals(step.getStatus())) {
                PlanWaylineStepEntity update = new PlanWaylineStepEntity();
                update.setId(step.getId());
                update.setStatus(PlanWaylineStepEntity.PENDING);
                update.setMessage("");
                update.setUpdateTime(System.currentTimeMillis());
                stepMapper.updateById(update);
                affected++;
            }
        }
        return affected;
    }

    /** 该计划是否处于“用户终止后挂起”状态，用于任务列表展示恢复按钮。 */
    public boolean hasHeldSteps(String planId) {
        return steps(planId).stream()
                .anyMatch(s -> PlanWaylineStepEntity.HOLD.equals(s.getStatus()));
    }

    /**
     * 某个执行批次是否仍在进行：还存在未下发的待执行航线或正在执行的航线。
     * 用于决定报告是否需要按最新进度重新生成。
     */
    public boolean runStillRunning(String runId) {
        return stepMapper.selectList(new LambdaQueryWrapper<PlanWaylineStepEntity>()
                        .eq(PlanWaylineStepEntity::getRunId, runId))
                .stream()
                .anyMatch(s -> PlanWaylineStepEntity.PENDING.equals(s.getStatus())
                        || PlanWaylineStepEntity.IN_PROGRESS.equals(s.getStatus())
                        || PlanWaylineStepEntity.WAITING.equals(s.getStatus()));
    }

    /**
     * 是否已超过当天允许执行多航线的截止时间（默认 18:00，夜间飞行风险高）。
     * 截止后不再下发新的航线，正在执行的那一条由调用方单独停止。
     */
    public boolean pastDailyDeadline(java.time.LocalDateTime now) {
        return !now.toLocalTime().isBefore(dailyDeadline);
    }

    /**
     * 把作业挂到某个步骤上。下发成功后才能拿到 jobId。
     */
    public void bindJob(PlanWaylineStepEntity step, String jobId) {
        PlanWaylineStepEntity update = new PlanWaylineStepEntity();
        update.setId(step.getId());
        update.setJobId(jobId);
        update.setStatus(PlanWaylineStepEntity.IN_PROGRESS);
        update.setBeginTime(System.currentTimeMillis());
        update.setUpdateTime(System.currentTimeMillis());
        stepMapper.updateById(update);
    }

    /** 该作业对应的步骤，非多航线计划返回 null。 */
    public PlanWaylineStepEntity stepOfJob(String jobId) {
        return stepMapper.selectOne(new LambdaQueryWrapper<PlanWaylineStepEntity>()
                .eq(PlanWaylineStepEntity::getJobId, jobId)
                .last("limit 1"));
    }

    /**
     * 结束一个步骤。success=false 表示本级航线失败，后续航线继续执行。
     */
    public void finishStep(PlanWaylineStepEntity step, boolean success, String message) {
        PlanWaylineStepEntity update = new PlanWaylineStepEntity();
        update.setId(step.getId());
        update.setStatus(success ? PlanWaylineStepEntity.SUCCESS : PlanWaylineStepEntity.FAILED);
        update.setMessage(message);
        update.setEndTime(System.currentTimeMillis());
        update.setUpdateTime(System.currentTimeMillis());
        stepMapper.updateById(update);
    }

    /**
     * 计划是否已全部执行完毕：不再有 WAITING、PENDING 或 IN_PROGRESS 的步骤。
     * WAITING 必须计入，否则首条结束后尚未授权的后续航线会被误判为已结束。
     */
    public boolean isPlanFinished(String planId) {
        Integer running = stepMapper.selectCount(new LambdaQueryWrapper<PlanWaylineStepEntity>()
                .eq(PlanWaylineStepEntity::getPlanId, planId)
                .in(PlanWaylineStepEntity::getStatus,
                        PlanWaylineStepEntity.WAITING,
                        PlanWaylineStepEntity.PENDING,
                        PlanWaylineStepEntity.HOLD,
                        PlanWaylineStepEntity.IN_PROGRESS));
        return running == null || running == 0;
    }

    /** 是否已没有待执行或正在执行的步骤，即使仍有终止后挂起的步骤。 */
    public boolean runnableStepsFinished(List<PlanWaylineStepEntity> steps) {
        return !steps.isEmpty() && steps.stream().noneMatch(s ->
                PlanWaylineStepEntity.WAITING.equals(s.getStatus())
                        || PlanWaylineStepEntity.PENDING.equals(s.getStatus())
                        || PlanWaylineStepEntity.IN_PROGRESS.equals(s.getStatus()));
    }

    /**
     * 当前机场无人机电量是否已满足继续下一段的条件。
     * 机巢会给无人机充电，电量由机场上报后缓存在 Redis。
     */
    public boolean batteryReady(String dockSn, int threshold) {
        Integer capacity = deviceRedisService.getDockDroneBatteryCapacity(dockSn).orElse(null);
        if (capacity == null) {
            // 机场还没上报电量，此时无法判断，先不推进，等下一轮轮询
            return false;
        }
        return capacity >= threshold;
    }

    public int batteryThreshold(PubWaylineJobPlanDfEntity plan) {
        // 阈值先固定为 90%，后续如需按计划配置再读计划字段
        return DEFAULT_BATTERY_THRESHOLD;
    }

    /**
     * 计划内所有子作业，按步骤顺序返回，供报告聚合使用。
     */
    public List<WaylineJobEntity> planJobs(String planId) {
        List<WaylineJobEntity> jobs = new ArrayList<>();
        for (PlanWaylineStepEntity step : steps(planId)) {
            if (step.getJobId() == null) {
                continue;
            }
            // job_id 不是主键，必须按字段查
            WaylineJobEntity job = waylineJobMapper.selectOne(new LambdaQueryWrapper<WaylineJobEntity>()
                    .eq(WaylineJobEntity::getJobId, step.getJobId())
                    .last("limit 1"));
            if (job != null) {
                jobs.add(job);
            }
        }
        return jobs;
    }

    /**
     * 某一次执行批次内的所有子作业，按 seq 顺序返回，供本次报告聚合。
     */
    public List<WaylineJobEntity> runJobs(String runId) {
        List<WaylineJobEntity> jobs = new ArrayList<>();
        for (PlanWaylineStepEntity step : stepMapper.selectList(
                new LambdaQueryWrapper<PlanWaylineStepEntity>()
                        .eq(PlanWaylineStepEntity::getRunId, runId)
                        .orderByAsc(PlanWaylineStepEntity::getSeq))) {
            if (step.getJobId() == null || step.getJobId().isEmpty()) {
                continue;
            }
            WaylineJobEntity job = waylineJobMapper.selectOne(new LambdaQueryWrapper<WaylineJobEntity>()
                    .eq(WaylineJobEntity::getJobId, step.getJobId())
                    .last("limit 1"));
            if (job != null) {
                jobs.add(job);
            }
        }
        return jobs;
    }

    public PubWaylineJobPlanDfEntity plan(String planId) {
        return planMapper.selectOne(new LambdaQueryWrapper<PubWaylineJobPlanDfEntity>()
                .eq(PubWaylineJobPlanDfEntity::getPlanId, planId)
                .last("limit 1"));
    }

    /**
     * 计划列表需要展示全部航线名称，fileIds 不落计划表，这里按步骤表回填。
     * 非多航线计划没有步骤，保持为空，前端按单条航线展示。
     */
    public void fillFileIds(List<PubWaylineJobPlanDfEntity> plans) {
        if (plans == null || plans.isEmpty()) {
            return;
        }
        for (PubWaylineJobPlanDfEntity plan : plans) {
            if (plan == null || plan.getPlanId() == null) {
                continue;
            }
            List<PlanWaylineStepEntity> steps = steps(plan.getPlanId());
            if (steps.size() <= 1) {
                continue;
            }
            plan.setFileIds(steps.stream()
                    .map(PlanWaylineStepEntity::getFileId)
                    .collect(java.util.stream.Collectors.toList()));
        }
    }

    /**
     * 该机场是否正被一个多航线计划占用。
     * 在执行区间内（含回巢充电等待、尚未下发下一条的时间）都算占用，
     * 此时不允许同一机场下发其它计划，避免抢占机场与无人机。
     * @param dockSn       机场 SN
     * @param exceptPlanId 本次下发所属计划；属于该计划自身的后续航线不拦截
     * @return 占用中的计划名，未占用返回 null
     */
    public String occupiedByMultiWaylinePlan(String dockSn, String exceptPlanId) {
        if (dockSn == null) {
            return null;
        }
        // 只有“已授权待下发 / 正在执行”的步骤才算占用；全部 WAITING 的计划尚未开始
        List<PlanWaylineStepEntity> activeSteps = stepMapper.selectList(
                new LambdaQueryWrapper<PlanWaylineStepEntity>()
                        .in(PlanWaylineStepEntity::getStatus,
                                PlanWaylineStepEntity.PENDING, PlanWaylineStepEntity.IN_PROGRESS));
        for (String planId : activeSteps.stream()
                .map(PlanWaylineStepEntity::getPlanId)
                .distinct()
                .collect(java.util.stream.Collectors.toList())) {
            if (planId != null && planId.equals(exceptPlanId)) {
                continue;
            }
            PubWaylineJobPlanDfEntity plan = plan(planId);
            if (plan != null && dockSn.equals(plan.getDockSn())) {
                return plan.getName() == null ? planId : plan.getName();
            }
        }
        return null;
    }

    /**
     * 需要自动推进的计划：存在已授权（PENDING）的航线。
     * 全部仍为 WAITING 的计划说明用户还没点执行，调度器不得下发。
     * 单航线计划不写 step 表，这里天然不会返回。
     */
    public List<PubWaylineJobPlanDfEntity> plansWaitingAdvance() {
        // PENDING 是可推进的航线；IN_PROGRESS 也要纳入，才能在夜间截止时停下正在飞的航线。
        // WAITING 是尚未点执行的计划，HOLD 是用户终止的，都必须排除。
        List<PlanWaylineStepEntity> activeSteps = stepMapper.selectList(
                new LambdaQueryWrapper<PlanWaylineStepEntity>()
                        .in(PlanWaylineStepEntity::getStatus,
                                PlanWaylineStepEntity.PENDING,
                                PlanWaylineStepEntity.IN_PROGRESS));
        List<String> planIds = activeSteps.stream()
                .map(PlanWaylineStepEntity::getPlanId)
                .distinct()
                .collect(java.util.stream.Collectors.toList());
        if (planIds.isEmpty()) {
            return new ArrayList<>();
        }
        List<PubWaylineJobPlanDfEntity> plans = new ArrayList<>();
        for (String planId : planIds) {
            PubWaylineJobPlanDfEntity plan = plan(planId);
            if (plan != null) {
                plans.add(plan);
            }
        }
        return plans;
    }
}
