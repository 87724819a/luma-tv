package dev.luma.tv;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Process;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

/** Usage statistics, kept only on this TV. Two sources:
 *  - every app Luma opens (time and package), always;
 *  - with Usage access (adb shell appops set dev.luma.tv GET_USAGE_STATS allow), Android's own usage events, read
 *    into sessions (start, end, package): apps opened any way, and for how long.
 *  Android keeps its events for a limited time only, so Luma copies them into its own file whenever Home comes back.
 *  Entries older than 400 days are dropped. A CSV copy for a spreadsheet is written to the app's external folder. */
final class Stats {
    private Stats(){}
    static final String SESSIONS="stats_sessions.csv",LAUNCHES="stats_launches.csv",EXPORT="luma-statistik.csv";
    static final long DAY=86400000L,KEEP=400*DAY,GAP=30000,SHORTEST=3000;
    /** Launchers and system screens are not counted as apps. */
    static final Set<String> SKIP=new HashSet<>(Arrays.asList("com.google.android.tvlauncher","com.google.android.apps.tv.launcherx",
        "com.android.systemui","com.google.android.tungsten.setupwraith","com.android.tv.settings"));

    /** A stretch of time in one app; end equals start when only the opening is known (no Usage access). */
    static final class Session{final long start,end;final String pkg;Session(long start,long end,String pkg){this.start=start;this.end=end;this.pkg=pkg;}
        long length(){return Math.max(0,end-start);}}

    static SharedPreferences prefs(Context c){return c.getSharedPreferences("stats",Context.MODE_PRIVATE);}

    /** Luma opened an app. */
    static void launched(Context c,String pkg){append(c,LAUNCHES,System.currentTimeMillis()+","+pkg+"\n");}

