package dev.luma.tv;

import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

/** The Bundesliga from OpenLigaDB (api.openligadb.de: free, no account or key, 60 requests a minute). Luma asks
 *  for the last change of the matchday first and loads matches and table only when something changed. The last
 *  answers are kept, so the page shows at once and offline. */
final class Football {
    private Football(){}
    static final String API="https://api.openligadb.de/",LEAGUE="bl1";
    /** The club Home highlights: its name contains this. */
    static final String FAVOURITE="Bayern";

    static final class Goal{int minute,score1,score2;String scorer="";boolean penalty,ownGoal,overtime;}
    static final class Match{String home="",away="",homeShort="",awayShort="",group="",stadium="",city="";int id,homeId,awayId,goals1=-1,goals2=-1,half1=-1,half2=-1,viewers;long kickoff;boolean finished,live;
        final ArrayList<Goal> goals=new ArrayList<>();}
    static final class Row{int rank,id,matches,diff,points;String name="",shortName="";}

    /** The season that runs now: from July, this year's. */
    static int season(){Calendar c=Calendar.getInstance();int y=c.get(Calendar.YEAR);return c.get(Calendar.MONTH)>=Calendar.JULY?y:y-1;}

    static String get(String path) throws Exception {return Places.get(API+path);}
    static int currentGroup() throws Exception {return new JSONObject(get("getcurrentgroup/"+LEAGUE)).optInt("groupOrderID",1);}
    static String lastChange(int season,int group) throws Exception {return get("getlastchangedate/"+LEAGUE+"/"+season+"/"+group).trim();}
    static String matchesJson(int season,int group) throws Exception {return get("getmatchdata/"+LEAGUE+"/"+season+"/"+group);}
    static String tableJson(int season) throws Exception {return get("getbltable/"+LEAGUE+"/"+season);}
    static String teamJson(int teamId) throws Exception {return get("getmatchesbyteamid/"+teamId+"/3/3");}
    static String matchJson(int matchId) throws Exception {return get("getmatchdata/"+matchId);}
    static String seasonJson(int season) throws Exception {return get("getmatchdata/"+LEAGUE+"/"+season);}
    static String meetingsJson(int team1,int team2) throws Exception {return get("getmatchdata/"+team1+"/"+team2);}

