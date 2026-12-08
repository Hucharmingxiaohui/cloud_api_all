package com.dji.sample.df.cqDockDf.controller;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.fasterxml.jackson.core.type.TypeReference;
import com.dji.sample.component.AuthInterceptor;
import com.dji.sample.df.cqDockDf.model.dto.CqAssignTaskRequest;
import com.dji.sample.df.cqDockDf.model.dto.CqTaskIdRequest;
import com.dji.sample.df.cqDockDf.config.CqDockProperties;
import com.dji.sample.df.cqDockDf.service.CqDockInfraredMockScenario;
import com.dji.sample.df.cqDockDf.dao.CqDockTaskRecordMapper;
import com.dji.sample.df.cqDockDf.model.entity.CqDockTaskRecordEntity;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.UriComponentsBuilder;
import javax.annotation.PostConstruct;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Opt-in EUA simulator with fixed route fixtures and local task/transfer state. Never dispatches. */
@Slf4j
@RestController
@AuthInterceptor.IgnoreAuth
@ConditionalOnProperty(name = "cq-dock.mock-enabled", havingValue = "true")
@RequestMapping("/machineNest/noauth/third")
public class CqDockMockController {
    private static final long RUNNING_DURATION_MS = 15_000L;
    private static final String FIXTURE_ROUTE_ID = "bfd088e2-2252-41b4-8191-ad49fe1e08a6";
    private static final String[] FIXTURE_CODES = {
            "YIXIA-15026048", "YIXIA-84256716", "YIXIA-25246010", "YIXIA-16345084"
    };
    private final Map<String, Scenario> scenarios = new ConcurrentHashMap<>();

    @PostConstruct
    public void loadState() {
        if (!properties.isMockEnabled()) return;
        Map<String, Scenario> saved = com.dji.sample.df.cqDockDf.service.CqDockMockStateFile.read(
                stateFile(), new TypeReference<Map<String, Scenario>>() { });
        if (saved != null) scenarios.putAll(saved);
        log.info("[cq-dock] 本地mock任务状态已从文件恢复: path={}, taskCount={}", stateFile(), scenarios.size());
    }

    private Path stateFile() {
        String dir = properties.getMockStatePath();
        Path base = Paths.get((dir == null || dir.trim().isEmpty()) ? "./data/cq-dock-mock" : dir.trim());
        return base.resolve("controller.json");
    }

    private void persistState() {
        com.dji.sample.df.cqDockDf.service.CqDockMockStateFile.write(stateFile(), new LinkedHashMap<>(scenarios));
    }

    public void forgetTask(String taskId) {
        if (taskId == null) return;
        scenarios.remove(taskId);
        infraredMockScenario.forgetTask(taskId);
        persistState();
    }

    public boolean isMissingInternalTask(String taskId) {
        return properties.isMockEnabled() && taskId != null
                && taskId.matches("mock-task-(eight-)?[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
                && !scenarios.containsKey(taskId);
    }
    @Autowired
    private CqDockProperties properties;
    @Autowired
    private CqDockInfraredMockScenario infraredMockScenario;
    @Autowired
    private CqDockTaskRecordMapper taskRecordMapper;

    public static class Scenario {
        volatile String taskStatus;
        String routeId;
        List<Object> transferStatuses;
        JSONArray pictures;
        int index;
        long advanceAt;
        long assignedAt;
        volatile long completeAt;
        synchronized JSONObject pictures(String taskId) {
            JSONObject data = new JSONObject(); data.put("taskId", taskId);
            data.put("status", transferStatuses.get(index));
            if (index < transferStatuses.size() - 1) index++;
            data.put("pictureList", pictures); return data;
        }
    }

    /** Set exact statuses (including malformed values) for repeatable fail-closed testing. */
    @PostMapping("/mock/scenario")
    public JSONObject scenario(@RequestBody JSONObject request) {
        String id = request.getString("taskId");
        JSONArray statuses = request.getJSONArray("transferStatuses");
        if (id == null || id.trim().isEmpty() || statuses == null || statuses.isEmpty()
                || !(request.get("pictureList") instanceof List)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "taskId, transferStatuses, pictureList required");
        }
        Scenario scenario = new Scenario(); scenario.taskStatus = request.getString("taskStatus");
        scenario.transferStatuses = new ArrayList<>(statuses); scenario.pictures = request.getJSONArray("pictureList");
        // Timer simulation is opt-in per scenario and advances transfer only; taskStatus is unchanged.
        Long delay = request.getLong("autoAdvanceMs");
        if (delay != null && delay > 0) scenario.advanceAt = System.currentTimeMillis() + delay;
        scenarios.put(id, scenario);
        persistState();
        JSONObject data = new JSONObject(); data.put("taskId", id); return success(data);
    }

