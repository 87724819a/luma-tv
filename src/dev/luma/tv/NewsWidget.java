package dev.luma.tv;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.util.Xml;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;
import org.xmlpull.v1.XmlPullParser;

/** News: the latest headlines of one RSS feed (Süddeutsche Zeitung or tagesschau), three at a time. The pages of
 *  headlines turn every 20 seconds while none of them has focus. OK on a headline shows a QR code for the phone, so
 *  the article opens there; OK again (or moving away) brings the headlines back. Luma connects only to the feed's
 *  own address; the last headlines are kept, so Home shows them at once and offline. */
final class NewsWidget extends Widget {
    static final long FRESH=15*60000L,TURN=20000L;
    static final float PAD=18,HEAD_Y=16,LIST_Y=44,ROW_H=42,ROW_GAP=2;
    static final int PER_PAGE=3,MAX_ITEMS=12;

    /** The feeds Luma knows: id, name, address. */
    static String name(String id){return id.equals("news_ts")?"tagesschau":"Süddeutsche Zeitung";}
    static String feed(String id){return id.equals("news_ts")?"https://www.tagesschau.de/xml/rss2/":"https://rss.sueddeutsche.de/rss/Topthemen";}

    static final class Item{final String title,link;final long time;Item(String title,String link,long time){this.title=title;this.link=link;this.time=time;}}

    final String id;
    final TextView source,updated,error;
    final Glyph glyph;
    final Row[] rows=new Row[PER_PAGE];
    final FrameLayout qr;final ImageView qrImage;final TextView qrTitle,qrHint;
    final ArrayList<Item> items=new ArrayList<>();
    int page;boolean loading,showingCode;
    final Runnable tick=new Runnable(){public void run(){if(!active)return;load(false);postDelayed(this,FRESH);}};
    final Runnable turn=new Runnable(){public void run(){if(!active)return;if(!hasFocus()&&!showingCode&&pages()>1){page=(page+1)%pages();fillRows(true);}postDelayed(this,TURN);}};

    NewsWidget(Context context,WidgetBoard.Host host,String id){
        super(context,host,WidgetBoard.width(id));this.id=id;
        glyph=new Glyph(context).kind("news").color(ink(0xB3));addView(glyph,pos(14,14,PAD,HEAD_Y+1));
        source=text(name(id),13,ink(0xE6),"sans-serif-medium");addView(source,pos(w-PAD*2-110,16,PAD+20,HEAD_Y));
        updated=text("",11.5f,ink(0x80),"sans-serif");updated.setGravity(Gravity.END);addView(updated,pos(100,15,w-PAD-100,HEAD_Y+1));
        for(int i=0;i<PER_PAGE;i++){Row r=new Row(i);rows[i]=r;addView(r,pos(w-PAD*2+12,ROW_H,PAD-6,LIST_Y+i*(ROW_H+ROW_GAP)));}
        error=text("",12.5f,ink(0x99),"sans-serif");error.setGravity(Gravity.CENTER);error.setVisibility(GONE);addView(error,pos(w-PAD*2,16,PAD,86));
        // The code for the phone, in place of the headlines.
        qr=new FrameLayout(context);qr.setVisibility(GONE);addView(qr,pos(w-PAD*2,WidgetBoard.ROW_H-LIST_Y-12,PAD,LIST_Y));
        qrImage=new ImageView(context);qr.addView(qrImage,pos(118,118,0,0));
        qrTitle=text("",13,ink(0xF2),"sans-serif-medium");qrTitle.setSingleLine(false);qrTitle.setMaxLines(4);qr.addView(qrTitle,pos(w-PAD*2-134,72,134,4));
        qrHint=text("Scan with your phone to read it there.",11.5f,ink(0x99),"sans-serif");qrHint.setSingleLine(false);qrHint.setMaxLines(2);qr.addView(qrHint,pos(w-PAD*2-134,32,134,84));
        setPivotX(px(w/2));setPivotY(px(WidgetBoard.ROW_H/2));
        restore();
        if(items.isEmpty()){rows[1].set((Item)null);rows[2].set((Item)null);rows[0].set("Loading news…",true);}
    }
    @Override void setActive(boolean value){
        boolean was=active;super.setActive(value);removeCallbacks(tick);removeCallbacks(turn);
        if(value&&!was){post(tick);postDelayed(turn,TURN);}
        if(!value)hideCode();
    }
    @Override void refresh(){if(active)load(false);}
    int pages(){return Math.max(1,(items.size()+PER_PAGE-1)/PER_PAGE);}

