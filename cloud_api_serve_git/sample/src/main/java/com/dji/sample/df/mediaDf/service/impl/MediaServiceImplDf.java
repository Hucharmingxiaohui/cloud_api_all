package com.dji.sample.df.mediaDf.service.impl;

import com.dji.sample.df.temperatureMeasurementDF.service.IFileServiceDF;
import com.dji.sample.media.dao.IFileMapper;
import com.dji.sample.component.oss.model.OssConfiguration;
import com.dji.sample.component.websocket.model.BizCodeEnum;
import com.dji.sample.component.websocket.service.IWebSocketMessageService;
import com.dji.sample.manage.model.dto.DeviceDTO;
import com.dji.sample.manage.model.enums.UserTypeEnum;
import com.dji.sample.manage.service.IDeviceRedisService;
import com.dji.sample.manage.service.IDeviceService;
import com.dji.sample.media.model.MediaFileCountDTO;
import com.dji.sample.media.model.MediaFileDTO;
import com.dji.sample.media.service.IMediaRedisService;
import com.dji.sample.df.mediaDf.service.IMediaServiceDf;
import com.dji.sample.storage.service.IStorageService;
import com.dji.sample.wayline.service.IWaylineJobService;
import com.dji.sdk.cloudapi.media.*;
import com.dji.sdk.cloudapi.media.api.AbstractMediaService;
import com.dji.sdk.cloudapi.storage.StsCredentialsResponse;
import com.dji.sdk.mqtt.MqttReply;
import com.dji.sdk.mqtt.events.TopicEventsRequest;
import com.dji.sdk.mqtt.events.TopicEventsResponse;
import com.dji.sdk.mqtt.requests.TopicRequestsRequest;
import com.dji.sdk.mqtt.requests.TopicRequestsResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.MessageHeaders;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * @author sean
 * @version 0.2
 * @date 2021/12/9
 */
@Service
@Slf4j
public class MediaServiceImplDf extends AbstractMediaService implements IMediaServiceDf {

    @Autowired
    private IFileServiceDF fileService;

    @Autowired
    private IFileMapper fileMapper;

    @Autowired
    private IWaylineJobService waylineJobService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private IDeviceService deviceService;

    @Autowired
    private IWebSocketMessageService webSocketMessageService;

    @Autowired
    private IDeviceRedisService deviceRedisService;

    @Autowired
    private IMediaRedisService mediaRedisService;

    @Autowired
    private IStorageService storageService;

    @Override
    public Boolean fastUpload(String workspaceId, String fingerprint) {
        return fileService.checkExist(workspaceId, fingerprint);
    }

    @Override
    public Integer saveMediaFile(String workspaceId, MediaUploadCallbackRequest file) {
        return fileService.saveFile(workspaceId, file);
    }

    @Override
    public List<String> getAllTinyFingerprintsByWorkspaceId(String workspaceId) {
        return fileService.getAllFilesByWorkspaceId(workspaceId)
                .stream()
                .map(MediaFileDTO::getTinnyFingerprint)
                .collect(Collectors.toList());
    }

    @Override
    public List<String> getExistTinyFingerprints(String workspaceId, List<String> tinyFingerprints) {
        List<String> tinyFingerprintList = this.getAllTinyFingerprintsByWorkspaceId(workspaceId);
        return tinyFingerprints
                .stream()
                .filter(tinyFingerprintList::contains)
                .collect(Collectors.toList());

    }

    @Override
    public TopicRequestsResponse<MqttReply<StsCredentialsResponse>> storageConfigGet(TopicRequestsRequest<StorageConfigGet> request, MessageHeaders headers) {
        log.info("[媒体上传-步骤5] 机场申请OSS上传凭证: gateway={}, method={}, bid={}",
                request.getGateway(), request.getMethod(), request.getBid());
        return new TopicRequestsResponse<MqttReply<StsCredentialsResponse>>()
                .setData(MqttReply.success(storageService.getSTSCredentials()));
    }

