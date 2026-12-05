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

/** One Bundesliga match in detail, over the Football page: the score and half time, every goal with minute and
 *  scorer (home goals on the left, away goals on the right), stadium and attendance when OpenLigaDB has them, both
 *  clubs' place, points and form (their last five league matches) and the last meetings of the two. OK or Back
 *  closes it. OpenLigaDB has no possession or shots; this is what it has. */
final class MatchDetail {
    static final int TEXT=0xFFFFFFFF,SOFT=0xB3FFFFFF,QUIET=0x80FFFFFF,RED=0xFFFF453A,WIN=0xFF30D158,DRAW=0xFF8E8E93,LOSS=0xFFFF453A;
    /** The whole season's matches, for the form, kept for ten minutes. */
    private static String seasonCache,seasonLeague="";private static long seasonAt;private static int seasonOf;
    final WidgetBoard.Host host;
    final String league;
    final Football.Match match;
    final ArrayList<Football.Row> table;
    final Dialog dialog;
    final FrameLayout root;
    final TextView status;

    MatchDetail(WidgetBoard.Host host,String league,Football.Match match,ArrayList<Football.Row> table){
        this.host=host;this.league=league;this.match=match;this.table=table;
        dialog=new Dialog(host.activity(),android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        root=new FrameLayout(host.activity()){@Override public boolean dispatchKeyEvent(KeyEvent e){
            int k=e.getKeyCode();
            if(e.getAction()==KeyEvent.ACTION_UP&&(k==KeyEvent.KEYCODE_DPAD_CENTER||k==KeyEvent.KEYCODE_ENTER||k==KeyEvent.KEYCODE_BACK)){dialog.dismiss();return true;}
            return k==KeyEvent.KEYCODE_DPAD_CENTER||k==KeyEvent.KEYCODE_ENTER||super.dispatchKeyEvent(e);}};
        root.setBackgroundColor(0xF2101216);root.setFocusable(true);root.setFocusableInTouchMode(true);
        status=text("Loading the match…",16,SOFT,"sans-serif");status.setGravity(Gravity.CENTER);root.addView(status,pos(960,24,0,258));
        dialog.setContentView(root);
        Window w=dialog.getWindow();
        if(w!=null){w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.setLayout(-1,-1);}
    }

    void show(){
        dialog.show();root.requestFocus();
        fill(match,null,null); // what the page already has, at once
        final int season=Football.season();
        WidgetBoard.IO.execute(()->{
            Football.Match fresh=null;ArrayList<Football.Match> all=null,meetings=null;
            try{fresh=Football.match(new JSONObject(Football.matchJson(match.id)));}catch(Exception e){Diag.warn("Football","match failed: "+e.getClass().getSimpleName());}
            try{
                if(seasonCache==null||seasonOf!=season||!seasonLeague.equals(league)||System.currentTimeMillis()-seasonAt>10*60000L){seasonCache=Football.seasonJson(league,season);seasonAt=System.currentTimeMillis();seasonOf=season;seasonLeague=league;}
                all=Football.matches(seasonCache);
            }catch(Exception e){Diag.warn("Football","season failed: "+e.getClass().getSimpleName());}
            try{meetings=Football.matches(Football.meetingsJson(match.homeId,match.awayId));}catch(Exception ignored){}
            final Football.Match m=fresh!=null?fresh:match;final ArrayList<Football.Match> a=all,b=meetings;
            root.post(()->{if(dialog.isShowing())fill(m,a,b);});
        });
    }

    private void fill(Football.Match m,ArrayList<Football.Match> season,ArrayList<Football.Match> meetings){
        root.removeAllViews();
        Locale l=Lang.locale();
        SimpleDateFormat date=new SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(l,"EEEEdMMMMHHmm"),l);
        // Head: matchday and date, the clubs and the score.
        String name=Football.title(league);String head=(m.group.isEmpty()?name:name+"  ·  "+m.group)+(m.kickoff>0?"  ·  "+date.format(new Date(m.kickoff)):"");
        TextView top=text(head,13,SOFT,"sans-serif-medium");top.setGravity(Gravity.CENTER);root.addView(top,pos(880,18,40,36));
        TextView home=text(m.home,24,TEXT,"sans-serif-medium");home.setGravity(Gravity.END);root.addView(home,pos(330,32,60,78));
        TextView away=text(m.away,24,TEXT,"sans-serif-medium");root.addView(away,pos(330,32,570,78));
        TextView score=text(m.goals1>=0?m.goals1+" : "+m.goals2:"– : –",48,m.live?RED:TEXT,"sans-serif-light");score.setGravity(Gravity.CENTER);root.addView(score,pos(160,58,400,64));
        String state=m.live?L.t("Live"):m.finished?L.t("Final"):L.t("Not started");
        if(m.half1>=0&&(m.finished||m.live))state+="  ·  "+L.f("Half time {0}",m.half1+":"+m.half2);
        TextView st=text(state,13,m.live?RED:SOFT,"sans-serif-medium");st.setGravity(Gravity.CENTER);root.addView(st,pos(400,18,280,126));

        // Goals: home on the left, away on the right of a thin middle line.
        float y=162;
        if(m.goals.isEmpty()){
            TextView none=text(m.finished||m.live?"No goals":"The goals appear here during the match.",13,QUIET,"sans-serif");none.setGravity(Gravity.CENTER);root.addView(none,pos(600,18,180,y+6));y+=34;
        }else{
            View line=new View(host.activity());line.setBackgroundColor(0x26FFFFFF);
            int rows=Math.min(9,m.goals.size());root.addView(line,pos(1,rows*22,480,y));
            int prev1=0,prev2=0;
            for(int i=0;i<rows;i++){
                Football.Goal g=m.goals.get(i);boolean forHome=g.score1>prev1;prev1=g.score1;prev2=g.score2;
                String marks=(g.penalty?"  ("+L.t("penalty")+")":"")+(g.ownGoal?"  ("+L.t("own goal")+")":"");
                String minute=g.minute>0?g.minute+"'":"";
                TextView t=text(forHome?(g.scorer+marks+"   "+minute):(minute+"   "+g.scorer+marks),13.5f,TEXT,"sans-serif");
                if(forHome){t.setGravity(Gravity.END);root.addView(t,pos(330,18,96,y+i*22+2));}else root.addView(t,pos(330,18,534,y+i*22+2));
                TextView sc=text(g.score1+":"+g.score2,12,SOFT,"sans-serif-medium");sc.setGravity(forHome?Gravity.END:Gravity.START);
                root.addView(sc,forHome?pos(40,16,436,y+i*22+3):pos(40,16,486,y+i*22+3));
            }
            y+=rows*22+12;
        }
        ArrayList<String> facts=new ArrayList<>();
        if(!m.stadium.isEmpty()&&!m.stadium.equals("null"))facts.add(m.stadium+(m.city.isEmpty()||m.city.equals("null")?"":", "+m.city));
        if(m.viewers>0)facts.add(L.f("{0} spectators",String.format(l,"%,d",m.viewers)));
        if(!facts.isEmpty()){TextView f=text(android.text.TextUtils.join("  ·  ",facts),12,QUIET,"sans-serif");f.setGravity(Gravity.CENTER);root.addView(f,pos(700,16,130,y));}

        // Below: the two clubs, and the last meetings between.
        float cardY=384,cardH=136;
        root.addView(club(m.homeId,m.home,season,m.kickoff),pos(270,cardH,60,cardY));
        root.addView(meetings(m,meetings),pos(300,cardH,330,cardY));
        root.addView(club(m.awayId,m.away,season,m.kickoff),pos(270,cardH,630,cardY));
    }

