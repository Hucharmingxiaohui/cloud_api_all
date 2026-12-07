package com.dji.sample.component.mqtt.config;

import com.auth0.jwt.JWT;
import com.dji.sample.common.util.JwtUtil;
import com.dji.sample.component.mqtt.model.MqttClientOptions;
import com.dji.sample.component.mqtt.model.MqttProtocolEnum;
import com.dji.sample.component.mqtt.model.MqttUseEnum;
import com.dji.sdk.cloudapi.control.DrcModeMqttBroker;
import lombok.Data;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.integration.mqtt.core.DefaultMqttPahoClientFactory;
import org.springframework.integration.mqtt.core.MqttPahoClientFactory;
import org.springframework.util.StringUtils;

import java.util.Map;

/**
 *
 * @author sean.zhou
 * @date 2021/11/10
 * @version 0.1
 */
@Configuration
@Data
@ConfigurationProperties
public class MqttPropertyConfiguration {

    private static Map<MqttUseEnum, MqttClientOptions> mqtt;
    private static String dockDrcAddress;
    private static boolean dockDrcTls;

    @Value("${drc.dock.address:}")
    void setDockDrcAddress(String address) {
        dockDrcAddress = address.trim();
    }

    @Value("${drc.dock.enable-tls:false}")
    void setDockDrcTls(boolean tls) {
        dockDrcTls = tls;
    }

    public void setMqtt(Map<MqttUseEnum, MqttClientOptions> mqtt) {
        MqttPropertyConfiguration.mqtt = mqtt;
    }

    /**
     * Get the configuration options of the basic link of the mqtt client.
     * @return
     */
    static MqttClientOptions getBasicClientOptions() {
        if (!mqtt.containsKey(MqttUseEnum.BASIC)) {
            throw new Error("Please configure the basic mqtt connection parameters first, otherwise application cannot be started.");
        }
        return mqtt.get(MqttUseEnum.BASIC);
    }

    /**
     * Get the mqtt address of the basic link.
     * @return
     */
    public static String getBasicMqttAddress() {
        return getMqttAddress(getBasicClientOptions());
    }

    /**
     * Get the configuration options of the custom link of the mqtt client.
     * @return
     */
    static MqttClientOptions getCustomClientOptions() {
        if (!mqtt.containsKey(MqttUseEnum.CUSTOM)) {
            throw new RuntimeException("Please configure the custom mqtt connection parameters first.");
        }
        return mqtt.get(MqttUseEnum.CUSTOM);
    }

    /**
     * Get the mqtt address of the custom link.
     * @return
     */
    public static String getCustomMqttAddress() {
        return getMqttAddress(getCustomClientOptions());
    }

    /**
     * Splice the mqtt address according to the parameters of different clients.
     * @param options
     * @return
     */
    private static String getMqttAddress(MqttClientOptions options) {
        StringBuilder addr = new StringBuilder()
                .append(options.getProtocol().getProtocolAddr())
                .append(options.getHost().trim())
                .append(":")
                .append(options.getPort());
        if ((options.getProtocol() == MqttProtocolEnum.WS || options.getProtocol() == MqttProtocolEnum.WSS)
                && StringUtils.hasText(options.getPath())) {
            addr.append(options.getPath());
        }
        return addr.toString();
    }

    /**
     * Get the connection parameters of the mqtt client of the drc link.
     * @param clientId
     * @param username
     * @param ttlSeconds The validity period of the token in seconds.
     * @param map   Custom data added in token.
     * @return
     */
    public static DrcModeMqttBroker getMqttBrokerWithDrc(String clientId, String username, Long ttlSeconds, Map<String, ?> map) {
        MqttClientOptions options = mqtt.get(MqttUseEnum.DRC);
        if (options == null) {
            throw new RuntimeException("Please configure the drc link parameters of mqtt in the backend configuration file first.");
        }
        if (options.getProtocol() != MqttProtocolEnum.WS && options.getProtocol() != MqttProtocolEnum.WSS) {
            throw new IllegalStateException("mqtt.DRC requires WS or WSS for the browser.");
        }
        if (!StringUtils.hasText(options.getHost()) || options.getPort() == null
                || options.getPort() < 1 || options.getPort() > 65535
                || !StringUtils.hasText(options.getPath()) || !options.getPath().startsWith("/")) {
            throw new IllegalStateException("Invalid MQTT DRC WebSocket endpoint configuration.");
        }
        return createDrcBroker(getMqttAddress(options), options.getProtocol() == MqttProtocolEnum.WSS,
                clientId, username, ttlSeconds, map);
    }