    @Override
    public TopicEventsResponse<MqttReply> fileUploadCallback(TopicEventsRequest<FileUploadCallback> request,
                                                             MessageHeaders headers) {
        FileUploadCallback callback = request.getData();
        String fileName = callback == null || callback.getFile() == null ? null : callback.getFile().getName();
        String objectKey = callback == null || callback.getFile() == null ? null : callback.getFile().getObjectKey();
        String flightId = callback == null || callback.getFile() == null || callback.getFile().getExt() == null
                ? null : callback.getFile().getExt().getFlightId();
        if (callback == null || callback.getFile() == null || callback.getFile().getExt() == null) {
            log.error("[媒体上传-步骤7] 文件上传回调内容不完整，无法处理: gateway={}, bid={}, tid={}, name={}, objectKey={}",
                    request.getGateway(), request.getBid(), request.getTid(), fileName, objectKey);
            return new TopicEventsResponse<MqttReply>().setData(MqttReply.success());
        }

        if (MqttReply.CODE_SUCCESS != callback.getResult()) {
            log.error("[媒体上传-步骤7] 机场侧文件上传失败: gateway={}, flightId={}, bid={}, tid={}, result={}, name={}, objectKey={}",
                    request.getGateway(), flightId, request.getBid(), request.getTid(),
                    callback.getResult(), fileName, objectKey);
            return null;
        }

        String jobId = callback.getFile().getExt().getFlightId();

        Optional<DeviceDTO> deviceOpt = onlineDevice(request.getGateway());
        MediaFileCountDTO mediaFileCount = mediaRedisService.getMediaCount(request.getGateway(), jobId);
        // duplicate data
        if (Objects.nonNull(mediaFileCount) && request.getBid().equals(mediaFileCount.getBid())
                && request.getTid().equals(mediaFileCount.getTid())) {
            log.debug("[媒体上传-步骤7] 重复回调已忽略(同bid/tid): gateway={}, jobId={}, bid={}, tid={}",
                    request.getGateway(), jobId, request.getBid(), request.getTid());
            return new TopicEventsResponse<MqttReply>().setData(MqttReply.success());
        }
        if (deviceOpt.isEmpty()) {
            log.error("[媒体上传-步骤7] 媒体回传时找不到机场设备，已跳过本次文件: gateway={}, jobId={}, bid={}, tid={}, name={}, objectKey={}",
                    request.getGateway(), jobId, request.getBid(), request.getTid(), fileName, objectKey);
            return new TopicEventsResponse<MqttReply>().setData(MqttReply.success());
        }

        DeviceDTO device = deviceOpt.get();
        boolean isSave = parseMediaFile(callback, device);
        if (!isSave) {
            log.error("[媒体上传-步骤8] 文件记录落库失败: gateway={}, workspaceId={}, jobId={}, bid={}, tid={}, name={}, objectKey={}",
                    request.getGateway(), device.getWorkspaceId(), jobId, request.getBid(), request.getTid(),
                    fileName, objectKey);
            return null;
        }

        notifyUploadedCount(mediaFileCount, request, jobId, device);
        return new TopicEventsResponse<MqttReply>().setData(MqttReply.success());
    }

    @Override
    public TopicEventsResponse<MqttReply> mediaDownloadTrack(TopicEventsRequest<MediaDownloadTrack> request,
                                                             MessageHeaders headers) {
        MediaDownloadTrack track = request.getData();
        int count = track == null || track.getList() == null ? 0 : track.getList().size();
        String jobId = null;
        String firstFileName = null;
        if (count > 0 && track.getList().get(0) != null && track.getList().get(0).getProperties() != null) {
            jobId = track.getList().get(0).getProperties().getFlightId();
            firstFileName = track.getList().get(0).getProperties().getName();
        }
        log.info("[媒体上传-步骤2] 收到媒体下载轨迹: gateway={}, bid={}, flightId={}, count={}, firstFile={}",
                request.getGateway(), request.getBid(), jobId, count, firstFileName);
        return new TopicEventsResponse<MqttReply>().setData(MqttReply.success());
    }

    /**
     * 在线记录只存 Redis 且 60 秒无心跳即过期，回传期间心跳中断会导致整批照片被丢弃。
     * 先查 Redis，未命中再用数据库设备记录兜底，保证仍能确定工作空间与子设备 SN。
     */
    private Optional<DeviceDTO> onlineDevice(String gateway) {
        if (!StringUtils.hasText(gateway)) {
            return Optional.empty();
        }
        Optional<DeviceDTO> online = deviceRedisService.getDeviceOnline(gateway);
        if (online.isPresent()) {
            return online;
        }
        Optional<DeviceDTO> stored = deviceService.getDeviceBySn(gateway);
        if (stored.isPresent()) {
            log.warn("机场在线记录已过期，改用数据库设备记录处理媒体回传: gateway={}", gateway);
        } else {
            log.error("机场在线记录与数据库设备记录均不存在: gateway={}", gateway);
        }
        return stored;
    }

    @Override
    public TopicEventsResponse<MqttReply> highestPriorityUploadFlightTaskMedia(
            TopicEventsRequest<HighestPriorityUploadFlightTaskMedia> request, MessageHeaders headers) {
        String jobId = request.getData().getFlightId();
        log.info("[媒体上传-步骤4] 收到优先上传事件: gateway={}, jobId={}, bid={}",
                request.getGateway(), jobId, request.getBid());
        if (!StringUtils.hasText(jobId)) {
            log.warn("[媒体上传-步骤4] 优先上传事件缺少flightId，已忽略: gateway={}, bid={}",
                    request.getGateway(), request.getBid());
            return null;
        }

        MediaFileCountDTO countDTO = mediaRedisService.getMediaHighestPriority(request.getGateway());
        if (Objects.nonNull(countDTO)) {
            if (jobId.equals(countDTO.getJobId())) {
                mediaRedisService.setMediaHighestPriority(request.getGateway(), countDTO);
                log.info("[媒体上传-步骤4] 优先上传任务已是当前优先任务: gateway={}, jobId={}",
                        request.getGateway(), jobId);
                return new TopicEventsResponse<MqttReply>().setData(MqttReply.success());
            }
            countDTO.setPreJobId(countDTO.getJobId());
            log.info("[媒体上传-步骤4] 切换优先上传任务: gateway={}, previousJobId={}, jobId={}",
                    request.getGateway(), countDTO.getPreJobId(), jobId);
        } else {
            countDTO = new MediaFileCountDTO();
        }
        countDTO.setJobId(jobId);
        mediaRedisService.setMediaHighestPriority(request.getGateway(), countDTO);

        Optional<DeviceDTO> deviceOpt = deviceRedisService.getDeviceOnline(request.getGateway());
        if (deviceOpt.isEmpty()) {
            log.warn("[媒体上传-步骤4] 优先上传任务设备不在线，无法通知前端: gateway={}, jobId={}",
                    request.getGateway(), jobId);
            return null;
        }

        webSocketMessageService.sendBatch(deviceOpt.get().getWorkspaceId(), UserTypeEnum.WEB.getVal(),
                BizCodeEnum.HIGHEST_PRIORITY_UPLOAD_FLIGHT_TASK_MEDIA.getCode(), countDTO);

        return new TopicEventsResponse<MqttReply>().setData(MqttReply.success());
    }

