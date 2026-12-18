package unbajaj;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Color;
import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import java.io.InputStream;
import java.util.Locale;

/** Small, deliberately strict renderer for the path-only Maps maneuver SVGs. */
final class Svg {
    private Svg() {}

    static Bitmap render(InputStream input, int size) {
        if (input == null || size <= 0) return null;
        try {
            XmlPullParser xml = Xml.newPullParser();
            xml.setInput(input, "UTF-8");
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.scale(size / 24f, size / 24f);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.FILL);
            for (int event; (event = xml.next()) != XmlPullParser.END_DOCUMENT;) {
                if (event != XmlPullParser.START_TAG || !"path".equals(xml.getName())) continue;
                String data = xml.getAttributeValue(null, "d");
                if (data == null) throw new IllegalArgumentException("Missing path");
                float opacity = 1f;
                String op = xml.getAttributeValue(null, "opacity");
                if (op != null) opacity = Float.parseFloat(op);
                if (opacity < 0 || opacity > 1) throw new IllegalArgumentException("opacity");
                paint.setColor(Color.WHITE);
                paint.setAlpha(Math.round(opacity * 255));
                canvas.drawPath(new PathData(data).parse(), paint);
            }
            return bitmap;
        } catch (Exception | LinkageError e) { return null; }
    }

    private static final class PathData {
        final String s;
        int i;
        char command;
        float x, y, sx, sy, cx, cy;
        Path path = new Path();
        PathData(String s) { this.s = s; }
        Path parse() {
            while (true) {
                ws();
                if (i >= s.length()) break;
                char previous = command;
                if (Character.isLetter(s.charAt(i))) command = s.charAt(i++);
                else if (command == 0) throw bad();
                char c = command;
                boolean rel = Character.isLowerCase(c);
                switch (Character.toUpperCase(c)) {
                    case 'M': { float a=num(), b=num(); point(a,b,rel); sx=x; sy=y; cx=x; cy=y; path.moveTo(x,y); command=rel?'l':'L'; break; }
                    case 'L': { float a=num(), b=num(); point(a,b,rel); cx=x; cy=y; path.lineTo(x,y); break; }
                    case 'H': { float a=num(); x=rel?x+a:a; cx=x; cy=y; path.lineTo(x,y); break; }
                    case 'V': { float a=num(); y=rel?y+a:a; cx=x; cy=y; path.lineTo(x,y); break; }
                    case 'C': {
                        float a=num(),b=num(),d=num(),e=num(),f=num(),g=num();
                        float x1=rel?x+a:a, y1=rel?y+b:b, x2=rel?x+d:d, y2=rel?y+e:e;
                        float nx=rel?x+f:f, ny=rel?y+g:g;
                        path.cubicTo(x1,y1,x2,y2,nx,ny); cx=x2;cy=y2;x=nx;y=ny;break;
                    }
                    case 'S': {
                        float d=num(),e=num(),f=num(),g=num();
                        boolean smooth = Character.toUpperCase(previous) == 'C'
                            || Character.toUpperCase(previous) == 'S';
                        float x1=smooth?2*x-cx:x,y1=smooth?2*y-cy:y;
                        float x2=rel?x+d:d,y2=rel?y+e:e,nx=rel?x+f:f,ny=rel?y+g:g;
                        path.cubicTo(x1,y1,x2,y2,nx,ny);cx=x2;cy=y2;x=nx;y=ny;break;
                    }
                    case 'Z': path.close();x=sx;y=sy;cx=x;cy=y;command=0;break;
                    default: throw bad();
                }
            }
            return path;
        }
        void point(float a,float b,boolean r) { x=r?x+a:a; y=r?y+b:b; }
        void ws() { while(i<s.length() && (Character.isWhitespace(s.charAt(i)) || s.charAt(i)==',')) i++; }
        float num() {
            ws(); int start=i;
            if(i<s.length() && (s.charAt(i)=='+'||s.charAt(i)=='-')) i++;
            boolean digit=false;
            while(i<s.length() && Character.isDigit(s.charAt(i))) { i++; digit=true; }
            if(i<s.length() && s.charAt(i)=='.') { i++; while(i<s.length()&&Character.isDigit(s.charAt(i))){i++;digit=true;} }
            if(!digit) throw bad();
            if(i<s.length()&&(s.charAt(i)=='e'||s.charAt(i)=='E')) { i++; if(i<s.length()&&(s.charAt(i)=='+'||s.charAt(i)=='-'))i++; int n=i;while(i<s.length()&&Character.isDigit(s.charAt(i)))i++;if(n==i)throw bad(); }
            float v=Float.parseFloat(s.substring(start,i)); if(Float.isNaN(v)||Float.isInfinite(v))throw bad(); return v;
        }
        IllegalArgumentException bad() { return new IllegalArgumentException(String.format(Locale.US,"bad SVG at %d",i)); }
    }
}