    /** One headline: two lines at most, a focusable pill like the rest of Home. */
    final class Row extends FrameLayout {
        final int index;final TextView title;boolean focused;Item item;
        Row(int index){
            super(NewsWidget.this.getContext());this.index=index;setClipChildren(false);
            title=text("",13,ink(0xE6),"sans-serif-medium");title.setSingleLine(false);title.setMaxLines(2);title.setLineSpacing(px(1.5f),1);
            title.setGravity(Gravity.CENTER_VERTICAL);addView(title,pos(w-PAD*2-12,ROW_H,6,0));
            setPivotX(px((w-PAD*2+12)/2));setPivotY(px(ROW_H/2));
            control(this,index,1.03f,f->{focused=f;paint();if(!f)hideCode();},
                ()->item==null?new String[]{"news:"+id,name(id),L.t(error.getText().length()>0?error.getText().toString():"Loading news…")}
                    :new String[]{"news:"+id+":"+item.link,name(id),item.title+"  ·  "+L.t("OK shows a code for your phone")},
                ()->{if(item==null){load(true);return;}if(showingCode)hideCode();else showCode(item);});
        }
        void paint(){setBackground(focused?round(focusFill(),14):null);title.setTextColor(focused?focusInk():ink(0xE6));}
        void set(String text,boolean focusable){title.setText(text);setFocusable(focusable||index==0);}
        void set(Item value){item=value;title.setText(value==null?"":value.title);setVisibility(value==null?INVISIBLE:VISIBLE);setFocusable(value!=null);}
    }

    private void fillRows(boolean animate){
        if(items.isEmpty())return;
        if(page>=pages())page=0;
        Runnable build=()->{for(int i=0;i<PER_PAGE;i++){int k=page*PER_PAGE+i;rows[i].set(k<items.size()?items.get(k):null);}};
        if(!animate||!motion()){build.run();return;}
        for(Row r:rows){r.animate().cancel();r.animate().alpha(0).setDuration(140).start();}
        postDelayed(()->{build.run();for(Row r:rows){r.setTranslationY(px(4));r.animate().alpha(1).translationY(0).setDuration(320).setInterpolator(ease).start();}},150);
    }
    private void showCode(Item item){
        int size=px(118);
        try{qrImage.setImageBitmap(Remote.art(item.link,size));}catch(Exception e){return;} // a link too long for the code
        qrTitle.setText(item.title);showingCode=true;
        for(Row r:rows)if(r.item!=item)r.setVisibility(INVISIBLE);
        Row focused=null;for(Row r:rows)if(r.item==item)focused=r;
        if(focused!=null){focused.title.setVisibility(INVISIBLE);focused.setBackground(null);}
        qr.setVisibility(VISIBLE);qr.setAlpha(0);qr.animate().alpha(1).setDuration(220).start();
    }
    private void hideCode(){
        if(!showingCode)return;showingCode=false;qr.setVisibility(GONE);qrImage.setImageBitmap(null);
        for(Row r:rows){r.title.setVisibility(VISIBLE);r.setVisibility(r.item==null?INVISIBLE:VISIBLE);r.paint();}
    }