    private Boolean parseMediaFile(FileUploadCallback callback, DeviceDTO device) {
        MediaUploadCallbackRequest file = convert2callbackRequest(callback.getFile());
        // Set the drone sn that shoots the media
        file.getExt().setSn(device.getChildDeviceSn());

        // set path
        String objectKey = file.getObjectKey();
        file.setPath(objectKey.substring(Optional.of(objectKey.indexOf(OssConfiguration.objectDirPrefix))
                .filter(index -> index > 0).map(index -> index++).orElse(0),
                objectKey.lastIndexOf("/")));

        return fileService.saveFile(device.getWorkspaceId(), file) > 0;
    }

    private void notifyUploadedCount(MediaFileCountDTO mediaFileCount, TopicEventsRequest<FileUploadCallback> request, String jobId, DeviceDTO dock) {
        // Do not notify when files that do not belong to the route are uploaded.
        if (Objects.isNull(mediaFileCount)) {
            log.info("[媒体上传-步骤8] 无媒体计数缓存，跳过前端通知: gateway={}, jobId={}",
                    request.getGateway(), jobId);
            return;
        }
        mediaFileCount.setBid(request.getBid());
        mediaFileCount.setTid(request.getTid());
        mediaFileCount.setUploadedCount(fileMapper.countUploadedFiles(dock.getWorkspaceId(), jobId));
        log.info("[媒体上传] gateway={}, jobId={}, file={}, uploaded={}/{}",
                request.getGateway(), jobId,
                request.getData() == null || request.getData().getFile() == null ? null : request.getData().getFile().getName(),
                mediaFileCount.getUploadedCount(), mediaFileCount.getMediaCount());

        // After all the files of the job are uploaded, delete the media file key.
        if (mediaFileCount.getUploadedCount() >= mediaFileCount.getMediaCount()) {
            log.info("[媒体上传-步骤8] 媒体已全部上传，清理计数与优先标记: gateway={}, jobId={}, uploaded={}, total={}",
                    request.getGateway(), jobId,
                    mediaFileCount.getUploadedCount(), mediaFileCount.getMediaCount());
            mediaRedisService.delMediaCount(request.getGateway(), jobId);

            // After uploading, delete the key with the highest priority.
            MediaFileCountDTO fileCount = mediaRedisService.getMediaHighestPriority(request.getGateway());
            if (Objects.nonNull(fileCount) && jobId.equals(fileCount.getJobId())) {
                mediaRedisService.delMediaHighestPriority(request.getGateway());
            }
        } else {
            mediaRedisService.setMediaCount(request.getGateway(), jobId, mediaFileCount);
        }

        webSocketMessageService.sendBatch(dock.getWorkspaceId(), UserTypeEnum.WEB.getVal(),
                BizCodeEnum.FILE_UPLOAD_CALLBACK.getCode(), mediaFileCount);
    }

    private MediaUploadCallbackRequest convert2callbackRequest(FileUploadCallbackFile file) {
        if (Objects.isNull(file)) {
            return null;
        }
        return new MediaUploadCallbackRequest()
                .setExt(Optional.ofNullable(file.getExt())
                        .map(ext -> new MediaFileExtension()
                                .setDroneModelKey(ext.getDroneModelKey())
                                .setFileGroupId(ext.getFlightId())
                                .setOriginal(ext.getOriginal())
                                .setPayloadModelKey(ext.getPayloadModelKey()))
                        .orElse(new MediaFileExtension()))
                .setMetadata(Optional.ofNullable(file.getMetadata())
                        .map(data -> new MediaFileMetadata()
                                .setAbsoluteAltitude(data.getAbsoluteAltitude())
                                .setGimbalYawDegree(data.getGimbalYawDegree())
                                .setRelativeAltitude(data.getRelativeAltitude())
                                .setShootPosition(data.getShootPosition())
                                .setCreatedTime(data.getCreatedTime()))
                        .get())
                .setName(file.getName())
                .setObjectKey(file.getObjectKey())
                .setPath(file.getPath());
    }
}
