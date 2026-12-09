package com.dji.sample.df.cqDockDf.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.JSONArray;
import com.dji.sample.center.utils.DateUtils;
import com.dji.sample.center.v2022.command.base.PatrolHostCommand;
import com.dji.sample.center.v2022.command.upload.*;
import com.dji.sample.center.v2022.handler.PatrolHostSocketClient;
import com.dji.sample.df.cqDockDf.dao.CqDockUavMonitoringMapper;
import com.dji.sample.df.cqDockDf.model.entity.CqDockUavMonitoringEntity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.*;

@Service
@Slf4j
public class CqEuaTcpReportService {
    private static final long FALLBACK_INTERVAL_SECONDS = 300L;
    private final CqDockUavMonitoringMapper monitoring;
    private final CqEuaDeviceBindingService bindings;

    public CqEuaTcpReportService(CqDockUavMonitoringMapper monitoring, CqEuaDeviceBindingService bindings) {
        this.monitoring = monitoring;
        this.bindings = bindings;
    }

    public void send(String type, String sendCode, String receiveCode, PatrolHostSocketClient client) {
        send(type, sendCode, receiveCode, client, null);
    }

    /**
     * intervalSeconds 为上级注册响应下发的上报间隔，用于判定下级心跳是否超时。
     */
    public void send(String type, String sendCode, String receiveCode, PatrolHostSocketClient client, Integer intervalSeconds) {
        Class itemClass;
        switch (type) {
            case "2": itemClass = UavHostRunDataItem.class; break;
            case "1": itemClass = UavHostStatusDataItem.class; break;
            case "10004": itemClass = UavNestDataItem.class; break;
            case "20001": itemClass = UavNestStatusDataItem.class; break;
            case "21": itemClass = UavHostEnvItem.class; break;
            default: throw new IllegalArgumentException("不支持的EUA上报类型");
        }
        long now = System.currentTimeMillis();
        for (PatrolHostCommand command : build(type, now, timeoutMillis(intervalSeconds))) {
            command.setSendCode(sendCode);
            command.setReceiveCode(receiveCode);
            log.info("【EUA分站TCP上报】类型={}，变电站编码={}，数据项数={}", type, command.getCode(), command.getItems().getItem().size());
            client.sendCommand(command, itemClass);
        }
    }

    public List<PatrolHostCommand> build(String type) {
        return build(type, System.currentTimeMillis(), timeoutMillis(null));
    }

    public List<PatrolHostCommand> build(String type, long now, long heartbeatTimeoutMillis) {
        boolean drone = "2".equals(type) || "1".equals(type) || "21".equals(type);
        String deviceType = drone ? "drone" : "dock";
        String column = drone ? "drone_sn" : "dock_sn";
        List<CqDockUavMonitoringEntity> rows = monitoring.selectList(new QueryWrapper<CqDockUavMonitoringEntity>()
                .select("id", column, "update_time", "horizontal_speed", "flight_distance", "battery_level", "vertical_speed", "home_distance", "flight_height", "total_flight_time", "communication_status", "fault_alarm", "operation_status", "drone_mode_code", "nest_door_status", "nest_platform_status", "nest_charge_status", "nest_voltage", "nest_temperature", "nest_humidity", "ambient_temperature", "wind_speed", "rainfall", "drone_raw_data", "dock_raw_data")
                .isNotNull(column).ne(column, "").orderByDesc("update_time", "id"));
        Set<String> seen = new HashSet<>();
        Map<String, PatrolHostCommand> commands = new LinkedHashMap<>();
        for (CqDockUavMonitoringEntity row : rows) {
            String sn = drone ? row.getDroneSn() : row.getDockSn();
            if (!StringUtils.hasText(sn) || !seen.add(sn)) continue;
            String code = bindings.stationCode(deviceType, sn);
            if (!StringUtils.hasText(code)) {
                log.warn("【EUA分站TCP上报】设备未绑定变电站编码，跳过上报：设备类型={}，SN={}", deviceType, sn);
                continue;
            }
            PatrolHostCommand command = commands.computeIfAbsent(code, key -> {
                PatrolHostCommand result = new PatrolHostCommand(); result.setCode(key); result.setType(type); return result;
            });
            addItems(command, type, sn, row, now, heartbeatTimeoutMillis);
        }
        commands.values().removeIf(command -> command.getItems() == null || command.getItems().getItem().isEmpty());
        return new ArrayList<>(commands.values());
    }

