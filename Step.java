package unbajaj;

import java.util.Locale;
import java.util.regex.*;

final class Step {
    private static final Pattern DIST = Pattern.compile(
        "(?i)^(?:in\\s+)?(\\d{1,4}(?:[.,]\\d{1,2})?)\\s*(km|m|mi|ft|metres?|meters?|miles?|feet)\\b\\s*[-–—·•,:]?\\s*(.*)$");
    final int symbol, meters;
    final String label;

    Step(int symbol, int meters, String label) {
        this.symbol = symbol;
        this.meters = meters;
        this.label = label;
    }

    // PrimaryTurns values in Ride Connect 1.11.110.
    static int symbol(String text) {
        String s = text.toLowerCase(Locale.ROOT).replace('_',' ').replace('-',' ')
            .split("\\bthen\\b", 2)[0].trim();
        if (s.contains("roundabout") || s.contains("rotary")) return 0;
        if (s.matches(".*\\bu ?turn\\b.*")) return s.contains("left") ? 79 : 80;
        if (s.matches(".*\\b(slight|slightly) left\\b.*")) return 67;
        if (s.matches(".*\\b(slight|slightly) right\\b.*")) return 68;
        if (s.matches(".*\\bsharp left\\b.*")) return 69;
        if (s.matches(".*\\bsharp right\\b.*")) return 70;
        if (s.matches(".*\\b(keep|stay|bear) (to the )?left\\b.*")) return 90;
        if (s.matches(".*\\b(keep|stay|bear) (to the )?right\\b.*")) return 88;
        if (s.matches(".*\\b(turn|take a) left\\b.*") || s.startsWith("←")) return 73;
        if (s.matches(".*\\b(turn|take a) right\\b.*") || s.startsWith("→")) return 74;
        if (s.matches("^(merge|take the ramp to merge)\\b.*")) return 86;
        if (s.matches("^(continue|go straight|head |straight|↑).*")) return 71;
        return 0;
    }

    private static String clean(String value) {
        return value == null ? "" : value.replaceAll("\\p{Cf}", "")
            .replaceAll("[\\p{Zs}\\s]+", " ").trim();
    }

    // Android ProgressStyle can put the next distance in the status chip,
    // or omit it entirely for an initial compass heading.
    static Step notification(String title, String text, String big, String chip,
                             String primary, String secondary, String icon) {
        String[] fields = {clean(title), clean(text), clean(big), clean(chip),
                           clean(primary), clean(secondary)};
        for (String field : fields) {
            if (!DIST.matcher(field).matches()) continue;
            for (String instruction : fields) {
                Step step = parse(field, instruction, "");
                if (step != null) return step;
            }
            Step step = parse(field, "", icon);
            if (step != null) return step;
        }
        for (String field : fields) {
            if (field.matches("(?i)^head (north|south|east|west|(?:north|south)[ -]?(?:east|west))\\b.*"))
                return new Step(71, 0, field);
        }
        return null;
    }

    static Step parse(String title, String text, String icon) {
        String t = clean(title);
        Matcher m = DIST.matcher(t);
        if (!m.matches()) return null;
        String unit = m.group(2).toLowerCase(Locale.ROOT);
        double scale = unit.equals("km") ? 1000 : unit.startsWith("mi") ? 1609.344 :
            unit.startsWith("f") ? 0.3048 : 1;
        int meters = (int)Math.round(Double.parseDouble(m.group(1).replace(',','.')) * scale);
        String instruction = m.group(3);
        int code = symbol(instruction);
        if (code == 0 && symbol(text) != 0) {
            code = symbol(text);
            instruction = text;
        }
        if (code == 0) code = symbol(icon);
        if (code == 0) return null;
        return new Step(code, meters, instruction.replaceFirst("(?i)^.*?\\bonto\\s+", ""));
    }
}
