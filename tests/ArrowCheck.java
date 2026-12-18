package unbajaj;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/** Developer-only instrumentation-free checks; run by check-device.py. */
public final class ArrowCheck {
    private static final String[] NAMES = {
        "ic_straight", "ic_depart", "ic_turn_right", "ic_turn_slight_right",
        "ic_turn_sharp_right", "ic_u_turn", "ic_merge_slight_right",
        "ic_merge_right", "ic_merge", "ic_roundabout_sharp_right",
        "ic_roundabout_right", "ic_roundabout_slight_right", "ic_roundabout_straight",
        "ic_roundabout_slight_left", "ic_roundabout_left", "ic_roundabout_sharp_left",
        "ic_roundabout_u_turn", "ic_roundabout", "ic_roundabout_exit"
    };

    private static byte[] resource(String name) throws Exception {
        InputStream in = ArrowCheck.class.getResourceAsStream("/" + name + ".svg");
        if (in == null) throw new AssertionError("Missing test resource " + name);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        } finally { in.close(); }
    }

    private static Bitmap bitmap(Map<String, byte[]> svgs, String name, int size) throws Exception {
        InputStream png = ArrowCheck.class.getResourceAsStream("/" + name + "_" + size + ".png");
        if (png != null) {
            try {
                Bitmap decoded = BitmapFactory.decodeStream(png);
                if (decoded == null) throw new AssertionError("Invalid independent PNG: " + name);
                return decoded;
            } finally { png.close(); }
        }
        return Svg.render(new ByteArrayInputStream(svgs.get(name)), size);
    }

    private static Bitmap mirror(Bitmap source) {
        Bitmap result = Bitmap.createBitmap(source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        canvas.scale(-1, 1, source.getWidth() / 2f, source.getHeight() / 2f);
        canvas.drawBitmap(source, 0, 0, new Paint(Paint.ANTI_ALIAS_FLAG));
        return result;
    }

    private static void expect(Arrows arrows, Bitmap image, String expected, String label) {
        String actual = arrows.match(image);
        if (expected == null ? actual != null : !expected.equals(actual))
            throw new AssertionError(label + ": expected '" + expected + "', got '" + actual + "'");
    }

    public static void main(String[] args) throws Exception {
        Map<String, byte[]> svgs = new LinkedHashMap<>();
        for (String name : NAMES) svgs.put(name, resource(name));
        Arrows arrows = new Arrows(svgs);

        String[][] cases = {
            {"ic_straight", "straight"},
            {"ic_depart", "straight"},
            {"ic_turn_right", "turn right"},
            {"ic_turn_slight_right", "slight right"},
            {"ic_turn_sharp_right", "sharp right"},
            {"ic_u_turn", "u turn left"},
            {"ic_merge_slight_right", "fork right"},
            {"ic_merge_right", "ramp right"},
            {"ic_merge", "merge"}
        };
        int checks = 0;
        for (String[] test : cases) {
            Bitmap image = bitmap(svgs, test[0], 101);
            expect(arrows, image, test[1], test[0] + " 101px");
            expect(arrows, bitmap(svgs, test[0], 135), test[1], test[0] + " 135px");
            Bitmap padded = Bitmap.createBitmap(135, 135, Bitmap.Config.ARGB_8888);
            new Canvas(padded).drawBitmap(image, 17, 17, new Paint(Paint.ANTI_ALIAS_FLAG));
            expect(arrows, padded, test[1], test[0] + " padded alpha");
            String mirrored = test[1].endsWith("right")
                ? test[1].substring(0, test[1].length() - 5) + "left"
                : test[1].endsWith("left")
                    ? test[1].substring(0, test[1].length() - 4) + "right" : test[1];
            expect(arrows, mirror(image), mirrored, test[0] + " mirrored");
            checks += 4;
        }
        String[] roundabouts = {"sharp right", "right", "slight right", "straight",
            "slight left", "left", "sharp left", "u turn"};
        for (int i = 0; i < roundabouts.length; i++) {
            String name = i == 7 ? "ic_roundabout_u_turn" : "ic_roundabout_" +
                roundabouts[i].replace(' ', '_');
            Bitmap image = bitmap(svgs, name, 135);
            expect(arrows, image, "roundabout ccw " + (i == 7 ? 7 : i + 1), name);
            expect(arrows, mirror(image), "roundabout cw " + (i == 7 ? 7 : i + 1), name + " mirrored");
            checks += 2;
        }
        expect(arrows, bitmap(svgs, "ic_roundabout", 101), "roundabout ccw 0", "roundabout");
        expect(arrows, bitmap(svgs, "ic_roundabout_exit", 135), "roundabout ccw 0", "roundabout exit");
        checks += 2;

        Bitmap blank = Bitmap.createBitmap(135, 135, Bitmap.Config.ARGB_8888);
        expect(arrows, blank, "", "blank");
        Canvas canvas = new Canvas(blank);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(67, 67, 45, paint);
        expect(arrows, blank, "", "circle");
        blank.eraseColor(Color.TRANSPARENT);
        Random random = new Random(0x4152524fL);
        paint.setColor(Color.WHITE);
        paint.setStrokeWidth(2);
        for (int i = 0; i < 180; i++) {
            float x = random.nextInt(135);
            float y = random.nextInt(135);
            canvas.drawPoint(x, y, paint);
        }
        expect(arrows, blank, "", "deterministic speckled noise");
        checks += 3;
        System.out.println("ArrowCheck passed: " + checks + " checks");
    }
}