    private void addItems(PatrolHostCommand command, String type, String sn, CqDockUavMonitoringEntity row,
            long now, long heartbeatTimeoutMillis) {
        JSONObject droneOsd = osd(row.getDroneRawData(), "osdDockDrone");
        JSONObject dockOsd = osd(row.getDockRawData(), "osdDock");
        if ("2".equals(type)) {
            // 57号文Type2：1水平速度、2累计里程、3电量、4垂直速度；5飞行距离无明确来源，不拿距Home点距离替代。
            // 6为EUA源绝对高度，7为累计飞行时长；8/9/10分别为云台俯仰/横滚/偏航角，EUA接口字段存在，无值时保留空Item。
            // 已支持的接口字段即使本次为空也保留Item；EUA接口没有明确可对应到57号文5“飞行距离”的字段，不发送。
            JSONObject payload = singlePayload(droneOsd);
            String[] values = {row.getHorizontalSpeed(), row.getFlightDistance(), row.getBatteryLevel(), row.getVerticalSpeed(),
                    null, row.getFlightHeight(), row.getTotalFlightTime(), null, null, null};
            if (payload != null) {
                values[7] = payload.getString("gimbalPitch");
                values[8] = payload.getString("gimbalRoll");
                values[9] = payload.getString("gimbalYaw");
            }
            String[] units = {"m/s", "m", "%", "m/s", "m", "m", "s", "°", "°", "°"};
            for (int i = 0; i < values.length; i++) {
                if (i == 4) continue;
                UavHostRunDataItem item = new UavHostRunDataItem();
                item.setPatroldevice_code(sn); item.setPatroldevice_name(sn); item.setTime(DateUtils.getNowDateTimeStr());
                item.setType(String.valueOf(i + 1)); item.setValue(value(values[i])); item.setUnit(units[i]); item.setValue_unit(withUnit(values[i], units[i])); command.addItem(item);
            }
        } else if ("1".equals(type)) {
            // 57号文Type1：1低电量(本地阈值30%)、2通信异常、21故障报警、41运行状态、201飞行状态。
            // 不再把全部非零modeCode视为巡视；控制模式61/控制权81没有可靠来源，暂不上报。
            String[] values = {batteryStatus(row.getBatteryLevel()), communicationStatus(row, now, heartbeatTimeoutMillis), binary(row.getFaultAlarm()), operationStatus(row.getDroneModeCode()), flightStatus(row.getDroneModeCode())};
            String[] types = {"1", "2", "21", "41", "201"};
            for (int i = 0; i < values.length; i++) {
                UavHostStatusDataItem item = new UavHostStatusDataItem();
                item.setPatroldevice_code(sn); item.setPatroldevice_name(sn); item.setTime(DateUtils.getNowDateTimeStr());
                item.setType(types[i]); item.setValue(value(values[i])); item.setUnit(""); item.setValue_unit(""); command.addItem(item);
            }
        } else if ("10004".equals(type)) {
            // 57号文Type10004：5舱内温度、6舱内湿度。workingVoltage是机场工作电压，不冒充4电池电压。
            // 1电池电量/2电池使用状态/3电池状态：EUA接口有电池字段，但属于无人机电池或备用电源，不能无依据归为机巢电池。
            // 4电池电压：EUA只有机巢工作电压，不冒充电池电压；上述接口项保留空Item，符合规范占位要求。
            String[] values = {null, null, null, null, row.getNestTemperature(), row.getNestHumidity()};
            String[] units = {"", "", "", "V", "°C", "%RH"};
            for (int i = 0; i < values.length; i++) {
                UavNestDataItem item = new UavNestDataItem(); item.setNest_code(sn); item.setNest_name(sn); item.setModule_no("");
                item.setType(String.valueOf(i + 1)); item.setValue(value(values[i])); item.setUnit(units[i]); item.setValue_unit(withUnit(values[i], units[i])); command.addItem(item);
            }
        } else if ("20001".equals(type)) {
            // 57号文Type20001：1运行状态、2舱门、3平台、4充电、5空调状态。EUA接口有dock.modeCode/airConditionerState，
            // 但枚举定义与57号文0/1/2等定义不同，不建立无依据的映射；接口项保留空Item。
            String[] values = {row.getNestDoorStatus(), row.getNestPlatformStatus(), row.getNestChargeStatus()};
            String[] types = {"1", "2", "3", "4", "5"};
            String[] report = {null, nestDoorStatus(values[0]), nestPlatformStatus(values[1]), nestChargeStatus(values[2]), null};
            for (int i = 0; i < types.length; i++) {
                UavNestStatusDataItem item = new UavNestStatusDataItem(); item.setNest_code(sn); item.setNest_name(sn); item.setModule_no("");
                item.setType(types[i]); item.setTime(DateUtils.getNowDateTimeStr()); item.setValue(value(report[i])); item.setUnit(""); item.setValue_unit(""); command.addItem(item);
            }
        } else if ("21".equals(type)) {
            // 57号文Type21：1环境温度、3机巢风速、4降雨原值；设备身份使用关联无人机，适配上级识别。
            // 5风向来自同一关联无人机的osdDockDrone.windDirection；与1/3/4机巢传感器来源不同。
            // 舱内humidity不是环境湿度；2环境湿度、6气压无等价接口字段，不发送。
            String rain = dockOsd.getString("rainfall");
            String[] values = {row.getAmbientTemperature(), row.getWindSpeed(), rain, windDirection(droneOsd.getString("windDirection"))};
            String[] types = {"1", "3", "4", "5"}; String[] units = {"°C", "m/s", "", ""};
            for (int i = 0; i < values.length; i++) {
                UavHostEnvItem item = new UavHostEnvItem(); item.setPatroldevice_code(sn); item.setPatroldevice_name(sn); item.setTime(DateUtils.getNowDateTimeStr());
                item.setType(types[i]); item.setValue(value(values[i])); item.setUnit(units[i]); item.setValue_unit(withUnit(values[i], units[i])); command.addItem(item);
            }
        }
    }

