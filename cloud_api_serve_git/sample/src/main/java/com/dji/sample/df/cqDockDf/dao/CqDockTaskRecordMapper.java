package com.dji.sample.df.cqDockDf.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dji.sample.df.cqDockDf.model.entity.CqDockTaskRecordEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface CqDockTaskRecordMapper extends BaseMapper<CqDockTaskRecordEntity> {
    @org.apache.ibatis.annotations.Update("UPDATE df_cq_dock_task_record SET eua_dispatch_started=1 "
            + "WHERE id=#{id} AND eua_dispatch_started=0 AND eua_business_id=#{businessId} "
            + "AND eua_task_id IS NULL")
    int claimDispatch(@org.apache.ibatis.annotations.Param("id") Long id,
                      @org.apache.ibatis.annotations.Param("businessId") String businessId);
}
