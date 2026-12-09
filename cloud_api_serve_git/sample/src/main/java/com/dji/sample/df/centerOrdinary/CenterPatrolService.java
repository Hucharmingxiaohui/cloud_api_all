package com.dji.sample.df.centerOrdinary;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.dji.sample.center.config.SwitchConfig;
import com.dji.sample.center.entity.UniPoint;
import com.dji.sample.center.v2022.command.control.CenterTaskCommandItem;
import com.dji.sample.df.centerOrdinary.dao.*;
import com.dji.sample.df.cqDockDf.service.CqEuaPatrolPlanService;
import com.dji.sample.df.cqDockDf.service.CqEuaPlanService;
import com.dji.sample.df.cqDockDf.model.entity.CqEuaPlanEntity;
import com.dji.sample.df.manageDf.dao.IWorkspaceMapperDf;
import com.dji.sample.df.manageDf.model.entity.WorkspaceEntity;
import com.dji.sample.df.electricInspectionDf.dao.PubWaylineJobPlanDfMapper;
import com.dji.sample.df.electricInspectionDf.model.PubWaylineJobPlanDfEntity;
import com.dji.sample.df.substationDf.dao.UniPointMapper2;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import java.time.Instant;
import java.time.ZoneId;
import java.util.*;

/** Plan lock serializes admission and enable/disable; flight calls occur only after a committed claim. */
@Service
@Slf4j
public class CenterPatrolService {
    private static final ZoneId SCHEDULE_ZONE = ZoneId.of("Asia/Shanghai");
    private final CenterPatrolPlanMapper plans;
    private final CenterOrdinaryTaskMapper tasks;
    private final CenterOrdinaryTaskService ordinary;
    private final PubWaylineJobPlanDfMapper templates;
    private final UniPointMapper2 points;
    private final SwitchConfig config;
    private final TransactionTemplate tx;
    private final CqEuaPatrolPlanService euaPatrol;
    private final CqEuaPlanService euaPlans;
    private final IWorkspaceMapperDf workspaces;
    @Value("${solar.center-plan-prefix:上级}")
    private String solarCenterPlanPrefix = "上级";

