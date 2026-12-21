package com.dji.sample.manage.controller;

import com.dji.sample.manage.model.dto.DeviceDTO;
import com.dji.sample.manage.model.dto.DeviceFirmwareUpgradeDTO;
import com.dji.sample.manage.service.IDevicePayloadService;
import com.dji.sample.manage.service.IDeviceRedisService;
import com.dji.sample.manage.service.IDeviceService;
import com.dji.sdk.cloudapi.device.DeviceDomainEnum;
import com.dji.sdk.cloudapi.device.DeviceSubTypeEnum;
import com.dji.sdk.cloudapi.device.DeviceTypeEnum;
import com.dji.sdk.cloudapi.device.ThermalPaletteStyleEnum;
import com.dji.sdk.common.HttpResultResponse;
import com.dji.sdk.common.PaginationData;
import com.dji.sdk.common.SDKManager;
import com.dji.sdk.config.version.GatewayManager;
import com.dji.sdk.exception.CloudSDKErrorEnum;
import com.dji.sdk.mqtt.property.PropertySetReplyResultEnum;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * @author sean.zhou
 * @version 0.1
 * @date 2021/11/15
 */
@RestController
@Slf4j
@RequestMapping("${url.manage.prefix}${url.manage.version}/devices")
public class DeviceController {

    @Autowired
    private IDeviceService deviceService;

    @Autowired
    private IDevicePayloadService payloadService;

    @Autowired
    private IDeviceRedisService deviceRedisService;

    /**
     * Get the topology list of all online devices in one workspace.
     * @param workspaceId
     * @return
     */
    @GetMapping("/{workspace_id}/devices")
    public HttpResultResponse<List<DeviceDTO>> getDevices(@PathVariable("workspace_id") String workspaceId) {
        List<DeviceDTO> devicesList = deviceService.getDevicesTopoForWeb(workspaceId);

        return HttpResultResponse.success(devicesList);
    }

    /**
     * After binding the device to the workspace, the device data can only be seen on the web.
     * @param device
     * @param deviceSn
     * @return
     */
    @PostMapping("/{device_sn}/binding")
    public HttpResultResponse bindDevice(@RequestBody DeviceDTO device, @PathVariable("device_sn") String deviceSn) {
        device.setDeviceSn(deviceSn);
        boolean isUpd = deviceService.bindDevice(device);
        return isUpd ? HttpResultResponse.success() : HttpResultResponse.error();
    }

    /**
     * Obtain device information according to device sn.
     * @param workspaceId
     * @param deviceSn
     * @return
     */
    @GetMapping("/{workspace_id}/devices/{device_sn}")
    public HttpResultResponse getDevice(@PathVariable("workspace_id") String workspaceId,
                                        @PathVariable("device_sn") String deviceSn) {
        Optional<DeviceDTO> deviceOpt = deviceService.getDeviceBySn(deviceSn);
        return deviceOpt.isEmpty() ? HttpResultResponse.error("device not found.") : HttpResultResponse.success(deviceOpt.get());
    }

    /**
     * Full payload_index of the infrared camera, derived from the database records and the aircraft
     * model, so the palette switch works while the aircraft is powered off.
     */
    @GetMapping("/{workspace_id}/devices/{device_sn}/payloads")
    public HttpResultResponse getThermalPayloadIndex(@PathVariable("workspace_id") String workspaceId,
                                                @PathVariable("device_sn") String deviceSn) {
        Optional<DeviceDTO> deviceOpt = deviceService.getDeviceBySn(deviceSn);
        if (deviceOpt.isEmpty()) {
            return HttpResultResponse.error("device not found.");
        }
        DeviceDTO device = deviceOpt.get();
        // 页面传入的可能是机场 sn，红外相机挂在子设备无人机上，先定位无人机
        if (DeviceDomainEnum.DOCK == device.getDomain() && StringUtils.hasText(device.getChildDeviceSn())) {
            Optional<DeviceDTO> droneOpt = deviceService.getDeviceBySn(device.getChildDeviceSn());
            if (droneOpt.isPresent()) {
                deviceSn = droneOpt.get().getDeviceSn();
                device = droneOpt.get();
            }
        }
        String position = payloadService.findThermalPayloadPosition(deviceSn, device.getType(), device.getSubType());
        if (position == null) {
            return HttpResultResponse.success((Object) null);
        }
        // 返回红外相机的 payload_index（相机类型而非机身类型），例如 M4TD 的红外相机为 99-0-0
        DeviceTypeEnum thermalCameraType = thermalCameraType(device.getType(), device.getSubType());
        return HttpResultResponse.success(thermalCameraType.getType() + "-0-" + position);
    }

