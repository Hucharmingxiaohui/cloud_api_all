package com.dji.sample.df.cqDockDf.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dji.sample.df.cqDockDf.model.entity.CqDockUavMonitoringEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

@Mapper
public interface CqDockUavMonitoringMapper extends BaseMapper<CqDockUavMonitoringEntity> {
    @Select({"<script>",
            "SELECT candidate.* FROM (SELECT * FROM df_cq_dock_uav_monitoring ${ew.customSqlSegment}) candidate",
            "WHERE NOT EXISTS (SELECT 1 FROM (SELECT * FROM df_cq_dock_uav_monitoring ${ew.customSqlSegment}) newer WHERE",
            "<choose><when test=\"deviceType == 'drone'\">newer.drone_sn = candidate.drone_sn</when>",
            "<otherwise>newer.dock_sn = candidate.dock_sn</otherwise></choose>",
            "AND (newer.update_time > candidate.update_time",
            "OR (candidate.update_time IS NULL AND newer.update_time IS NOT NULL)",
            "OR ((newer.update_time = candidate.update_time OR (newer.update_time IS NULL AND candidate.update_time IS NULL)) AND newer.id > candidate.id)))",
            "ORDER BY candidate.update_time DESC, candidate.id DESC", "</script>"})
    Page<CqDockUavMonitoringEntity> selectDevices(Page<CqDockUavMonitoringEntity> page,
            @Param("ew") QueryWrapper<CqDockUavMonitoringEntity> filters, @Param("deviceType") String deviceType);
}
