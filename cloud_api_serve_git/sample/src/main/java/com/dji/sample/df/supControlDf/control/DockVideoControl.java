package com.dji.sample.df.supControlDf.control;

import com.dji.sample.df.supControlDf.entity.CameraSwitchResult;
import com.dji.sample.df.supControlDf.service.dock2VideoService;
import com.dji.sdk.common.HttpResultResponse;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("pub/api/v1/dock2Video")
public class DockVideoControl {
    @Autowired
    private dock2VideoService dock2VideoService;

    /**
     * 机场监控视频流切换。
     * inside 非空表示切换到机场舱内镜头，outside 非空表示切换到机场舱外镜头。
     */
    @PostMapping("/liveCameraChange")
    public HttpResultResponse<CameraSwitchResult> liveCameraChange(@RequestParam String sn,
                                                                 @RequestParam(required = false) String inside,
                                                                 @RequestParam(required = false) String outside) {
        return HttpResultResponse.success(dock2VideoService.switch_dock_camera(sn, inside, outside));
    }
}