    /** A club: place and points, and the form of its last five league matches before this one. */
    private View club(int id,String name,ArrayList<Football.Match> season,long before){
        FrameLayout card=new FrameLayout(host.activity());card.setBackground(round(0x1AFFFFFF,18));
        card.addView(text(name,15,TEXT,"sans-serif-medium"),pos(240,20,16,14));
        Football.Row row=null;for(Football.Row r:table)if(r.id==id||r.name.equals(name))row=r;
        if(row!=null)card.addView(text(L.f("Rank {0} · {1} points",row.rank,row.points)+"  ·  "+L.f("Goal difference {0}",(row.diff>0?"+":"")+row.diff),12,SOFT,"sans-serif"),pos(240,16,16,40));
        card.addView(text("Form",11.5f,QUIET,"sans-serif-medium"),pos(200,15,16,70));
        if(season!=null){
            ArrayList<Football.Match> played=new ArrayList<>();
            for(Football.Match x:season)if(x.finished&&(x.homeId==id||x.awayId==id)&&(before<=0||x.kickoff<before))played.add(x);
            int from=Math.max(0,played.size()-5);float x0=16;
            for(int i=from;i<played.size();i++){
                Football.Match x=played.get(i);boolean home=x.homeId==id;int own=home?x.goals1:x.goals2,other=home?x.goals2:x.goals1;
                int color=own>other?WIN:own==other?DRAW:LOSS;String letter=L.t(own>other?"W@@form":own==other?"D@@form":"L@@form");
                TextView dot=text(letter,12,Color.WHITE,"sans-serif-medium");dot.setGravity(Gravity.CENTER);dot.setBackground(oval(color));
                card.addView(dot,pos(26,26,x0,90));
                TextView res=text(own+":"+other,10,QUIET,"sans-serif");res.setGravity(Gravity.CENTER);card.addView(res,pos(40,13,x0-7,118));
                x0+=36;
            }
            if(played.isEmpty())card.addView(text("No matches yet this season",12,QUIET,"sans-serif"),pos(240,16,16,92));
        }else card.addView(text("Loading…",12,QUIET,"sans-serif"),pos(240,16,16,92));
        return card;
    }
    /** The last meetings of the two clubs (any competition OpenLigaDB knows), newest first, and the tally. */
    private View meetings(Football.Match m,ArrayList<Football.Match> list){
        FrameLayout card=new FrameLayout(host.activity());card.setBackground(round(0x1AFFFFFF,18));
        TextView t=text("Last meetings",15,TEXT,"sans-serif-medium");t.setGravity(Gravity.CENTER);card.addView(t,pos(268,20,16,14));
        if(list==null){TextView w=text("Loading…",12,QUIET,"sans-serif");w.setGravity(Gravity.CENTER);card.addView(w,pos(268,16,16,60));return card;}
        ArrayList<Football.Match> done=new ArrayList<>();for(Football.Match x:list)if(x.finished&&x.id!=m.id)done.add(x);
        Collections.reverse(done);
        int w1=0,d=0,w2=0;for(Football.Match x:done){int a=x.homeId==m.homeId?x.goals1:x.goals2,b=x.homeId==m.homeId?x.goals2:x.goals1;if(a>b)w1++;else if(a==b)d++;else w2++;}
        String tally=done.isEmpty()?L.t("No earlier meetings"):L.f("{0} wins · {1} draws · {2} wins",w1,d,w2);
        TextView tl=text(tally,12,SOFT,"sans-serif-medium");tl.setGravity(Gravity.CENTER);card.addView(tl,pos(268,16,16,40));
        SimpleDateFormat year=new SimpleDateFormat("dd.MM.yy",Locale.GERMANY);
        for(int i=0;i<Math.min(4,done.size());i++){
            Football.Match x=done.get(i);
            String line=year.format(new Date(x.kickoff))+"   "+Football.name(x.home,x.homeShort)+"  "+x.goals1+":"+x.goals2+"  "+Football.name(x.away,x.awayShort);
            TextView r=text(line,11.5f,0xD9FFFFFF,"sans-serif");r.setGravity(Gravity.CENTER);card.addView(r,pos(268,15,16,64+i*17));
        }
        return card;
    }

    private int px(float v){return Math.round(v*host.unit());}
    private FrameLayout.LayoutParams pos(float w,float h,float x,float y){FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(w<0?(int)w:px(w),h<0?(int)h:px(h));p.setMarginStart(px(x));p.topMargin=px(y);return p;}
    private TextView text(CharSequence value,float size,int color,String family){
        TextView t=Lang.text(host.activity());t.setText(value);t.setTextColor(color);t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(size));
        t.setTypeface(Typeface.create(family,Typeface.NORMAL));t.setIncludeFontPadding(false);t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);return t;
    }
    private GradientDrawable round(int color,float radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(px(radius));return d;}
    private GradientDrawable oval(int color){GradientDrawable d=new GradientDrawable();d.setShape(GradientDrawable.OVAL);d.setColor(color);return d;}
}