    public static DrcModeMqttBroker getDockDrcBroker(String clientId, String username, long ttlSeconds, Map<String, ?> claims) {
        if (!StringUtils.hasText(dockDrcAddress)) {
            return getMqttBrokerWithDrc(clientId, username, ttlSeconds, claims);
        }
        if (!dockDrcAddress.matches("[A-Za-z0-9.-]+:[0-9]{1,5}")) {
            throw new IllegalStateException("drc.dock.address must be a hostname or IPv4 address followed by a port.");
        }
        int port = Integer.parseInt(dockDrcAddress.substring(dockDrcAddress.lastIndexOf(':') + 1));
        if (port < 1 || port > 65535) {
            throw new IllegalStateException("Invalid port in drc.dock.address.");
        }
        return createDrcBroker(dockDrcAddress, dockDrcTls, clientId, username, ttlSeconds, claims);
    }

    private static DrcModeMqttBroker createDrcBroker(String address, boolean tls, String clientId, String username,
                                                    long ttlSeconds, Map<String, ?> map) {
        if (ttlSeconds < 1800 || ttlSeconds > 86400) {
            throw new IllegalArgumentException("DRC TTL must be between 1800 and 86400 seconds.");
        }
        String token = JwtUtil.createToken(map, Math.multiplyExact(ttlSeconds, 1000L), JwtUtil.algorithm, null, null);

        return new DrcModeMqttBroker()
                .setAddress(address)
                .setUsername(username)
                .setClientId(clientId)
                .setExpireTime(JWT.decode(token).getExpiresAt().toInstant().getEpochSecond())
                .setPassword(token)
                .setEnableTls(tls);
    }


    @Bean
    public MqttConnectOptions mqttConnectOptions() {
        MqttClientOptions customizeOptions = getBasicClientOptions();
        MqttConnectOptions mqttConnectOptions = new MqttConnectOptions();
        mqttConnectOptions.setServerURIs(new String[]{ getBasicMqttAddress() });
        mqttConnectOptions.setUserName(customizeOptions.getUsername());
        mqttConnectOptions.setPassword(StringUtils.hasText(customizeOptions.getPassword()) ?
                customizeOptions.getPassword().toCharArray() : new char[0]);
        mqttConnectOptions.setAutomaticReconnect(true);
        mqttConnectOptions.setKeepAliveInterval(10);
        return mqttConnectOptions;
    }

    @Bean
    public MqttPahoClientFactory mqttClientFactory() {
        DefaultMqttPahoClientFactory factory = new DefaultMqttPahoClientFactory();
        factory.setConnectionOptions(mqttConnectOptions());
        return factory;
    }

    @Bean
    public MqttConnectOptions customMqttConnectOptions() {
        MqttClientOptions customizeOptions = getCustomClientOptions();
        MqttConnectOptions mqttConnectOptions = new MqttConnectOptions();
        mqttConnectOptions.setServerURIs(new String[]{ getCustomMqttAddress() });
        mqttConnectOptions.setUserName(customizeOptions.getUsername());
        mqttConnectOptions.setPassword(StringUtils.hasText(customizeOptions.getPassword()) ?
                customizeOptions.getPassword().toCharArray() : new char[0]);
        mqttConnectOptions.setAutomaticReconnect(true);
        mqttConnectOptions.setKeepAliveInterval(10);
        return mqttConnectOptions;
    }

    @Bean
    public MqttPahoClientFactory customMqttClientFactory() {
        DefaultMqttPahoClientFactory factory = new DefaultMqttPahoClientFactory();
        factory.setConnectionOptions(customMqttConnectOptions());
        return factory;
    }
}