    private static JSONObject osd(String raw, String key) {
        try {
            JSONObject root = JSONObject.parseObject(raw);
            JSONObject data = root == null ? null : root.getJSONObject(key);
            return data == null ? new JSONObject() : data;
        } catch (RuntimeException e) {
            log.warn("【EUA分站TCP上报】原始监控数据解析失败，跳过依赖原文的字段：节点={}", key);
            return new JSONObject();
        }
    }

    private static JSONObject singlePayload(JSONObject osd) {
        JSONArray payload = osd.getJSONArray("payload");
        return payload != null && payload.size() == 1 ? payload.getJSONObject(0) : new JSONObject();
    }

    private static String binary(String value) {
        return "0".equals(value) || "1".equals(value) ? value : null;
    }

    /**
     * 57号文Type1 type=2：0正常、1异常。下级MQTT持续上报即视为在线，
     * 超时时间取上级下发的上报间隔的2倍，避免单次抖动把设备判成离线。
     */
    static String communicationStatus(CqDockUavMonitoringEntity row, long now, long timeoutMillis) {
        if (row == null || row.getUpdateTime() == null) return "1";
        long age = now - row.getUpdateTime().getTime();
        // update_time 为入库时间，最多允许 60 秒时钟偏差。
        if (age < -60_000L) age = 0;
        return age <= timeoutMillis ? "0" : "1";
    }

    static long timeoutMillis(Integer intervalSeconds) {
        long seconds = intervalSeconds == null || intervalSeconds <= 0 ? FALLBACK_INTERVAL_SECONDS : intervalSeconds;
        return seconds * 2 * 1000L;
    }

    private static String windDirection(String value) {
        // EUA的1~8是方位枚举，不是角度；57号文value为字符串，按接口定义转为实际方位。
        if (value == null) return null;
        switch (value) {
            case "1": return "正北";
            case "2": return "东北";
            case "3": return "东";
            case "4": return "东南";
            case "5": return "南";
            case "6": return "西南";
            case "7": return "西";
            case "8": return "西北";
            default: return null;
        }
    }

    private static String nestDoorStatus(String value) {
        return binary(value);
    }

    private static String nestPlatformStatus(String value) {
        return binary(value);
    }

    private static String nestChargeStatus(String value) {
        return "0".equals(value) || "1".equals(value) || "2".equals(value) ? value : null;
    }

    private static String operationStatus(Integer mode) {
        if (mode == null) return null;
        if (mode == 0) return "1"; // 待机 -> 空闲
        if (mode == 5 || mode == 21) return "2"; // 航线飞行/进离场航线飞行 -> 巡视
        return null;
    }

    private static String flightStatus(Integer mode) {
        if (mode == null) return null;
        switch (mode) {
            case 0: return "1"; // 待机 -> 待命
            case 1: case 2: return "2"; // 起飞准备/准备完毕 -> 准备起飞
            case 4: case 5: case 6: case 7: case 8: case 21: return "3"; // 自动起飞、航线/拍照/跟随/避让、进离场航线 -> 飞行中
            case 9: return "4"; // 自动返航 -> 返航
            case 10: case 11: case 12: return "5"; // 自动/强制/三桨叶降落 -> 着陆
            default: return null; // 手动/摇杆模式不能证明已离地；升级、未连接等不推断飞行状态
        }
    }

    private static String value(String value) { return StringUtils.hasText(value) ? value : ""; }
    private static String withUnit(String value, String unit) { return StringUtils.hasText(value) ? value + unit : ""; }
    private static String batteryStatus(String value) {
        try { return new BigDecimal(value).compareTo(new BigDecimal("30")) < 0 ? "1" : "0"; }
        catch (RuntimeException e) { return ""; }
    }
}
