package unbajaj;

import android.app.Notification;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Matches Maps notification arrow artwork against dynamically loaded Maps templates. */
final class Arrows {
    private static final int SVG_SIZE = 128;
    private static final int MASK_SIZE = 48;
    private final Context context;
    private final Resources maps;
    private final Map<String, byte[]> supplied;
    private final List<Template> templates = new ArrayList<>();

    Arrows(Context context) {
        this.context = context.getApplicationContext();
        supplied = null;
        Resources found = null;
        try {
            found = this.context.getPackageManager()
                .getResourcesForApplication("com.google.android.apps.maps");
        } catch (Exception ignored) {}
        maps = found;
        if (maps != null) loadTemplates();
    }

    Arrows(Map<String, byte[]> svgs) {
        context = null;
        maps = null;
        supplied = svgs;
        if (svgs != null) loadTemplates();
    }

    int size() {
        return templates.size();
    }

    String match(Notification notification) {
        if (notification == null) return "";
        String result = match(iconBitmap(notification.getLargeIcon()));
        if (!result.isEmpty()) return result;

        Bundle extras = notification.extras;
        if (extras == null) return "";
        String[] keys = {
            "android.ongoingActivityNoti.secondIcon",
            "android.ongoingActivityNoti.nowbarIcon"
        };
        for (String key : keys) {
            try {
                Object value = extras.get(key);
                Bitmap bitmap = value instanceof Bitmap ? (Bitmap) value : null;
                if (bitmap == null && value instanceof Icon) {
                    bitmap = iconBitmap((Icon) value);
                } else if (bitmap == null && value instanceof BitmapDrawable) {
                    bitmap = ((BitmapDrawable) value).getBitmap();
                }
                result = match(bitmap);
                if (!result.isEmpty()) return result;
            } catch (RuntimeException | LinkageError ignored) {}
        }
        return "";
    }