    static ArrayList<Match> matches(String json){
        ArrayList<Match> list=new ArrayList<>();
        try{JSONArray a=new JSONArray(json);for(int i=0;i<a.length();i++)list.add(match(a.getJSONObject(i)));}catch(Exception ignored){}
        Collections.sort(list,(x,y)->Long.compare(x.kickoff,y.kickoff));
        return list;
    }
    static Match match(JSONObject o){
        Match m=new Match();
        JSONObject t1=o.optJSONObject("team1"),t2=o.optJSONObject("team2");
        if(t1!=null){m.home=t1.optString("teamName");m.homeShort=t1.optString("shortName");m.homeId=t1.optInt("teamId");}
        if(t2!=null){m.away=t2.optString("teamName");m.awayShort=t2.optString("shortName");m.awayId=t2.optInt("teamId");}
        m.kickoff=utc(o.optString("matchDateTimeUTC"));m.id=o.optInt("matchID");m.viewers=o.optInt("numberOfViewers",0);
        JSONObject group=o.optJSONObject("group");if(group!=null)m.group=group.optString("groupName");
        JSONObject place=o.optJSONObject("location");if(place!=null){m.stadium=place.optString("locationStadium");m.city=place.optString("locationCity");}
        JSONArray goalList=o.optJSONArray("goals");
        if(goalList!=null)for(int i=0;i<goalList.length();i++){JSONObject g=goalList.optJSONObject(i);if(g==null)continue;Goal goal=new Goal();
            goal.minute=g.optInt("matchMinute");goal.score1=g.optInt("scoreTeam1");goal.score2=g.optInt("scoreTeam2");goal.scorer=g.optString("goalGetterName");
            if(goal.scorer.equals("null"))goal.scorer="";goal.penalty=g.optBoolean("isPenalty");goal.ownGoal=g.optBoolean("isOwnGoal");goal.overtime=g.optBoolean("isOvertime");m.goals.add(goal);}
        m.finished=o.optBoolean("matchIsFinished");
        // The final result (type 2) once finished; while it runs, the newest goal's score (or 0:0).
        JSONArray results=o.optJSONArray("matchResults");JSONObject pick=null;int order=-1;
        if(results!=null)for(int i=0;i<results.length();i++){JSONObject r=results.optJSONObject(i);if(r==null)continue;
            if(r.optInt("resultTypeID")==2){pick=r;break;}
            if(r.optInt("resultOrderID")>order){order=r.optInt("resultOrderID");pick=r;}}
        if(pick!=null){m.goals1=pick.optInt("pointsTeam1");m.goals2=pick.optInt("pointsTeam2");}
        if(results!=null)for(int i=0;i<results.length();i++){JSONObject r=results.optJSONObject(i);if(r!=null&&r.optInt("resultTypeID")==1){m.half1=r.optInt("pointsTeam1");m.half2=r.optInt("pointsTeam2");}}
        if(!m.finished&&m.kickoff>0&&System.currentTimeMillis()>=m.kickoff){
            m.live=System.currentTimeMillis()<m.kickoff+150*60000L;
            JSONArray goals=o.optJSONArray("goals");
            if(goals!=null&&goals.length()>0){JSONObject g=goals.optJSONObject(goals.length()-1);if(g!=null){m.goals1=g.optInt("scoreTeam1");m.goals2=g.optInt("scoreTeam2");}}
            else if(m.goals1<0){m.goals1=0;m.goals2=0;}
        }
        return m;
    }
    static ArrayList<Row> table(String json){
        ArrayList<Row> list=new ArrayList<>();
        try{JSONArray a=new JSONArray(json);
            for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);Row r=new Row();r.rank=i+1;r.id=o.optInt("teamInfoId");
                r.name=o.optString("teamName");r.shortName=o.optString("shortName");r.matches=o.optInt("matches");r.diff=o.optInt("goalDiff");r.points=o.optInt("points");list.add(r);}
        }catch(Exception ignored){}
        return list;
    }
    static boolean favourite(String name){return name!=null&&name.contains(FAVOURITE);}
    static String name(String full,String shortName){return shortName!=null&&!shortName.isEmpty()&&shortName.length()<full.length()?shortName:full;}
    private static long utc(String s){
        if(s==null||s.isEmpty())return 0;
        try{SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss",Locale.US);f.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d=f.parse(s.replace("Z",""));return d==null?0:d.getTime();}catch(Exception e){return 0;}
    }

    /** Loads what changed into prefs. Blocks: call it off the main thread. Returns false when OpenLigaDB could not be
     *  reached and nothing is saved yet. */
    static boolean refresh(SharedPreferences prefs,int group,boolean force){
        int season=season();
        try{
            if(group<=0){group=currentGroup();prefs.edit().putInt("fb_current",group).apply();}
            String change=lastChange(season,group),key="fb_change_"+season+"_"+group;
            boolean changed=force||!change.equals(prefs.getString(key,""))||!prefs.contains("fb_matches_"+season+"_"+group);
            if(!changed)return true;
            String matches=matchesJson(season,group),table=tableJson(season);
            SharedPreferences.Editor e=prefs.edit().putString("fb_matches_"+season+"_"+group,matches).putString("fb_table_"+season,table).putString(key,change);
            for(Row r:table(table))if(favourite(r.name)){e.putString("fb_team",teamJson(r.id)).putInt("fb_team_id",r.id);break;}
            e.putLong("fb_at",System.currentTimeMillis()).apply();
            return true;
        }catch(Exception ex){Diag.warn("Football","refresh failed: "+ex.getClass().getSimpleName());return prefs.contains("fb_table_"+season);}
    }
}
