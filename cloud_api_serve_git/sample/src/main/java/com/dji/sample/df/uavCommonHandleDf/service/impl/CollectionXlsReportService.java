package com.dji.sample.df.uavCommonHandleDf.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dji.sample.center.entity.UniPoint;
import com.dji.sample.df.mediaDf.OrdinaryPhotoMatcher;
import com.dji.sample.df.mediaDf.dao.IFileMapperDf;
import com.dji.sample.df.mediaDf.model.MediaFileEntity;
import com.dji.sample.df.substationDf.dao.UniPointMapper2;
import com.dji.sample.df.windDf.config.FjFileConfig;
import com.dji.sample.df.temperatureMeasurementDF.service.TemMeasureService;
import com.dji.sample.df.temperatureMeasurementDF.modol.TemResultEntity;
import com.dji.sample.manage.service.IDeviceRedisService;
import com.dji.sdk.cloudapi.device.OsdDock;
import lombok.extern.slf4j.Slf4j;
import com.dji.sample.wayline.model.entity.WaylineJobEntity;
import org.apache.poi.hssf.usermodel.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Slf4j
public class CollectionXlsReportService {
    @Autowired private TemMeasureService temMeasureService;
    @Autowired private com.dji.sample.media.service.IFileService fileService;
    @Autowired private IFileMapperDf mediaMapper;
    @Autowired private UniPointMapper2 pointMapper;
    @Autowired private FjFileConfig fileConfig;
    @Autowired private IDeviceRedisService deviceRedisService;
    @Autowired private com.dji.sample.df.centerOrdinary.CenterOrdinaryTaskService centerOrdinaryTasks;
    @Value("${ordinary-report.template-path:./templates/report-excel-templates.xls}")
    private String templatePath;
    @Value("${ordinary-report.sequence-matching-enabled:false}")
    private boolean sequenceMatchingEnabled;

    public Path reportPath(String jobId) {
        if (jobId == null || !jobId.matches("[a-zA-Z0-9_-]+")) throw new IllegalArgumentException("任务标识无效");
        return Paths.get(fileConfig.getFileReportPath()).resolve("collection_" + jobId + ".xls");
    }

    /** 多航线计划一次执行的汇总报告文件，按批次标识命名。 */
    public Path runReportPath(String runId) {
        if (runId == null || !runId.matches("[a-zA-Z0-9_-]+")) throw new IllegalArgumentException("执行批次标识无效");
        return Paths.get(fileConfig.getFileReportPath()).resolve("collection_run_" + runId + ".xls");
    }

    public static String pointLabel(String name) {
        return OrdinaryPhotoMatcher.pointName(name);
    }

    public static String photoKey(String name) {
        return OrdinaryPhotoMatcher.photoKey(name);
    }

