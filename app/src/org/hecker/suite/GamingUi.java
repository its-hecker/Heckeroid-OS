// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayDeque;

final class GamingUi {
    static final int BG = 0xff0c1321, CARD = 0xff19263a, TEXT = 0xfff3f3f6, MUTED = 0xffa7a7b5;
    static int accent(Context c) { return GamingPrefs.get(c).getInt("accent", 0xff8fdcff); }
    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
    static GradientDrawable background(Context c, int color, int radius, boolean outline) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(c, radius));
        if (outline) d.setStroke(dp(c, 1), Color.argb(90, Color.red(accent(c)), Color.green(accent(c)), Color.blue(accent(c))));
        return d;
    }
    static LinearLayout column(Context c) { LinearLayout v = new LinearLayout(c); v.setOrientation(LinearLayout.VERTICAL); return v; }
    static LinearLayout row(Context c) { LinearLayout v = new LinearLayout(c); v.setGravity(android.view.Gravity.CENTER_VERTICAL); return v; }
    static TextView text(Context c, CharSequence value, int sp, int color, boolean bold) {
        TextView v = new TextView(c); v.setText(value); v.setTextSize(sp); v.setTextColor(color);
        v.setFontFeatureSettings("tnum");
        v.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return v;
    }
    static TextView button(Context c, CharSequence value, boolean selected, Runnable action) {
        TextView v = text(c, value, 14, selected ? BG : TEXT, true);
        v.setGravity(android.view.Gravity.CENTER); int p = dp(c, 12); v.setPadding(p,p,p,p);
        v.setBackground(background(c, selected ? accent(c) : CARD, 16, !selected));
        v.setMinHeight(dp(c, 48)); v.setFocusable(true); v.setOnClickListener(w -> action.run());
        return v;
    }
    static LinearLayout card(Context c) {
        LinearLayout v = column(c); int pad = dp(c, 16); v.setPadding(pad,pad,pad,pad);
        v.setBackground(background(c,CARD,22,true));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2); p.bottomMargin=dp(c,12); v.setLayoutParams(p);
        return v;
    }
    static void gap(LinearLayout parent, int dp) {
        View v = new View(parent.getContext()); parent.addView(v,new LinearLayout.LayoutParams(1,dp(parent.getContext(),dp)));
    }
    static void weighted(LinearLayout row, View child) { row.addView(child,new LinearLayout.LayoutParams(0,-2,1)); }

    static GradientDrawable engineBackground(Context c, int alpha) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.argb(alpha, 42, 42, 52), Color.argb(alpha, 23, 23, 30)});
        d.setCornerRadius(dp(c, 18));
        d.setStroke(dp(c, 1), 0x664e4e5d);
        return d;
    }

    /** OEM-style instrument; the value always comes from the game's TaskFpsCallback. */
    static final class EngineGauge extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private String value = "—";
        EngineGauge(Context c) { super(c); setFps(value); }
        void setFps(String fps) {
            value = fps;
            setContentDescription(getContext().getString(R.string.gaming_fps, fps));
            invalidate();
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth()/2f, cy = getHeight()/2f, r = Math.min(getHeight()*.43f, getWidth()*.28f);
            int accent = accent(getContext());
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(dp(getContext(), 2)); paint.setColor(0xff494955);
            canvas.drawCircle(cx, cy, r, paint);
            paint.setColor(accent); paint.setStrokeWidth(dp(getContext(), 3));
            canvas.drawArc(cx-r, cy-r, cx+r, cy+r, 135, 270, false, paint);
            // Subtle, bounded glow and wings, rather than a screen-sized chart card.
            for (int i = 3; i >= 1; i--) {
                paint.setStrokeWidth(dp(getContext(), i*2));
                paint.setAlpha(18);
                canvas.drawLine(cx-r-dp(getContext(), 24), cy, cx-r-dp(getContext(), 5), cy, paint);
                canvas.drawLine(cx+r+dp(getContext(), 5), cy, cx+r+dp(getContext(), 24), cy, paint);
            }
            paint.setAlpha(255); paint.setStrokeWidth(dp(getContext(), 2));
            canvas.drawLine(cx-r-dp(getContext(), 22), cy, cx-r-dp(getContext(), 6), cy, paint);
            canvas.drawLine(cx+r+dp(getContext(), 6), cy, cx+r+dp(getContext(), 22), cy, paint);
            paint.setStyle(Paint.Style.FILL); paint.setColor(TEXT); paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            paint.setTextSize(dp(getContext(), 24)); canvas.drawText(value, cx, cy+dp(getContext(), 3), paint);
            paint.setColor(MUTED); paint.setTextSize(dp(getContext(), 9));
            canvas.drawText("FPS", cx, cy+dp(getContext(), 17), paint);
        }
    }

    static final class Icon extends View {
        final String type; final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); int color;
        Icon(Context c,String type,int color) { super(c); this.type=type;this.color=color;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas); int save=canvas.save(); canvas.scale(getWidth()/24f,getHeight()/24f);
            p.setColor(color);p.setStrokeWidth(1.8f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setStyle(Paint.Style.STROKE);
            switch(type) {
                case "wifi":
                    canvas.drawArc(1,4,23,22,220,100,false,p);canvas.drawArc(5,9,19,21,220,100,false,p);
                    canvas.drawArc(9,14,15,20,220,100,false,p);canvas.drawPoint(12,20,p);break;
                case "volume":
                    Path speaker=new Path();speaker.moveTo(3,9);speaker.lineTo(7,9);speaker.lineTo(12,5);speaker.lineTo(12,19);speaker.lineTo(7,15);speaker.lineTo(3,15);speaker.close();canvas.drawPath(speaker,p);
                    canvas.drawArc(11,7,20,17,-65,130,false,p);canvas.drawArc(9,3,25,21,-58,116,false,p);break;
                case "sun":
                    canvas.drawCircle(12,12,4,p);for(int i=0;i<8;i++){double a=Math.PI*i/4;canvas.drawLine(12+(float)Math.cos(a)*8,12+(float)Math.sin(a)*8,12+(float)Math.cos(a)*10,12+(float)Math.sin(a)*10,p);}break;
                case "temperature":
                    canvas.drawRoundRect(9,2,15,17,3,3,p);canvas.drawCircle(12,18,4,p);canvas.drawLine(12,7,12,18,p);break;
                case "screenshot":
                    for(int i=0;i<4;i++){canvas.save();canvas.rotate(90*i,12,12);canvas.drawLine(3,9,3,3,p);canvas.drawLine(3,3,9,3,p);canvas.restore();}break;
                case "record": canvas.drawCircle(12,12,8,p);p.setStyle(Paint.Style.FILL);canvas.drawCircle(12,12,4,p);break;
                case "focus": canvas.drawCircle(12,12,6,p);canvas.drawCircle(12,12,2,p);for(int i=0;i<4;i++){canvas.save();canvas.rotate(i*90,12,12);canvas.drawLine(12,2,12,6,p);canvas.restore();}break;
                case "lock": canvas.drawRoundRect(5,10,19,21,2,2,p);canvas.drawArc(8,2,16,14,180,180,false,p);canvas.drawLine(12,14,12,17,p);break;
                case "clean": canvas.drawLine(10,13,19,3,p);canvas.drawLine(5,12,14,19,p);canvas.drawLine(5,12,2,19,p);canvas.drawLine(2,19,9,23,p);canvas.drawLine(9,23,14,19,p);canvas.drawLine(7,15,4,20,p);break;
                case "play": Path play=new Path();play.moveTo(7,4);play.lineTo(20,12);play.lineTo(7,20);play.close();p.setStyle(Paint.Style.FILL);canvas.drawPath(play,p);break;
                case "pause": p.setStyle(Paint.Style.FILL);canvas.drawRoundRect(6,4,10,20,1,1,p);canvas.drawRoundRect(14,4,18,20,1,1,p);break;
                case "prev":
                    p.setStyle(Paint.Style.FILL);canvas.drawRect(5,5,7.5f,19,p);
                    Path pv=new Path();pv.moveTo(19,5);pv.lineTo(9,12);pv.lineTo(19,19);pv.close();canvas.drawPath(pv,p);break;
                case "next":
                    p.setStyle(Paint.Style.FILL);canvas.drawRect(16.5f,5,19,19,p);
                    Path nx=new Path();nx.moveTo(5,5);nx.lineTo(15,12);nx.lineTo(5,19);nx.close();canvas.drawPath(nx,p);break;
                case "music":
                    canvas.drawCircle(7.5f,17.5f,2.5f,p);canvas.drawCircle(16.5f,15.5f,2.5f,p);
                    canvas.drawLine(10,17.5f,10,6,p);canvas.drawLine(19,15.5f,19,4,p);canvas.drawLine(10,6,19,4,p);break;
                case "back": canvas.drawLine(15,4,7,12,p);canvas.drawLine(7,12,15,20,p);break;
                case "close": canvas.drawLine(5,5,19,19,p);canvas.drawLine(19,5,5,19,p);break;
                case "more": p.setStyle(Paint.Style.FILL);for(int y=5;y<22;y+=7)canvas.drawCircle(12,y,1.5f,p);break;
                case "edit": canvas.drawLine(5,18,17,6,p);canvas.drawLine(8,21,20,9,p);canvas.drawLine(5,18,4,22,p);canvas.drawLine(4,22,8,21,p);canvas.drawLine(16,5,20,9,p);break;
                case "plus": canvas.drawLine(4,12,20,12,p);canvas.drawLine(12,4,12,20,p);break;
                case "apps":
                    for(int x=3;x<=14;x+=11)for(int y=3;y<=14;y+=11)canvas.drawRoundRect(x,y,x+7,y+7,1,1,p);break;
                default:
                    canvas.drawRoundRect(2,6,22,19,5,5,p);canvas.drawLine(6,12,12,12,p);canvas.drawLine(9,9,9,15,p);canvas.drawPoint(17,11,p);canvas.drawPoint(19,14,p);
            }
            canvas.restoreToCount(save);
        }
    }
    static final class Chart extends View {
        static final int MAX_SAMPLES = 60;
        private final ArrayDeque<Float> points=new ArrayDeque<>();
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gridPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint labelPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path linePath=new Path();
        private final Path fillPath=new Path();
        Chart(Context c){
            super(c);
            setContentDescription(c.getString(R.string.gaming_fps_history));
            gridPaint.setColor(0x22ffffff);
            gridPaint.setStrokeWidth(Math.max(1f, dp(c, .75f)));
            labelPaint.setColor(0x88a4a7b0);
            labelPaint.setTextSize(dp(c, 8));
            labelPaint.setFontFeatureSettings("tnum");
        }
        void sample(float fps){
            points.addLast(fps);
            while(points.size()>MAX_SAMPLES)points.removeFirst();
            invalidate();
        }
        void setHistory(float[] history){
            points.clear();
            if(history!=null)for(float v:history)if(Float.isFinite(v)&&v>=0f)points.addLast(v);
            while(points.size()>MAX_SAMPLES)points.removeFirst();
            invalidate();
        }
        void clear(){points.clear();invalidate();}
        float average(){
            float sum=0;int n=0;for(float v:points)if(Float.isFinite(v)&&v>=0f){sum+=v;n++;}
            return n==0?Float.NaN:sum/n;
        }
        float min(){
            float m=Float.MAX_VALUE;int n=0;for(float v:points)if(Float.isFinite(v)&&v>=0f){m=Math.min(m,v);n++;}
            return n==0?Float.NaN:m;
        }
        float max(){
            float m=0;int n=0;for(float v:points)if(Float.isFinite(v)&&v>=0f){m=Math.max(m,v);n++;}
            return n==0?Float.NaN:m;
        }
        private static int lineColor(float latest, float ceiling){
            if(!Float.isFinite(latest))return 0xff8fdcff;
            float ratio=latest/Math.max(30f,ceiling);
            if(ratio>=0.85f)return 0xff2ee59d;
            if(ratio>=0.65f)return 0xff62d4ff;
            if(ratio>=0.45f)return 0xffffc857;
            return 0xffff6b6b;
        }
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            float w=getWidth(), h=getHeight();
            if(w<=0||h<=0)return;
            float topPad=dp(getContext(), 6), botPad=dp(getContext(), 6), leftPad=dp(getContext(), 22);
            float plotW=Math.max(1f, w-leftPad-dp(getContext(), 4));
            float plotH=Math.max(1f, h-topPad-botPad);
            float peak=60f;
            for(float f:points)if(Float.isFinite(f))peak=Math.max(peak,f);
            float ceiling=peak>95f?120f:peak>65f?90f:60f;

            // Subtle horizontal reference grid lines.
            float[] ticks={0f, ceiling*0.5f, ceiling};
            for(float t:ticks){
                float y=topPad+plotH*(1f-t/ceiling);
                c.drawLine(leftPad,y,w-dp(getContext(),4),y,gridPaint);
                c.drawText(Integer.toString(Math.round(t)),dp(getContext(),1),y+dp(getContext(),3),labelPaint);
            }

            if(points.size()<2)return;
            Float[] arr=points.toArray(new Float[0]);
            int n=arr.length;
            float latest=Float.NaN;
            linePath.reset(); fillPath.reset();
            float prevX=0, prevY=0, startX=0;
            boolean open=false;
            for(int i=0;i<n;i++){
                float val=arr[i];
                float x=leftPad+i*plotW/Math.max(1f,n-1);
                if(!Float.isFinite(val)||val<0f){open=false;continue;}
                float clamped=Math.max(0f,Math.min(ceiling,val));
                float y=topPad+plotH*(1f-clamped/ceiling);
                latest=val;
                if(!open){
                    linePath.moveTo(x,y);
                    fillPath.moveTo(x,topPad+plotH);
                    fillPath.lineTo(x,y);
                    startX=x;
                    open=true;
                }else{
                    float cx=(prevX+x)*0.5f;
                    linePath.cubicTo(cx,prevY,cx,y,x,y);
                    fillPath.cubicTo(cx,prevY,cx,y,x,y);
                }
                prevX=x; prevY=y;
            }
            if(!open)return;
            int color=lineColor(latest, ceiling);
            fillPath.lineTo(prevX,topPad+plotH);
            fillPath.lineTo(startX,topPad+plotH);
            fillPath.close();

            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(0,topPad,0,topPad+plotH,
                    Color.argb(85,Color.red(color),Color.green(color),Color.blue(color)),
                    Color.argb(0,Color.red(color),Color.green(color),Color.blue(color)),
                    Shader.TileMode.CLAMP));
            c.drawPath(fillPath,paint);
            paint.setShader(null);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(getContext(), 2));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
            c.drawPath(linePath,paint);

            // Live glowing head marker.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(72,Color.red(color),Color.green(color),Color.blue(color)));
            c.drawCircle(prevX,prevY,dp(getContext(),5),paint);
            paint.setColor(color);
            c.drawCircle(prevX,prevY,dp(getContext(),2.5f),paint);
        }
    }
    /** Original procedural art uses the installed app's own icon, never a fake game/banner download. */
    static final class Banner extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);final Drawable icon;final boolean hero;
        Banner(Context c,Drawable icon,boolean hero){super(c);this.icon=icon;this.hero=hero;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);float w=getWidth(),h=getHeight();
            paint.setShader(new LinearGradient(0,0,w,h,new int[]{0xff402531,0xff25232f,0xff111116},null,Shader.TileMode.CLAMP));canvas.drawRoundRect(0,0,w,h,dp(getContext(),18),dp(getContext(),18),paint);paint.setShader(null);
            paint.setColor(accent(getContext()));paint.setAlpha(65);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(getContext(),1));
            for(int i=0;i<7;i++)canvas.drawLine(w*.2f+i*w*.13f,0,w*.03f+i*w*.14f,h,paint);
            canvas.drawOval(w*.38f,h*.07f,w*.96f,h*.88f,paint);canvas.drawOval(w*.32f,h*.18f,w,h*.75f,paint);
            paint.setStyle(Paint.Style.FILL);paint.setAlpha(255);
            if(icon!=null){int s=(int)Math.min(h*.53f,w*.3f);int left=(int)(w*.65f-s*.5f),top=(int)((h-s)*.45f);icon.setBounds(left,top,left+s,top+s);icon.draw(canvas);}
        }
    }
    private GamingUi(){}
}
