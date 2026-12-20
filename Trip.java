package unbajaj;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Trip {
    static final Trip EMPTY = new Trip(-1, -1);

    private static final String CLOCK = "([0-9]{1,2}):([0-9]{2})(?: *(AM|PM))?";
    private static final String ARRIVAL = "(?:ETA|Arrive(?: at)?|Arrival(?: time)?)";
    private static final Pattern ETA_PREFIX = Pattern.compile("(?i)" + ARRIVAL + " *:? *" + CLOCK);
    private static final Pattern ETA_SUFFIX = Pattern.compile("(?i)" + CLOCK + " +ETA");
    private static final Pattern DURATION = Pattern.compile(
        "(?i)(?:[0-9]+ *(?:hours?|hrs?|h)(?: +[0-9]+ *(?:minutes?|mins?|m))?|[0-9]+ *(?:minutes?|mins?))");
    private static final String DISTANCE = "([0-9]+(?:[.,][0-9]+)?) *(km|m|mi|ft|metres?|meters?|miles?|feet)";
    private static final Pattern DISTANCE_VALUE = Pattern.compile("(?i)" + DISTANCE);
    private static final Pattern ROUTE_DISTANCE = Pattern.compile(
        "(?i)(?:(?:distance to (?:the )?destination|remaining distance) *:? *" + DISTANCE +
        "|" + DISTANCE + " +(?:remaining|to (?:the )?destination))");
    private static final Pattern SUMMARY_SEPARATOR = Pattern.compile(" *[·•|;] *|, +| +[-–—] +");

    final int etaMinutes;
    final int remainingMeters;

    Trip(int etaMinutes, int remainingMeters) {
        this.etaMinutes = etaMinutes >= 0 && etaMinutes < 24 * 60 ? etaMinutes : -1;
        this.remainingMeters = Math.max(-1, remainingMeters);
    }

    static Trip parse(String subText, String infoText, String summaryText,
                      int progress, int max, boolean mapsProgressStyle) {
        int eta = -1;
        int remaining = -1;
        for (String field : new String[]{subText, infoText, summaryText}) {
            if (field == null) continue;
            String text = field.replaceAll("\\p{Cf}", "").replaceAll("[\\p{Zs}\\s]+", " ").trim();
            int summaryDistance = -1;
            boolean hasRouteTiming = false;
            boolean summaryOnly = true;
            for (String part : SUMMARY_SEPARATOR.split(text)) {
                int arrival = parseEta(part);
                if (eta < 0) eta = arrival;
                if (arrival >= 0 || DURATION.matcher(part).matches()) {
                    hasRouteTiming = true;
                    continue;
                }

                Matcher labeled = ROUTE_DISTANCE.matcher(part);
                if (remaining < 0 && labeled.matches()) {
                    int valueGroup = labeled.group(1) != null ? 1 : 3;
                    remaining = meters(labeled.group(valueGroup), labeled.group(valueGroup + 1));
                }
                Matcher distance = DISTANCE_VALUE.matcher(part);
                if (summaryDistance < 0 && distance.matches())
                    summaryDistance = meters(distance.group(1), distance.group(2));
                else
                    summaryOnly = false;
            }
            if (remaining < 0 && hasRouteTiming && summaryOnly) remaining = summaryDistance;
        }

        // A max of 100 can be the notification's default percent scale.
        if (remaining < 0 && mapsProgressStyle && max > 0 && max != 100 &&
            progress >= 0 && progress <= max) {
            remaining = max - progress;
        }
        return eta < 0 && remaining < 0 ? EMPTY : new Trip(eta, remaining);
    }

    private static int parseEta(String part) {
        Matcher time = ETA_PREFIX.matcher(part);
        if (!time.matches()) {
            time = ETA_SUFFIX.matcher(part);
            if (!time.matches()) return -1;
        }

        int hour = Integer.parseInt(time.group(1));
        int minute = Integer.parseInt(time.group(2));
        if (minute >= 60) return -1;
        String period = time.group(3);
        if (period != null) {
            if (hour < 1 || hour > 12) return -1;
            hour = hour % 12 + (period.equalsIgnoreCase("PM") ? 12 : 0);
        }
        return hour < 24 ? hour * 60 + minute : -1;
    }

    private static int meters(String value, String unit) {
        String lowerUnit = unit.toLowerCase(Locale.ROOT);
        double scale = lowerUnit.equals("km") ? 1000 : lowerUnit.startsWith("mi") ? 1609.344 :
            lowerUnit.startsWith("f") ? 0.3048 : 1;
        long meters = Math.round(Double.parseDouble(value.replace(',', '.')) * scale);
        return meters <= Integer.MAX_VALUE ? (int)meters : -1;
    }

    String display() {
        String eta = "";
        if (etaMinutes >= 0) {
            int hour = etaMinutes / 60;
            eta = String.format(Locale.ROOT, "ETA %d:%02d %s", (hour + 11) % 12 + 1,
                                etaMinutes % 60, hour < 12 ? "AM" : "PM");
        }
        if (remainingMeters < 0) return eta;
        String distance = remainingMeters < 1000 ? remainingMeters + " m" :
            BigDecimal.valueOf(remainingMeters, 3).setScale(1, RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString() + " km";
        return eta + (eta.isEmpty() ? "" : " · ") + distance + " remaining";
    }
}