    /** The headlines saved last time. */
    private void restore(){
        try{String raw=host.prefs().getString(id+"_items","");if(raw.isEmpty())return;
            JSONArray a=new JSONArray(raw);items.clear();
            for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);items.add(new Item(o.getString("t"),o.getString("l"),o.optLong("d")));}
            fillRows(false);stamp();
        }catch(JSONException ignored){}
    }
    private void stamp(){
        long at=host.prefs().getLong(id+"_at",0);if(at==0){updated.setText("");return;}
        updated.setText(new SimpleDateFormat("HH:mm",Lang.locale()).format(new Date(at)));
    }
    void load(boolean force){
        long at=host.prefs().getLong(id+"_at",0);
        if(loading||!force&&!items.isEmpty()&&System.currentTimeMillis()-at<FRESH)return;
        loading=true;
        WidgetBoard.IO.execute(()->{
            ArrayList<Item> found=null;
            try{found=fetch(feed(id));}catch(Exception e){Diag.warn("News",id+" failed: "+e.getClass().getSimpleName());}
            final ArrayList<Item> done=found;
            post(()->{loading=false;
                if(done!=null&&!done.isEmpty()){
                    JSONArray a=new JSONArray();
                    try{for(Item it:done)a.put(new JSONObject().put("t",it.title).put("l",it.link).put("d",it.time));}catch(JSONException ignored){}
                    host.prefs().edit().putString(id+"_items",a.toString()).putLong(id+"_at",System.currentTimeMillis()).apply();
                    boolean same=done.size()==items.size();for(int i=0;same&&i<done.size();i++)same=done.get(i).link.equals(items.get(i).link);
                    items.clear();items.addAll(done);error.setVisibility(GONE);stamp();
                    if(!same&&!showingCode){page=0;fillRows(!hasFocus());}
                }else if(items.isEmpty()){rows[0].set("",true);error.setText("News are unavailable right now");error.setVisibility(VISIBLE);}
            });
        });
    }

    /** Reads an RSS 2.0 or Atom feed: title, link and date of the first items. The XML's own declaration decides
     *  the encoding. */
    static ArrayList<Item> fetch(String address) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();
        c.setConnectTimeout(8000);c.setReadTimeout(10000);c.setInstanceFollowRedirects(true);c.setRequestProperty("User-Agent","LumaTV");
        try(InputStream in=new BufferedInputStream(c.getInputStream())){
            XmlPullParser p=Xml.newPullParser();p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,false);p.setInput(in,null);
            ArrayList<Item> out=new ArrayList<>();
            String title=null,link=null,date=null;boolean inItem=false;
            for(int e=p.getEventType();e!=XmlPullParser.END_DOCUMENT&&out.size()<MAX_ITEMS;e=p.next()){
                String tag=p.getName();
                if(e==XmlPullParser.START_TAG){
                    if(tag.equals("item")||tag.equals("entry")){inItem=true;title=null;link=null;date=null;}
                    else if(inItem&&tag.equals("title"))title=clean(p.nextText());
                    else if(inItem&&tag.equals("link")){String href=p.getAttributeValue(null,"href");String rel=p.getAttributeValue(null,"rel");
                        if(href!=null){if(link==null&&(rel==null||rel.equals("alternate")))link=href.trim();}else{String t=p.nextText().trim();if(!t.isEmpty())link=t;}}
                    else if(inItem&&(tag.equals("pubDate")||tag.equals("updated")||tag.equals("published")||tag.equals("dc:date")))date=p.nextText().trim();
                }else if(e==XmlPullParser.END_TAG&&(tag.equals("item")||tag.equals("entry"))){
                    inItem=false;
                    if(title!=null&&!title.isEmpty()&&link!=null&&link.startsWith("http"))out.add(new Item(title,link,time(date)));
                }
            }
            return out;
        }finally{c.disconnect();}
    }
    /** A headline as plain text: no markup, single spaces. */
    static String clean(String s){
        if(s==null)return "";
        s=s.replaceAll("<[^>]*>","").replace("&nbsp;"," ").replace("&amp;","&").replace("&quot;","\"").replace("&#39;","'");
        return s.replaceAll("\\s+"," ").trim();
    }
    static long time(String s){
        if(s==null||s.isEmpty())return 0;
        for(String f:new String[]{"EEE, dd MMM yyyy HH:mm:ss Z","EEE, dd MMM yyyy HH:mm Z","yyyy-MM-dd'T'HH:mm:ssXXX"}){
            try{Date d=new SimpleDateFormat(f,Locale.US).parse(s);if(d!=null)return d.getTime();}catch(Exception ignored){}
        }
        return 0;
    }
}
