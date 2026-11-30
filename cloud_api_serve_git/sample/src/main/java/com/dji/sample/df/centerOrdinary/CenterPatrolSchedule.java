package com.dji.sample.df.centerOrdinary;

import com.dji.sample.center.v2022.command.control.CenterTaskCommandItem;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.util.StringUtils;

/** 协议日历时间一律使用北京时间，不依赖服务器默认时区。 */
public final class CenterPatrolSchedule {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withResolverStyle(ResolverStyle.STRICT);
    private final CenterTaskCommandItem command;
    private final boolean cycle;
    private final Set<Integer> months, weeks;
    private final LocalDateTime start, end, invalidStart, invalidEnd;
    private final LocalTime time;

    public CenterPatrolSchedule(CenterTaskCommandItem c) {
        command = c;
        boolean fixed = has(c.getFixed_start_time());
        cycle = any(c.getCycle_month(), c.getCycle_week(), c.getCycle_execute_time(), c.getCycle_start_time(), c.getCycle_end_time());
        boolean interval = any(c.getInterval_number(), c.getInterval_type(), c.getInterval_execute_time(), c.getInterval_start_time(), c.getInterval_end_time());
        if ((fixed ? 1 : 0) + (cycle ? 1 : 0) + (interval ? 1 : 0) != 1)
            throw new IllegalArgumentException("fixed/cycle/interval执行方式必须且只能填写一种；type不是执行方式");
        if (interval) throw new IllegalArgumentException("暂不支持interval间隔执行方式");
        if (has(c.getInvalid_start_time()) != has(c.getInvalid_end_time())) throw new IllegalArgumentException("invalid起止时间必须成对填写");
        invalidStart = has(c.getInvalid_start_time()) ? date(c.getInvalid_start_time()) : null;
        invalidEnd = has(c.getInvalid_end_time()) ? date(c.getInvalid_end_time()) : null;
        if (invalidStart != null && invalidStart.isAfter(invalidEnd)) throw new IllegalArgumentException("invalid开始不得晚于结束");
        if (cycle) {
            months = numbers(c.getCycle_month(), 12, "cycle_month");
            weeks = numbers(c.getCycle_week(), 7, "cycle_week");
            start = date(c.getCycle_start_time()); end = date(c.getCycle_end_time());
            if (start.isAfter(end)) throw new IllegalArgumentException("cycle开始不得晚于结束");
            try {
                time = LocalTime.parse(c.getCycle_execute_time(), TIME);
                if (!time.format(TIME).equals(c.getCycle_execute_time())) throw new IllegalArgumentException();
            } catch (Exception e) { throw new IllegalArgumentException("cycle_execute_time必须为严格HH:mm:ss"); }
        } else {
            start = date(c.getFixed_start_time()); end = start; time = start.toLocalTime();
            months = Collections.emptySet(); weeks = Collections.emptySet();
        }
    }
    private static boolean has(String s) { return StringUtils.hasText(s); }
    private static boolean any(String... values) { return Arrays.stream(values).anyMatch(CenterPatrolSchedule::has); }
    private static Set<Integer> numbers(String text, int max, String field) {
        if (text == null || !text.matches("[0-9]+(,[0-9]+)*")) throw new IllegalArgumentException(field + "必填且为非空逗号分隔整数");
        Set<Integer> result = new TreeSet<>();
        for (String part : text.split(",")) {
            int n;
            try { n = Integer.parseInt(part); } catch (NumberFormatException e) { throw new IllegalArgumentException(field + "超出范围"); }
            if (n < 1 || n > max) throw new IllegalArgumentException(field + "范围必须为1.." + max);
            result.add(n);
        }
        return result;
    }
    private static LocalDateTime date(String text) {
        try {
            LocalDateTime value = LocalDateTime.parse(text, DATE);
            if (!value.format(DATE).equals(text)) throw new IllegalArgumentException();
            return value;
        } catch (Exception e) { throw new IllegalArgumentException("协议时间必须为严格yyyy-MM-dd HH:mm:ss北京时间"); }
    }
    public static long parse(String text) { return date(text).atZone(ZONE).toInstant().toEpochMilli(); }
    public static String format(long millis) { return Instant.ofEpochMilli(millis).atZone(ZONE).format(DATE); }
    public boolean isCycle() { return cycle; }

    /** 月份与星期取交集，范围和排除范围均含端点；返回严格晚于after的匹配。 */
    public Long next(long after) {
        LocalDateTime lower = Instant.ofEpochMilli(after).atZone(ZONE).toLocalDateTime();
        if (!cycle) return start.isAfter(lower) && !excluded(start) ? parse(command.getFixed_start_time()) : null;
        LocalDate first = lower.toLocalDate().isAfter(start.toLocalDate()) ? lower.toLocalDate() : start.toLocalDate();
        for (LocalDate day = first; !day.isAfter(end.toLocalDate()); day = day.plusDays(1)) {
            if (!months.contains(day.getMonthValue()) || !weeks.contains(day.getDayOfWeek().getValue())) continue;
            LocalDateTime candidate = day.atTime(time);
            if (candidate.isAfter(lower) && !candidate.isBefore(start) && !candidate.isAfter(end) && !excluded(candidate))
                return candidate.atZone(ZONE).toInstant().toEpochMilli();
        }
        return null;
    }
    private boolean excluded(LocalDateTime value) { return invalidStart != null && !value.isBefore(invalidStart) && !value.isAfter(invalidEnd); }
    private String join(Set<Integer> values) { return values.stream().map(String::valueOf).collect(Collectors.joining(",")); }
    public String summary() {
        return cycle ? "北京时间 月[" + join(months) + "] ∩ 周[" + join(weeks) + "](1周一/7周日) " + time.format(TIME)
                + "；" + start.format(DATE) + " ~ " + end.format(DATE)
                + (invalidStart == null ? "" : "；排除 " + invalidStart.format(DATE) + " ~ " + invalidEnd.format(DATE))
                : "固定 " + start.format(DATE) + " 北京时间";
    }
}