    /**
     * 机型对应的红外相机类型。机场随机型通常只带一台红外相机，位置由 payload 决定。
     */
    private DeviceTypeEnum thermalCameraType(DeviceTypeEnum droneType, DeviceSubTypeEnum subType) {
        int type = droneType.getType();
        if (type == DeviceTypeEnum.M4D.getType()) {
            return subType != null && subType.getSubType() == 1 ? DeviceTypeEnum.M4TD_CAMERA : DeviceTypeEnum.M4D_CAMERA;
        }
        if (type == DeviceTypeEnum.M3D.getType()) {
            return subType != null && subType.getSubType() == 1 ? DeviceTypeEnum.M3TD_CAMERA : DeviceTypeEnum.M3D_CAMERA;
        }
        // 老旧机型（M30T/H20T 等）返回自身相机类型
        return droneType;
    }

    /**
     * Get the binding devices list in one workspace.
     * @param workspaceId
     * @param page
     * @param pageSize
     * @return
     */
    @GetMapping("/{workspace_id}/devices/bound")
    public HttpResultResponse<PaginationData<DeviceDTO>> getBoundDevicesWithDomain(
            @PathVariable("workspace_id") String workspaceId, Integer domain,
            @RequestParam(defaultValue = "1") Long page,
            @RequestParam(value = "page_size", defaultValue = "50") Long pageSize) {
        PaginationData<DeviceDTO> devices = deviceService.getBoundDevicesWithDomain(workspaceId, page, pageSize, domain);

        return HttpResultResponse.success(devices);
    }

    /**
     * todo(待测)临时修复接口：服务重启后机巢未重新上报update_topo时，手动补注册SDK设备并刷新在线缓存。
     */
    @PostMapping("/{workspace_id}/devices/{dock_sn}/repair-online")
    public HttpResultResponse repairDeviceOnline(@PathVariable("workspace_id") String workspaceId,
                                                 @PathVariable("dock_sn") String dockSn,
                                                 @RequestParam(value = "drone_sn", required = false) String droneSnParam) {
        Optional<DeviceDTO> dockOpt = deviceService.getDeviceBySn(dockSn);
        if (dockOpt.isEmpty()) {
            return HttpResultResponse.error("dock not found.");
        }

        DeviceDTO dock = dockOpt.get();
        String droneSn = StringUtils.hasText(droneSnParam) ? droneSnParam : dock.getChildDeviceSn();
        Optional<DeviceDTO> droneOpt = StringUtils.hasText(droneSn) ? deviceService.getDeviceBySn(droneSn) : Optional.empty();
        DeviceDTO drone = droneOpt.orElse(null);

        if (!StringUtils.hasText(dock.getWorkspaceId())) {
            dock.setWorkspaceId(workspaceId);
        }
        if (drone != null && !StringUtils.hasText(drone.getWorkspaceId())) {
            drone.setWorkspaceId(dock.getWorkspaceId());
        }

        GatewayManager gatewayManager = SDKManager.registerDevice(
                dock.getDeviceSn(),
                drone == null ? null : drone.getDeviceSn(),
                dock.getDomain(),
                dock.getType(),
                dock.getSubType(),
                dock.getThingVersion(),
                drone == null ? null : drone.getThingVersion()
        );

        deviceService.gatewayOnlineSubscribeTopic(gatewayManager);
        if (drone != null) {
            deviceService.subDeviceOnlineSubscribeTopic(gatewayManager);
        }

        dock.setStatus(true);
        dock.setLoginTime(LocalDateTime.now());
        dock.setChildDeviceSn(drone == null ? null : drone.getDeviceSn());
        deviceRedisService.setDeviceOnline(dock);

        if (drone != null) {
            drone.setStatus(true);
            drone.setLoginTime(LocalDateTime.now());
            drone.setParentSn(dock.getDeviceSn());
            deviceRedisService.setDeviceOnline(drone);
        }

        deviceService.pushDeviceOnlineTopo(dock.getWorkspaceId(), dock.getDeviceSn(), drone == null ? null : drone.getDeviceSn());
        log.warn("手动修复设备在线状态完成: dockSn={}, droneSn={}, workspaceId={}", dock.getDeviceSn(), droneSn, dock.getWorkspaceId());
        return HttpResultResponse.success();
    }

