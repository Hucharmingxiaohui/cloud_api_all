package com.dji.sdk.cloudapi.control;

import com.dji.sdk.cloudapi.device.PayloadIndex;
import com.dji.sdk.common.BaseModel;

import javax.validation.constraints.NotNull;

/** Request for continuous gimbal screen-drag control. */
public class CameraScreenDragRequest extends BaseModel {

    @NotNull
    private PayloadIndex payloadIndex;

    @NotNull
    private Boolean locked;

    @NotNull
    private Double pitchSpeed;

    @NotNull
    private Double yawSpeed;

    public PayloadIndex getPayloadIndex() {
        return payloadIndex;
    }

    public CameraScreenDragRequest setPayloadIndex(PayloadIndex payloadIndex) {
        this.payloadIndex = payloadIndex;
        return this;
    }

    public Boolean getLocked() {
        return locked;
    }

    public CameraScreenDragRequest setLocked(Boolean locked) {
        this.locked = locked;
        return this;
    }

    public Double getPitchSpeed() {
        return pitchSpeed;
    }

    public CameraScreenDragRequest setPitchSpeed(Double pitchSpeed) {
        this.pitchSpeed = pitchSpeed;
        return this;
    }

    public Double getYawSpeed() {
        return yawSpeed;
    }

    public CameraScreenDragRequest setYawSpeed(Double yawSpeed) {
        this.yawSpeed = yawSpeed;
        return this;
    }
}
