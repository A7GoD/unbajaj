package unbajaj;

import java.util.Locale;
import java.util.regex.*;

final class Step {
    private static final Pattern DIST = Pattern.compile(
        "(?i)^(?:in\\s+)?(\\d{1,4}(?:[.,]\\d{1,2})?)\\s*(km|m|mi|ft|metres?|meters?|miles?|feet)\\b\\s*[-–—·•,;:|]?\\s*(.*)$");
    private static final Pattern ROUND_ICON = Pattern.compile("(?i)^roundabout (cw|ccw) ([0-7])$");
    private static final Pattern EXIT = Pattern.compile("(?i)\\b(?:take the\\s+)?(\\d+)(?:st|nd|rd|th)\\s+exit\\b|\\b(first|second|third|fourth|fifth|sixth|seventh|eighth|ninth)\\s+exit\\b");
    private static final Pattern ONTO = Pattern.compile("(?i)\\bonto\\s+");
    private static final Pattern SUMMARY = Pattern.compile(
        "(?i)^\\(?(?:(?:eta|arrive|arrival)\\b|\\d{1,2}:\\d{2}\\s*(?:(?:am|pm)\\s*)?eta\\b|" +
        "to (?:the )?destination\\b|(?:remaining|left)(?:$|\\s*[·•,;|])|" +
        "\\d+(?:[.,]\\d+)?\\s*(?:min(?:s|utes?)?|h|hrs?|hours?)\\b)");
    private static final Pattern ROUTE_CHANGE = Pattern.compile(
        "(?i)^(?:re[- ]?rout(?:e|ed|ing)|recalculating|(?:calculating|updating) (?:a |the |your )?(?:new )?route|" +
        "finding (?:a |an )?(?:new |alternate )?route|route (?:has )?(?:changed|updated)|new route)\\b");
    private static final Pattern GENERIC_MANEUVER = Pattern.compile(
        "(?i)^(?:(?:make|take) (?:a |the ))?(?:(?:turn )?(?:slight(?:ly)? |sharp(?:ly)? )?(?:left|right)|" +
        "u[- ]?turn(?: (?:left|right))?|(?:keep|stay|bear|fork|ramp|slip road) (?:to the )?(?:left|right)(?: at (?:the )?fork)?|" +
        "(?:take )?(?:the )?ramp|merge|[←→])[.!]?$");
    final int symbol, meters, angle;
    final String label, identity;

    Step(int symbol, int meters, String label) { this(symbol, meters, label, 0); }
    Step(int symbol, int meters, String label, int angle) {
        this(symbol, meters, label, angle, identity(label));
    }
    private Step(int symbol, int meters, String label, int angle, String identity) {
        this.symbol = symbol; this.meters = meters; this.label = label; this.angle = angle;
        this.identity = identity;
    }

    Step withDistance(int distance) {
        return new Step(symbol, distance, label, angle, identity);
    }

    private static String identity(String value) {
        String name = clean(value).toLowerCase(Locale.ROOT);
        return GENERIC_MANEUVER.matcher(name).matches() ? "" : name;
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
        s = ONTO.split(s, 2)[0].trim();
        if (s.isEmpty() || s.matches(".*\\b(roundabout|rotary)\\b.*")) return 0;
        if (s.matches(".*\\bu ?turn\\b.*")) {
            return s.matches(".*\\bleft\\b.*") ? 79 : 80;
        }
        if (s.matches(".*\\b(slight|slightly) left\\b.*")) return 67;
        if (s.matches(".*\\b(slight|slightly) right\\b.*")) return 68;
        if (s.matches(".*\\bsharp left\\b.*")) return 69;
        if (s.matches(".*\\bsharp right\\b.*")) return 70;

        boolean keepLeft = s.matches(".*\\b(keep|stay|bear) (to the )?left\\b.*");
        boolean keepRight = s.matches(".*\\b(keep|stay|bear) (to the )?right\\b.*");
        boolean fork = s.matches(".*\\bat (the )?fork\\b.*") || s.matches(".*\\bfork (left|right)\\b.*");
        boolean ramp = s.matches(".*\\b(ramp|slip road)\\b.*") &&
            s.matches(".*\\b(take|enter|merge|join|left|right)\\b.*");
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
        return notification(title, text, big, chip, primary, secondary, icon, false);
    }

    static Step nearTurn(String title, String text, String big, String chip,
                         String primary, String secondary, String icon) {
        return notification(title, text, big, chip, primary, secondary, icon, true);
    }

    static boolean routeChanged(String... fields) {
        for (String field : fields)
            if (ROUTE_CHANGE.matcher(clean(field)).find()) return true;
        return false;
    }