    private Bitmap iconBitmap(Icon icon) {
        if (icon == null || context == null) return null;
        try {
            int type = icon.getType();
            if (type != Icon.TYPE_BITMAP && type != Icon.TYPE_ADAPTIVE_BITMAP) return null;
            Drawable drawable = icon.loadDrawable(context);
            return drawable instanceof BitmapDrawable ? ((BitmapDrawable) drawable).getBitmap() : null;
        } catch (RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    String match(Bitmap bitmap) {
        int[] mask = normalize(bitmap);
        if (mask == null || templates.isEmpty()) return "";

        String bestLabel = "";
        float best = -1f;
        float runnerUp = -1f;
        for (Template template : templates) {
            float score = similarity(mask, template.mask);
            if (template.label.equals(bestLabel)) {
                if (score > best) best = score;
            } else if (score > best) {
                runnerUp = best;
                best = score;
                bestLabel = template.label;
            } else if (score > runnerUp) {
                runnerUp = score;
            }
        }
        return best >= 0.78f && best - Math.max(0f, runnerUp) >= 0.055f
            ? bestLabel : "";
    }

    /** Shared alpha-mask normalization used for live images and all references. */
    private static int[] normalize(Bitmap source) {
        if (source == null) return null;
        int width = source.getWidth();
        int height = source.getHeight();
        if (width < 3 || height < 3 || width > 512 || height > 512
            || (long) width * height > 262144L) return null;

        Bitmap software = source;
        if (source.getConfig() == Bitmap.Config.HARDWARE || !source.isMutable()
            && source.getConfig() != Bitmap.Config.ARGB_8888) {
            try {
                software = source.copy(Bitmap.Config.ARGB_8888, false);
            } catch (RuntimeException | OutOfMemoryError ignored) {
                return null;
            }
            if (software == null) return null;
        }

        int[] pixels = new int[width * height];
        try {
            software.getPixels(pixels, 0, width, 0, 0, width, height);
        } catch (RuntimeException ignored) {
            return null;
        }
        int left = width, top = height, right = -1, bottom = -1;
        for (int y = 0; y < height; y++) {
            int row = y * width;
            for (int x = 0; x < width; x++) {
                if ((pixels[row + x] >>> 24) > 12) {
                    if (x < left) left = x;
                    if (x > right) right = x;
                    if (y < top) top = y;
                    if (y > bottom) bottom = y;
                }
            }
        }
        if (right < left || bottom < top) return null;
        int cropWidth = right - left + 1;
        int cropHeight = bottom - top + 1;
        if (cropWidth < 3 || cropHeight < 3) return null;

        float scale = Math.min((MASK_SIZE - 4f) / cropWidth,
            (MASK_SIZE - 4f) / cropHeight);
        int drawWidth = Math.max(1, Math.round(cropWidth * scale));
        int drawHeight = Math.max(1, Math.round(cropHeight * scale));
        Bitmap cropped;
        Bitmap normalized;
        try {
            cropped = Bitmap.createBitmap(software, left, top, cropWidth, cropHeight);
            normalized = Bitmap.createBitmap(MASK_SIZE, MASK_SIZE, Bitmap.Config.ARGB_8888);
        } catch (RuntimeException | OutOfMemoryError ignored) {
            return null;
        }
        Canvas canvas = new Canvas(normalized);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        int x = (MASK_SIZE - drawWidth) / 2;
        int y = (MASK_SIZE - drawHeight) / 2;
        canvas.drawBitmap(cropped, null,
            new Rect(x, y, x + drawWidth, y + drawHeight), paint);
        int[] alpha = new int[MASK_SIZE * MASK_SIZE];
        normalized.getPixels(alpha, 0, MASK_SIZE, 0, 0, MASK_SIZE, MASK_SIZE);
        for (int i = 0; i < alpha.length; i++) alpha[i] >>>= 24;
        return alpha;
    }

    private void loadTemplates() {
        add("ic_straight", "straight", false);
        add("ic_depart", "straight", false);
        add("ic_turn_right", "turn right", false);
        add("ic_turn_right", "turn left", true);
        add("ic_turn_slight_right", "slight right", false);
        add("ic_turn_slight_right", "slight left", true);
        add("ic_turn_sharp_right", "sharp right", false);
        add("ic_turn_sharp_right", "sharp left", true);
        add("ic_u_turn", "u turn left", false);
        add("ic_u_turn", "u turn right", true);
        add("ic_merge_slight_right", "fork right", false);
        add("ic_merge_slight_right", "fork left", true);
        add("ic_merge_right", "ramp right", false);
        add("ic_merge_right", "ramp left", true);
        add("ic_merge", "merge", false);

        String[] names = {
            "sharp_right", "right", "slight_right", "straight",
            "slight_left", "left", "sharp_left", "u_turn"
        };
        for (int i = 0; i < names.length; i++) {
            int angle = i == 7 ? 7 : i + 1;
            String name = "ic_roundabout_" + names[i];
            add(name, "roundabout ccw " + angle, false);
            add(name, "roundabout cw " + angle, true);
        }
        add("ic_roundabout", "roundabout ccw 0", false);
        add("ic_roundabout", "roundabout cw 0", true);
        add("ic_roundabout_exit", "roundabout ccw 0", false);
        add("ic_roundabout_exit", "roundabout cw 0", true);
    }

    private void add(String resource, String label, boolean mirror) {
        try {
            InputStream input;
            if (supplied != null) {
                byte[] bytes = supplied.get(resource);
                if (bytes == null) return;
                input = new ByteArrayInputStream(bytes);
            } else {
                if (maps == null) return;
                int id = maps.getIdentifier(resource, "raw", "com.google.android.apps.maps");
                if (id == 0) return;
                input = maps.openRawResource(id);
            }

            Bitmap rendered;
            try {
                rendered = Svg.render(input, SVG_SIZE);
            } finally {
                input.close();
            }
            if (rendered == null) return;
            if (mirror) {
                Matrix matrix = new Matrix();
                matrix.setScale(-1f, 1f, SVG_SIZE / 2f, SVG_SIZE / 2f);
                rendered = Bitmap.createBitmap(rendered, 0, 0, SVG_SIZE, SVG_SIZE, matrix, true);
            }
            int[] mask = normalize(rendered);
            if (mask != null) templates.add(new Template(label, mask));
        } catch (Exception | LinkageError ignored) {}
    }

    private static float similarity(int[] a, int[] b) {
        long minimum = 0;
        long maximum = 0;
        for (int i = 0; i < a.length; i++) {
            minimum += Math.min(a[i], b[i]);
            maximum += Math.max(a[i], b[i]);
        }
        return maximum == 0 ? 0f : (float) minimum / maximum;
    }

    private static final class Template {
        final String label;
        final int[] mask;

        Template(String label, int[] mask) {
            this.label = label;
            this.mask = mask;
        }
    }
}
