package com.dji.sample.df.supControlDf.service.impl;

import com.dji.sample.manage.model.dto.CapacityCameraDTO;
import com.dji.sample.manage.model.dto.DeviceDTO;
import com.dji.sample.manage.model.dto.LiveTypeDTO;
import com.dji.sample.manage.service.IDeviceRedisService;
import com.dji.sample.manage.service.ILiveStreamService;
import com.dji.sample.component.redis.RedisConst;
import com.dji.sample.component.redis.RedisOpsUtils;
import com.dji.sample.df.supControlDf.entity.CameraSwitchResult;
import com.dji.sample.df.supControlDf.entity.LiveChange;
import com.dji.sample.df.supControlDf.service.dock2VideoService;
import com.dji.sdk.cloudapi.device.*;
import com.dji.sdk.cloudapi.livestream.*;
import com.dji.sdk.common.HttpResultResponse;
import com.dji.sdk.mqtt.services.ServicesPublish;
import com.dji.sdk.mqtt.services.ServicesReplyData;
import com.dji.sdk.mqtt.services.TopicServicesResponse;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

@Service
@Slf4j
public class dock2VideoServiceImpl implements dock2VideoService {
    @Autowired
    private ILiveStreamService liveStreamService;

    @Autowired
    private IDeviceRedisService deviceRedisService;

    @Resource
    private ServicesPublish servicesPublish;

    private static final long DEFAULT_TIMEOUT = 20_000;

    private static final String NORMAL_VIDEO_INDEX = "normal-0";

    private static final String LIVE_CAMERA_CHANGE_METHOD = "live_camera_change";

    private static final long SERVICES_REPLY_TIMEOUT = 5_000;

    private static final String DOCK_FPV_CAMERA_INDEX = "165-0-7";

    /**
     * 开启直播
     * String sn,设备sn,机场2或者无人机视频
     * String video_type视频类型 1机场 2无人机
     */
    @Override
    public String live_start_push(String sn,String video_type,String device_type) {
        if(video_type.equals("rtmp"))
        {
            LiveTypeDTO liveTypeDTO=new LiveTypeDTO();
            //ulr类型
            liveTypeDTO.setUrlType(UrlTypeEnum.RTMP);
            //镜头类型
            liveTypeDTO.setVideoType(LensChangeVideoTypeEnum.WIDE);
            //清晰度
            liveTypeDTO.setVideoQuality(VideoQualityEnum.AUTO);
            VideoId videoId=new VideoId();
            //视频id
            if(device_type.equals("1"))
            {

                //设备sn
                videoId.setDroneSn(sn);
                //镜头
                PayloadIndex payloadIndex = null;
                //主类型
                payloadIndex.setType(DeviceTypeEnum.DOCK_CAMERA);
                //子类型
                payloadIndex.setSubType(DeviceSubTypeEnum.ZERO);
                //位置
                payloadIndex.setPosition(PayloadPositionEnum.FPV);
                videoId.setPayloadIndex(payloadIndex);
            }else
            {
                //设备sn
                videoId.setDroneSn(sn);
                //镜头
                PayloadIndex payloadIndex = null;
                //主类型
                payloadIndex.setType(DeviceTypeEnum.M3TD_CAMERA);
                //子类型
                payloadIndex.setSubType(DeviceSubTypeEnum.ZERO);
                //位置
                payloadIndex.setPosition(PayloadPositionEnum.FRONT_LEFT);
                videoId.setPayloadIndex(payloadIndex);

            }

            liveTypeDTO.setVideoId(videoId);
            HttpResultResponse response= liveStreamService.liveStart(liveTypeDTO);
            if(response.getCode()==0){
                return "ture";
            }else{
                return "false";
            }

        }


        return "false";
    }

    /**
     * 停止直播
     * String sn,设备sn,机场2或者无人机视频
     * String video_type视频类型 1机场 2无人机
     */
    @Override
    public String live_stop_push(String sn, String device_type) {
        currentVideoId = null;
        VideoId videoId=new VideoId();
        //视频id
        if(device_type.equals("1"))
        {

            //设备sn
            videoId.setDroneSn(sn);
            //镜头
            PayloadIndex payloadIndex = null;
            //主类型
            payloadIndex.setType(DeviceTypeEnum.DOCK_CAMERA);
            //子类型
            payloadIndex.setSubType(DeviceSubTypeEnum.ZERO);
            //位置
            payloadIndex.setPosition(PayloadPositionEnum.FPV);
            videoId.setPayloadIndex(payloadIndex);
        }else
        {
            //设备sn
            videoId.setDroneSn(sn);
            //镜头
            PayloadIndex payloadIndex = null;
            //主类型
            payloadIndex.setType(DeviceTypeEnum.M3TD_CAMERA);
            //子类型
            payloadIndex.setSubType(DeviceSubTypeEnum.ZERO);
            //位置
            payloadIndex.setPosition(PayloadPositionEnum.FRONT_LEFT);
            videoId.setPayloadIndex(payloadIndex);

        }
        HttpResultResponse response= liveStreamService.liveStop(videoId);

        if(response.getCode()==0){
            return "ture";
        }else{
            return "false";
        }

    }
    /**
     * 镜头切换
     * String sn,设备sn,机场2或者无人机视频
     * String video_type视频类型 1机场 2无人机
     */

