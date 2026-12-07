package com.dji.sample.control.service.impl;

import com.dji.sample.control.model.param.DronePayloadParam;

import java.util.Objects;

/** Validates continuous gimbal screen-drag commands. */
public class CameraScreenDragImpl extends PayloadCommandsHandler {
    public CameraScreenDragImpl(DronePayloadParam param) {
        super(param);
    }

    @Override
    public boolean valid() {
        return Objects.nonNull(param.getLocked())
                && Objects.nonNull(param.getPitchSpeed())
                && Objects.nonNull(param.getYawSpeed());
    }
}