    /**
     * Removing the binding state of the device.
     * @param deviceSn
     * @return
     */
    @DeleteMapping("/{device_sn}/unbinding")
    public HttpResultResponse unbindingDevice(@PathVariable("device_sn") String deviceSn) {
        deviceService.unbindDevice(deviceSn);
        return HttpResultResponse.success();
    }

    /**
     * Update device information.
     * @param device
     * @param workspaceId
     * @param deviceSn
     * @return
     */
    @PutMapping("/{workspace_id}/devices/{device_sn}")
    public HttpResultResponse updateDevice(@RequestBody DeviceDTO device,
                                           @PathVariable("workspace_id") String workspaceId,
                                           @PathVariable("device_sn") String deviceSn) {
        device.setDeviceSn(deviceSn);
        boolean isUpd = deviceService.updateDevice(device);
        return isUpd ? HttpResultResponse.success() : HttpResultResponse.error();
    }

    /**
     * Delivers offline firmware upgrade tasks.
     * @param workspaceId
     * @param upgradeDTOS
     * @return
     */
    @PostMapping("/{workspace_id}/devices/ota")
    public HttpResultResponse createOtaJob(@PathVariable("workspace_id") String workspaceId,
                                           @RequestBody List<DeviceFirmwareUpgradeDTO> upgradeDTOS) {
        return deviceService.createDeviceOtaJob(workspaceId, upgradeDTOS);
    }

    /**
     * Set the property parameters of the drone.
     * @param workspaceId
     * @param dockSn
     * @param param
     * @return
     */
    @PutMapping("/{workspace_id}/devices/{device_sn}/property")
    public HttpResultResponse devicePropertySet(@PathVariable("workspace_id") String workspaceId,
                                                @PathVariable("device_sn") String dockSn,
                                                @RequestBody JsonNode param) {
        if (param.size() != 1) {
            return HttpResultResponse.error(CloudSDKErrorEnum.INVALID_PARAMETER);
        }

        int result = deviceService.devicePropertySet(workspaceId, dockSn, param);
        return PropertySetReplyResultEnum.SUCCESS.getResult() == result ?
                HttpResultResponse.success() : HttpResultResponse.error(result, String.valueOf(result));
    }

    /**
     * 读取红外相机最近一次设置的调色盘样式，无人机未开机时用于展示当前铁红开关状态。
     * 没有设置记录时返回 null，由前端按默认值处理。
     */
    @GetMapping("/{workspace_id}/devices/{device_sn}/thermal-palette")
    public HttpResultResponse<Object> getThermalPaletteStyle(@PathVariable("workspace_id") String workspaceId,
                                                             @PathVariable("device_sn") String deviceSn,
                                                             @RequestParam("payload_index") String payloadIndex) {
        ThermalPaletteStyleEnum style = deviceService.getThermalPaletteStyle(workspaceId, deviceSn, payloadIndex);
        return HttpResultResponse.success((Object) (style == null ? null : style.getStyle()));
    }

}
