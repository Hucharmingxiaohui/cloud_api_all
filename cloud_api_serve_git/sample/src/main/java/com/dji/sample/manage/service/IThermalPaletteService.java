package com.dji.sample.manage.service;

import com.dji.sdk.cloudapi.device.ThermalPaletteStyleEnum;

/**
 * 红外调色盘设置记录：无人机未开机时也能读取最近设置的铁红/黑白样式。
 */
public interface IThermalPaletteService {

    /**
     * 记录红外相机的调色盘样式。
     */
    void savePaletteStyle(String workspaceId, String deviceSn, String payloadIndex, ThermalPaletteStyleEnum style);

    /**
     * 查询红外相机最近设置的调色盘样式，没有记录返回 null。
     */
    ThermalPaletteStyleEnum getPaletteStyle(String workspaceId, String deviceSn, String payloadIndex);

}
