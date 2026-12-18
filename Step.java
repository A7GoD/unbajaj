package unbajaj;

import java.util.Locale;
import java.util.regex.*;

final class Step {
    private static final Pattern DIST = Pattern.compile(
        "(?i)^(?:in\\s+)?(\\d{1,4}(?:[.,]\\d{1,2})?)\\s*(km|m|mi|ft|metres?|meters?|miles?|feet)\\b\\s*[-–—·•,:]?\\s*(.*)$");
    private static final Pattern ROUND_ICON = Pattern.compile("(?i)^roundabout (cw|ccw) ([0-7])$");
    private static final Pattern EXIT = Pattern.compile("(?i)\\b(?:take the\\s+)?(\\d+)(?:st|nd|rd|th)\\s+exit\\b|\\b(first|second|third|fourth|fifth|sixth|seventh|eighth|ninth)\\s+exit\\b");
    private static final Pattern ONTO = Pattern.compile("(?i)\\bonto\\s+");
    final int symbol, meters, angle;
    final String label;

    Step(int symbol, int meters, String label) { this(symbol, meters, label, 0); }
    Step(int symbol, int meters, String label, int angle) {
        this.symbol = symbol; this.meters = meters; this.label = label; this.angle = angle;
    }

    private static String clean(String value) {
        return value == null ? "" : value.replaceAll("\\p{Cf}", "")
            .replaceAll("[\\p{Zs}\\s]+", " ").trim();
    }

    private static String first(String value) {
        return clean(value).split("(?i)\\bthen\\b", 2)[0].trim();
    }

    static int symbol(String text) {
        String s = first(text).toLowerCase(Locale.ROOT).replace('_', ' ').replace('-', ' ').trim();
        if (s.isEmpty() || s.matches(".*\\b(roundabout|rotary)\\b.*")) return 0;
        String maneuver = ONTO.split(s, 2)[0];
        if (maneuver.matches(".*\\bu ?turn\\b.*")) {
            return maneuver.matches(".*\\bleft\\b.*") ? 79 : 80;
        }
        if (s.matches(".*\\b(slight|slightly) left\\b.*")) return 67;
        if (s.matches(".*\\b(slight|slightly) right\\b.*")) return 68;
        if (s.matches(".*\\bsharp left\\b.*")) return 69;
        if (s.matches(".*\\bsharp right\\b.*")) return 70;

        boolean keepLeft = s.matches(".*\\b(keep|stay|bear) (to the )?left\\b.*");
        boolean keepRight = s.matches(".*\\b(keep|stay|bear) (to the )?right\\b.*");
        boolean fork = s.matches(".*\\bat (the )?fork\\b.*") || s.matches(".*\\bfork (left|right)\\b.*");
        boolean ramp = s.matches(".*\\b(ramp|slip road)\\b.*") &&
            s.matches(".*\\b(take|onto|enter|merge|join|left|right)\\b.*");
        if (keepLeft) return ramp ? 75 : fork ? 81 : 90;
        if (keepRight) return ramp ? 76 : fork ? 82 : 88;
        if (s.matches(".*\\b(fork|ramp|slip road) (to the )?left\\b.*")) return s.contains("fork") ? 81 : 75;
        if (s.matches(".*\\b(fork|ramp|slip road) (to the )?right\\b.*")) return s.contains("fork") ? 82 : 76;
        if (s.matches(".*\\b(turn|take a) left\\b.*") || s.startsWith("←")) return 73;
        if (s.matches(".*\\b(turn|take a) right\\b.*") || s.startsWith("→")) return 74;
        if (s.matches("^(merge|take the ramp to merge)\\b.*")) return 86;
        if (s.matches("^(continue|go straight|head |straight|↑).*")) return 71;
        return 0;
    }

    static Step notification(String title, String text, String big, String chip,
                             String primary, String secondary, String icon) {
        String[] fields = {clean(title), clean(text), clean(big), clean(chip), clean(primary), clean(secondary)};
        String distanceRemainder = null;
        int meters = -1;
        for (String field : fields) {
            Matcher m = DIST.matcher(field);
            if (!m.matches() || field.matches("(?i)^\\d+\\s*(?:min|mins|minutes|hr|hours?)\\b.*")) continue;
            String unit = m.group(2).toLowerCase(Locale.ROOT);
            double scale = unit.equals("km") ? 1000 : unit.startsWith("mi") ? 1609.344 : unit.startsWith("f") ? 0.3048 : 1;
            meters = (int)Math.round(Double.parseDouble(m.group(1).replace(',', '.')) * scale);
            distanceRemainder = m.group(3);
            break;
        }
        if (meters < 0) {
            for (String field : fields)
                if (field.matches("(?i)^head (north|south|east|west|(?:north|south)[ -]?(?:east|west))\\b.*"))
                    return new Step(71, 0, field);
            return null;
        }
        StringBuilder candidates = new StringBuilder();
        append(candidates, distanceRemainder);
        for (String field : fields) {
            if (field.equals(distanceRemainder) || field.matches("(?i)^\\d+(?:[.,]\\d+)?\\s*(?:min|mins|minutes|hr|hours?)\\b.*")) continue;
            Matcher m = DIST.matcher(field);
            append(candidates, m.matches() ? m.group(3) : field);
        }
        return fuse(meters, candidates.toString(), icon);
    }

