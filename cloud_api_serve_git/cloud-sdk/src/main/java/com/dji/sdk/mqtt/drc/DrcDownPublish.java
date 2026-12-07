package com.dji.sdk.mqtt.drc;

import com.dji.sdk.mqtt.MqttGatewayPublish;
import com.dji.sdk.mqtt.TopicConst;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * @author sean
 * @version 1.7
 * @date 2023/5/24
 */
@Component
public class DrcDownPublish {

    @Resource
    private MqttGatewayPublish gatewayPublish;

    public static final int DEFAULT_PUBLISH_COUNT = 5;
    private final AtomicLong sequence = new AtomicLong(0);

    public void publish(String sn, String method) {
        this.publish(sn, method, null);
    }

    public void publish(String sn, String method, Object data) {
        this.publish(sn, method, data, DEFAULT_PUBLISH_COUNT);
    }

    public void publish(String sn, String method, Object data, int publishCount) {
        gatewayPublish.publish(topic(sn),
                new TopicDrcRequest<>()
                        .setMethod(method)
                        .setData(Objects.requireNonNullElse(data, java.util.Collections.emptyMap())),
                publishCount);
    }

    public void publishWithSequence(String sn, String method, Long seq, Object data) {
        gatewayPublish.publish(topic(sn), new TopicDrcRequest<>()
                .setSeq(Objects.requireNonNull(seq))
                .setMethod(method)
                .setData(Objects.requireNonNullElse(data, java.util.Collections.emptyMap())));
    }

    public void publishWithSequence(String sn, String method) {
        publishWithSequence(sn, method, sequence.incrementAndGet(), java.util.Collections.emptyMap());
    }

    private String topic(String sn) {
        return TopicConst.THING_MODEL_PRE + TopicConst.PRODUCT + Objects.requireNonNull(sn) + TopicConst.DRC + TopicConst.DOWN;
    }

}
