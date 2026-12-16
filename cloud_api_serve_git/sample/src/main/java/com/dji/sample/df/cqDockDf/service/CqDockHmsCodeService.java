package com.dji.sample.df.cqDockDf.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.annotation.PostConstruct;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * HMS 错误码中文释义。错误码来自产品侧 HMS 表，机场上报的 message 字段常为空或只有错误码，
 * 页面因此显示"未知错误"。启动时一次性加载到内存，按"完整码 -> 去掉状态后缀的基码"逐级查找。
 */
@Service
@Slf4j
public class CqDockHmsCodeService {

    private static final String RESOURCE = "hms.json";

    private Map<String, String> zhMessages = Collections.emptyMap();

    @PostConstruct
    void load() {
        try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
            Map<String, String> loaded = new ObjectMapper()
                    .readValue(in, new TypeReference<Map<String, String>>() {});
            zhMessages = Collections.unmodifiableMap(new HashMap<>(loaded));
            log.info("[cq-dock][hms-code] 已加载错误码 {} 条", zhMessages.size());
        } catch (Exception e) {
            log.error("[cq-dock][hms-code] 加载 {} 失败，HMS 中文释义不可用", RESOURCE, e);
        }
    }

    /**
     * 机场会在错误码后拼状态后缀（如 fpv_tip_0x1A420BC6_in_the_sky），表中只有基码。
     * 完整码查不到时逐级去掉末尾后缀重试：fpv_tip_0x1A420BC6_in_the_sky -> fpv_tip_0x1A420BC6。
     * 错误码本身以 fpv_tip_0x / dock_tip_0x 这类前缀开头，前缀内的下划线不参与截断。
     */
    public String resolve(String code) {
        if (!StringUtils.hasText(code)) {
            return null;
        }
        String exact = zhMessages.get(code);
        if (exact != null) {
            return exact;
        }
        int floor = baseEnd(code);
        String candidate = code;
        int cut = candidate.lastIndexOf('_');
        while (cut >= floor) {
            candidate = candidate.substring(0, cut);
            String hit = zhMessages.get(candidate);
            if (hit != null) {
                return hit;
            }
            if (cut == floor) {
                break;
            }
            cut = candidate.lastIndexOf('_');
        }
        return null;
    }

    /** 已加载的错误码集合，供自检使用。 */
    public Set<String> codes() {
        return zhMessages.keySet();
    }

    /**
     * 返回错误码主干的结束下标，作为截断下限，保证不会把主干的十六进制段截掉。
     * 主干取最后一个以 0x 开头的段（如 fpv_tip_0x1A420BC6 的 0x1A420BC6）；
     * 没有 0x 段时不允许截断，返回整个长度。
     */
    private static int baseEnd(String code) {
        int start = code.indexOf('_');
        while (start >= 0) {
            int next = code.indexOf('_', start + 1);
            String segment = code.substring(start + 1, next < 0 ? code.length() : next);
            if (segment.startsWith("0x") && segment.length() > 2) {
                return start + 1 + segment.length();
            }
            start = next;
        }
        return code.length();
    }
}