    public CenterPatrolService(CenterPatrolPlanMapper plans, CenterOrdinaryTaskMapper tasks,
            @Lazy CenterOrdinaryTaskService ordinary, PubWaylineJobPlanDfMapper templates, UniPointMapper2 points,
            CqEuaPatrolPlanService euaPatrol, CqEuaPlanService euaPlans, IWorkspaceMapperDf workspaces,
            SwitchConfig config, PlatformTransactionManager manager) {
        this.plans=plans; this.tasks=tasks; this.ordinary=ordinary; this.templates=templates;
        this.points=points; this.config=config; this.tx=new TransactionTemplate(manager);
        this.euaPatrol=euaPatrol; this.euaPlans=euaPlans; this.workspaces=workspaces;
        this.tx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public CenterOrdinaryTaskEntity accept(CenterTaskCommandItem c, String sub, String center) {
        if (!StringUtils.hasText(center) || !StringUtils.hasText(sub) || !StringUtils.hasText(c.getTask_code()))
            throw new IllegalArgumentException("上级中心、厂站及任务编码不能为空");
        int state = state(c.getIsenable());
        return tx.execute(s -> {
            plans.ensure(center, sub, c.getTask_code());
            CenterPatrolPlan p=plans.lockIdentity(center, sub, c.getTask_code());
            if (state!=0) {
                changeLocked(p, state);
                return p.getExecutionId()==null ? null : tasks.selectById(p.getExecutionId());
            }
            if (Integer.valueOf(2).equals(p.getIsenable())) throw new IllegalArgumentException("上级计划已删除，不可重新启用");
            CenterPatrolSchedule schedule = new CenterPatrolSchedule(c);
            if (!schedule.isCycle()) {
                long fixedTime = CenterPatrolSchedule.parse(c.getFixed_start_time());
                if (schedule.next(fixedTime-1)==null) {
                    log.warn("上级固定安排落入排除时段，拒绝接收: planId={}, fixedStartTime={}", p.getId(), c.getFixed_start_time());
                    throw new IllegalArgumentException("固定执行时间落入invalid排除时段，拒绝接收");
                }
            }
            if (schedule.isCycle() || "CYCLE".equals(p.getScheduleMode())) {
                if (!isOrdinary(c)) throw new IllegalArgumentException("周期仅支持普通航线plan_type=3，其它任务保持固定方式");
                return acceptRecurring(p, c, sub, schedule);
            }
            long time=ordinary.parseTime(c.getFixed_start_time());
            CenterOrdinaryTaskEntity old=tasks.findOccurrence(p.getId(), time);
            if (old!=null) {
                if (!Objects.equals(old.getUpperPlanId(), p.getId())) throw new IllegalArgumentException("跨中心任务标识冲突，拒绝覆盖");
                CenterTaskCommandItem previous=JSON.parseObject(p.getCommandJson(), CenterTaskCommandItem.class);
                if(previous==null || !Objects.equals(p.getExecutionId(),old.getId())) throw new IllegalArgumentException("历史安排不能覆盖当前安排");
                if (!Objects.equals(previous.getDevice_list(),c.getDevice_list()) || previous.getDevice_level()!=c.getDevice_level()
                        || !Objects.equals(old.getTaskName(),c.getTask_name())) throw new IllegalArgumentException("同次安排禁止覆盖已冻结配置");
                if ("DISABLED".equals(old.getStatus())) {
                    if (time<=System.currentTimeMillis()) throw new IllegalArgumentException("安排已过期，禁止补飞");
                    tasks.finish(old.getId(), "DISABLED", "SCHEDULED", "重新启用原安排，保留快照");
                }
                p.setIsenable(0);
                p.setNextTime("SCHEDULED".equals(tasks.selectById(old.getId()).getStatus()) ? time : null);
                plans.updateById(p);
                return tasks.selectById(old.getId());
            }
            if (p.getExecutionId()!=null) {
                CenterOrdinaryTaskEntity current=tasks.selectById(p.getExecutionId());
                if (current!=null && Arrays.asList("SCHEDULED","DISABLED","DISPATCHING","UNKNOWN").contains(current.getStatus()))
                    throw new IllegalArgumentException("已有未消费或不确定安排，请先核验；禁止覆盖");
            }
            CenterOrdinaryTaskEntity record=freeze(c,sub);
            record.setUpperPlanId(p.getId());
            if (tasks.insert(record)!=1) throw new IllegalStateException("上级执行安排保存失败");
            p.setTaskName(c.getTask_name()); p.setCommandJson(JSON.toJSONString(c)); p.setIsenable(0);
            p.setWorkspaceId(record.getWorkspaceId()); p.setExecutionId(record.getId());
            p.setScheduleMode("FIXED"); p.setRuleSummary(schedule.summary()); p.setNextTime(time);
            p.setFrozenJson(JSON.toJSONString(record));
            if (plans.updateById(p)!=1) throw new IllegalStateException("上级计划保存失败");
            log.info("上级巡视计划已冻结: planId={}, taskCode={}, executionRecordId={}, planType={}",p.getId(),p.getTaskCode(),record.getId(),record.getPlanType());
            return record;
        });
    }

    private boolean isOrdinary(CenterTaskCommandItem c) {
        return c.getDevice_level()==3 && ordinary.enabled()
                && (c.getDevice_list()==null || c.getDevice_list().contains(",") || !c.getDevice_list().trim().endsWith("-bay"));
    }

    private CenterOrdinaryTaskEntity acceptRecurring(CenterPatrolPlan p, CenterTaskCommandItem c, String sub, CenterPatrolSchedule rule) {
        CenterTaskCommandItem previous = StringUtils.hasText(p.getCommandJson()) ? JSON.parseObject(p.getCommandJson(), CenterTaskCommandItem.class) : null;
        if (previous != null) {
            if (new CenterPatrolSchedule(previous).summary().equals(rule.summary())
                    && Objects.equals(previous.getDevice_list(),c.getDevice_list())
                    && previous.getDevice_level()==c.getDevice_level()
                    && Objects.equals(previous.getTask_name(),c.getTask_name())) {
                if (!Integer.valueOf(0).equals(p.getIsenable())) changeLocked(p, 0);
                log.info("上级周期101重复消息，保留快照与历史: planId={}", p.getId());
                return p.getExecutionId()==null ? null : tasks.selectById(p.getExecutionId());
            }
        }
        if (tasks.uncertain(p.getId())>0) throw new IllegalArgumentException("同计划存在未确认执行，须人工核验后才能更新规则");
        Long referenced = plans.referencedPendingExecution(p.getId());
        if (referenced != null) {
            log.warn("上级规则更新拒绝：未领取安排已绑定持久立即命令，须核验或完成原命令: planId={}, executionId={}", p.getId(), referenced);
            throw new IllegalArgumentException("未领取安排已被立即命令引用，请先核验或完成原命令，禁止更新冻结快照");
        }
        CenterOrdinaryTaskEntity frozen = ordinary.freeze(c, sub, rule.isCycle());
        tasks.supersedePending(p.getId());
        p.setTaskName(c.getTask_name()); p.setCommandJson(JSON.toJSONString(c)); p.setIsenable(0);
        p.setWorkspaceId(frozen.getWorkspaceId()); p.setFrozenJson(JSON.toJSONString(frozen));
        p.setScheduleMode(rule.isCycle() ? "CYCLE" : "FIXED"); p.setRuleSummary(rule.summary());
        advance(p, System.currentTimeMillis());
        log.info("上级周期规则及独立模板点位快照已保存: planId={}, nextTime={}；无匹配允许保存，不补飞", p.getId(), p.getNextTime());
        return p.getExecutionId()==null ? null : tasks.selectById(p.getExecutionId());
    }

    /** 必须持有计划行锁；未来安排和next指针在同一领取事务提交。 */
    private void advance(CenterPatrolPlan p, long after) {
        CenterPatrolSchedule rule = new CenterPatrolSchedule(JSON.parseObject(p.getCommandJson(), CenterTaskCommandItem.class));
        Long next = rule.next(after);
        CenterOrdinaryTaskEntity record = null;
        while (next != null) {
            record = tasks.findOccurrence(p.getId(), next);
            if (record != null && "SUPERSEDED".equals(record.getStatus()) && record.getClaimedTime()==null) {
                // 仅替换从未领取的未来安排；已经领取的执行记录和快照绝不修改。
                Long id = record.getId();
                record = JSON.parseObject(p.getFrozenJson(), CenterOrdinaryTaskEntity.class);
                record.setId(id); record.setUpperPlanId(p.getId()); record.setExecutionKind(CenterOrdinaryTaskEntity.KIND_SCHEDULED);
                record.setRequestKey("SCHEDULED:" + next); record.setScheduledTime(next);
                record.setFixedStartTime(CenterPatrolSchedule.format(next)); record.setStatus("SCHEDULED");
                if (tasks.updateById(record)!=1) throw new IllegalStateException("未来安排快照更新失败");
                break;
            }
            if (record != null && "DISABLED".equals(record.getStatus()) && record.getClaimedTime()==null) {
                if (tasks.finish(record.getId(), "DISABLED", "SCHEDULED", "从现在重算后重新启用未来原定点")!=1)
                    throw new IllegalStateException("未来安排启用失败");
                break;
            }
            if (record == null) {
                record = JSON.parseObject(p.getFrozenJson(), CenterOrdinaryTaskEntity.class);
                record.setId(null); record.setUpperPlanId(p.getId()); record.setExecutionKind(CenterOrdinaryTaskEntity.KIND_SCHEDULED);
                record.setRequestKey("SCHEDULED:" + next); record.setScheduledTime(next);
                record.setFixedStartTime(CenterPatrolSchedule.format(next)); record.setStatus("SCHEDULED");
                if (tasks.insert(record)!=1) throw new IllegalStateException("周期安排保存失败");
                break;
            }
            // 已消费或被替换的历史原定点永不复用，避免再次起飞。
            next = rule.next(next); record = null;
        }
        p.setNextTime(next); p.setExecutionId(record == null ? null : record.getId());
        if (plans.updateById(p)!=1) throw new IllegalStateException("周期next推进失败");
        log.info("上级周期安排已事务推进: planId={}, nextTime={}, executionId={}", p.getId(), next, p.getExecutionId());
    }

    private CenterOrdinaryTaskEntity freeze(CenterTaskCommandItem c,String sub) {
        if (!StringUtils.hasText(c.getTask_name())) throw new IllegalArgumentException("任务名称不能为空");
        if (c.getDevice_level()==3 && ordinary.enabled()
                && (c.getDevice_list()==null || c.getDevice_list().contains(",") || !c.getDevice_list().trim().endsWith("-bay")))
            return ordinary.freeze(c,sub);
        String device=c.getDevice_list();
        int type;
        QueryWrapper<PubWaylineJobPlanDfEntity> q=new QueryWrapper<>();
        String snapshot="[]", codes="[]", route=null;
        if (c.getDevice_level()==3 && ("true".equalsIgnoreCase(config.getCenterCqDockTaskEnable()) || "1".equals(config.getCenterCqDockTaskEnable()))) {
            return freezeEua(c,sub);
        } else {
            if (!StringUtils.hasText(device) || device.contains(",")) throw new IllegalArgumentException("此任务类型仅支持单设备或间隔");
            device=device.trim();
            if(c.getDevice_level()==2) {type=1; q.eq("fan_id",device);}
            else if(c.getDevice_level()==1 && device.endsWith("-bay")) {
                type=4; q.eq("orthophoto_id",device.substring(0,device.length()-4))
                        .likeRight(StringUtils.hasText(solarCenterPlanPrefix),"name",solarCenterPlanPrefix);
            }
            else if(c.getDevice_level()==1) {
                type=0;
                UniPoint selected=points.selectOne(new QueryWrapper<UniPoint>().eq("sub_code",sub).eq("bay_id",device)
                        .orderByDesc("id").last("LIMIT 1"));
                if(selected==null || !StringUtils.hasText(selected.getWaylineId())) throw new IllegalArgumentException("间隔航线不存在");
                route=selected.getWaylineId(); q.eq("file_id",route);
            } else throw new IllegalArgumentException("不支持的上级任务类型");
        }
        // 风机/光伏沿用设备或正射图范围；厂站编码只用于已验证的点位选择，不额外排除历史模板。
        PubWaylineJobPlanDfEntity template=templates.selectOne(q.eq("task_type",0).eq("plan_type",type).orderByDesc("create_time","id").last("LIMIT 1"));
        if(template==null || !StringUtils.hasText(template.getWorkspaceId()) || !StringUtils.hasText(template.getPlanId()))
            throw new IllegalArgumentException("没有匹配原设备范围及正确类型的本地立即计划模板");
        if (!StringUtils.hasText(template.getFileId()) || !StringUtils.hasText(template.getDockSn())
                || template.getWaylineType()==null || template.getWaylineType()<0 || template.getWaylineType()>3
                || template.getOutOfControl()==null || template.getOutOfControl()<0 || template.getOutOfControl()>2
                || template.getRthAltitude()==null)
            throw new IllegalArgumentException("最新本地计划缺少有效航线、机巢、航线类型、失控动作或返航高度");
        long time=ordinary.parseTime(c.getFixed_start_time());
        if(time<=System.currentTimeMillis()) throw new IllegalArgumentException("定时时间已过期，禁止补飞");
        CenterOrdinaryTaskEntity r=new CenterOrdinaryTaskEntity();
        r.setSubCode(sub);r.setTaskCode(c.getTask_code());r.setTaskName(c.getTask_name());r.setScheduledTime(time);
        r.setExecutionKind(CenterOrdinaryTaskEntity.KIND_SCHEDULED);r.setRequestKey("SCHEDULED:"+time);
        r.setFixedStartTime(c.getFixed_start_time());r.setStatus("SCHEDULED");r.setPlanType(type);
        r.setWorkspaceId(template.getWorkspaceId());r.setPlanId(template.getPlanId());r.setRouteId(template.getFileId());
        r.setPlanConfig(JSON.toJSONString(template));r.setPointCodes(codes);r.setPointSnapshot(snapshot);
        return r;
    }

    private CenterOrdinaryTaskEntity freezeEua(CenterTaskCommandItem c,String sub) {
        long time=ordinary.parseTime(c.getFixed_start_time());
        if(time<=System.currentTimeMillis()) throw new IllegalArgumentException("定时时间已过期，禁止补飞");
        List<WorkspaceEntity> available=workspaces.selectList(new QueryWrapper<WorkspaceEntity>().last("LIMIT 2"));
        if(available.size()!=1 || !StringUtils.hasText(available.get(0).getWorkspaceId()))
            throw new IllegalArgumentException("EUA工作空间不存在或不唯一，禁止猜测任务归属");
        CqEuaPlanEntity snapshot=euaPatrol.freeze(c.getDevice_list(),sub,c.getTask_code(),c.getTask_name());
        if(snapshot.getId()==null || !"PATROL".equals(snapshot.getPlanSource())
                || !Objects.equals(sub,snapshot.getSubCode()) || !Objects.equals(c.getTask_code(),snapshot.getPatrolTaskCode())
                || !StringUtils.hasText(snapshot.getRouteId()) || !StringUtils.hasText(snapshot.getPointCodes()))
            throw new IllegalArgumentException("EUA巡视计划快照无效");
        if(StringUtils.hasText(snapshot.getLastTaskCode()))
            throw new IllegalArgumentException("EUA巡视计划已领取，请核验原执行，禁止以新安排重复下发");
        CenterOrdinaryTaskEntity r=new CenterOrdinaryTaskEntity();
        r.setSubCode(sub);r.setTaskCode(c.getTask_code());r.setTaskName(c.getTask_name());r.setScheduledTime(time);
        r.setExecutionKind(CenterOrdinaryTaskEntity.KIND_SCHEDULED);r.setRequestKey("SCHEDULED:"+time);
        r.setFixedStartTime(c.getFixed_start_time());r.setStatus("SCHEDULED");r.setPlanType(5);
        r.setWorkspaceId(available.get(0).getWorkspaceId());r.setPlanId(snapshot.getId().toString());r.setRouteId(snapshot.getRouteId());
        r.setPlanConfig(JSON.toJSONString(snapshot));r.setPointCodes(snapshot.getPointCodes());r.setPointSnapshot(snapshot.getPointCodes());
        log.info("上级EUA计划快照已冻结: taskCode={}, euaPlanId={}, routeId={}, workspaceId={}",r.getTaskCode(),snapshot.getId(),r.getRouteId(),r.getWorkspaceId());
        return r;
    }

    public void change(long id,int state,String workspace) {
        if(state<0 || state>2) throw new IllegalArgumentException("无效启停状态");
        tx.execute(s->{CenterPatrolPlan p=plans.lock(id);
            if(p==null || !Objects.equals(workspace,p.getWorkspaceId())) throw new IllegalArgumentException("上级计划不存在或无工作空间权限");
            changeLocked(p,state); return null;});
    }

    public CenterOrdinaryTaskEntity requireEuaMapping(CqEuaPlanEntity eua, String workspace) {
        List<CenterOrdinaryTaskEntity> linked = tasks.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<CenterOrdinaryTaskEntity>()
                .eq(CenterOrdinaryTaskEntity::getPlanType, 5).eq(CenterOrdinaryTaskEntity::getPlanId, eua.getId().toString())
                .and(w -> w.eq(CenterOrdinaryTaskEntity::getExecutionKind, CenterOrdinaryTaskEntity.KIND_SCHEDULED)
                        .or().isNull(CenterOrdinaryTaskEntity::getExecutionKind)));
        if (linked.size()!=1) throw new IllegalArgumentException("EUA冻结安排不存在或映射不唯一，禁止猜测");
        CenterOrdinaryTaskEntity r=linked.get(0);
        CenterPatrolPlan p=r.getUpperPlanId()==null ? null : plans.selectById(r.getUpperPlanId());
        validateEuaMapping(eua, r, p, workspace, false);
        return r;
    }