    @Override
    public String  live_lens_change(String sn,String video_type, String device_type) {

        if(video_type.equals("rtmp"))
        {
            LiveTypeDTO liveTypeDTO=new LiveTypeDTO();
            //ulr类型
            liveTypeDTO.setUrlType(UrlTypeEnum.RTMP);
            //镜头类型
            liveTypeDTO.setVideoType(LensChangeVideoTypeEnum.WIDE);
            //清晰度
            liveTypeDTO.setVideoQuality(VideoQualityEnum.AUTO);
            VideoId videoId=new VideoId();
            //视频id
            if(device_type.equals("1"))
            {

                //设备sn
                videoId.setDroneSn(sn);
                //镜头
                PayloadIndex payloadIndex = null;
                //主类型
                payloadIndex.setType(DeviceTypeEnum.DOCK_CAMERA);
                //子类型
                payloadIndex.setSubType(DeviceSubTypeEnum.ZERO);
                //位置
                payloadIndex.setPosition(PayloadPositionEnum.FPV);
                videoId.setPayloadIndex(payloadIndex);
            }else
            {
                //设备sn
                videoId.setDroneSn(sn);
                //镜头
                PayloadIndex payloadIndex = null;
                //主类型
                payloadIndex.setType(DeviceTypeEnum.M3TD_CAMERA);
                //子类型
                payloadIndex.setSubType(DeviceSubTypeEnum.ZERO);
                //位置
                payloadIndex.setPosition(PayloadPositionEnum.FRONT_LEFT);
                videoId.setPayloadIndex(payloadIndex);

            }

            liveTypeDTO.setVideoId(videoId);
            HttpResultResponse response= liveStreamService.liveLensChange(liveTypeDTO);
            if(response.getCode()==0){
                return "ture";
            }else{
                return "false";
            }

        }


        return "false";
    }
    /**
     * 机场监控视频流切换：机场舱内 / 机场舱外。
     * 机场 FPV 只有一路视频（165-0-7），舱内、舱外由机场按镜头位置切换同一路画面，
     * 因此只下发 live_camera_change 指令，不启停推流。
     */
    @Override
    public CameraSwitchResult switch_dock_camera(String dockSn, String inside, String outside) {
        boolean wantInside = StringUtils.hasText(inside);
        boolean wantOutside = StringUtils.hasText(outside);
        if (wantInside == wantOutside) {
            return switchFailure("请指定切换为机场舱内或舱外视频");
        }
        if (deviceRedisService.getDeviceOnline(dockSn).isEmpty()) {
            return switchFailure("机场不在线，无法切换视频流");
        }
        List<CapacityCameraDTO> dockCameras = livestreamCapacity(dockSn);
        String fpvIndex = dockCameras.isEmpty() ? DOCK_FPV_CAMERA_INDEX : dockCameras.get(0).getIndex();
        String videoId = dockSn + "/" + fpvIndex + "/" + NORMAL_VIDEO_INDEX;

        String rejected = dispatchDockCameraPosition(dockSn, videoId, wantInside ? "0" : "1");
        if (rejected != null) {
            return switchFailure(rejected);
        }
        // 只下发直播相机切换指令，推流与拉流保持原状，画面由机场按镜头位置自行切换
        log.info("live_camera_change applied; dockSn={}, videoId={}, inside={}, coverState={}", dockSn, videoId,
                wantInside, coverStateOf(dockSn));
        return new CameraSwitchResult(true, null, wantInside ? "已切换机场舱内镜头" : "已切换机场舱外镜头");
    }

    /**
     * 机场上报的可直播相机，按上报顺序区分舱外、舱内。
     */
    private List<CapacityCameraDTO> livestreamCapacity(String dockSn) {
        @SuppressWarnings("unchecked")
        List<CapacityCameraDTO> cameras = (List<CapacityCameraDTO>) RedisOpsUtils.hashGet(RedisConst.LIVE_CAPACITY, dockSn);
        return cameras == null ? Collections.emptyList() : cameras;
    }

