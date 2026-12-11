package dev.luma.tv;

import android.app.Dialog;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

/** The weather in detail, over Home: now (feels like, humidity, wind, rain, UV, sunrise and sunset), the next
 *  24 hours and the next 7 days. Opened with OK on the Weather widget; OK or Back closes it. Same source as the
 *  widget (Open-Meteo, the city's rounded coordinates only); the last forecast is kept for 30 minutes. */
final class WeatherDetail {
    static final long FRESH=30*60000L;
    static final int TEXT=0xFFFFFFFF,SOFT=0xB3FFFFFF,QUIET=0x80FFFFFF;
    final WidgetBoard.Host host;
    final Places.Place place;
    final boolean fahrenheit;
    final Dialog dialog;
    final FrameLayout root;
    final TextView status;

    WeatherDetail(WidgetBoard.Host host,Places.Place place){
        this.host=host;this.place=place;fahrenheit=WeatherWidget.fahrenheit(host.prefs(),place);
        dialog=new Dialog(host.activity(),android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        root=new FrameLayout(host.activity()){@Override public boolean dispatchKeyEvent(KeyEvent e){
            int k=e.getKeyCode();
            if(e.getAction()==KeyEvent.ACTION_UP&&(k==KeyEvent.KEYCODE_DPAD_CENTER||k==KeyEvent.KEYCODE_ENTER||k==KeyEvent.KEYCODE_BACK)){dialog.dismiss();return true;}
            return k==KeyEvent.KEYCODE_DPAD_CENTER||k==KeyEvent.KEYCODE_ENTER||super.dispatchKeyEvent(e);}};
        root.setBackgroundColor(0xFF101216); // opaque: Home does not show throughroot.setFocusable(true);root.setFocusableInTouchMode(true);
        status=text("Loading the forecast…",16,SOFT,"sans-serif");status.setGravity(Gravity.CENTER);root.addView(status,pos(960,24,0,258));
        dialog.setContentView(root);
        Window w=dialog.getWindow();
        if(w!=null){w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.setLayout(-1,-1);}
    }

    void show(){
        dialog.show();root.requestFocus();
        if(root.getAlpha()==1&&host.motion()){root.setAlpha(0);root.animate().alpha(1).setDuration(220).start();}
        try{String raw=host.prefs().getString("weather_detail_json","");
            if(!raw.isEmpty()&&key().equals(host.prefs().getString("weather_detail_key",""))&&System.currentTimeMillis()-host.prefs().getLong("weather_detail_at",0)<FRESH){fill(new JSONObject(raw));return;}
        }catch(JSONException ignored){}
        load();
    }
    private String key(){return place==null?"?":String.format(Locale.US,"%.2f,%.2f%s",place.lat,place.lon,fahrenheit?"F":"C");}
    private void load(){
        if(place==null){status.setText("Set the TV's time zone to see the weather");return;}
        final String key=key();
        WidgetBoard.IO.execute(()->{
            JSONObject result=null;
            try{
                String url=String.format(Locale.US,"https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f"
                    +"&current=temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,weather_code,wind_speed_10m,wind_direction_10m,is_day"
                    +"&hourly=temperature_2m,weather_code,precipitation_probability,is_day"
                    +"&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset,uv_index_max"
                    +"&timezone=auto&forecast_days=7&forecast_hours=25%s",
                    place.lat,place.lon,fahrenheit?"&temperature_unit=fahrenheit&wind_speed_unit=mph&precipitation_unit=inch":"");
                result=new JSONObject(Places.get(url));
                if(!result.has("current"))result=null;
            }catch(Exception e){Diag.warn("Weather","detail failed: "+e.getClass().getSimpleName());}
            final JSONObject done=result;
            root.post(()->{
                if(!dialog.isShowing())return;
                if(done==null){status.setText("Weather is unavailable right now");return;}
                host.prefs().edit().putString("weather_detail_json",done.toString()).putLong("weather_detail_at",System.currentTimeMillis()).putString("weather_detail_key",key).apply();
                fill(done);
            });
        });
    }

    private void fill(JSONObject data){
        try{
            status.setVisibility(View.GONE);
            JSONObject now=data.getJSONObject("current"),day=data.getJSONObject("daily"),hour=data.getJSONObject("hourly");
            int code=now.optInt("weather_code");boolean isDay=now.optInt("is_day",1)==1;
            // Head: the city and the conditions on the left, the temperature on the right.
            Glyph pin=new Glyph(host.activity()).kind("pin").color(SOFT);root.addView(pin,pos(14,14,64,48));
            root.addView(text(place.name,28,TEXT,"sans-serif-medium"),pos(560,36,84,38));
            root.addView(text(L.t(Glyph.weatherName(code))+"  ·  "+L.f("H:{0}   L:{1}",deg(day.getJSONArray("temperature_2m_max").getDouble(0)),deg(day.getJSONArray("temperature_2m_min").getDouble(0))),16,SOFT,"sans-serif"),pos(560,22,66,80));
            Glyph big=new Glyph(host.activity()).kind(Glyph.weather(code,isDay)).color(TEXT);root.addView(big,pos(56,56,712,36));
            TextView temp=text(deg(now.getDouble("temperature_2m")),58,TEXT,"sans-serif-light");temp.setGravity(Gravity.END);root.addView(temp,pos(120,68,776,30));
            TextView hint=text("OK or Back closes",11.5f,QUIET,"sans-serif");hint.setGravity(Gravity.END);root.addView(hint,pos(300,16,596,104));

            // Six facts about now.
            String wind=Math.round(now.optDouble("wind_speed_10m"))+(fahrenheit?" mph ":" km/h ")+L.t(compass(now.optDouble("wind_direction_10m")));
            String rain=now.optDouble("precipitation",0)>0?String.format(Lang.locale(),fahrenheit?"%.2f in":"%.1f mm",now.optDouble("precipitation")):(day.getJSONArray("precipitation_probability_max").optInt(0)+" %");
            String[][] facts={
                {"Feels like",deg(now.optDouble("apparent_temperature"))},
                {"Humidity",now.optInt("relative_humidity_2m")+" %"},
                {"Wind",wind},
                {"Precipitation",rain},
                {"UV index",String.valueOf(Math.round(day.getJSONArray("uv_index_max").optDouble(0)))},
                {"Sunrise",time(day.getJSONArray("sunrise").optString(0))+"  ·  "+time(day.getJSONArray("sunset").optString(0))}};
            float fx=64,fw=(832-5*10)/6f;
            for(String[] f:facts){
                FrameLayout card=new FrameLayout(host.activity());card.setBackground(round(0x1AFFFFFF,16));
                card.addView(text(f[0].equals("Sunrise")?L.t("Sunrise")+" · "+L.t("Sunset"):L.t(f[0]),11.5f,QUIET,"sans-serif-medium"),pos(fw-24,15,12,12));
                card.addView(text(f[1],17,TEXT,"sans-serif-medium"),pos(fw-24,24,12,32));
                root.addView(card,pos(fw,66,fx,132));fx+=fw+10;
            }

            // The next 24 hours, every two hours.
            root.addView(text("Next 24 hours",13,SOFT,"sans-serif-medium"),pos(400,18,64,218));
            JSONArray times=hour.getJSONArray("time"),temps=hour.getJSONArray("temperature_2m"),codes=hour.getJSONArray("weather_code");
            JSONArray rainP=hour.optJSONArray("precipitation_probability"),days=hour.optJSONArray("is_day");
            LinearLayout hours=new LinearLayout(host.activity());hours.setBackground(round(0x14FFFFFF,18));
            for(int i=0;i<Math.min(25,times.length());i+=2){
                LinearLayout col=column();
                col.addView(label(i==0?L.t("Now"):times.getString(i).substring(11,13),11.5f,QUIET),new LinearLayout.LayoutParams(-1,px(15)));
                col.addView(glyph(Glyph.weather(codes.optInt(i),days==null||days.optInt(i,1)==1)),glyphParams());
                col.addView(label(deg(temps.getDouble(i)),14,TEXT),new LinearLayout.LayoutParams(-1,px(18)));
                int p=rainP==null?0:rainP.optInt(i);
                col.addView(label(p>=10?p+" %":"",11,0xFF7CC4FF),new LinearLayout.LayoutParams(-1,px(14)));
                hours.addView(col,new LinearLayout.LayoutParams(0,-1,1));
            }
            root.addView(hours,pos(832,96,64,240));

            // The next 7 days: name, glyph, chance of rain, low, a bar from low to high, high.
            root.addView(text("Next 7 days",13,SOFT,"sans-serif-medium"),pos(400,18,64,348));
            JSONArray dTime=day.getJSONArray("time"),dCode=day.getJSONArray("weather_code"),dMax=day.getJSONArray("temperature_2m_max"),dMin=day.getJSONArray("temperature_2m_min"),dRain=day.getJSONArray("precipitation_probability_max");
            double lowest=Double.MAX_VALUE,highest=-Double.MAX_VALUE;
            for(int i=0;i<dTime.length();i++){lowest=Math.min(lowest,dMin.getDouble(i));highest=Math.max(highest,dMax.getDouble(i));}
            SimpleDateFormat in=new SimpleDateFormat("yyyy-MM-dd",Locale.US),name=new SimpleDateFormat("EEEE",Lang.locale());
            FrameLayout week=new FrameLayout(host.activity());week.setBackground(round(0x14FFFFFF,18));
            float rowH=21.5f;
            for(int i=0;i<Math.min(7,dTime.length());i++){
                float y=8+i*rowH;
                week.addView(text(i==0?L.t("Today"):name.format(in.parse(dTime.getString(i))),13,TEXT,"sans-serif-medium"),pos(160,18,16,y+1));
                week.addView(glyph(Glyph.weather(dCode.optInt(i),true)),pos(17,17,196,y+1));
                int p=dRain.optInt(i);TextView r=text(p>=10?p+" %":"",11.5f,0xFF7CC4FF,"sans-serif-medium");week.addView(r,pos(60,16,224,y+2));
                TextView lo=text(deg(dMin.getDouble(i)),13,SOFT,"sans-serif-medium");lo.setGravity(Gravity.END);week.addView(lo,pos(48,18,300,y+1));
                float span=(float)Math.max(1,highest-lowest),bx=360,bw=400;
                View track=new View(host.activity());track.setBackground(round(0x26FFFFFF,3));week.addView(track,pos(bw,5,bx,y+8));
                View bar=new View(host.activity());
                GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xFF64B5F6,0xFFFFB74D});g.setCornerRadius(px(3));bar.setBackground(g);
                float from=(float)((dMin.getDouble(i)-lowest)/span),to=(float)((dMax.getDouble(i)-lowest)/span);
                week.addView(bar,pos(Math.max(6,bw*(to-from)),5,bx+bw*from,y+8));
                TextView hi=text(deg(dMax.getDouble(i)),13,TEXT,"sans-serif-medium");week.addView(hi,pos(48,18,774,y+1));
            }
            root.addView(week,pos(832,8+7*rowH+6,64,370));
            if(host.motion()){root.setAlpha(.0f);root.animate().alpha(1).setDuration(260).start();}
        }catch(Exception e){status.setVisibility(View.VISIBLE);status.setText("Weather is unavailable right now");Diag.warn("Weather","detail layout: "+e.getClass().getSimpleName());}
    }

    private String deg(double v){return Math.round(v)+"°";}
    private static String time(String iso){return iso!=null&&iso.length()>=16?iso.substring(11,16):"";}
    /** Wind direction as a compass point (where the wind comes from). */
    private static String compass(double degrees){
        String[] points={"N","NE","E","SE","S","SW","W","NW"};
        return points[(int)Math.round(((degrees%360)+360)%360/45)%8];
    }
    private int px(float v){return Math.round(v*host.unit());}
    private FrameLayout.LayoutParams pos(float w,float h,float x,float y){FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(w<0?(int)w:px(w),h<0?(int)h:px(h));p.setMarginStart(px(x));p.topMargin=px(y);return p;}
    private TextView text(CharSequence value,float size,int color,String family){
        TextView t=Lang.text(host.activity());t.setText(value);t.setTextColor(color);t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(size));
        t.setTypeface(Typeface.create(family,Typeface.NORMAL));t.setIncludeFontPadding(false);t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);return t;
    }
    private TextView label(String value,float size,int color){TextView t=text(value,size,color,"sans-serif-medium");t.setGravity(Gravity.CENTER);return t;}
    private LinearLayout column(){LinearLayout c=new LinearLayout(host.activity());c.setOrientation(LinearLayout.VERTICAL);c.setGravity(Gravity.CENTER_HORIZONTAL);c.setPadding(0,px(12),0,0);return c;}
    private Glyph glyph(String kind){return new Glyph(host.activity()).kind(kind).color(0xE6FFFFFF);}
    private LinearLayout.LayoutParams glyphParams(){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(px(20),px(20));p.topMargin=px(5);p.bottomMargin=px(5);return p;}
    private GradientDrawable round(int color,float radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(px(radius));return d;}
}