    public synchronized Path generate(WaylineJobEntity job, String operator) {
        Path output = reportPath(job.getJobId());
        if (job.getFileId() == null || job.getFileId().isBlank()) throw new IllegalArgumentException("任务未绑定航线 file_id，无法匹配点位");
        if (job.getWorkspaceId() == null || job.getWorkspaceId().isBlank()) throw new IllegalArgumentException("任务工作空间无效");
        Path template = Paths.get(templatePath);
        if (!Files.isRegularFile(template) || !Files.isReadable(template))
            throw new IllegalArgumentException("普通报告 XLS 模板不存在或不可读，请放置模板并配置 ordinary-report.template-path：" + template);
        com.dji.sample.df.centerOrdinary.CenterOrdinaryTaskEntity managed = centerOrdinaryTasks==null ? null : centerOrdinaryTasks.findJob(job.getJobId());
        Map<MediaFileEntity,UniPoint> frozenMapping=new LinkedHashMap<>();
        Map<MediaFileEntity,String> storedPaths=new HashMap<>();
        List<UniPoint> frozenRoute=Collections.emptyList();
        List<String> selectedCodes=Collections.emptyList();
        if (managed!=null) {
            frozenRoute=com.dji.sample.df.centerOrdinary.CenterOrdinarySelection.routePoints(managed.getPointSnapshot(),managed.getSubCode(),managed.getRouteId());
            if (sequenceMatchingEnabled && !Objects.equals(job.getFileId(),managed.getRouteId()))
                throw new IllegalArgumentException("任务航线与全航线冻结快照不一致");
            if (!"COMPLETED".equals(managed.getStatus())) throw new IllegalArgumentException("选中点位采集尚未完整完成，不能生成报告");
            List<String> codes=com.alibaba.fastjson.JSON.parseArray(managed.getPointCodes(),String.class);
            selectedCodes=codes;
            if (managed.getResultSnapshot()!=null) for (com.alibaba.fastjson.JSONObject row:com.alibaba.fastjson.JSON.parseArray(managed.getResultSnapshot(),com.alibaba.fastjson.JSONObject.class)) {
                UniPoint point=row.getObject("point",UniPoint.class); MediaFileEntity file=row.getObject("media",MediaFileEntity.class);
                String path=row.getString("localPath");
                if (point!=null && file!=null && codes.contains(point.getPointCode()) && job.getJobId().equals(file.getJobId())
                        && job.getWorkspaceId().equals(file.getWorkspaceId()) && path!=null && !path.isBlank()) {
                    frozenMapping.put(file,point); storedPaths.put(file,path);
                }
            }
        }
        List<MediaFileEntity> photos = managed!=null && !sequenceMatchingEnabled ? new ArrayList<>(frozenMapping.keySet()) : mediaMapper.selectList(new LambdaQueryWrapper<MediaFileEntity>()
                .eq(MediaFileEntity::getJobId, job.getJobId()).eq(MediaFileEntity::getWorkspaceId, job.getWorkspaceId())
                .orderByAsc(MediaFileEntity::getId));
        if (sequenceMatchingEnabled) photos=photos.stream()
                .filter(f -> Objects.equals(job.getJobId(),f.getJobId()) && Objects.equals(job.getWorkspaceId(),f.getWorkspaceId()))
                .collect(Collectors.toList());
        if (photos.isEmpty()) throw new IllegalArgumentException("当前任务暂无采集图片");
        if (photos.size() > 65529) throw new IllegalArgumentException("图片数量超出 XLS 行数上限");
        List<UniPoint> points = managed!=null ? (sequenceMatchingEnabled ? frozenRoute : new ArrayList<>(frozenMapping.values())) : pointMapper.selectList(new LambdaQueryWrapper<UniPoint>().eq(UniPoint::getWaylineId, job.getFileId()));
        int totalPhotos = photos.size();
        OrdinaryPhotoMatcher.ReportMatchResult reportMatch = sequenceMatchingEnabled
                ? OrdinaryPhotoMatcher.matchForReportBySequence(job.getFileId(), points, photos)
                : managed!=null ? null : OrdinaryPhotoMatcher.matchForReport(job.getFileId(), points, photos);
        Map<MediaFileEntity,UniPoint> mapping = new LinkedHashMap<>(reportMatch==null ? frozenMapping : reportMatch.getMatchedMap());
        List<String> issues = reportMatch==null ? new ArrayList<>() : new ArrayList<>(reportMatch.getIssues());
        if (managed!=null && sequenceMatchingEnabled) {
            Map<MediaFileEntity,String> selectedPaths=new HashMap<>();
            Iterator<Map.Entry<MediaFileEntity,UniPoint>> entries=mapping.entrySet().iterator();
            while (entries.hasNext()) {
                Map.Entry<MediaFileEntity,UniPoint> entry=entries.next();
                if (!selectedCodes.contains(entry.getValue().getPointCode())) { entries.remove(); continue; }
                MediaFileEntity photo=entry.getKey();
                List<String> paths=storedPaths.entrySet().stream().filter(stored -> {
                    MediaFileEntity file=stored.getKey();
                    return photo.getFileId()!=null && !photo.getFileId().isBlank() && Objects.equals(photo.getFileId(),file.getFileId())
                            && Objects.equals(photo.getFileName(),file.getFileName()) && Objects.equals(photo.getJobId(),file.getJobId())
                            && Objects.equals(photo.getWorkspaceId(),file.getWorkspaceId());
                }).map(Map.Entry::getValue).distinct().collect(Collectors.toList());
                if (paths.size()!=1) {
                    issues.add("航线="+job.getFileId()+"；point_code="+entry.getValue().getPointCode()+"；文件名="+photo.getFileName()+"；原因=选中点位序位匹配原图未存储或存储路径不唯一，已跳过");
                    entries.remove();
                } else selectedPaths.put(photo,paths.get(0));
            }
            storedPaths=selectedPaths;
        }
        List<String> thermalIssues = new ArrayList<>();
        int thermalMeasured = 0;
        photos = photos.stream().filter(mapping::containsKey).distinct().collect(Collectors.toList());
        List<UniPoint> matched = new ArrayList<>();
        for (MediaFileEntity photo : photos) matched.add(mapping.get(photo));
        Set<String> stations = (matched.isEmpty() ? points.stream().filter(p -> Objects.equals(job.getFileId(), p.getWaylineId())) : matched.stream())
                .map(p -> text(p.getSubName())).collect(Collectors.toCollection(LinkedHashSet::new));
        if (!matched.isEmpty() && stations.contains("未提供")) throw new IllegalArgumentException("匹配点位未提供厂站名称，无法填写巡检单位");
        if (stations.isEmpty()) stations.add("未提供");
        int extraRows = issues.isEmpty() ? 0 : 1 + issues.size() + (photos.isEmpty() ? 1 : 0);
        if (7L + photos.size() + extraRows > 65536) throw new IllegalArgumentException("报告明细及匹配异常说明超出 XLS 行数上限");
        Path temp = null;
        try (InputStream input = Files.newInputStream(template); HSSFWorkbook book = new HSSFWorkbook(input)) {
            HSSFSheet sheet = book.getSheetAt(0);
            PatrolXlsRenderer renderer = new PatrolXlsRenderer(book);
            put(sheet, 0, 4, text(job.getName())); put(sheet, 0, 11, environment(job.getDockSn()));
            put(sheet, 1, 4, text(operator) + "（生成操作人）"); put(sheet, 1, 11, time(System.currentTimeMillis()) + "（生成时间）");
            put(sheet, 2, 4, time(job.getExecuteTime())); put(sheet, 2, 11, time(job.getCompletedTime()));
            long unique = matched.stream().map(p -> p.getId()).distinct().count();
            put(sheet, 5, 0, "巡检单位名称：" + String.join("、", stations));
            Path directory = null;
            if (!photos.isEmpty()) {
                Path base = Paths.get(fileConfig.getRecfilePath() + fileConfig.getRecfileNativePath()).toRealPath();
                directory = base.resolve(job.getJobId()).toRealPath();
                if (!directory.startsWith(base)) throw new IllegalArgumentException("原图目录无效");
            }
            for (int i = 0; i < photos.size(); i++) {
                MediaFileEntity photo = photos.get(i); UniPoint point = matched.get(i);
                String name = photo.getFileName();
                Path imagePath;
                byte[] bytes;
                BufferedImage image;
                try {
                    imagePath = managed!=null ? Paths.get(storedPaths.get(photo)).toRealPath() : directory.resolve("1_" + name.substring(0, name.lastIndexOf('.')) + ".jpg").toRealPath();
                    if (!imagePath.startsWith(directory) || !Files.isRegularFile(imagePath)) throw new IOException("原图路径无效");
                    bytes = Files.readAllBytes(imagePath);
                    image = ImageIO.read(new ByteArrayInputStream(bytes));
                    if (image == null || bytes.length < 3 || (bytes[0] & 255) != 255 || (bytes[1] & 255) != 216) throw new IOException("原图不是可读JPEG");
                } catch (IOException e) { throw new IllegalArgumentException("原图缺失或不可读：" + name + "，" + e.getMessage(), e); }
                String result = "正常";
                if (Integer.valueOf(1).equals(point.getPicType())) {
                    try {
                        TemResultEntity temperature = measureOriginal(photo);
                        if (temperature == null) throw new IllegalArgumentException("测温服务未返回结果");
                        if (temperature.getError() != null && !temperature.getError().isBlank())
                            throw new IllegalArgumentException(temperature.getError());
                        if (!finite(temperature.getMax_tem()) || !finite(temperature.getMin_tem()) || !finite(temperature.getAverage_tem()))
                            throw new IllegalArgumentException("温度结果缺失或非有限值");
                        double difference = temperature.getMax_tem() - temperature.getMin_tem();
                        if (!Double.isFinite(difference) || difference < 0) throw new IllegalArgumentException("温度值异常");
                        result = String.format(Locale.ROOT, "最高温：%.1f℃；最低温：%.1f℃；平均温度：%.1f℃；温差：%.1f℃",
                                temperature.getMax_tem(), temperature.getMin_tem(), temperature.getAverage_tem(), difference);
                        thermalMeasured++;
                    } catch (RuntimeException e) {
                        String reason = measurementFailure(e);
                        result = "测温失败：" + reason;
                        thermalIssues.add("文件名=" + bounded(name) + "；" + result);
                        log.warn("普通报告红外测温失败，job={}，file={}，原因={}", bounded(job.getJobId()), bounded(name), reason);
                    }
                }
                int rowNumber = 7 + i;
                String[] values = {String.valueOf(i + 1), text(point.getAreaName()), text(point.getBayName()), text(point.getDeviceName()),
                        text(point.getComponentName()), text(point.getPointName()), text(point.getLevel()),
                        "无人机采集：" + name, Integer.valueOf(0).equals(point.getPicType()) ? "可见光" : Integer.valueOf(1).equals(point.getPicType()) ? "红外" : "未提供",
                        time(photo.getCreateTime()), result, ""};
                renderer.row(rowNumber, values, bytes, image, Workbook.PICTURE_TYPE_JPEG);
            }
            int thermalCount = thermalMeasured + thermalIssues.size();
            String summary = "总照片" + totalPhotos + "张，匹配" + photos.size() + "张，跳过" + (sequenceMatchingEnabled ? totalPhotos-photos.size() : issues.size()) + "张，匹配点位" + unique + "个。";
            if (thermalCount > 0) {
                summary += "可见光正常" + (photos.size() - thermalCount) + "条，红外测温成功" + thermalMeasured + "条，红外测温失败" + thermalIssues.size() + "条。";
            } else if (issues.isEmpty()) {
                summary = "匹配点位" + unique + "个，采集图片" + photos.size() + "张，结果正常" + photos.size() + "条。";
            }
            put(sheet, 3, 4, summary);
            put(sheet, 4, 4, (thermalCount > 0 ? "红外按整图区域测温处理，仅列温度未做阈值判定。" : "")
                    + (!thermalIssues.isEmpty() ? "部分红外测温失败，详见红外测温异常说明。" : "")
                    + (!issues.isEmpty() ? "部分照片未纳入，详见匹配异常说明" : thermalCount == 0 ? stations + "飞行航线正常，采集图片正常" : ""));
            extraRows += thermalIssues.isEmpty() ? 0 : 1 + thermalIssues.size();
            if (7L + photos.size() + extraRows > 65536) throw new IllegalArgumentException("报告明细及异常说明超出 XLS 行数上限");
            if (!issues.isEmpty() || !thermalIssues.isEmpty()) {
                HSSFCellStyle issueStyle = book.createCellStyle(); issueStyle.cloneStyleFrom(renderer.detailStyle(0));
                issueStyle.setWrapText(true); issueStyle.setVerticalAlignment(VerticalAlignment.TOP);
                issueStyle.setFillForegroundColor(IndexedColors.LIGHT_YELLOW.getIndex()); issueStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                int next = 7 + photos.size();
                if (!issues.isEmpty()) {
                    appendIssue(sheet, next++, "匹配异常说明", issueStyle);
                    if (photos.isEmpty()) appendIssue(sheet, next++, "无成功匹配点位，本报告未生成正常明细", issueStyle);
                    for (String issue : issues) appendIssue(sheet, next++, issue, issueStyle);
                }
                if (!thermalIssues.isEmpty()) {
                    appendIssue(sheet, next++, "红外测温异常说明", issueStyle);
                    for (String issue : thermalIssues) appendIssue(sheet, next++, issue, issueStyle);
                }
            }
            renderer.finish(6 + photos.size() + extraRows);
            Files.createDirectories(output.getParent());
            temp = Files.createTempFile(output.getParent(), "collection-", ".tmp");
            try (OutputStream stream = Files.newOutputStream(temp)) { book.write(stream); }
            Files.move(temp, output, StandardCopyOption.REPLACE_EXISTING);
            return output;
        } catch (IOException e) { throw new IllegalArgumentException("普通报告生成失败：" + e.getMessage(), e); }
        finally { if (temp != null) try { Files.deleteIfExists(temp); } catch (IOException ignored) { } }
    }

