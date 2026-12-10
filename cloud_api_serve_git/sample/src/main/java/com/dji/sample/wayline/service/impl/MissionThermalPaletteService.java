package com.dji.sample.wayline.service.impl;

import com.dji.sdk.cloudapi.device.DeviceTypeEnum;
import com.dji.sdk.cloudapi.device.DockDronePayload;
import com.dji.sdk.cloudapi.device.OsdCamera;
import com.dji.sdk.cloudapi.device.OsdDockDrone;
import com.dji.sdk.cloudapi.device.PayloadIndex;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;

public class MissionThermalPaletteService {
    private MissionThermalPaletteService() {
    }

    /**
     * Locate the infrared payload. When the aircraft is powered off the OSD cache is empty,
     * so the payload_index reported by the device topology is used to narrow the candidates.
     * @param expectedPayloadIndex payload_index from the topology (may be null)
     */
    public static PayloadIndex thermalPayload(OsdDockDrone osd, String expectedPayloadIndex) {
        Map<String, PayloadIndex> candidates = new LinkedHashMap<>();
        if (osd.getCameras() != null) {
            for (OsdCamera camera : osd.getCameras()) {
                if (camera == null || camera.getPayloadIndex() == null) continue;
                PayloadIndex index = camera.getPayloadIndex();
                if (EnumSet.of(DeviceTypeEnum.M30T_CAMERA, DeviceTypeEnum.M30_OR_M3T_CAMERA,
                        DeviceTypeEnum.M3TD_CAMERA, DeviceTypeEnum.M4TD_CAMERA, DeviceTypeEnum.H20T,
                        DeviceTypeEnum.H20N, DeviceTypeEnum.XT2, DeviceTypeEnum.XTS).contains(index.getType())) {
                    candidates.put(index.toString(), index);
                }
            }
        }
        if (osd.getPayloads() != null) {
            for (DockDronePayload payload : osd.getPayloads()) {
                if (payload != null && payload.getPayloadIndex() != null && payload.getThermalCurrentPaletteStyle() != null) {
                    candidates.put(payload.getPayloadIndex().toString(), payload.getPayloadIndex());
                }
            }
        }
        if (candidates.size() > 1 && expectedPayloadIndex != null) {
            PayloadIndex expected = candidates.get(expectedPayloadIndex);
            if (expected != null) {
                return expected;
            }
        }
        if (candidates.size() != 1) {
            throw new IllegalStateException("Thermal palette: exactly one online infrared camera is required; found "
                    + candidates.size() + ". Device unsupported, camera unavailable or multiple thermal payloads.");
        }
        return candidates.values().iterator().next();
    }
}