    @PostMapping("/task/assign_task")
    public JSONObject assignTask(@RequestBody CqAssignTaskRequest request) {
        String id = "mock-task-" + UUID.randomUUID();
        if (infraredMockScenario.matches(request.getRouteId(), CqDockInfraredMockScenario.STATION)) {
            CqDockTaskRecordEntity record = taskRecordMapper.selectOne(new LambdaQueryWrapper<CqDockTaskRecordEntity>()
                    .and(w -> w.eq(CqDockTaskRecordEntity::getEuaBusinessId, request.getBusinessId())
                            .or(old -> old.isNull(CqDockTaskRecordEntity::getEuaBusinessId)
                                    .eq(CqDockTaskRecordEntity::getBusinessId, request.getBusinessId())))
                    .eq(CqDockTaskRecordEntity::getRouteId, request.getRouteId())
                    .orderByDesc(CqDockTaskRecordEntity::getId).last("LIMIT 1"));
            String registered = record == null ? null : infraredMockScenario.register(request.getRouteId(), record.getSubCode());
            if (registered != null) id = registered;
        }
        Scenario scenario = new Scenario();
        scenario.taskStatus = "2";
        scenario.routeId = request.getRouteId();
        scenario.assignedAt = System.currentTimeMillis();
        scenario.completeAt = scenario.assignedAt + RUNNING_DURATION_MS;
        scenario.transferStatuses = Arrays.asList("1", "1", "2");
        scenario.pictures = new JSONArray();
        scenarios.put(id, scenario);
        persistState();
        JSONObject data = new JSONObject(); data.put("taskId", id); return success(data);
    }

    @PostMapping("/task/status")
    public JSONObject taskStatus(@RequestBody CqTaskIdRequest request) {
        Scenario scenario = scenarios.get(request.getTaskId());
        if (scenario == null) return missing();
        JSONObject data = new JSONObject(); data.put("taskId", request.getTaskId());
        data.put("status", scenario.completeAt > 0 && System.currentTimeMillis() >= scenario.completeAt
                ? "1" : scenario.taskStatus); return success(data);
    }

    @PostMapping("/picture/list")
    public JSONObject pictureList(@RequestBody CqTaskIdRequest request) {
        Scenario scenario = scenarios.get(request.getTaskId());
        if (scenario == null) return missing();
        synchronized (scenario) {
            JSONObject data = scenario.pictures(request.getTaskId());
            if (scenario.completeAt > 0) {
                JSONArray fixture = infraredMockScenario.pictures(request.getTaskId());
                data.put("pictureList", fixture != null ? fixture : buildMockPictures(scenario.routeId));
            }
            return success(data);
        }
    }