    /**
     * 多航线计划的“本次执行”汇总报告：沿用普通计划同一套 Excel 模板，
     * 把本次各条航线的图片按执行顺序写进同一份明细，而不是每条航线各生成一份。
     * 每条航线仍按各自的 file_id 匹配点位、读取各自作业目录下的原图。
     * @param jobs 本次执行的全部作业，按执行顺序
     */
    public synchronized Path generateForJobs(List<WaylineJobEntity> jobs, String operator, Path output) {
        if (jobs == null || jobs.isEmpty()) throw new IllegalArgumentException("本次执行没有可汇总的任务");
        Path template = Paths.get(templatePath);
        if (!Files.isRegularFile(template) || !Files.isReadable(template))
            throw new IllegalArgumentException("普通报告 XLS 模板不存在或不可读，请放置模板并配置 ordinary-report.template-path：" + template);
        int rowIndex = 7;
        int totalPhotos = 0, matchedPhotos = 0, thermalMeasured = 0;
        List<String> issues = new ArrayList<>();
        List<String> thermalIssues = new ArrayList<>();
        Set<String> stations = new LinkedHashSet<>();
        Path temp = null;
        try (InputStream input = Files.newInputStream(template); HSSFWorkbook book = new HSSFWorkbook(input)) {
            Path base = Paths.get(fileConfig.getRecfilePath() + fileConfig.getRecfileNativePath()).toRealPath();
            HSSFSheet sheet = book.getSheetAt(0);
            PatrolXlsRenderer renderer = new PatrolXlsRenderer(book);
            WaylineJobEntity first = jobs.get(0);
            put(sheet, 0, 4, text(first.getName() + (jobs.size() > 1 ? "（共" + jobs.size() + "条航线）" : "")));
            put(sheet, 0, 11, environment(first.getDockSn()));
            put(sheet, 1, 4, text(operator) + "（生成操作人）");
            put(sheet, 1, 11, time(System.currentTimeMillis()) + "（生成时间）");
            put(sheet, 2, 4, time(first.getExecuteTime()));
            put(sheet, 2, 11, time(jobs.stream().filter(j -> j.getCompletedTime() != null)
                    .map(WaylineJobEntity::getCompletedTime).max(Long::compareTo).orElse(null)));

            for (WaylineJobEntity job : jobs) {
                if (job.getFileId() == null || job.getFileId().isBlank()) {
                    issues.add("任务=" + bounded(job.getJobId()) + "；原因=未绑定航线 file_id，已跳过");
                    continue;
                }
                List<MediaFileEntity> photos = mediaMapper.selectList(new LambdaQueryWrapper<MediaFileEntity>()
                        .eq(MediaFileEntity::getJobId, job.getJobId()).eq(MediaFileEntity::getWorkspaceId, job.getWorkspaceId())
                        .orderByAsc(MediaFileEntity::getId));
                if (photos.isEmpty()) {
                    issues.add("任务=" + bounded(job.getJobId()) + "；航线=" + bounded(job.getFileId()) + "；原因=该航线暂无采集图片，已跳过");
                    continue;
                }
                totalPhotos += photos.size();
                List<UniPoint> points = pointMapper.selectList(new LambdaQueryWrapper<UniPoint>()
                        .eq(UniPoint::getWaylineId, job.getFileId()));
                OrdinaryPhotoMatcher.ReportMatchResult reportMatch =
                        OrdinaryPhotoMatcher.matchForReport(job.getFileId(), points, photos);
                Map<MediaFileEntity, UniPoint> mapping = new LinkedHashMap<>(reportMatch.getMatchedMap());
                for (String issue : reportMatch.getIssues()) issues.add("航线=" + bounded(job.getFileId()) + "；" + issue);
                // 执行中途生成报告时，正在飞行的航线目录可能尚未创建，按缺图处理而不是中断整份报告
                Path jobDirectory = base.resolve(job.getJobId());
                if (!Files.isDirectory(jobDirectory)) {
                    issues.add("任务=" + bounded(job.getJobId()) + "；航线=" + bounded(job.getFileId()) + "；原因=原图目录尚未生成（航线可能仍在执行），已跳过");
                    continue;
                }
                Path directory = jobDirectory.toRealPath();
                if (!directory.startsWith(base)) throw new IllegalArgumentException("原图目录无效：" + job.getJobId());

                for (MediaFileEntity photo : photos) {
                    UniPoint point = mapping.get(photo);
                    if (point == null) continue;
                    stations.add(text(point.getSubName()));
                    String name = photo.getFileName();
                    if (name == null || !name.contains(".")) {
                        issues.add("任务=" + bounded(job.getJobId()) + "；文件名无扩展名，已跳过");
                        continue;
                    }
                    Path candidate = directory.resolve("1_" + name.substring(0, name.lastIndexOf('.')) + ".jpg");
                    boolean readable = Files.isRegularFile(candidate);
                    Path imagePath = readable ? candidate.toRealPath() : candidate;
                    if (!readable || !imagePath.startsWith(directory) || !Files.isRegularFile(imagePath)) {
                        issues.add("任务=" + bounded(job.getJobId()) + "；文件名=" + bounded(name) + "；原因=原图缺失，已跳过");
                        continue;
                    }
                    byte[] bytes = Files.readAllBytes(imagePath);
                    BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
                    if (image == null) {
                        issues.add("任务=" + bounded(job.getJobId()) + "；文件名=" + bounded(name) + "；原因=原图不是可读图片，已跳过");
                        continue;
                    }
                    String result = "正常";
                    if (Integer.valueOf(1).equals(point.getPicType())) {
                        try {
                            TemResultEntity temperature = measureOriginal(photo);
                            if (temperature == null) throw new IllegalArgumentException("测温服务未返回结果");
                            if (temperature.getError() != null && !temperature.getError().isBlank())
                                throw new IllegalArgumentException(temperature.getError());
                            if (!finite(temperature.getMax_tem()) || !finite(temperature.getMin_tem()) || !finite(temperature.getAverage_tem()))
                                throw new IllegalArgumentException("温度结果缺失或非有限值");
                            double difference = temperature.getMax_tem() - temperature.getMin_tem();
                            if (!Double.isFinite(difference) || difference < 0) throw new IllegalArgumentException("温度值异常");
                            result = String.format(Locale.ROOT, "最高温：%.1f℃；最低温：%.1f℃；平均温度：%.1f℃；温差：%.1f℃",
                                    temperature.getMax_tem(), temperature.getMin_tem(), temperature.getAverage_tem(), difference);
                            thermalMeasured++;
                        } catch (RuntimeException e) {
                            String reason = measurementFailure(e);
                            result = "测温失败：" + reason;
                            thermalIssues.add("文件=" + bounded(name) + "；" + result);
                        }
                    }
                    String[] values = {String.valueOf(matchedPhotos + 1), text(point.getAreaName()), text(point.getBayName()),
                            text(point.getDeviceName()), text(point.getComponentName()), text(point.getPointName()), text(point.getLevel()),
                            "无人机采集：" + name, Integer.valueOf(0).equals(point.getPicType()) ? "可见光"
                                    : Integer.valueOf(1).equals(point.getPicType()) ? "红外" : "未提供",
                            time(photo.getCreateTime()), result, ""};
                    renderer.row(rowIndex++, values, bytes, image, Workbook.PICTURE_TYPE_JPEG);
                    matchedPhotos++;
                    if (rowIndex > 65530) throw new IllegalArgumentException("图片数量超出 XLS 行数上限");
                }
            }
            if (matchedPhotos == 0) throw new IllegalArgumentException("本次执行没有可纳入报告的图片");
            if (stations.isEmpty()) stations.add("未提供");
            put(sheet, 5, 0, "巡检单位名称：" + String.join("、", stations));
            int thermalCount = thermalMeasured + thermalIssues.size();
            String summary = "本次执行共" + jobs.size() + "条航线，总照片" + totalPhotos + "张，纳入" + matchedPhotos + "张";
            if (thermalCount > 0) summary += "，红外测温成功" + thermalMeasured + "条，失败" + thermalIssues.size() + "条";
            put(sheet, 3, 4, summary + "。");
            put(sheet, 4, 4, (!issues.isEmpty() ? "部分图片未纳入，详见异常说明；" : "")
                    + (!thermalIssues.isEmpty() ? "部分红外测温失败，详见红外测温异常说明。" : ""));
            int extraRows = (issues.isEmpty() ? 0 : 1 + issues.size()) + (thermalIssues.isEmpty() ? 0 : 1 + thermalIssues.size());
            if (!issues.isEmpty() || !thermalIssues.isEmpty()) {
                HSSFCellStyle issueStyle = book.createCellStyle();
                issueStyle.cloneStyleFrom(renderer.detailStyle(0));
                issueStyle.setWrapText(true);
                issueStyle.setVerticalAlignment(VerticalAlignment.TOP);
                issueStyle.setFillForegroundColor(IndexedColors.LIGHT_YELLOW.getIndex());
                issueStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                int next = rowIndex;
                if (!issues.isEmpty()) {
                    appendIssue(sheet, next++, "匹配异常说明", issueStyle);
                    for (String issue : issues) appendIssue(sheet, next++, issue, issueStyle);
                }
                if (!thermalIssues.isEmpty()) {
                    appendIssue(sheet, next++, "红外测温异常说明", issueStyle);
                    for (String issue : thermalIssues) appendIssue(sheet, next++, issue, issueStyle);
                }
            }
            if (6L + matchedPhotos + extraRows > 65536) throw new IllegalArgumentException("报告超出 XLS 行数上限");
            renderer.finish(6 + matchedPhotos + extraRows);
            Files.createDirectories(output.getParent());
            temp = Files.createTempFile(output.getParent(), "collection-run-", ".tmp");
            try (OutputStream stream = Files.newOutputStream(temp)) { book.write(stream); }
            Files.move(temp, output, StandardCopyOption.REPLACE_EXISTING);
            return output;
        } catch (IOException e) {
            throw new IllegalArgumentException("多航线汇总报告生成失败：" + e.getMessage(), e);
        } finally {
            if (temp != null) try { Files.deleteIfExists(temp); } catch (IOException ignored) { }
        }
    }

