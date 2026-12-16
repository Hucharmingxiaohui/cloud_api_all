package com.dji.sample.manage.model.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.annotation.PostConstruct;
import java.io.IOException;
import java.io.InputStream;

/**
 * @author sean
 * @version 1.1
 * @date 2022/7/7
 */
@Slf4j
@Component
public class HmsJsonUtil {

    private static ObjectMapper mapper;

    @Autowired
    public void setMapper(ObjectMapper mapper) {
        HmsJsonUtil.mapper = mapper;
    }

    private static JsonNode nodes;

    private HmsJsonUtil(){

    }

    @PostConstruct
    private void loadJsonFile() {
        try (InputStream inputStream = new ClassPathResource("hms.json").getInputStream()){
            nodes = mapper.readTree(inputStream);
        } catch (IOException e) {
            log.error("hms.json failed to load.");
            e.printStackTrace();
        }
    }

    public static HmsMessage get(String key) {
        JsonNode node = findNode(key);
        if (node == null) {
            return new HmsMessage();
        }
        // 统一后的字典是扁平结构 {"code":"中文"}，历史格式是 {"code":{"zh":..,"en":..}}，两种都要兼容
        if (node.isTextual()) {
            HmsMessage message = new HmsMessage();
            message.setZh(node.asText());
            return message;
        }
        return mapper.convertValue(node, HmsMessage.class);
    }

    /**
     * hms.json 中的条目并非都带 _in_the_sky 变体，而 DeviceHmsServiceImpl 会按飞行状态拼接后缀，
     * 直接精确匹配会大量落到"未知错误（code_in_the_sky）"。查不到时去掉后缀回退到基础错误码。
     */
    private static JsonNode findNode(String key) {
        if (!StringUtils.hasText(key)) {
            return null;
        }
        JsonNode node = nodes.get(key);
        if (node != null) {
            return node;
        }
        // 仅在错误码主干（最后一个 0x 段）之后逐级去后缀，避免截断到 fpv_tip / dock_tip
        int floor = baseEnd(key);
        int cut = key.lastIndexOf('_');
        while (cut >= floor) {
            key = key.substring(0, cut);
            node = nodes.get(key);
            if (node != null) {
                return node;
            }
            if (cut == floor) {
                break;
            }
            cut = key.lastIndexOf('_');
        }
        return null;
    }

    /**
     * 错误码主干结束下标，例如 fpv_tip_0x1A420BC6_in_the_sky 返回 18（即 0x1A420BC6 之后）。
     * 无 0x 段时返回整个长度，表示不允许截断。
     */
    private static int baseEnd(String key) {
        int hex = key.indexOf("0x");
        if (hex < 0) {
            return key.length();
        }
        int cursor = hex + 2;
        while (cursor < key.length() && Character.digit(key.charAt(cursor), 16) >= 0) {
            cursor++;
        }
        return cursor;
    }
}
