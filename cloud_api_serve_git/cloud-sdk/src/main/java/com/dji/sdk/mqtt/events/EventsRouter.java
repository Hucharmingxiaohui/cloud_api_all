package com.dji.sdk.mqtt.events;

import com.dji.sdk.common.Common;
import com.dji.sdk.exception.CloudSDKException;
import com.dji.sdk.mqtt.ChannelName;
import com.dji.sdk.mqtt.MqttGatewayPublish;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.integration.dsl.IntegrationFlow;
import org.springframework.integration.dsl.IntegrationFlows;
import org.springframework.integration.mqtt.support.MqttHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;

import javax.annotation.Resource;
import java.io.IOException;
import java.util.Arrays;
import java.util.Objects;

import static com.dji.sdk.mqtt.TopicConst.*;

/**
 * @author sean
 * @version 1.1
 * @date 2022/6/1
 */
@Configuration
public class EventsRouter {

    private static final Logger log = LoggerFactory.getLogger(EventsRouter.class);
    private static final int MAX_RAW_LOG_LENGTH = 2048;

    @Resource
    private MqttGatewayPublish gatewayPublish;

    @Bean
    public IntegrationFlow eventsMethodRouterFlow() {
        return IntegrationFlows
                .from(ChannelName.INBOUND_EVENTS)
                .transform(Message.class, source -> {
                    byte[] payload = (byte[]) source.getPayload();
                    String topic = String.valueOf(source.getHeaders().get(MqttHeaders.RECEIVED_TOPIC));
                    String from = topic.substring((THING_MODEL_PRE + PRODUCT).length(), topic.indexOf(EVENTS_SUF));
                    try {
                        return parseEvent(payload, from);
                    } catch (IOException e) {
                        throw new CloudSDKException(e);
                    } catch (RuntimeException e) {
                        // 不能因为某条事件字段/编码不合法就把整条事件丢掉：保留原文并尽量恢复，
                        // 让后续媒体上传链路继续推进（此前会直接抛异常，整条事件被丢弃）。
                        log.warn("事件解析失败，尝试按原文恢复处理: topic={}, from={}, method={}, error={}, raw={}",
                                topic, from, extractMethod(payload), e.getMessage(), abbreviate(decodeUtf8Lenient(payload)));
                        return recoverEvent(payload, from, e);
                    }
                }, null)
                .<TopicEventsRequest, EventsMethodEnum>route(
                        response -> EventsMethodEnum.find(response.getMethod()),
                        mapping ->
                                Arrays.stream(EventsMethodEnum.values()).forEach(
                                methodEnum -> mapping.channelMapping(methodEnum, methodEnum.getChannelName())))
                .get();
    }

    private TopicEventsRequest parseEvent(byte[] payload, String from) throws IOException {
        String text = decodeUtf8Lenient(payload);
        TopicEventsRequest data = Common.getObjectMapper().readValue(text, TopicEventsRequest.class);
        data.setFrom(from);
        EventsMethodEnum methodEnum = EventsMethodEnum.find(data.getMethod());
        Object dataObj = data.getData();
        if (dataObj != null && methodEnum != EventsMethodEnum.UNKNOWN) {
            try {
                data.setData(Common.getObjectMapper().convertValue(dataObj, methodEnum.getClassType()));
            } catch (RuntimeException convertFailure) {
                // 编码已修复但个别字段类型不合法（例如枚举新增值）时，不要丢掉整条事件，
                // 保留原始 data 继续走后续路由，并记录原文便于排查。
                log.warn("事件字段转换失败，保留原始data继续处理: from={}, method={}, error={}, raw={}",
                        from, data.getMethod(), convertFailure.getMessage(), abbreviate(text));
            }
        }
        return data;
    }

    /**
     * 解析失败时的兜底：尽量提取 method/gateway/bid/tid，丢弃有问题的 data 后重新进入事件路由，
     * 保证事件本身不会被整条吞掉；同时记录完整原文，便于人工核查或后续统计。
     */
    @SuppressWarnings("unchecked")
    private TopicEventsRequest recoverEvent(byte[] payload, String from, RuntimeException cause) {
        String text = decodeUtf8Lenient(payload);
        TopicEventsRequest data = new TopicEventsRequest();
        try {
            JsonNode root = Common.getObjectMapper().readTree(text);
            if (root != null) {
                data.setMethod(root.path("method").asText(null));
                data.setBid(root.path("bid").asText(null));
                data.setTid(root.path("tid").asText(null));
                if (root.has("timestamp")) {
                    data.setTimestamp(root.path("timestamp").asLong());
                }
                data.setNeedReply(root.path("need_reply").asBoolean(false));
            }
        } catch (Exception parseFailure) {
            log.error("事件原文无法恢复解析，按未知事件保留: from={}, error={}, raw={}",
                    from, parseFailure.getMessage(), abbreviate(text));
        }
        data.setFrom(from);
        String method = data.getMethod();
        if (method == null || method.isEmpty()) {
            data.setMethod("");
        }
        if (data.getData() == null && method != null && !method.isEmpty()) {
            // 无法恢复 data 结构时尽量保留原始 data 节点，供下游按原始结构处理；
            // 若连原始节点都没有，给出空对象占位同时记录原文，避免整条事件被丢弃。
            try {
                JsonNode root = Common.getObjectMapper().readTree(text);
                JsonNode dataNode = root == null ? null : root.get("data");
                if (dataNode != null && !dataNode.isNull()) {
                    data.setData(Common.getObjectMapper().convertValue(dataNode, Object.class));
                } else {
                    data.setData(java.util.Collections.emptyMap());
                }
            } catch (Exception ignored) {
                data.setData(java.util.Collections.emptyMap());
            }
        }
        return data;
    }

    private static String extractMethod(byte[] payload) {
        try {
            JsonNode node = Common.getObjectMapper().readTree(decodeUtf8Lenient(payload));
            return node == null ? "unknown" : node.path("method").asText("unknown");
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= MAX_RAW_LOG_LENGTH ? text : text.substring(0, MAX_RAW_LOG_LENGTH) + "...(truncated)";
    }

    /**
     * 机场回传的媒体文件名含中文时，个别固件会按字节截断 UTF-8 多字节字符，
     * 严格解码会抛 "Invalid UTF-8 middle byte" 并丢弃整条事件（media_download_track 丢失导致上传计数一直为 0）。
     * 这里只把非法字节替换为替换字符，JSON 结构与字段解析保持原样，避免丢掉整个事件。
     */
    static String decodeUtf8Lenient(byte[] payload) {
        java.nio.charset.CharsetDecoder decoder = java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE);
        try {
            return decoder.decode(java.nio.ByteBuffer.wrap(payload)).toString();
        } catch (java.nio.charset.CharacterCodingException e) {
            return new String(payload, java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    @Bean
    public IntegrationFlow replySuccessEvents() {
        return IntegrationFlows
                .from(ChannelName.OUTBOUND_EVENTS)
                .handle(this::publish)
                .nullChannel();

    }

    private TopicEventsResponse publish(TopicEventsResponse request, MessageHeaders headers) {
        if (Objects.isNull(request) || Objects.isNull(request.getData())) {
            return null;
        }
        gatewayPublish.publishReply(request, headers);
        return request;
    }

}