    private static boolean finite(Double value) { return value != null && Double.isFinite(value); }

    TemResultEntity measureOriginal(MediaFileEntity photo) {
        log.info("普通报告从对象存储读取红外原图测温，任务={}，文件标识={}，不使用本地标注图测温", photo.getJobId(), photo.getFileId());
        Path original = null;
        try {
            java.net.URL url = fileService.getObjectUrl(photo.getWorkspaceId(), photo.getFileId());
            if (url == null) throw new IOException("Missing original URL");
            original = Files.createTempFile("ordinary-report-", ".jpg");
            java.net.URLConnection connection = url.openConnection();
            connection.setConnectTimeout(10000); connection.setReadTimeout(10000);
            try (InputStream source = connection.getInputStream()) {
                Files.copy(source, original, StandardCopyOption.REPLACE_EXISTING);
            }
            log.debug("普通报告红外测温原图下载完成，任务={}，文件标识={}", photo.getJobId(), photo.getFileId());
            return temMeasureService.measureWholeImage(original.toString());
        } catch (IOException e) {
            log.warn("普通报告红外测温原图读取失败，任务={}，文件标识={}", photo.getJobId(), photo.getFileId(), e);
            throw new IllegalArgumentException("无法读取本地红外图片原始源", e);
        } finally {
            if (original != null) try { Files.deleteIfExists(original); }
            catch (IOException e) { log.warn("无法清理普通报告测温原图临时文件", e); }
        }
    }

