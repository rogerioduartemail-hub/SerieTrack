package pt.rogerio.serietrack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Ícones vetoriais simples desenhados em código (grelha 24x24). */
public class IconView extends View {
    private String kind;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean filled;

    public IconView(Context c, String kind, int color) {
        super(c);
        this.kind = kind;
        p.setColor(color);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setColor(int color) { p.setColor(color); invalidate(); }
    public void setKind(String k) { kind = k; invalidate(); }
    public void setFilled(boolean f) { filled = f; invalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth() - getPaddingLeft() - getPaddingRight();
        float h = getHeight() - getPaddingTop() - getPaddingBottom();
        float s = Math.min(w, h) / 24f;
        c.save();
        c.translate(getPaddingLeft() + (w - 24 * s) / 2f, getPaddingTop() + (h - 24 * s) / 2f);
        c.scale(s, s);
        p.setStrokeWidth(2f);
        p.setStyle(Paint.Style.STROKE);
        if ("tv".equals(kind)) {
            c.drawRoundRect(new RectF(3, 7, 21, 19), 2.5f, 2.5f, p);
            c.drawLine(8, 3, 12, 7, p);
            c.drawLine(16, 3, 12, 7, p);
        } else if ("cal".equals(kind)) {
            c.drawRoundRect(new RectF(3, 5, 21, 20), 2.5f, 2.5f, p);
            c.drawLine(3, 10, 21, 10, p);
            c.drawLine(8, 3, 8, 7, p);
            c.drawLine(16, 3, 16, 7, p);
        } else if ("search".equals(kind)) {
            c.drawCircle(10.5f, 10.5f, 6.5f, p);
            c.drawLine(15.5f, 15.5f, 20.5f, 20.5f, p);
        } else if ("refresh".equals(kind)) {
            c.drawArc(new RectF(5, 5, 19, 19), -40, 300, false, p);
            c.drawLine(17.4f, 7.5f, 17.6f, 3.2f, p);
            c.drawLine(17.4f, 7.5f, 13.2f, 7.4f, p);
        } else if ("more".equals(kind)) {
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(12, 5, 1.8f, p);
            c.drawCircle(12, 12, 1.8f, p);
            c.drawCircle(12, 19, 1.8f, p);
        } else if ("back".equals(kind)) {
            c.drawLine(19, 12, 5, 12, p);
            c.drawLine(11, 6, 5, 12, p);
            c.drawLine(11, 18, 5, 12, p);
        } else if ("check".equals(kind)) {
            p.setStrokeWidth(2.6f);
            c.drawLine(5, 12.5f, 10, 17.5f, p);
            c.drawLine(10, 17.5f, 19, 7, p);
        } else if ("plus".equals(kind)) {
            c.drawLine(12, 5, 12, 19, p);
            c.drawLine(5, 12, 19, 12, p);
        } else if ("star".equals(kind)) {
            Path path = new Path();
            for (int i = 0; i < 10; i++) {
                double a = Math.PI / 2 + i * Math.PI / 5;
                float r = (i % 2 == 0) ? 9.5f : 4.2f;
                float x = 12 - (float) (r * Math.cos(a));
                float y = 13 - (float) (r * Math.sin(a));
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            path.close();
            if (filled) p.setStyle(Paint.Style.FILL_AND_STROKE);
            p.setStrokeWidth(1.6f);
            c.drawPath(path, p);
        } else if ("bell".equals(kind)) {
            Path path = new Path();
            path.moveTo(6, 17);
            path.lineTo(6, 11);
            path.cubicTo(6, 7, 8.5f, 4.5f, 12, 4.5f);
            path.cubicTo(15.5f, 4.5f, 18, 7, 18, 11);
            path.lineTo(18, 17);
            path.close();
            if (filled) p.setStyle(Paint.Style.FILL_AND_STROKE);
            c.drawPath(path, p);
            p.setStyle(Paint.Style.STROKE);
            c.drawLine(4, 17, 20, 17, p);
            c.drawLine(10.5f, 20, 13.5f, 20, p);
            if (!filled) c.drawLine(4, 4, 20, 20, p);
        } else if ("chev".equals(kind)) { // seta para baixo
            c.drawLine(6, 9, 12, 15, p);
            c.drawLine(18, 9, 12, 15, p);
        } else if ("chevup".equals(kind)) {
            c.drawLine(6, 15, 12, 9, p);
            c.drawLine(18, 15, 12, 9, p);
        } else if ("home".equals(kind)) {
            Path path = new Path();
            path.moveTo(3.5f, 11);
            path.lineTo(12, 3.5f);
            path.lineTo(20.5f, 11);
            c.drawPath(path, p);
            c.drawRoundRect(new RectF(6, 10, 18, 20.5f), 1.5f, 1.5f, p);
            c.drawLine(10.5f, 20.5f, 10.5f, 15, p);
            c.drawLine(13.5f, 20.5f, 13.5f, 15, p);
            c.drawLine(10.5f, 15, 13.5f, 15, p);
        } else if ("film".equals(kind)) {
            c.drawRoundRect(new RectF(4, 3, 20, 21), 2.5f, 2.5f, p);
            c.drawLine(8, 3, 8, 21, p);
            c.drawLine(16, 3, 16, 21, p);
            c.drawLine(4, 12, 20, 12, p);
            c.drawLine(4, 7.5f, 8, 7.5f, p);
            c.drawLine(16, 7.5f, 20, 7.5f, p);
            c.drawLine(4, 16.5f, 8, 16.5f, p);
            c.drawLine(16, 16.5f, 20, 16.5f, p);
        } else if ("list".equals(kind)) {
            c.drawLine(9, 6, 20, 6, p);
            c.drawLine(9, 12, 20, 12, p);
            c.drawLine(9, 18, 20, 18, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(4.5f, 6, 1.5f, p);
            c.drawCircle(4.5f, 12, 1.5f, p);
            c.drawCircle(4.5f, 18, 1.5f, p);
        } else if ("listadd".equals(kind)) {
            c.drawLine(3, 6, 15, 6, p);
            c.drawLine(3, 12, 15, 12, p);
            c.drawLine(3, 18, 11, 18, p);
            c.drawLine(18, 13, 18, 21, p);
            c.drawLine(14, 17, 22, 17, p);
        } else if ("cloud".equals(kind)) {
            Path path = new Path();
            path.moveTo(7, 18.5f);
            path.cubicTo(3.5f, 18.5f, 2.5f, 14, 5.5f, 12.5f);
            path.cubicTo(5.5f, 8, 11, 6, 13.5f, 9);
            path.cubicTo(16, 7, 20, 9, 19, 12.5f);
            path.cubicTo(22, 13.5f, 21.5f, 18.5f, 18, 18.5f);
            path.close();
            c.drawPath(path, p);
        } else if ("user".equals(kind)) {
            c.drawCircle(12, 8.5f, 4, p);
            c.drawArc(new RectF(4.5f, 14, 19.5f, 28), 180, 180, false, p);
        } else if ("play".equals(kind)) {
            Path path = new Path();
            path.moveTo(8, 5);
            path.lineTo(19, 12);
            path.lineTo(8, 19);
            path.close();
            p.setStyle(Paint.Style.FILL_AND_STROKE);
            c.drawPath(path, p);
        }
        c.restore();
    }
}