    private void validateEuaMapping(CqEuaPlanEntity eua, CenterOrdinaryTaskEntity r, CenterPatrolPlan p, String workspace, boolean current) {
        if (p==null || !"PATROL".equals(eua.getPlanSource()) || !"FIXED".equals(p.getScheduleMode())
                || !StringUtils.hasText(workspace) || !Objects.equals(workspace,p.getWorkspaceId()) || !Objects.equals(workspace,r.getWorkspaceId())
                || (current && !Objects.equals(p.getExecutionId(),r.getId())) || !Integer.valueOf(5).equals(r.getPlanType())
                || !Objects.equals(eua.getId().toString(),r.getPlanId())
                || !StringUtils.hasText(eua.getSubCode()) || !Objects.equals(eua.getSubCode(),r.getSubCode()) || !Objects.equals(p.getSubCode(),r.getSubCode())
                || !StringUtils.hasText(eua.getPatrolTaskCode()) || !Objects.equals(eua.getPatrolTaskCode(),r.getTaskCode()) || !Objects.equals(p.getTaskCode(),r.getTaskCode())
                || !StringUtils.hasText(eua.getRouteId()) || !Objects.equals(eua.getRouteId(),r.getRouteId()) || !Objects.equals(eua.getPointCodes(),r.getPointCodes()))
            throw new IllegalArgumentException("EUA与上级冻结安排、工作空间或当前执行指针不一致，拒绝操作");
    }