    private String environment(String dockSn) {
        if (dockSn == null || dockSn.isBlank()) return "未提供";
        OsdDock osd = deviceRedisService.getDeviceOsd(dockSn, OsdDock.class).orElse(null);
        if (osd == null) return "未提供";
        return "环境温度：" + environmentValue(osd.getEnvironmentTemperature(), "℃")
                + "；湿度：" + environmentValue(osd.getHumidity(), "%")
                + "；风速：" + environmentValue(osd.getWindSpeed(), "m/s");
    }

    private static String environmentValue(Number value, String unit) {
        return value == null || !Double.isFinite(value.doubleValue()) ? "未提供" : value + unit;
    }

    private static String bounded(String value) {
        return value == null ? "未提供" : value.replaceAll("[\\r\\n\\t]", " ").substring(0, Math.min(value.length(), 160));
    }

    private static String measurementFailure(RuntimeException error) {
        String message = error.getMessage();
        if (message == null) return "测温服务异常（" + error.getClass().getSimpleName() + "）";
        // Only publish known diagnostic categories, never raw paths, subprocess output or credentials.
        for (String reason : Arrays.asList("CLI 测温超时", "CLI 测温被中断", "CLI 测温失败", "CLI 输出读取失败",
                "无法读取本地红外图片", "本地红外图片不存在", "生成raw格式温度图出错", "温度处理异常", "温度值异常",
                "测温服务未返回结果", "温度结果缺失或非有限值", "红外图片为空", "红外图片超过"))
            if (message.contains(reason)) return reason;
        if (message.contains("float32") || message.contains("TIFF") || message.contains("no-data")) return "温度矩阵格式或数据无效";
        if (message.contains("thermal.cli")) return "红外测温 CLI 配置或资源限制错误";
        return "测温服务异常（" + error.getClass().getSimpleName() + "），请检查测温配置及服务日志";
    }