    private static void append(StringBuilder b, String value) {
        String s = first(value);
        if (!s.isEmpty()) { if (b.length() > 0) b.append(" | "); b.append(s); }
    }

    static Step parse(String title, String text, String icon) {
        return notification(title, text, "", "", "", "", icon);
    }

    private static Step fuse(int meters, String candidates, String icon) {
        String[] parts = candidates.split("\\s*\\|\\s*");
        String instruction = "", street = "";
        int textCode = 0;
        int iconCode = symbol(icon);
        Matcher ri = ROUND_ICON.matcher(clean(icon));
        boolean roundIcon = ri.matches();
        boolean hasRoundText = false;
        String ordinal = null;
        for (String part : parts) {
            String p = first(part);
            if (p.matches("(?i).*(?:roundabout|rotary).*")) hasRoundText = true;
            if (roundIcon && ordinal == null) {
                Matcher exit = EXIT.matcher(p);
                if (exit.find()) {
                    ordinal = exit.group(1);
                    if (ordinal == null) ordinal = String.valueOf(wordOrdinal(exit.group(2)));
                    Matcher onto = ONTO.matcher(p);
                    if (onto.find(exit.end())) street = p.substring(onto.end());
                }
            }
            int c = symbol(p);
            if ((iconCode == 81 || iconCode == 82) &&
                ONTO.split(p, 2)[0].trim().equalsIgnoreCase("take the ramp"))
                c = iconCode == 81 ? 75 : 76;
            if (c != 0 && textCode == 0) { textCode = c; instruction = p; }
            else if (street.isEmpty() && !p.isEmpty() && c == 0 &&
                !p.matches("(?i).*(?:roundabout|rotary|\\bexit\\b).*")) street = p;
        }
        if (roundIcon) {
            int code = ri.group(1).equalsIgnoreCase("cw") ? 85 : 78;
            String label = ordinal == null ? (street.isEmpty() ? (code == 85 ? "Roundabout clockwise" : "Roundabout counterclockwise") : street)
                : "Exit " + ordinal + (street.isEmpty() ? "" : " " + street);
            return new Step(code, meters, label, Integer.parseInt(ri.group(2)));
        }
        if (hasRoundText) return null;

        if (textCode == 80 && iconCode == 79 &&
            !ONTO.split(instruction, 2)[0].matches("(?i).*\\b(left|right)\\b.*"))
            textCode = 0;
        if (textCode != 0 && iconCode != 0 && directionConflict(textCode, iconCode)) return null;
        int code = textCode;
        if (code == 0) code = iconCode;
        else if ((textCode == 88 || textCode == 90) &&
            (iconCode == 81 || iconCode == 82 || iconCode == 75 || iconCode == 76))
            code = iconCode;
        if (code == 0) return null;
        if (instruction.isEmpty()) instruction = maneuverLabel(code);
        Matcher onto = ONTO.matcher(instruction);
        if (onto.find()) instruction = instruction.substring(onto.end());
        if (instruction.isEmpty() || instruction.equals(maneuverLabel(code))) instruction = street.isEmpty() ? maneuverLabel(code) : street;
        return new Step(code, meters, instruction);
    }

    private static int wordOrdinal(String s) {
        String[] words = {"first","second","third","fourth","fifth","sixth","seventh","eighth","ninth"};
        for (int i=0;i<words.length;i++) if (words[i].equalsIgnoreCase(s)) return i+1;
        return 0;
    }
    private static String maneuverLabel(int c) {
        switch(c) {
            case 73:return "Turn left"; case 74:return "Turn right"; case 67:return "Slight left"; case 68:return "Slight right";
            case 69:return "Sharp left"; case 70:return "Sharp right"; case 79:return "U turn left"; case 80:return "U turn right";
            case 81:return "Keep left at fork"; case 82:return "Keep right at fork"; case 75:return "Ramp left"; case 76:return "Ramp right";
            case 86:return "Merge"; case 71:return "Continue"; default:return "Continue";
        }
    }
    private static boolean directionConflict(int a, int b) {
        return (left(a) && right(b)) || (right(a) && left(b));
    }
    private static boolean left(int c) { return c==73||c==67||c==69||c==79||c==75||c==81||c==90; }
    private static boolean right(int c) { return c==74||c==68||c==70||c==80||c==76||c==82||c==88; }
}