    private CoverStateEnum coverStateOf(String dockSn) {
        return deviceRedisService.getDeviceOsd(dockSn, OsdDock.class)
                .map(OsdDock::getCoverState)
                .orElse(null);
    }

    /**
     * 下发机场镜头位置指令（舱内 0 / 舱外 1）。
     * @return 机场拒绝或无法确认时的失败原因；已确认切换返回 null
     */
    private String dispatchDockCameraPosition(String dockSn, String videoId, String cameraPosition) {
        LiveChange liveChange = new LiveChange();
        liveChange.setVideo_id(videoId);
        // camera_position 为 enum_int，必须是数字
        liveChange.setCamera_position(Integer.valueOf(cameraPosition));
        try {
            log.info("send live_camera_change; payload={{camera_position={}, video_id={}}}",
                    liveChange.getCamera_position(), liveChange.getVideo_id());
            TopicServicesResponse<ServicesReplyData> response = servicesPublish.publish(
                    dockSn, LIVE_CAMERA_CHANGE_METHOD, liveChange, SERVICES_REPLY_TIMEOUT);
            ServicesReplyData data = response == null ? null : response.getData();
            log.info("live_camera_change; dockSn={}, videoId={}, position={}, reply={}", dockSn, videoId,
                    cameraPosition, data == null ? null : data.getResult());
            if (data == null || data.getResult() == null) {
                return "机场未返回镜头切换结果，无法确认舱内/舱外视频已切换";
            }
            if (!data.getResult().isSuccess()) {
                return "机场拒绝了镜头切换：" + data.getResult().getMessage();
            }
            return null;
        } catch (RuntimeException e) {
            log.info("live_camera_change no reply; dockSn={}, position={}, reason={}", dockSn, cameraPosition,
                    e.getMessage());
            return "机场固件未响应镜头切换指令（live_camera_change），无法切换舱内/舱外视频";
        }
    }

    private LiveTypeDTO buildRtmpLive(String videoId) {
        LiveTypeDTO liveTypeDTO = new LiveTypeDTO();
        liveTypeDTO.setUrlType(UrlTypeEnum.RTMP);
        liveTypeDTO.setVideoType(LensChangeVideoTypeEnum.WIDE);
        liveTypeDTO.setVideoQuality(VideoQualityEnum.AUTO);
        liveTypeDTO.setVideoId(new VideoId(videoId));
        return liveTypeDTO;
    }

    private static CameraSwitchResult switchFailure(String message) {
        return new CameraSwitchResult(false, null, message);
    }

    private String currentVideoId;

    @Override
    public String live_set_quality(String sn,String video_type,String device_type) {
        if(video_type.equals("rtmp"))
        {
            LiveTypeDTO liveTypeDTO=new LiveTypeDTO();
            //ulr类型
            liveTypeDTO.setUrlType(UrlTypeEnum.RTMP);
            //镜头类型
            liveTypeDTO.setVideoType(LensChangeVideoTypeEnum.WIDE);
            //清晰度
            liveTypeDTO.setVideoQuality(VideoQualityEnum.AUTO);
            VideoId videoId=new VideoId();
            //视频id
            if(device_type.equals("1"))
            {

                //设备sn
                videoId.setDroneSn(sn);
                //镜头
                PayloadIndex payloadIndex = null;
                //主类型
                payloadIndex.setType(DeviceTypeEnum.DOCK_CAMERA);
                //子类型
                payloadIndex.setSubType(DeviceSubTypeEnum.ZERO);
                //位置
                payloadIndex.setPosition(PayloadPositionEnum.FPV);
                videoId.setPayloadIndex(payloadIndex);
            }else
            {
                //设备sn
                videoId.setDroneSn(sn);
                //镜头
                PayloadIndex payloadIndex = null;
                //主类型
                payloadIndex.setType(DeviceTypeEnum.M3TD_CAMERA);
                //子类型
                payloadIndex.setSubType(DeviceSubTypeEnum.ZERO);
                //位置
                payloadIndex.setPosition(PayloadPositionEnum.FRONT_LEFT);
                videoId.setPayloadIndex(payloadIndex);
            }
            liveTypeDTO.setVideoId(videoId);
            HttpResultResponse response= liveStreamService.liveLensChange(liveTypeDTO);
            if(response.getCode()==0){
                return "ture";
            }else{
                return "false";
            }
        }
        return "false";
    }
}
