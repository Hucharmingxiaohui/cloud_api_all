package com.dji.sample.df.cqDockDf.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.dji.sample.df.cqDockDf.config.CqDockProperties;
import com.dji.sample.df.cqDockDf.model.dto.CqApiResponse;
import com.dji.sample.df.cqDockDf.model.dto.CqAssignTaskRequest;
import com.dji.sample.df.cqDockDf.model.dto.CqTaskIdRequest;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.client.RestClientResponseException;

import javax.annotation.Resource;
import com.df.framework.config.HttpClientPoolConfig;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.http.ContentDisposition;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.List;

/**
 * 重庆电力下级无人机平台 HTTP 接口封装
 */
@Slf4j
@Service
public class CqDockApiService {

    @Resource
    private CqDockProperties properties;

    @Resource
    @Qualifier("httpClientTemplate")
    private RestTemplate httpClientTemplate;

    @Resource
    private HttpClientPoolConfig httpClientPoolConfig;

    static final long MAX_DOWNLOAD_BYTES = 64L * 1024 * 1024;

    /** Binary transport only: caller owns the target stream and any image/file validation. */
    public String downloadFile(String fileId, OutputStream target) throws IOException {
        if (StringUtils.isBlank(fileId) || StringUtils.isBlank(properties.getBaseUrl())
                || StringUtils.isBlank(properties.getAccessKey()) || StringUtils.isBlank(properties.getAccessSecret()))
            throw new IOException("EUA download configuration or fileId missing");
        try {
            URI base = URI.create(properties.getBaseUrl());
            if (base.getHost() == null || base.getUserInfo() != null || base.getQuery() != null || base.getFragment() != null
                    || !("http".equalsIgnoreCase(base.getScheme()) || "https".equalsIgnoreCase(base.getScheme())))
                throw new IOException("Invalid EUA download origin");
            String downloadPath = StringUtils.isBlank(properties.getFileDownloadPath())
                    ? inferFileDownloadPath(properties.getPictureListPath())
                    : properties.getFileDownloadPath();
            URI uri = UriComponentsBuilder.fromUriString(trimSlash(properties.getBaseUrl()))
                    .path(downloadPath).queryParam("fileId", "{fileId}")
                    .encode(StandardCharsets.UTF_8).buildAndExpand(fileId).toUri();
            return streamDownload(uri.toURL(), target, true, fileId);
        } catch (Exception e) {
            // Transport exceptions may include URLs or upstream text; do not expose their cause.
            throw new IOException("EUA file download failed");
        }
    }

    String downloadLegacyPicture(String url, OutputStream target) throws IOException {
        try {
            URL source = new URL(url);
            if (!("http".equalsIgnoreCase(source.getProtocol()) || "https".equalsIgnoreCase(source.getProtocol()))
                    || source.getUserInfo() != null) throw new IOException("Invalid legacy protocol");
            return streamDownload(source, target, false, null);
        } catch (Exception e) { throw new IOException("EUA legacy image download failed"); }
    }

