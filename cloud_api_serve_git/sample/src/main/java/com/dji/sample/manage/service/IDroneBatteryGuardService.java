package com.dji.sample.manage.service;

import com.dji.sdk.common.HttpResultResponse;

public interface IDroneBatteryGuardService {
    HttpResultResponse checkDockDroneBattery(String dockSn);
}
