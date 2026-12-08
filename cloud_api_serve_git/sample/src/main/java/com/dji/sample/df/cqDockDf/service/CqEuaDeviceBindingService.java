package com.dji.sample.df.cqDockDf.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dji.sample.df.cqDockDf.dao.CqEuaDeviceBindingMapper;
import com.dji.sample.df.cqDockDf.model.entity.CqEuaDeviceBindingEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class CqEuaDeviceBindingService {
    private final CqEuaDeviceBindingMapper mapper;
    private final CqDockUavMonitoringService monitoring;

    public CqEuaDeviceBindingService(CqEuaDeviceBindingMapper mapper, CqDockUavMonitoringService monitoring) {
        this.mapper = mapper; this.monitoring = monitoring;
    }

    public String stationCode(String type, String sn) {
        CqEuaDeviceBindingEntity row = find(type, sn);
        return row == null ? null : row.getStationCode();
    }

    public CqEuaDeviceBindingEntity find(String type, String sn) {
        if (!StringUtils.hasText(type) || !StringUtils.hasText(sn)) return null;
        return mapper.selectOne(new LambdaQueryWrapper<CqEuaDeviceBindingEntity>()
                .eq(CqEuaDeviceBindingEntity::getDeviceType, type)
                .eq(CqEuaDeviceBindingEntity::getDeviceSn, sn));
    }

    public void save(String type, String sn, String code) {
        if (!"drone".equals(type) && !"dock".equals(type)) throw new IllegalArgumentException("设备类型必须是drone或dock");
        if (!StringUtils.hasText(sn) || sn.length() > 128 || !sn.equals(sn.trim())) throw new IllegalArgumentException("设备SN无效");
        if (code == null || code.trim().length() > 128) throw new IllegalArgumentException("变电站编码不能超过128个字符");
        if (("drone".equals(type) ? monitoring.findLatestByDroneSn(sn) : monitoring.findLatestByDockSn(sn)) == null)
            throw new IllegalArgumentException("未找到对应EUA设备");
        mapper.upsert(type, sn, code.trim());
    }


}
