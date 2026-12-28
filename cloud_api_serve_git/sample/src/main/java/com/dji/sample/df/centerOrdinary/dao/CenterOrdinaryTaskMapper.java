package com.dji.sample.df.centerOrdinary.dao;

import com.dji.sample.df.centerOrdinary.CenterOrdinaryTaskEntity;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface CenterOrdinaryTaskMapper extends BaseMapper<CenterOrdinaryTaskEntity> {
    @Update("UPDATE df_center_ordinary_task SET status='SUPERSEDED',message='规则更新，未领取旧安排作废' WHERE upper_plan_id=#{plan} AND (execution_kind='SCHEDULED' OR execution_kind IS NULL) AND status IN ('SCHEDULED','DISABLED') AND claimed_time IS NULL")
    int supersedePending(@Param("plan") long plan);
    @Select("SELECT id FROM df_center_ordinary_task WHERE upper_plan_id=#{plan} AND status IN ('DISPATCHING','UNKNOWN') FOR UPDATE")
    List<Long> uncertainIds(@Param("plan") long plan);
    default int uncertain(long plan) { return uncertainIds(plan).size(); }
    @Select("SELECT * FROM df_center_ordinary_task WHERE upper_plan_id=#{plan} AND (execution_kind='SCHEDULED' OR execution_kind IS NULL) AND scheduled_time=#{time} FOR UPDATE")
    CenterOrdinaryTaskEntity findOccurrence(@Param("plan") long plan, @Param("time") long time);
    @Select("SELECT * FROM df_center_ordinary_task WHERE upper_plan_id=#{plan} AND (execution_kind='SCHEDULED' OR execution_kind IS NULL) AND status='SCHEDULED' ORDER BY scheduled_time,id LIMIT 1 FOR UPDATE")
    CenterOrdinaryTaskEntity findScheduled(@Param("plan") long plan);
    @Select("SELECT * FROM df_center_ordinary_task WHERE upper_plan_id=#{plan} AND (execution_kind='SCHEDULED' OR execution_kind IS NULL) AND status='SCHEDULED' AND scheduled_time BETWEEN #{from} AND #{to} ORDER BY scheduled_time,id LIMIT 1 FOR UPDATE")
    CenterOrdinaryTaskEntity findScheduledBetween(@Param("plan") long plan, @Param("from") long from, @Param("to") long to);
    @Select("SELECT COUNT(*) FROM df_center_ordinary_task WHERE upper_plan_id=#{plan} AND status IN ('DISPATCHING','UNKNOWN','DISPATCHED','REPORTING')")
    int active(@Param("plan") long plan);
    @Update("UPDATE df_center_ordinary_task SET status='CANCELLED',message=#{message},status_report_key='CONSUMED' WHERE id=#{id} AND (execution_kind='SCHEDULED' OR execution_kind IS NULL) AND status='SCHEDULED'")
    int cancelScheduled(@Param("id") long id, @Param("message") String message);
    @Select("SELECT COUNT(*) FROM df_center_ordinary_task WHERE plan_type=5 AND eua_record_id=#{record} AND status='DISPATCHING'")
    int pendingEuaDispatch(@Param("record") long record);
    @Update("UPDATE df_center_ordinary_task SET eua_record_id=#{record} WHERE id=#{id} AND plan_type=5 AND status='DISPATCHING' AND eua_record_id IS NULL")
    int bindEuaRecord(@Param("id") long id, @Param("record") long record);

    @Update("UPDATE df_center_ordinary_task SET eua_task_id=#{task},status='DISPATCHED' WHERE id=#{id} AND plan_type=5 AND status='DISPATCHING' AND eua_record_id IS NOT NULL AND eua_task_id IS NULL")
    int euaDispatched(@Param("id") long id, @Param("task") String task);

    @Select("SELECT * FROM df_center_ordinary_task WHERE upper_plan_id IS NOT NULL AND plan_type=5 AND eua_record_id=#{record}")
    CenterOrdinaryTaskEntity findEuaRecord(@Param("record") long record);

    @Select("SELECT * FROM df_center_ordinary_task WHERE id=#{id} AND upper_plan_id IS NOT NULL LIMIT 1")
    CenterOrdinaryTaskEntity selectUpper(@Param("id") long id);

    @Update("UPDATE df_center_ordinary_task SET status=#{status},message=#{message} WHERE plan_type=5 AND eua_record_id=#{record} AND eua_task_id=#{task} AND status='DISPATCHED'")
    int euaTerminal(@Param("record") long record, @Param("task") String task, @Param("status") String status, @Param("message") String message);

    @Update("UPDATE df_center_ordinary_task SET status='FAILED',message=#{message} WHERE plan_type=5 AND eua_record_id=#{record} AND eua_task_id=#{task} AND status IN ('DISPATCHED','COMPLETED','FAILED')")
    int euaPictureFailure(@Param("record") long record, @Param("task") String task, @Param("message") String message);
    @Select("SELECT * FROM df_center_ordinary_task WHERE status IN ('COMPLETED','FAILED','CANCELLED','EXPIRED','UNKNOWN','INCOMPLETE','REPORT_UNKNOWN') AND (status_report_key IS NULL OR status_report_key<>status) AND (status_report_key IS NULL OR status_report_key<>'CONSUMED') ORDER BY COALESCE(status_report_time,0),id LIMIT 100")
    List<CenterOrdinaryTaskEntity> pendingStatusReports();

    @Update("UPDATE df_center_ordinary_task SET status_report_time=#{now} WHERE id=#{id} AND (status_report_key IS NULL OR status_report_key<>#{key}) AND (status_report_time IS NULL OR status_report_time<=#{before})")
    int reserveStatusReport(@Param("id") long id, @Param("key") String key, @Param("now") long now, @Param("before") long before);

    @Update("UPDATE df_center_ordinary_task SET status_report_key=#{key} WHERE id=#{id} AND status_report_time=#{now}")
    int statusReported(@Param("id") long id, @Param("key") String key, @Param("now") long now);

    @Select("SELECT * FROM df_center_ordinary_task WHERE sub_code=#{sub} AND task_code=#{task} AND scheduled_time=#{time}")
    CenterOrdinaryTaskEntity findIdentity(@Param("sub") String sub, @Param("task") String task, @Param("time") long time);

    @Select("SELECT * FROM df_center_ordinary_task WHERE job_id=#{job}")
    CenterOrdinaryTaskEntity findJob(@Param("job") String job);

    @Select("SELECT * FROM df_center_ordinary_task WHERE upper_plan_id IS NOT NULL AND (execution_kind='SCHEDULED' OR execution_kind IS NULL) AND status='SCHEDULED' AND scheduled_time<=#{now} ORDER BY scheduled_time,id LIMIT 100")
    List<CenterOrdinaryTaskEntity> due(@Param("now") long now);

    @Select("SELECT * FROM df_center_ordinary_task WHERE (status='DISPATCHED' OR (status='REPORTING' AND plan_type IN (0,1,4))) AND job_id IS NOT NULL AND COALESCE(plan_type,3)<>5 ORDER BY id LIMIT 1000")
    List<CenterOrdinaryTaskEntity> monitoring();

    @Update("UPDATE df_center_ordinary_task SET status='DISPATCHING',claimed_time=#{now} WHERE id=#{id} AND status='SCHEDULED' AND scheduled_time<=#{now}")
    int claim(@Param("id") long id, @Param("now") long now);

    @Update("UPDATE df_center_ordinary_task SET status='DISPATCHING',claimed_time=#{now} WHERE id=#{id} AND status='SCHEDULED'")
    int claimImmediate(@Param("id") long id, @Param("now") long now);

    @Update("UPDATE df_center_ordinary_task SET job_id=#{job} WHERE id=#{id} AND status='DISPATCHING' AND job_id IS NULL")
    int bindJob(@Param("id") long id, @Param("job") String job);

    @Update("UPDATE df_center_ordinary_task SET status='DISPATCHED',job_id=#{job} WHERE id=#{id} AND status='DISPATCHING' AND (job_id IS NULL OR job_id=#{job})")
    int dispatched(@Param("id") long id, @Param("job") String job);

    @Update("UPDATE df_center_ordinary_task SET status=#{next},message=#{message} WHERE id=#{id} AND status=#{expected}")
    int finish(@Param("id") long id, @Param("expected") String expected, @Param("next") String next, @Param("message") String message);

    @Update("UPDATE df_center_ordinary_task SET status='UNKNOWN',message='执行进程中断，禁止自动重飞' WHERE status='DISPATCHING' AND claimed_time<#{before}")
    int quarantine(@Param("before") long before);

    @Update("UPDATE df_center_ordinary_task SET status='REPORT_UNKNOWN',message='媒体上报进程中断，需人工核验，禁止自动重发' WHERE status='REPORTING' AND claimed_time<#{before}")
    int quarantineReports(@Param("before") long before);

    @Update("UPDATE df_center_ordinary_task SET result_snapshot=#{json} WHERE id=#{id} AND status='REPORTING'")
    int saveResults(@Param("id") long id, @Param("json") String json);
}
