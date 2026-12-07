package com.dji.sample.manage.service.impl;

import com.dji.sample.manage.service.IDeviceRedisService;
import com.dji.sample.manage.service.IDroneBatteryGuardService;
import com.dji.sdk.common.HttpResultResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
public class DroneBatteryGuardServiceImpl implements IDroneBatteryGuardService {
    private static final int MIN_TAKEOFF_BATTERY = 65;
    @Autowired private IDeviceRedisService deviceRedisService;

    @Override
    public HttpResultResponse checkDockDroneBattery(String dockSn) {
        if (!StringUtils.hasText(dockSn)) return reject(dockSn, "无法确认无人机实时电量，已拒绝起飞。");
        Integer capacity;
        try {
            capacity = deviceRedisService.getDockDroneBatteryCapacity(dockSn).orElse(null);
        } catch (RuntimeException ex) {
            return reject(dockSn, "无法确认无人机实时电量，已拒绝起飞。");
        }
        if (!isBatteryAllowed(capacity)) {
            if (capacity != null && capacity >= 0 && capacity < MIN_TAKEOFF_BATTERY) return reject(dockSn, "请充电至65%以上进行安全起飞");
            return reject(dockSn, "无法确认无人机实时电量，已拒绝起飞。");
        }
        log.info("机巢无人机电量满足起飞要求：dockSn={}, source=dock_drone_battery_cache, capacityPercent={}, cacheTtlSeconds={}", dockSn, capacity, DeviceRedisServiceImpl.DOCK_DRONE_BATTERY_TTL_SECONDS);
        return HttpResultResponse.success();
    }

    static boolean isBatteryAllowed(Integer capacity) {
        return capacity != null && capacity >= MIN_TAKEOFF_BATTERY && capacity <= 100;
    }

    private HttpResultResponse reject(String dockSn, String message) {
        log.warn("起飞电量校验拒绝：dockSn={}, source=dock_drone_battery_cache, cacheTtlSeconds={}, reason={}", dockSn, DeviceRedisServiceImpl.DOCK_DRONE_BATTERY_TTL_SECONDS, message);
        return HttpResultResponse.error(message);
    }
}
