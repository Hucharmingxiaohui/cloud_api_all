package com.dji.sample.manage.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dji.sample.manage.dao.IThermalPaletteMapper;
import com.dji.sample.manage.model.entity.ThermalPaletteEntity;
import com.dji.sample.manage.service.IThermalPaletteService;
import com.dji.sdk.cloudapi.device.ThermalPaletteStyleEnum;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.UUID;

@Service
@Slf4j
public class ThermalPaletteServiceImpl implements IThermalPaletteService {

    @Autowired
    private IThermalPaletteMapper mapper;

    @Override
    public void savePaletteStyle(String workspaceId, String deviceSn, String payloadIndex,
                                 ThermalPaletteStyleEnum style) {
        log.info("save thermal palette; workspaceId={}, deviceSn={}, payloadIndex={}, style={}", workspaceId,
                deviceSn, payloadIndex, style == null ? null : style.getStyle());
        if (!StringUtils.hasText(workspaceId) || !StringUtils.hasText(deviceSn)
                || !StringUtils.hasText(payloadIndex) || style == null) {
            log.warn("skip thermal palette save: invalid parameter; workspaceId={}, deviceSn={}, payloadIndex={}",
                    workspaceId, deviceSn, payloadIndex);
            return;
        }
        ThermalPaletteEntity exist = findEntity(workspaceId, deviceSn, payloadIndex);
        if (exist == null) {
            mapper.insert(ThermalPaletteEntity.builder()
                    .id(UUID.randomUUID().toString())
                    .workspaceId(workspaceId)
                    .deviceSn(deviceSn)
                    .payloadIndex(payloadIndex)
                    .paletteStyle(style.getStyle())
                    .build());
            return;
        }
        if (style.getStyle() != exist.getPaletteStyle()) {
            mapper.updateById(ThermalPaletteEntity.builder()
                    .id(exist.getId())
                    .paletteStyle(style.getStyle())
                    .build());
        }
    }

    @Override
    public ThermalPaletteStyleEnum getPaletteStyle(String workspaceId, String deviceSn, String payloadIndex) {
        if (!StringUtils.hasText(workspaceId) || !StringUtils.hasText(deviceSn)
                || !StringUtils.hasText(payloadIndex)) {
            return null;
        }
        ThermalPaletteEntity entity = findEntity(workspaceId, deviceSn, payloadIndex);
        return entity == null ? null : ThermalPaletteStyleEnum.find(entity.getPaletteStyle());
    }

    private ThermalPaletteEntity findEntity(String workspaceId, String deviceSn, String payloadIndex) {
        return mapper.selectOne(new LambdaQueryWrapper<ThermalPaletteEntity>()
                .eq(ThermalPaletteEntity::getWorkspaceId, workspaceId)
                .eq(ThermalPaletteEntity::getDeviceSn, deviceSn)
                .eq(ThermalPaletteEntity::getPayloadIndex, payloadIndex));
    }
}
