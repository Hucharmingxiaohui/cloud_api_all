package com.dji.sample.df.centerOrdinary.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dji.sample.df.centerOrdinary.CenterPatrolPlan;
import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface CenterPatrolPlanMapper extends BaseMapper<CenterPatrolPlan> {
    @Select("SELECT t.id FROM df_center_ordinary_task t WHERE t.upper_plan_id=#{plan} AND t.claimed_time IS NULL AND t.status IN ('SCHEDULED','DISABLED','SUPERSEDED') AND EXISTS (SELECT 1 FROM df_center_patrol_command c WHERE c.plan_id=#{plan} AND c.execution_id=t.id) LIMIT 1 FOR UPDATE")
    Long referencedPendingExecution(@Param("plan") long plan);
    @Select("SELECT execution_id FROM df_center_patrol_command WHERE plan_id=#{plan} AND command_key=#{key}")
    Long commandExecution(@Param("plan") long plan, @Param("key") String key);
    @Insert("INSERT INTO df_center_patrol_command(plan_id,command_key,execution_id) VALUES(#{plan},#{key},#{execution})")
    int rememberCommand(@Param("plan") long plan, @Param("key") String key, @Param("execution") long execution);
    @Insert("INSERT INTO df_center_patrol_plan(center_code,sub_code,task_code,task_name,isenable) VALUES(#{center},#{sub},#{code},#{code},1) ON DUPLICATE KEY UPDATE id=id")
    int ensure(@Param("center") String center, @Param("sub") String sub, @Param("code") String code);
    @Select("SELECT * FROM df_center_patrol_plan WHERE center_code=#{center} AND sub_code=#{sub} AND task_code=#{code} FOR UPDATE")
    CenterPatrolPlan lockIdentity(@Param("center") String center, @Param("sub") String sub, @Param("code") String code);
    @Select("SELECT * FROM df_center_patrol_plan WHERE id=#{id} FOR UPDATE")
    CenterPatrolPlan lock(@Param("id") long id);
    @Select("SELECT * FROM df_center_patrol_plan WHERE center_code=#{center} AND task_code=#{code} LIMIT 2")
    List<CenterPatrolPlan> controlCandidates(@Param("center") String center, @Param("code") String code);

    @Select("SELECT * FROM df_center_patrol_plan WHERE sub_code=#{sub} AND task_code=#{code} LIMIT 2")
    List<CenterPatrolPlan> findBySubAndTask(@Param("sub") String sub, @Param("code") String code);
}
