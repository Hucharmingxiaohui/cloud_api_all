package com.dji.sdk.cloudapi.control;

import com.dji.sdk.common.BaseModel;
import com.fasterxml.jackson.annotation.JsonProperty;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;

/**
 * DRC stick control channels for DJI Dock 3.
 */
public class StickControlRequest extends BaseModel {

    private static final int MIN_CHANNEL = 364;
    private static final int MAX_CHANNEL = 1684;

    @NotNull
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private Long seq;

    @NotNull
    @Min(MIN_CHANNEL)
    @Max(MAX_CHANNEL)
    private Integer roll;

    @NotNull
    @Min(MIN_CHANNEL)
    @Max(MAX_CHANNEL)
    private Integer pitch;

    @NotNull
    @Min(MIN_CHANNEL)
    @Max(MAX_CHANNEL)
    private Integer throttle;

    @NotNull
    @Min(MIN_CHANNEL)
    @Max(MAX_CHANNEL)
    private Integer yaw;

    @Min(MIN_CHANNEL)
    @Max(MAX_CHANNEL)
    private Integer gimbalPitch;

    public StickControlRequest() {
    }

    public Long getSeq() {
        return seq;
    }

    public StickControlRequest setSeq(Long seq) {
        this.seq = seq;
        return this;
    }

    public Integer getRoll() {
        return roll;
    }

    public StickControlRequest setRoll(Integer roll) {
        this.roll = roll;
        return this;
    }

    public Integer getPitch() {
        return pitch;
    }

    public StickControlRequest setPitch(Integer pitch) {
        this.pitch = pitch;
        return this;
    }

    public Integer getThrottle() {
        return throttle;
    }

    public StickControlRequest setThrottle(Integer throttle) {
        this.throttle = throttle;
        return this;
    }

    public Integer getYaw() {
        return yaw;
    }

    public StickControlRequest setYaw(Integer yaw) {
        this.yaw = yaw;
        return this;
    }

    public Integer getGimbalPitch() {
        return gimbalPitch;
    }

    public StickControlRequest setGimbalPitch(Integer gimbalPitch) {
        this.gimbalPitch = gimbalPitch;
        return this;
    }
}
