package com.dji.sample.df.centerOrdinary;

import com.alibaba.fastjson.JSON;
import com.dji.sample.df.centerOrdinary.dao.CenterOrdinaryTaskMapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.dji.sample.center.entity.UniPoint;
import com.dji.sample.df.mediaDf.OrdinaryPhotoMatcher;
import com.dji.sample.df.mediaDf.dao.IFileMapperDf;
import com.dji.sample.df.mediaDf.model.MediaFileEntity;
import com.dji.sample.wayline.model.entity.WaylineJobEntity;
import org.springframework.stereotype.Service;
import lombok.extern.slf4j.Slf4j;
import java.util.*;

@Service
@Slf4j
public class CenterOrdinaryMediaService {
    private final CenterOrdinaryTaskMapper tasks;
    private final IFileMapperDf files;
    private final CenterOrdinaryMediaTransport transport;
    private final com.dji.sample.df.uavCommonHandleDf.handler.PictureSaveHandler pictures;
    private final CenterOrdinaryStatusSender statusSender;

    public CenterOrdinaryMediaService(CenterOrdinaryTaskMapper tasks, IFileMapperDf files, CenterOrdinaryMediaTransport transport,
            com.dji.sample.df.uavCommonHandleDf.handler.PictureSaveHandler pictures, CenterOrdinaryStatusSender statusSender) {
        this.tasks=tasks; this.files=files; this.transport=transport; this.pictures=pictures; this.statusSender=statusSender;
    }

    public void complete(CenterOrdinaryTaskEntity task, WaylineJobEntity job) throws Exception {
        if (!Objects.equals(task.getJobId(), job.getJobId()) || !Objects.equals(task.getRouteId(), job.getFileId()))
            throw new IllegalStateException("上级普通任务jobId或航线不一致，拒绝处理媒体");
        if (tasks.finish(task.getId(), "DISPATCHED", "REPORTING", "媒体已稳定，开始上报选中点位")!=1) return;
        String matchSummary = "";
        try {
            List<Map<String,Object>> results = new ArrayList<>();
            List<MediaFileEntity> selected = new ArrayList<>();
            List<UniPoint> points = new ArrayList<>();
            List<UniPoint> routePoints=CenterOrdinarySelection.routePoints(task.getPointSnapshot(),task.getSubCode(),task.getRouteId());
            List<String> requested = JSON.parseArray(task.getPointCodes(), String.class);
            int total = requested == null ? 0 : requested.size();
            List<String> frozenCodes=JSON.parseObject(task.getPointSnapshot()).getJSONArray("selectedCodes").toJavaList(String.class);
            if (requested==null || !new HashSet<>(requested).equals(new HashSet<>(frozenCodes)))
                throw new IllegalStateException("选中编码与冻结快照不一致");
            List<MediaFileEntity> routePhotos=files.selectList(new QueryWrapper<MediaFileEntity>().eq("job_id", job.getJobId())
                    .eq("workspace_id",job.getWorkspaceId())).stream()
                    .filter(f -> Objects.equals(job.getJobId(),f.getJobId()) && Objects.equals(job.getWorkspaceId(),f.getWorkspaceId()))
                    .collect(java.util.stream.Collectors.toList());
            OrdinaryPhotoMatcher.ReportMatchResult match=OrdinaryPhotoMatcher.matchForReport(task.getRouteId(),routePoints,routePhotos);
            matchSummary=issueSummary(match.getIssues());
            for (String issue:match.getIssues()) log.warn("上级普通任务媒体匹配跳过: recordId={}, issue={}",
                    task.getId(), JSON.toJSONString(bounded(issue,4096)));
            Map<MediaFileEntity,UniPoint> mapping=match.getMatchedMap();
            Map<String,String> saved = pictures.saveCenterOrdinaryImages(task, job, routePhotos, mapping);
            log.info("上级普通任务全量本地保存完成，仅上报冻结选中点位：任务={}，本地图={}，选中点位={}",
                    job.getJobId(), saved.size(), requested.size());
            for (Map.Entry<MediaFileEntity,UniPoint> entry : mapping.entrySet()) {
                MediaFileEntity file=entry.getKey(); UniPoint point=entry.getValue();
                if (requested==null || !requested.contains(point.getPointCode())) continue;
                // 本地全量保存与上级结果隔离，未选照片不得进入上级快照或上传。
                Map<String,Object> result = new LinkedHashMap<>();
                result.put("point", point); result.put("media", file); result.put("analysis", "NOT_REQUESTED");
                results.add(result); selected.add(file); points.add(point);
            }
            if (tasks.saveResults(task.getId(), JSON.toJSONString(results))!=1) throw new IllegalStateException("选中点位结果快照保存失败");
            statusSender.reporting(task, 0, total);
            Set<String> reportedCodes = new HashSet<>();
            for (int i=0; i<selected.size(); i++) {
                MediaFileEntity file = selected.get(i); UniPoint point = points.get(i);
                String localPath = saved.get(file.getFileName());
                if (localPath == null) throw new IllegalStateException("选中图片未完成本地保存");
                results.get(i).put("localPath", localPath);
                if (tasks.saveResults(task.getId(), JSON.toJSONString(results))!=1) throw new IllegalStateException("图片结果保存失败");
                String ftpPath = transport.report(task, job, point, file, localPath);
                results.get(i).put("ftpPath", ftpPath); results.get(i).put("reported", true);
                if (tasks.saveResults(task.getId(), JSON.toJSONString(results))!=1) throw new IllegalStateException("上报结果保存未确认");
                reportedCodes.add(point.getPointCode());
                statusSender.reporting(task, reportedCodes.size(), total);
            }
            Set<String> missing = new LinkedHashSet<>(requested);
            missing.removeAll(reportedCodes);
            String counts="选中点位已上送 "+reportedCodes.size()+"/"+requested.size();
            if (reportedCodes.isEmpty()) {
                throw new IllegalStateException("没有已上报的选中点位，拒绝按部分完成收尾");
            }
            if (!missing.isEmpty()) {
                tasks.finish(task.getId(), "REPORTING", "COMPLETED", bounded(counts+"；媒体上传稳定后按已确认点位完成；缺失"
                        +missing.size()+"个点位，未上送编码="+bounded(JSON.toJSONString(missing),350)
                        +"；未生成虚假结果"+matchSummary,1000));
            } else {
                tasks.finish(task.getId(), "REPORTING", "COMPLETED", bounded(counts+"；普通采集完成，未执行AI分析"+matchSummary,1000));
            }
        } catch (Exception e) {
            // FTP/TCP发送可能已经成功，不能自动重复上报或重新飞行。
            tasks.finish(task.getId(), "REPORTING", "REPORT_UNKNOWN", bounded("媒体处理或上报未确认，需人工核验，禁止自动重发"+matchSummary,1000));
            throw e;
        }
    }

    private static String issueSummary(List<String> issues) {
        if (issues.isEmpty()) return "";
        StringJoiner details=new StringJoiner("；");
        for (String issue:issues) {
            details.add(bounded(issue,600));
            if (details.length()>=600) break;
        }
        return "；匹配跳过照片数="+issues.size()+"；"+bounded(details.toString(),600);
    }

    private static String bounded(String value,int limit) {
        if (value.length()<=limit) return value;
        int end=limit-1;
        if (Character.isHighSurrogate(value.charAt(end-1))) end--;
        return value.substring(0,end)+"…";
    }
}