    @SuppressWarnings("deprecation")
    static boolean usageAllowed(Context c){
        try{AppOpsManager ops=(AppOpsManager)c.getSystemService(Context.APP_OPS_SERVICE);
            return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,Process.myUid(),c.getPackageName())==AppOpsManager.MODE_ALLOWED;
        }catch(Exception e){return false;}
    }

    /** Copies Android's usage events since the last time into sessions. Blocks: call it off the main thread. */
    static synchronized void importUsage(Context c){
        if(!usageAllowed(c))return;
        SharedPreferences p=prefs(c);long now=System.currentTimeMillis();
        boolean first=!p.contains("imported");
        long from=first?now-60*DAY:p.getLong("imported",now);
        UsageStatsManager m=(UsageStatsManager)c.getSystemService(Context.USAGE_STATS_SERVICE);
        UsageEvents events;try{events=m.queryEvents(from,now);}catch(Exception e){return;}
        if(events==null)return;
        PackageManager pm=c.getPackageManager();HashMap<String,Boolean> apps=new HashMap<>();
        StringBuilder out=new StringBuilder();UsageEvents.Event e=new UsageEvents.Event();
        String current=null;long start=0,paused=-1,earliest=-1;
        while(events.hasNextEvent()){
            events.getNextEvent(e);int type=e.getEventType();long t=e.getTimeStamp();String pkg=e.getPackageName();
            if(earliest<0)earliest=t;
            if(type==1){ // activity resumed
                if(current!=null&&(!current.equals(pkg)||paused>0&&t-paused>GAP)){close(c,pm,apps,out,current,start,paused>0?paused:t);current=null;}
                if(current==null){current=pkg;start=t;}
                paused=-1;
            }else if(type==2&&pkg.equals(current))paused=t; // activity paused
            else if((type==16||type==26)&&current!=null){close(c,pm,apps,out,current,start,paused>0?paused:t);current=null;paused=-1;} // screen off, shutdown
        }
        long next=now;
        if(current!=null){if(paused>0&&now-paused>GAP)close(c,pm,apps,out,current,start,paused);else next=start;} // still open: read again next time
        if(out.length()>0)append(c,SESSIONS,out.toString());
        SharedPreferences.Editor edit=p.edit().putLong("imported",next);
        if(first)edit.putLong("since",earliest>0?earliest:now);
        edit.apply();
        prune(c);
    }
    private static void close(Context c,PackageManager pm,HashMap<String,Boolean> apps,StringBuilder out,String pkg,long start,long end){
        if(end-start<SHORTEST||pkg.equals(c.getPackageName())||SKIP.contains(pkg))return;
        Boolean app=apps.get(pkg);
        if(app==null){app=pm.getLeanbackLaunchIntentForPackage(pkg)!=null||pm.getLaunchIntentForPackage(pkg)!=null;apps.put(pkg,app);}
        if(app)out.append(start).append(',').append(end).append(',').append(pkg).append('\n');
    }

    /** Everything since a time: Android's sessions, and the openings by Luma from before Usage access began (or all
     *  of them without it). */
    static synchronized ArrayList<Session> since(Context c,long since){
        ArrayList<Session> list=new ArrayList<>();
        boolean usage=prefs(c).contains("since");long from=prefs(c).getLong("since",Long.MAX_VALUE);
        if(usage)for(String line:read(c,SESSIONS)){String[] f=line.split(",");if(f.length<3)continue;
            try{long s=Long.parseLong(f[0]),e=Long.parseLong(f[1]);if(s>=since)list.add(new Session(s,e,f[2]));}catch(NumberFormatException ignored){}}
        for(String line:read(c,LAUNCHES)){String[] f=line.split(",");if(f.length<2)continue;
            try{long t=Long.parseLong(f[0]);if(t>=since&&t<from)list.add(new Session(t,t,f[1]));}catch(NumberFormatException ignored){}}
        Collections.sort(list,(a,b)->Long.compare(a.start,b.start));
        return list;
    }
    static boolean durations(Context c){return prefs(c).contains("since");}

    /** The CSV copy: semicolons and a German header, for Excel and Power BI. adb pull
     *  /sdcard/Android/data/dev.luma.tv/files/luma-statistik.csv */
    static synchronized void export(Context c,Map<String,String> labels){
        File dir=c.getExternalFilesDir(null);if(dir==null)return;
        SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.GERMANY);
        StringBuilder b=new StringBuilder("start;ende;dauer_sekunden;paket;app\n");
        for(Session s:since(c,0)){
            String label=labels.containsKey(s.pkg)?labels.get(s.pkg):s.pkg;
            b.append(f.format(new Date(s.start))).append(';').append(s.end>s.start?f.format(new Date(s.end)):"").append(';')
             .append(s.end>s.start?String.valueOf(s.length()/1000):"").append(';').append(s.pkg).append(';').append(label.replace(';',',')).append('\n');
        }
        try(OutputStream o=new FileOutputStream(new File(dir,EXPORT))){o.write(new byte[]{(byte)0xEF,(byte)0xBB,(byte)0xBF});o.write(b.toString().getBytes(StandardCharsets.UTF_8));}catch(IOException ignored){}
    }

    private static synchronized void append(Context c,String name,String text){
        try(OutputStream o=c.openFileOutput(name,Context.MODE_APPEND)){o.write(text.getBytes(StandardCharsets.UTF_8));}catch(IOException ignored){}
    }
    private static ArrayList<String> read(Context c,String name){
        ArrayList<String> lines=new ArrayList<>();
        try(BufferedReader r=new BufferedReader(new InputStreamReader(c.openFileInput(name),StandardCharsets.UTF_8))){String l;while((l=r.readLine())!=null)if(!l.isEmpty())lines.add(l);}catch(IOException ignored){}
        return lines;
    }
    /** Once a day: drops what is older than KEEP. */
    private static void prune(Context c){
        SharedPreferences p=prefs(c);long now=System.currentTimeMillis();
        if(now-p.getLong("pruned",0)<DAY)return;
        for(String name:new String[]{SESSIONS,LAUNCHES}){
            StringBuilder keep=new StringBuilder();
            for(String line:read(c,name)){int comma=line.indexOf(',');try{if(Long.parseLong(line.substring(0,comma))>=now-KEEP)keep.append(line).append('\n');}catch(Exception ignored){}}
            try(OutputStream o=c.openFileOutput(name,Context.MODE_PRIVATE)){o.write(keep.toString().getBytes(StandardCharsets.UTF_8));}catch(IOException ignored){}
        }
        p.edit().putLong("pruned",now).apply();
    }
}