    private JSONArray buildMockPictures(String routeId) {
        JSONArray pictures = new JSONArray();
        if (!FIXTURE_ROUTE_ID.equals(routeId)) return pictures;
        String baseUrl = RequestContextHolder.getRequestAttributes() != null
                ? ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString() : properties.getBaseUrl();
        for (int i = 0; i < 4; i++) {
            boolean isVisible = i < 2;
            String name = (isVisible ? "visible" : "ir") + (i % 2 + 1) + ".jpg";
            JSONObject picture = new JSONObject();
            picture.put("id", "mock-pic-" + (i + 1));
            picture.put("pictureUrl", UriComponentsBuilder.fromHttpUrl(baseUrl)
                    .path("/machineNest/noauth/third/mock/picture/").pathSegment(name).build().toUriString());
            picture.put("pictureName", name); picture.put("pointId", FIXTURE_CODES[i]);
            picture.put("pointName", "主变区-#1主变-变压器-部件" + (i % 2 + 1));
            picture.put("photoStorage", isVisible ? "1" : "2");
            pictures.add(picture);
        }
        return pictures;
    }

    @GetMapping(value = "/mock/picture/{fileName:.+}", produces = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<byte[]> mockPicture(@PathVariable String fileName) throws IOException {
        Path configured = Paths.get(properties.getMockPicturePath());
        if (!Files.isDirectory(configured)) return ResponseEntity.notFound().build();
        Path root = configured.toRealPath();
        Path file = root.resolve(fileName).normalize();
        if (!file.startsWith(root)) return ResponseEntity.notFound().build();
        if (!Files.isRegularFile(file)) {
            // Preserve the original downloaded-name lookup, restricted to this image directory.
            try (java.util.stream.Stream<Path> files = Files.list(root)) {
                String fragment = fileName.toLowerCase(Locale.ROOT).replace(".jpg", "");
                file = files.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).contains(fragment))
                        .sorted().findFirst().orElse(file);
            }
        }
        if (!file.startsWith(root) || !Files.isRegularFile(file) || !file.toRealPath().startsWith(root)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).body(Files.readAllBytes(file));
    }

    @GetMapping("/file/download")
    public ResponseEntity<byte[]> download(@RequestParam String fileId,
            @RequestHeader("access_key") String accessKey,
            @RequestHeader("access_secret") String accessSecret) throws IOException {
        if (!Objects.equals(properties.getAccessKey(), accessKey) || !Objects.equals(properties.getAccessSecret(), accessSecret))
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        if (infraredMockScenario.ownsPicture(fileId)) {
            java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
            String name = infraredMockScenario.download(fileId, output);
            MediaType type = name.toLowerCase(Locale.ROOT).endsWith(".png") ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG;
            return ResponseEntity.ok().contentType(type)
                    .header("Content-Disposition", org.springframework.http.ContentDisposition.attachment()
                            .filename(name, java.nio.charset.StandardCharsets.UTF_8).build().toString()).body(output.toByteArray());
        }
        String[] names = {"visible1.jpg", "visible2.jpg", "ir1.jpg", "ir2.jpg"};
        for (int i = 0; i < names.length; i++) {
            if (("mock-pic-" + (i + 1)).equals(fileId)) {
                ResponseEntity<byte[]> image = mockPicture(names[i]);
                return ResponseEntity.status(image.getStatusCode()).headers(image.getHeaders())
                        .header("Content-Disposition", "attachment; filename=\"" + names[i] + "\"").body(image.getBody());
            }
        }
        return ResponseEntity.notFound().build();
    }

    @Scheduled(fixedDelay = 1000)
    public void advanceSimulation() {
        boolean changed = false;
        for (Scenario scenario : scenarios.values()) {
            synchronized (scenario) {
                if (scenario.advanceAt > 0 && System.currentTimeMillis() >= scenario.advanceAt) {
                    scenario.transferStatuses = Collections.singletonList("2");
                    scenario.index = 0; scenario.advanceAt = 0;
                    changed = true;
                }
            }
        }
        if (changed) persistState();
    }

    private JSONObject success(JSONObject data) {
        JSONObject result = new JSONObject(); result.put("code", 200); result.put("success", true);
        result.put("msg", "success");
        result.put("data", data); return result;
    }

    private JSONObject missing() {
        JSONObject result = new JSONObject(); result.put("code", 404); result.put("success", false);
        result.put("data", null);
        result.put("msg", "Unknown mock task; configure /mock/scenario first"); return result;
    }
}