    private static void appendIssue(HSSFSheet sheet, int index, String value, HSSFCellStyle style) {
        if (value.length() > 32767) throw new IllegalArgumentException("匹配异常说明超出 XLS 单元格文本上限");
        HSSFRow row = sheet.createRow(index);
        row.setHeightInPoints(Math.min(400, 30 + 15 * (value.length() / 80)));
        for (int c = 0; c < 12; c++) { HSSFCell cell = row.createCell(c); cell.setCellStyle(style); }
        row.getCell(0).setCellValue(value);
        sheet.addMergedRegion(new CellRangeAddress(index, index, 0, 11));
    }
    private static void put(HSSFSheet sheet, int r, int c, String value) { PatrolXlsRenderer.put(sheet, r, c, value); }
    private static String text(Object value) { return value == null || value.toString().isBlank() ? "未提供" : value.toString(); }
    private static String time(Long value) { return value == null ? "未提供" : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(value)); }
    private static String escape(String value) { return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;"); }

    public synchronized String preview(String jobId) {
        try (InputStream input = Files.newInputStream(reportPath(jobId)); HSSFWorkbook book = new HSSFWorkbook(input)) {
            HSSFSheet sheet = book.getSheetAt(0);
            boolean hasPictureType = "图片类型".equals(new DataFormatter().formatCellValue(sheet.getRow(6).getCell(8)));
            int imageColumn = hasPictureType ? 11 : 10;
            Map<Integer, HSSFPictureData> images = new HashMap<>();
            if (sheet.getDrawingPatriarch() != null) for (HSSFShape shape : sheet.getDrawingPatriarch().getChildren()) {
                if (shape instanceof HSSFPicture) images.put(((HSSFClientAnchor) shape.getAnchor()).getRow1(), ((HSSFPicture) shape).getPictureData());
            }
            StringBuilder html = new StringBuilder("<!doctype html><html><head><meta charset=\"UTF-8\"><style>body{font-family:Arial,sans-serif}table{border-collapse:collapse;width:100%;min-width:1100px}td{border:1px solid #777;padding:6px;white-space:pre-wrap;overflow-wrap:anywhere}img{max-width:180px;max-height:210px;object-fit:contain}tr:nth-child(-n+7){background:#f2f4f7}</style></head><body><table>");
            DataFormatter formatter = new DataFormatter();
            for (int r = 0; r <= sheet.getLastRowNum(); r++) {
                html.append("<tr>");
                for (int c = 0; c < (hasPictureType ? 12 : 14); c++) {
                    CellRangeAddress merged = null;
                    for (CellRangeAddress region : sheet.getMergedRegions()) if (region.isInRange(r, c)) { merged = region; break; }
                    if (merged != null && (r != merged.getFirstRow() || c != merged.getFirstColumn())) continue;
                    html.append("<td");
                    if (merged != null) html.append(" colspan=\"").append(merged.getNumberOfCells() / (merged.getLastRow() - merged.getFirstRow() + 1)).append("\" rowspan=\"").append(merged.getLastRow() - merged.getFirstRow() + 1).append("\"");
                    html.append('>');
                    Row row = sheet.getRow(r);
                    html.append(escape(row == null ? "" : formatter.formatCellValue(row.getCell(c))));
                    if (c == imageColumn && images.containsKey(r)) html.append("<img alt=\"巡检图片\" src=\"data:").append(images.get(r).getMimeType()).append(";base64,").append(Base64.getEncoder().encodeToString(images.get(r).getData())).append("\">");
                    html.append("</td>");
                }
                html.append("</tr>");
            }
            return html.append("</table></body></html>").toString();
        } catch (IOException e) { throw new IllegalArgumentException("报告不存在或无法预览，请重新生成", e); }
    }
}
