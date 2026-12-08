package com.dji.sample.df.cqDockDf.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dji.sample.df.cqDockDf.model.entity.CqEuaDeviceBindingEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Insert;

@Mapper
public interface CqEuaDeviceBindingMapper extends BaseMapper<CqEuaDeviceBindingEntity> {
    @Insert("INSERT INTO df_cq_eua_device_binding(device_type,device_sn,station_code) VALUES(#{type},#{sn},#{code}) ON DUPLICATE KEY UPDATE station_code=VALUES(station_code)")
    int upsert(@Param("type") String type, @Param("sn") String sn, @Param("code") String code);
}