    public CenterOrdinaryTaskEntity requireEuaMappingForPage(CqEuaPlanEntity eua, String workspace) {
        List<CenterPatrolPlan> upper=plans.findBySubAndTask(eua.getSubCode(),eua.getPatrolTaskCode());
        if (upper.size()!=1) throw new IllegalArgumentException("上级计划映射不唯一，拒绝猜测");
        List<CenterOrdinaryTaskEntity> linked=tasks.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<CenterOrdinaryTaskEntity>()
                .eq(CenterOrdinaryTaskEntity::getPlanType,5).eq(CenterOrdinaryTaskEntity::getUpperPlanId,upper.get(0).getId())
                .eq(CenterOrdinaryTaskEntity::getPlanId,eua.getId().toString())
                .and(w -> w.eq(CenterOrdinaryTaskEntity::getExecutionKind, CenterOrdinaryTaskEntity.KIND_SCHEDULED)
                        .or().isNull(CenterOrdinaryTaskEntity::getExecutionKind)));
        if(linked.isEmpty()) throw new IllegalArgumentException("EUA冻结安排不存在");
        CenterOrdinaryTaskEntity latest=Collections.max(linked,Comparator.comparing(CenterOrdinaryTaskEntity::getId));
        validateEuaMapping(eua,latest,upper.get(0),workspace,false);
        return latest;
    }

    public void changeEua(CqEuaPlanEntity eua, int state, String workspace) {
        if (state<0 || state>2) throw new IllegalArgumentException("无效启停状态");
        CenterOrdinaryTaskEntity initial=requireEuaMapping(eua,workspace);
        tx.executeWithoutResult(s->{
            CenterPatrolPlan p=plans.lock(initial.getUpperPlanId());
            CenterOrdinaryTaskEntity r=requireEuaMapping(eua,workspace);
            validateEuaMapping(eua,r,p,workspace,state==0);
            changeLocked(p,state);
        });
    }

    public CenterOrdinaryTaskEntity immediateEua(CqEuaPlanEntity eua, Long expected, String workspace) {
        return immediateEua(eua, expected, workspace, null);
    }

    public CenterOrdinaryTaskEntity immediateEua(CqEuaPlanEntity eua, Long expected, String workspace, String requestId) {
        CenterOrdinaryTaskEntity initial=requireEuaMapping(eua,workspace);
        if (expected==null || !Objects.equals(expected,initial.getId())) throw new IllegalArgumentException("冻结执行安排已变化，请刷新页面");
        String requestKey=StringUtils.hasText(requestId) ? "LOCAL:"+requestId.trim() : "LOCAL:"+UUID.randomUUID();
        boolean[] fresh={false};
        CenterOrdinaryTaskEntity claimed=tx.execute(s->{
            CenterPatrolPlan p=plans.lock(initial.getUpperPlanId());
            CenterOrdinaryTaskEntity r=requireEuaMapping(eua,workspace);
            validateEuaMapping(eua,r,p,workspace,true);
            return claimImmediateLocked(p, requestKey, expected, fresh);
        });
        if (!fresh[0]) return existingImmediate(claimed);
        return dispatchImmediate(claimed);
    }

    private void changeLocked(CenterPatrolPlan p,int state) {
        if(Integer.valueOf(2).equals(p.getIsenable())) {
            if(state==2) return;
            throw new IllegalArgumentException("已删除计划不可操作");
        }
        if ("CYCLE".equals(p.getScheduleMode())) {
            if (state==0 && !Integer.valueOf(0).equals(p.getIsenable())) {
                if (tasks.uncertain(p.getId())>0) throw new IllegalArgumentException("存在UNKNOWN或领取未确认执行，请人工核验");
                p.setIsenable(0); advance(p, System.currentTimeMillis());
            } else if (state!=0) {
                if (p.getExecutionId()!=null) tasks.finish(p.getExecutionId(),"SCHEDULED",state==2?"DELETED":"DISABLED","阻止未来安排，不停止飞行");
                p.setExecutionId(null); p.setNextTime(null);
            }
        } else if(p.getExecutionId()!=null) {
            CenterOrdinaryTaskEntity r=tasks.selectById(p.getExecutionId());
            if(state==0 && r!=null && "DISABLED".equals(r.getStatus())) {
                if(r.getScheduledTime()<=System.currentTimeMillis()) throw new IllegalArgumentException("安排已过期，禁止补飞");
                tasks.finish(r.getId(),"DISABLED","SCHEDULED","重新启用原安排");
            } else if(state!=0 && r!=null) {
                tasks.finish(r.getId(),"SCHEDULED",state==2?"DELETED":"DISABLED","禁止未开始安排；不代表停止正在飞行任务");
                if(state==2) tasks.finish(r.getId(),"DISABLED","DELETED","软删除未开始安排");
            }
            p.setNextTime(state==0 && r!=null && ("DISABLED".equals(r.getStatus()) || "SCHEDULED".equals(r.getStatus())) ? r.getScheduledTime() : null);
        }
        p.setIsenable(state); if(plans.updateById(p)!=1) throw new IllegalStateException("启停保存失败");
        log.info("上级巡视计划状态变更: planId={}, isenable={}；仅阻止未领取安排，不停止飞行",p.getId(),state);
    }

    public CenterOrdinaryTaskEntity immediate(String center,String code) {
        return immediate(center, code, null);
    }

    public boolean canImmediate(CenterPatrolPlan p) {
        return p!=null && Integer.valueOf(0).equals(p.getIsenable())
                && (p.getExecutionId()!=null || StringUtils.hasText(p.getFrozenJson()))
                && tasks.active(p.getId())==0;
    }

    public CenterOrdinaryTaskEntity immediate(String center,String code,String commandKey) {
        List<CenterPatrolPlan> candidates=plans.controlCandidates(center,code);
        if(candidates.size()!=1) throw new IllegalArgumentException("任务未下发或跨厂站编码歧义，拒绝立即执行");
        CenterPatrolPlan p=candidates.get(0);
        boolean[] fresh={false};
        CenterOrdinaryTaskEntity claimed=tx.execute(s -> {
            CenterPatrolPlan locked = plans.lock(p.getId());
            return claimImmediateLocked(locked, commandKey, null, fresh);
        });
        if (!fresh[0]) return existingImmediate(claimed);
        return dispatchImmediate(claimed);
    }

    /**
     * 立即执行不再直接领取唯一的定时记录，而是写入独立的 IMMEDIATE 记录；
     * 首次提前立即执行才消费当天/当前定时点，后续立即执行不推进周期。
     */
    private CenterOrdinaryTaskEntity claimImmediateLocked(CenterPatrolPlan locked, String requestKey, Long expected, boolean[] fresh) {
        if (locked==null) throw new IllegalArgumentException("任务不存在");
        if (StringUtils.hasText(requestKey)) {
            Long prior = plans.commandExecution(locked.getId(), requestKey);
            if (prior != null) {
                fresh[0]=false;
                return tasks.selectById(prior);
            }
        } else if ("CYCLE".equals(locked.getScheduleMode())) {
            throw new IllegalArgumentException("周期立即执行缺少稳定消息身份Time/SendCode，无法区分重发与新命令，拒绝消费");
        }
        if (!Integer.valueOf(0).equals(locked.getIsenable()))
            throw new IllegalArgumentException("任务未启用或已删除");
        if (expected!=null && !Objects.equals(expected,locked.getExecutionId()))
            throw new IllegalArgumentException("冻结执行安排已变化，请刷新页面");
        if (tasks.active(locked.getId())>0)
            throw new IllegalStateException("存在执行中或未确认的立即任务，禁止重复起飞");

        long now=System.currentTimeMillis();
        CenterOrdinaryTaskEntity occurrence=scheduledOccurrence(locked,now);
        CenterOrdinaryTaskEntity template=immediateTemplate(locked,occurrence);
        String key=StringUtils.hasText(requestKey) ? requestKey : "LOCAL:"+UUID.randomUUID();
        CenterOrdinaryTaskEntity run=createImmediateRun(locked,template,occurrence,key,now);
        if (StringUtils.hasText(requestKey) && plans.rememberCommand(locked.getId(),requestKey,run.getId())!=1)
            throw new IllegalStateException("立即命令身份持久化失败");
        consumeOccurrence(locked,occurrence,now);
        fresh[0]=true;
        log.info("立即执行记录已创建: planId={}, recordId={}, requestKey={}, scheduledTime={}",
                locked.getId(),run.getId(),key,run.getScheduledTime());
        return run;
    }

    private CenterOrdinaryTaskEntity scheduledOccurrence(CenterPatrolPlan p,long now) {
        if ("CYCLE".equals(p.getScheduleMode())) {
            long from=Instant.ofEpochMilli(now).atZone(SCHEDULE_ZONE).toLocalDate()
                    .atStartOfDay(SCHEDULE_ZONE).toInstant().toEpochMilli();
            long to=from+24*60*60*1000L-1;
            return tasks.findScheduledBetween(p.getId(),from,to);
        }
        return p.getExecutionId()!=null ? tasks.selectById(p.getExecutionId()) : tasks.findScheduled(p.getId());
    }

    private CenterOrdinaryTaskEntity immediateTemplate(CenterPatrolPlan p,CenterOrdinaryTaskEntity occurrence) {
        CenterOrdinaryTaskEntity template=StringUtils.hasText(p.getFrozenJson())
                ? JSON.parseObject(p.getFrozenJson(),CenterOrdinaryTaskEntity.class) : occurrence;
        if (template==null) throw new IllegalArgumentException("计划缺少冻结快照，无法立即执行");
        return template;
    }

    private CenterOrdinaryTaskEntity createImmediateRun(CenterPatrolPlan p,CenterOrdinaryTaskEntity template,
            CenterOrdinaryTaskEntity occurrence,String requestKey,long now) {
        CenterOrdinaryTaskEntity run=JSON.parseObject(JSON.toJSONString(template),CenterOrdinaryTaskEntity.class);
        if (run==null) throw new IllegalArgumentException("计划冻结快照无效，无法立即执行");
        run.setId(null);
        run.setUpperPlanId(p.getId());
        run.setExecutionKind(CenterOrdinaryTaskEntity.KIND_IMMEDIATE);
        run.setRequestKey(requestKey);
        run.setStatus("DISPATCHING");
        run.setClaimedTime(now);
        run.setScheduledTime(occurrence!=null ? occurrence.getScheduledTime() : template.getScheduledTime());
        run.setFixedStartTime(CenterPatrolSchedule.format(now));
        run.setJobId(null);
        run.setEuaRecordId(null);
        run.setEuaTaskId(null);
        run.setResultSnapshot(null);
        run.setStatusReportKey(null);
        run.setStatusReportTime(null);
        run.setMessage("立即执行已领取，等待下发");
        if (tasks.insert(run)!=1) throw new IllegalStateException("立即执行记录保存失败");
        return run;
    }

    /** 只有提前于当前定时点才消费；周期只消费当天，后续立即执行不动下一周期。 */
    private void consumeOccurrence(CenterPatrolPlan p,CenterOrdinaryTaskEntity occurrence,long now) {
        if (occurrence==null || !"SCHEDULED".equals(occurrence.getStatus())
                || occurrence.getScheduledTime()<=now) return;
        if ("CYCLE".equals(p.getScheduleMode())) {
            long from=Instant.ofEpochMilli(now).atZone(SCHEDULE_ZONE).toLocalDate()
                    .atStartOfDay(SCHEDULE_ZONE).toInstant().toEpochMilli();
            if (occurrence.getScheduledTime()<from || occurrence.getScheduledTime()>=from+24*60*60*1000L) return;
            if (tasks.cancelScheduled(occurrence.getId(),"立即执行提前消费当天定时安排（内部消费，不上报取消）")!=1) return;
            advance(p,Math.max(now,occurrence.getScheduledTime()));
            log.info("周期定时安排已被立即执行提前消费: planId={}, scheduledTime={}",p.getId(),occurrence.getScheduledTime());
        } else {
            if (tasks.cancelScheduled(occurrence.getId(),"立即执行提前消费原定时安排（内部消费，不上报取消）")!=1) return;
            p.setNextTime(null);
            if (plans.updateById(p)!=1) throw new IllegalStateException("固定安排消费保存失败");
            log.info("固定定时安排已被立即执行提前消费: planId={}, scheduledTime={}",p.getId(),occurrence.getScheduledTime());
        }
    }

    private CenterOrdinaryTaskEntity existingImmediate(CenterOrdinaryTaskEntity run) {
        if (run!=null && Arrays.asList("DISPATCHED","REPORTING","COMPLETED").contains(run.getStatus())) return run;
        throw new IllegalStateException("原立即执行未完成或结果不确定，禁止重复起飞");
    }

    private CenterOrdinaryTaskEntity dispatchImmediate(CenterOrdinaryTaskEntity run) {
        if (run==null) throw new IllegalStateException("立即执行记录不存在");
        log.info("开始下发立即执行记录: recordId={}, taskCode={}, kind={}",run.getId(),run.getTaskCode(),run.getExecutionKind());
        if (Integer.valueOf(5).equals(run.getPlanType())) executeEua(run);
        else ordinary.executeClaimed(run,true);
        CenterOrdinaryTaskEntity result=tasks.selectById(run.getId());
        if (result==null || !StringUtils.hasText(result.executionId())
                || !Arrays.asList("DISPATCHED","REPORTING","COMPLETED").contains(result.getStatus()))
            throw new IllegalStateException("立即执行已领取或结果不确定，禁止重复起飞");
        return result;
    }

    public CenterOrdinaryTaskEntity dispatch(long id,boolean immediate) {
        if (immediate) throw new IllegalArgumentException("立即执行必须使用独立执行记录");
        CenterOrdinaryTaskEntity claimed=tx.execute(s->{
            CenterOrdinaryTaskEntity first=tasks.selectById(id);
            if(first==null || first.getUpperPlanId()==null) return null;
            CenterPatrolPlan p=plans.lock(first.getUpperPlanId());
            if(p==null || !Integer.valueOf(0).equals(p.getIsenable()) || !Objects.equals(p.getExecutionId(),id)) return null;
            if (tasks.uncertain(p.getId())>0) {
                log.warn("上级计划存在DISPATCHING/UNKNOWN，阻止继续盲飞: planId={}, recordId={}", p.getId(),id);
                return null;
            }
            int count=tasks.claim(id,System.currentTimeMillis());
            if (count==1) {
                if ("CYCLE".equals(p.getScheduleMode())) advance(p, Math.max(System.currentTimeMillis(),first.getScheduledTime()));
                else { p.setNextTime(null); plans.updateById(p); }
            }
            return count==1?tasks.selectById(id):null;
        });
        if(claimed!=null) {
            log.info("上级巡视安排已原子领取: recordId={}, immediate={}",id,immediate);
            if(System.currentTimeMillis()-claimed.getScheduledTime()>60_000L)
                tasks.finish(id,"DISPATCHING","EXPIRED","错过定时时间超过60秒，禁止补飞");
            else if(Integer.valueOf(5).equals(claimed.getPlanType())) executeEua(claimed);
            else ordinary.executeClaimed(claimed,false);
        }
        CenterOrdinaryTaskEntity result=tasks.selectById(id);
        return result;
    }

    private void executeEua(CenterOrdinaryTaskEntity r) {
        boolean[] bound = {false};
        boolean[] returned = {false};
        try {
            CqEuaPlanEntity snapshot=JSON.parseObject(r.getPlanConfig(),CqEuaPlanEntity.class);
            if(snapshot==null || snapshot.getId()==null || !snapshot.getId().toString().equals(r.getPlanId())
                    || !Objects.equals(snapshot.getPatrolTaskCode(),r.getTaskCode()) || !Objects.equals(snapshot.getSubCode(),r.getSubCode())
                    || !Objects.equals(snapshot.getRouteId(),r.getRouteId()) || !Objects.equals(snapshot.getPointCodes(),r.getPointCodes()))
                throw new IllegalStateException("EUA执行与冻结计划不一致");
            boolean repeated=CenterOrdinaryTaskEntity.KIND_IMMEDIATE.equals(r.getExecutionKind());
            var response=euaPlans.executePatrolPlan(snapshot,r.getFixedStartTime(),repeated,prepared->{
                if(prepared.getId()==null || !Objects.equals(prepared.getBusinessId(),r.getTaskCode())
                        || !Objects.equals(prepared.getPlanId(),snapshot.getId())
                        || tasks.bindEuaRecord(r.getId(),prepared.getId())!=1)
                    throw new IllegalStateException("EUA独立执行记录关联失败，尚未调用下级");
                bound[0]=true;
            });
            returned[0]=true;
            // 无领取回调意味着独立PATROL计划已被其他链路消费，不可冒领历史执行。
            CenterOrdinaryTaskEntity current=tasks.selectById(r.getId());
            if(response==null || !response.isSuccess() || !StringUtils.hasText(response.getEuaTaskId())
                    || current==null || current.getEuaRecordId()==null || tasks.euaDispatched(r.getId(),response.getEuaTaskId())!=1)
                throw new IllegalStateException("EUA下发或真实任务ID关联未确认");
            log.info("上级EUA执行已关联: taskCode={}, recordId={}, euaRecordId={}, euaTaskId={}",r.getTaskCode(),r.getId(),current.getEuaRecordId(),response.getEuaTaskId());
        } catch(Exception ex) {
            if (!returned[0] && !bound[0]) {
                tasks.finish(r.getId(),"DISPATCHING","FAILED","EUA下发前校验或准备失败，未调用下级；修正后可重新执行");
                log.error("上级EUA下发前校验或准备失败，未调用下级，按FAILED释放重试: taskCode={}, recordId={}",r.getTaskCode(),r.getId(),ex);
            } else {
                tasks.finish(r.getId(),"DISPATCHING","UNKNOWN","EUA下发或关联未确认，需人工核验，禁止自动重飞");
                log.error("上级EUA执行未确认，按UNKNOWN隔离；即使仅提交准备记录后中断，也必须人工核验，不自动重试或重新发布: taskCode={}, recordId={}",r.getTaskCode(),r.getId(),ex);
            }
        }
    }

    private int state(String state) {
        if(!Arrays.asList("0","1","2").contains(state)) throw new IllegalArgumentException("isenable必须为0启用、1停用、2删除");
        return Integer.parseInt(state);
    }
}
