package com.link.comparar.service;

import java.time.*;
import java.time.temporal.IsoFields;
import java.util.Locale;
import java.util.regex.Pattern;

public final class PayrollPeriod {
    private PayrollPeriod() {}
    private static final Pattern PANEL = Pattern.compile("^(\\d{4}-\\d\\d-\\d\\d) · (SALSA|LIVEJOY|OLIVE) · (.+)$");
    private static final Pattern WEEK = Pattern.compile("(?iu)^\\s*semana\\s*(\\d{1,2})\\b");
    private static final Pattern YEAR = Pattern.compile("\\b20\\d{2}\\b");

    // The Monday closes the preceding Monday-Sunday reporting week.
    public static String display(String key) {
        if (key == null) return "";
        var m = PANEL.matcher(key);
        if (!m.matches()) return key;
        try {
            var start = LocalDate.parse(m.group(1)).minusWeeks(1);
            String app = switch(m.group(2)) {
                case "SALSA" -> "Salsa";
                case "LIVEJOY" -> "LiveJoy";
                default -> "Olive";
            };
            return String.format(Locale.ROOT,"Semana %02d · %04d · %s - %s",
                    start.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR), start.get(IsoFields.WEEK_BASED_YEAR), app, m.group(3));
        } catch (DateTimeException ignored) { return key; }
    }

    public static LocalDate sortDay(String key, LocalDateTime registered) {
        var ref = registered == null ? LocalDate.MIN : registered.toLocalDate();
        var panel = PANEL.matcher(key);
        if (panel.matches()) {
            try { return LocalDate.parse(panel.group(1)).minusWeeks(1); }
            catch (DateTimeException ignored) { return ref; }
        }
        var match = WEEK.matcher(key);
        if (!match.find()) return ref;
        int week = Integer.parseInt(match.group(1));
        if (week < 1 || week > 53) return ref;
        var explicit = YEAR.matcher(key);
        int year = explicit.find() ? Integer.parseInt(explicit.group()) :
                ref.getYear() - (ref.getMonthValue()==1 && week>=50 ? 1 : 0);
        return LocalDate.of(year,1,4).with(java.time.DayOfWeek.MONDAY).plusWeeks(week-1);
    }
}
