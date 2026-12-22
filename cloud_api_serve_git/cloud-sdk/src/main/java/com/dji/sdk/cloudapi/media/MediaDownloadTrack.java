package com.dji.sdk.cloudapi.media;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * 机场上报的媒体下载轨迹事件（method = media_download_track）。
 * 设备固件会在任务结束后上报一批待下载媒体文件，驱动后续文件上传。
 */
public class MediaDownloadTrack {

    @JsonProperty("list")
    private List<MediaDownloadTrackItem> list;

    public MediaDownloadTrack() {
    }

    public List<MediaDownloadTrackItem> getList() {
        return list;
    }

    public MediaDownloadTrack setList(List<MediaDownloadTrackItem> list) {
        this.list = list;
        return this;
    }

    public static class MediaDownloadTrackItem {

        @JsonProperty("properties")
        private MediaDownloadTrackProperties properties;

        @JsonProperty("sn")
        private String sn;

        @JsonProperty("timestamp")
        private Long timestamp;

        @JsonProperty("type")
        private String type;

        public MediaDownloadTrackItem() {
        }

        public MediaDownloadTrackProperties getProperties() {
            return properties;
        }

        public MediaDownloadTrackItem setProperties(MediaDownloadTrackProperties properties) {
            this.properties = properties;
            return this;
        }

        public String getSn() {
            return sn;
        }

        public MediaDownloadTrackItem setSn(String sn) {
            this.sn = sn;
            return this;
        }

        public Long getTimestamp() {
            return timestamp;
        }

        public MediaDownloadTrackItem setTimestamp(Long timestamp) {
            this.timestamp = timestamp;
            return this;
        }

        public String getType() {
            return type;
        }

        public MediaDownloadTrackItem setType(String type) {
            this.type = type;
            return this;
        }
    }

    public static class MediaDownloadTrackProperties {

        @JsonProperty("flight_id")
        private String flightId;

        @JsonProperty("name")
        private String name;

        @JsonProperty("size")
        private Long size;

        @JsonProperty("media_start_time")
        private Long mediaStartTime;

        @JsonProperty("media_end_time")
        private Long mediaEndTime;

        public MediaDownloadTrackProperties() {
        }

        public String getFlightId() {
            return flightId;
        }

        public MediaDownloadTrackProperties setFlightId(String flightId) {
            this.flightId = flightId;
            return this;
        }

        public String getName() {
            return name;
        }

        public MediaDownloadTrackProperties setName(String name) {
            this.name = name;
            return this;
        }

        public Long getSize() {
            return size;
        }

        public MediaDownloadTrackProperties setSize(Long size) {
            this.size = size;
            return this;
        }

        public Long getMediaStartTime() {
            return mediaStartTime;
        }

        public MediaDownloadTrackProperties setMediaStartTime(Long mediaStartTime) {
            this.mediaStartTime = mediaStartTime;
            return this;
        }

        public Long getMediaEndTime() {
            return mediaEndTime;
        }

        public MediaDownloadTrackProperties setMediaEndTime(Long mediaEndTime) {
            this.mediaEndTime = mediaEndTime;
            return this;
        }
    }
}