    private static Step notification(String title, String text, String big, String chip,
                                     String primary, String secondary, String icon, boolean nearTurn) {
        String[] fields = {clean(title), clean(text), clean(big), clean(chip), clean(primary), clean(secondary)};
        if (routeChanged(fields)) return null;
        String distanceRemainder = null;
        int meters = -1;
        for (String field : fields) {
            Matcher m = DIST.matcher(field);
            if (!m.matches() || SUMMARY.matcher(m.group(3)).find()) continue;
            if (nearTurn) return null;
            String unit = m.group(2).toLowerCase(Locale.ROOT);
            double scale = unit.equals("km") ? 1000 : unit.startsWith("mi") ? 1609.344 : unit.startsWith("f") ? 0.3048 : 1;
            double distance = Double.parseDouble(m.group(1).replace(',', '.'));
            meters = (int)Math.round(distance * scale);
            if (meters == 0 && distance != 0) return null;
            distanceRemainder = m.group(3);
            break;
        }
        if (meters < 0 && !nearTurn) return null;
        StringBuilder candidates = new StringBuilder();
        append(candidates, distanceRemainder);
        for (String field : fields) {
            if (field.equals(distanceRemainder) || SUMMARY.matcher(field).find()) continue;
            Matcher m = DIST.matcher(field);
            String candidate = m.matches() ? m.group(3) : field;
            if (!SUMMARY.matcher(candidate).find()) append(candidates, candidate);
        }
        Step step = fuse(meters, candidates.toString(), icon, nearTurn || meters == 0);
        return step != null && meters <= 0 && step.symbol == 71 ? null : step;
    }

    private static void append(StringBuilder b, String value) {
        String s = first(value);
        if (!s.isEmpty()) { if (b.length() > 0) b.append(" | "); b.append(s); }
    }

    static Step parse(String title, String text, String icon) {
        return notification(title, text, "", "", "", "", icon);
    }

    private static Step fuse(int meters, String candidates, String icon, boolean strict) {
        String[] parts = candidates.split("\\s*\\|\\s*");
        String instruction = "", street = "", namedStreet = "";
        int textCode = 0;
        int iconCode = symbol(icon);
        Matcher ri = ROUND_ICON.matcher(clean(icon));
        boolean roundIcon = ri.matches();
        boolean hasRoundText = false;
        String ordinal = null;
        for (String part : parts) {
            String p = first(part);
            String wording = ONTO.split(p, 2)[0].trim();
            if (wording.matches("(?i).*\\b(roundabout|rotary)\\b.*")) hasRoundText = true;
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
                wording.equalsIgnoreCase("take the ramp"))
                c = iconCode == 81 ? 75 : 76;
            if (c == 80 && iconCode == 79 && !wording.matches("(?i).*\\b(left|right)\\b.*"))
                c = 79;
            if ((c == 88 || c == 90) &&
                (iconCode == 81 || iconCode == 82 || iconCode == 75 || iconCode == 76) &&
                !directionConflict(c, iconCode)) c = iconCode;
            if (c != 0) {
                if (textCode != 0 && (strict ? c != textCode : directionConflict(c, textCode))) return null;
                Matcher onto = ONTO.matcher(p);
                if (onto.find()) {
                    String name = identity(p.substring(onto.end()));
                    if (strict && !namedStreet.isEmpty() && !namedStreet.equals(name)) return null;
                    namedStreet = name;
                }
            }
            if (c != 0 && textCode == 0) { textCode = c; instruction = p; }
            else if (street.isEmpty() && !p.isEmpty() && c == 0 &&
                !p.matches("(?i).*(?:roundabout|rotary|\\bexit\\b).*")) street = p;
        }
        if (roundIcon) {
            if (strict && textCode != 0) return null;
            int code = ri.group(1).equalsIgnoreCase("cw") ? 85 : 78;
            String label = ordinal == null ? (street.isEmpty() ? (code == 85 ? "Roundabout clockwise" : "Roundabout counterclockwise") : street)
                : "Exit " + ordinal + (street.isEmpty() ? "" : " " + street);
            String identity = ordinal == null && street.isEmpty() ? "" : identity(label);
            return new Step(code, meters, label, Integer.parseInt(ri.group(2)), identity);
        }
        if (hasRoundText) return null;

        boolean rampIcon = (textCode == 75 && iconCode == 81) || (textCode == 76 && iconCode == 82);
        boolean iconConflict = strict ? textCode != iconCode && !rampIcon : directionConflict(textCode, iconCode);
        if (textCode != 0 && iconCode != 0 && iconConflict) return null;
        int code = textCode == 0 ? iconCode : textCode;
        if (code == 0) return null;
        String name = namedStreet.isEmpty() ? identity(instruction) : namedStreet;
        if (name.isEmpty()) name = identity(street);
        Matcher onto = ONTO.matcher(instruction);
        if (onto.find()) instruction = instruction.substring(onto.end());
        if (instruction.isEmpty() || instruction.equals(maneuverLabel(code))) instruction = street.isEmpty() ? maneuverLabel(code) : street;
        return new Step(code, meters, instruction, 0, name);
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
