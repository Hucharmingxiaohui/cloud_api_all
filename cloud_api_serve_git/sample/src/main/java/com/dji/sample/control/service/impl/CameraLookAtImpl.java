package com.dji.sample.control.service.impl;

import com.dji.sample.control.model.param.DronePayloadParam;

import java.util.Objects;

public class CameraLookAtImpl extends PayloadCommandsHandler {

    public CameraLookAtImpl(DronePayloadParam param) {
        super(param);
    }

    @Override
    public boolean valid() {
        return Objects.nonNull(param.getLocked())
                && Objects.nonNull(param.getLatitude())
                && Objects.nonNull(param.getLongitude())
                && Objects.nonNull(param.getHeight())
                && param.getLatitude() >= -90 && param.getLatitude() <= 90
                && param.getLongitude() >= -180 && param.getLongitude() <= 180
                && param.getHeight() >= 2 && param.getHeight() <= 10000;
    }
}
