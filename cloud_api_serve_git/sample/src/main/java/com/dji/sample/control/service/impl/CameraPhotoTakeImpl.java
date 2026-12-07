package com.dji.sample.control.service.impl;

import com.dji.sample.control.model.param.DronePayloadParam;
import com.dji.sdk.cloudapi.device.CameraStateEnum;

/**
 * @author sean
 * @version 1.4
 * @date 2023/4/23
 */
public class CameraPhotoTakeImpl extends PayloadCommandsHandler {

    public CameraPhotoTakeImpl(DronePayloadParam param) {
        super(param);
    }

    @Override
    public boolean canPublish(String deviceSn) {
        super.canPublish(deviceSn);
        // An absent capacity reading is not evidence that the card is full.
        return CameraStateEnum.WORKING != osdCamera.getPhotoState()
                && (osdCamera.getRemainPhotoNum() == null || osdCamera.getRemainPhotoNum() > 0);
    }
}
