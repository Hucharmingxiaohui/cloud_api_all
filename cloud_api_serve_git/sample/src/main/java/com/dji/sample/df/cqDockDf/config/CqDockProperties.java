package com.dji.sample.df.cqDockDf.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "cq-dock")
public class CqDockProperties {

    /**
     * 下级无人机平台 HTTP 根地址，例如 http://ip:port
     */
    private String baseUrl = "";

    @lombok.ToString.Exclude
    private String accessKey = "";

    @lombok.ToString.Exclude
    private String accessSecret = "";

    @lombok.ToString.Exclude
    private String sm4Key;

    private String assignTaskPath = "/machineNest/noauth/third/task/assign_task";

    private String pictureListPath = "/machineNest/noauth/third/picture/list";

    private String taskStatusPath = "/machineNest/noauth/third/task/status";

    /**
     * 文件下载接口路径；未配置时按图片列表接口前缀推导。
     */
    private String fileDownloadPath = "";

    private String pictureLocalPath = "/ftpdir/admin_files/eua-picture/";

    /** EUA巡视报告及生成状态的独立存储目录。 */
    private String reportLocalPath = "/home/uav_server/report/eua/";

    /**
     * 本地联调：mock 图片所在目录（EUA picture/list 返回的图片由该目录提供）
     */
    private String mockPicturePath = "/ftpdir/admin_files/test-pictures/";

    /**
     * 本地联调：true 时跳过真实 FTP 上传，直接返回 mock 路径（无中心 FTP 环境时保证 Type=61 链路可验证）
     */
    private Boolean mockSkipFtp = false;

    private boolean mockEnabled = false;

    private MockScenario mockScenario = new MockScenario();

    /**
     * 本地联调 mock 任务状态持久化目录。重启后从该目录恢复，避免只存在 Java 内存。
     */
    private String mockStatePath = "./data/cq-dock-mock";

    @Data
    public static class MockScenario {
        private boolean enabled = false;
        private String sourcePath = "D:/test-pictures";
    }
}
