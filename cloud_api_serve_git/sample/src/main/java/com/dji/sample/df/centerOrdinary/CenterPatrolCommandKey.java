package com.dji.sample.df.centerOrdinary;

import com.alibaba.fastjson.JSON;
import com.dji.sample.center.v2022.command.base.PatrolHostCommandSimple;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import org.springframework.util.StringUtils;

public final class CenterPatrolCommandKey {
    private CenterPatrolCommandKey() { }
    public static String from(PatrolHostCommandSimple c) {
        if (!StringUtils.hasText(c.getTime()) || !StringUtils.hasText(c.getSendCode())) return null;
        try {
            String identity = JSON.toJSONString(Arrays.asList(c.getSendCode(), c.getReceiveCode(), c.getType(), c.getCode(), c.getCommand(), c.getTime()));
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));
            StringBuilder key = new StringBuilder();
            for (byte b : hash) key.append(String.format("%02x", b & 255));
            return key.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