    private String streamDownload(URL url, OutputStream target, boolean authenticated, String fileId) throws IOException {
        String path = safeText(url.getHost() + url.getPath());
        log.info("[cq-dock] 文件下载发送明文 path={}, fileId={}, method=GET（不记录query及认证头）", path, safeText(fileId));
        Integer status = null;
        long count = 0;
        boolean success = false;
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(httpClientPoolConfig.getConnectTimeout() > 0 ? httpClientPoolConfig.getConnectTimeout() : 10000);
            connection.setReadTimeout(httpClientPoolConfig.getReadTimeout() > 0 ? httpClientPoolConfig.getReadTimeout() : 30000);
            connection.setRequestMethod("GET");
            if (authenticated) {
                HttpURLConnection authenticatedConnection = connection;
                authenticationHeaders().forEach((name, values) -> authenticatedConnection.setRequestProperty(name, values.get(0)));
            }
            status = connection.getResponseCode();
            log.info("[cq-dock] 文件下载接收明文 path={}, fileId={}, httpStatus={}（二进制正文已省略）",
                    path, safeText(fileId), status);
            if (status < 200 || status >= 300) throw new IOException("EUA HTTP download rejected");
            String type = connection.getContentType();
            String encoding = connection.getHeaderField("Content-Encoding");
            if (type != null && type.toLowerCase(Locale.ROOT).contains("json")) throw new IOException("EUA JSON download rejected");
            long length = connection.getContentLengthLong();
            if (length > MAX_DOWNLOAD_BYTES || length == 0) throw new IOException("EUA download size invalid");
            log.info("[cq-dock] 文件下载响应头 path={}, fileId={}, contentType={}, contentEncoding={}, contentLength={}",
                    path, safeText(fileId), safeText(type), safeText(encoding), length);
            String name = null;
            String disposition = connection.getHeaderField("Content-Disposition");
            if (disposition != null) {
                try { name = ContentDisposition.parse(disposition).getFilename(); } catch (IllegalArgumentException ignored) { }
            }
            try (BufferedInputStream input = new BufferedInputStream(connection.getInputStream())) {
                input.mark(1024);
                byte[] prefix = input.readNBytes(1024);
                input.reset();
                log.info("[cq-dock] 文件下载文件头 path={}, fileId={}, headerHex={}",
                        path, safeText(fileId), headHex(prefix));
                String start = new String(prefix, StandardCharsets.UTF_8).replace("\uFEFF", "").trim();
                if (start.startsWith("{") || start.startsWith("[")) throw new IOException("EUA JSON download rejected");
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    count += read;
                    if (count > MAX_DOWNLOAD_BYTES) throw new IOException("EUA download limit exceeded");
                    target.write(buffer, 0, read);
                }
                if (count == 0 || (length >= 0 && count != length)) throw new IOException("EUA incomplete download");
            }
            success = true;
            return name;
        } finally {
            if (connection != null) connection.disconnect();
            log.info("[cq-dock] 文件下载结果 path={}, fileId={}, httpStatus={}, businessCode=不适用, success={}, msg={}, bytes={}, contentType={}, contentEncoding={}",
                    path, safeText(fileId), status, success, success ? "下载完成" : "下载失败", count,
                    safeText(connection == null ? null : connection.getContentType()),
                    safeText(connection == null ? null : connection.getHeaderField("Content-Encoding")));
        }
    }

    private static String headHex(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return "";
        StringBuilder value = new StringBuilder(Math.min(bytes.length, 16) * 2);
        for (int i = 0; i < Math.min(bytes.length, 16); i++) {
            value.append(String.format("%02X", bytes[i] & 0xFF));
        }
        return value.toString();
    }

    private static String inferFileDownloadPath(String pictureListPath) {
        String path = StringUtils.isBlank(pictureListPath) ? "/machineNest/noauth/third/picture/list" : pictureListPath.trim();
        String suffix = "/picture/list";
        if (!path.endsWith(suffix)) {
            throw new IllegalArgumentException("EUA图片列表路径不能推导下载路径，请配置cq-dock.file-download-path");
        }
        return path.substring(0, path.length() - suffix.length()) + "/file/download";
    }

    /**
     * 机场任务下发 POST /machineNest/noauth/third/task/assign_task
     */
    public CqApiResponse assignTask(CqAssignTaskRequest request) {
        CqApiResponse response = post(properties.getAssignTaskPath(), request);
        return response;
    }

    /**
     * 图片列表获取 POST /machineNest/noauth/third/picture/list
     */
    public CqApiResponse pictureList(String taskId) {
        CqTaskIdRequest request = new CqTaskIdRequest();
        request.setTaskId(taskId);
        return post(properties.getPictureListPath(), request, "图片列表获取", taskId);
    }

    /**
     * 任务状态查询 POST /machineNest/noauth/third/task/status
     */
    public CqApiResponse taskStatus(String taskId) {
        CqTaskIdRequest request = new CqTaskIdRequest();
        request.setTaskId(taskId);
        return post(properties.getTaskStatusPath(), request, "任务状态查询", taskId);
    }

    private CqApiResponse post(String path, Object body) {
        return post(path, body, body instanceof CqAssignTaskRequest ? "任务下发" : null, null);
    }

    private CqApiResponse post(String path, Object body, String label, String taskId) {
        CqApiResponse result = new CqApiResponse();
        if (StringUtils.isBlank(properties.getBaseUrl())) {
            log.error("[cq-dock] baseUrl is empty, skip request path={}", path);
            result.setSuccess(false);
            result.setMsg("cq-dock.base-url is empty");
            return result;
        }
        String url = trimSlash(properties.getBaseUrl()) + path;
        boolean assignment = body instanceof CqAssignTaskRequest;
        String businessId = assignment ? ((CqAssignTaskRequest) body).getBusinessId() : null;
        Integer httpStatus = null;
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.putAll(authenticationHeaders());
            CqDockTransportCodec codec = new CqDockTransportCodec(properties);
            String json = codec.request(body, plain -> {
                if (label != null) log.info("[cq-dock] {}发送明文 path={}, taskId={}, businessId={}, payload={}",
                        label, safeText(path), safeText(taskId), safeText(businessId), safePayload(plain));
            }).toJSONString();
            if (label == null) log.info("[cq-dock] POST path={}", safeText(path));
            HttpEntity<String> entity = new HttpEntity<>(json, headers);
            ResponseEntity<String> responseEntity = httpClientTemplate.postForEntity(url, entity, String.class);
            httpStatus = responseEntity.getStatusCodeValue();
            populate(result, decodeResponse(codec, responseEntity.getBody(), label, path, taskId, businessId, httpStatus));
        } catch (RestClientResponseException e) {
            httpStatus = e.getRawStatusCode();
            result.setCode(e.getRawStatusCode());
            result.setMsg("EUA HTTP request failed");
            try {
                JSONObject error = decodeResponse(new CqDockTransportCodec(properties), e.getResponseBodyAsString(),
                        label, path, taskId, businessId, httpStatus);
                if (!Boolean.TRUE.equals(error.get("success"))) populate(result, error);
            } catch (Exception ignored) { /* An HTTP error body need not be JSON or encrypted. */ }
            result.setSuccess(false);
            log.warn("[cq-dock] POST failed path={}, status={}", safeText(path), e.getRawStatusCode());
        } catch (Exception e) {
            log.warn("[cq-dock] POST transport failed path={}, type={}", safeText(path), e.getClass().getSimpleName());
            result.setSuccess(false);
            result.setMsg("EUA加密传输失败");
        }
        if (label != null) {
            JSONObject summary = new JSONObject();
            summary.put("code", result.getCode());
            summary.put("success", result.getSuccess());
            summary.put("message", result.getMsg());
            summary.put("taskId", result.getData() == null ? null : result.getData().get("taskId"));
            if (!assignment) summary.put("data", result.getData());
            log.info("[cq-dock] {}{}结果 path={}, httpStatus={}, taskId={}, businessId={}, businessCode={}, success={}, msg={}, result={}",
                    assignment ? "assignTask result " : "", label, safeText(path), httpStatus, safeText(taskId),
                    safeText(businessId), result.getCode(), result.getSuccess(), safeText(result.getMsg()), safePayload(summary.toJSONString()));
        }
        return result;
    }

    private JSONObject decodeResponse(CqDockTransportCodec codec, String raw, String label,
                                      String path, String taskId, String businessId, Integer httpStatus) {
        return codec.decodeResponse(raw, plain -> {
            if (label != null) log.info("[cq-dock] {}接收明文 path={}, httpStatus={}, taskId={}, businessId={}, payload={}",
                    label, safeText(path), httpStatus, safeText(taskId), safeText(businessId), safePayload(plain));
        });
    }

    private String safePayload(String plain) {
        try {
            Object value = JSON.parse(plain);
            if (!(value instanceof Map) && !(value instanceof List)) throw new IllegalArgumentException();
            redact(value);
            return safeText(JSON.toJSONString(value));
        } catch (RuntimeException ignored) {
            return "非JSON报文，原文已省略，长度=" + (plain == null ? 0 : plain.length());
        }
    }

    private void redact(Object value) {
        if (value instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) value;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey()).toLowerCase(Locale.ROOT).replaceAll("[-_]", "");
                if (key.contains("password") || key.contains("passwd") || key.contains("token")
                        || key.contains("secret") || key.contains("key") || key.contains("authorization")
                        || key.contains("credential") || key.equals("pwd") || key.contains("cookie")
                        || key.equals("auth") || key.equals("authheaders") || key.contains("signature") || key.equals("sign")) {
                    entry.setValue(null);
                } else redact(entry.getValue());
            }
        } else if (value instanceof List) {
            for (Object item : (List<?>) value) redact(item);
        }
    }

    private String safeText(String text) {
        if (text == null) return null;
        for (String credential : new String[]{properties.getAccessKey(), properties.getAccessSecret(), properties.getSm4Key()}) {
            if (StringUtils.isNotBlank(credential)) text = text.replace(credential, "[REDACTED]");
        }
        text = text.replaceAll("(?i)(https?://)[^\\s/\"<>@]+@", "$1[REDACTED]@");
        text = text.replaceAll("(?i)(https?://[^\\s?\"<>#]+)[?#][^\\s\"<>]*", "$1[REDACTED_QUERY]");
        text = text.replaceAll("(?i)((?:[\\w-]*(?:token|password|passwd|secret|signature|credential|authorization|api[_-]?key|access[_-]?key|sm4[_-]?key)|pwd|sign|auth)\\s*[=:]\\s*)[^\\s,;&\"<>]+", "$1[REDACTED]");
        return text.replace("\r", "\\r").replace("\n", "\\n");
    }

    private void populate(CqApiResponse result, JSONObject obj) {
        result.setCode(obj.getInteger("code"));
        result.setMsg(StringUtils.isNotBlank(obj.getString("msg")) ? obj.getString("msg") : obj.getString("message"));
        result.setSuccess(Integer.valueOf(200).equals(result.getCode()) && Boolean.TRUE.equals(obj.get("success")));
        result.setData(obj.getJSONObject("data"));
    }

    private HttpHeaders authenticationHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.set("access_key", properties.getAccessKey());
        headers.set("access_secret", properties.getAccessSecret());
        return headers;
    }

    private String trimSlash(String base) {
        if (base == null) {
            return "";
        }
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }
}
