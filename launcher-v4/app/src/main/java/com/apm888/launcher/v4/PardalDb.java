package com.apm888.launcher.v4;
import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import android.location.Location;
import android.util.Log;
import org.json.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
/** Base offline Pardal (ODbL): radares + trechos de limite por UF.
 *  Atualiza 1x/dia: catalogo -> SHA256SUMS -> zip da UF -> confere
 *  sha256 do zip e dos CSV -> importa SQLite temporario -> troca atomica.
 *  Pardal: (c) colaboradores do OpenStreetMap (ODbL 1.0) e fontes
 *  abertas (DNIT, ANTT, PRF, Inmetro, IBGE, DERs e prefeituras). */
public final class PardalDb {
    private static final String TAG="PardalDb";
    private static final String CATALOG="https://github.com/Murkiriel/pardal/releases/latest/download/catalogo.json";
    private static final String SUMS="https://github.com/Murkiriel/pardal/releases/latest/download/SHA256SUMS.txt";
    private static Context app; private static SQLiteDatabase db;
    private static boolean updating=false; private static long lastQuery=0;
    public static volatile String status="Base offline: verificando…";
    private PardalDb(){}
    public static synchronized void init(Context ctx){
        if(ctx==null)return; app=ctx.getApplicationContext();
        openDb(); updateStatusFromPrefs();
        SharedPreferences p=prefs();
        double lat=Double.longBitsToDouble(p.getLong("last_lat",0));
        double lon=Double.longBitsToDouble(p.getLong("last_lon",0));
        maybeUpdate(lat,lon,false);
    }
    private static SharedPreferences prefs(){return app.getSharedPreferences("pardal",Context.MODE_PRIVATE);}
    private static File dbFile(){return new File(app.getFilesDir(),"pardal.db");}
    private static synchronized void openDb(){
        try{ if(db!=null&&db.isOpen())return;
            if(dbFile().exists()) db=SQLiteDatabase.openDatabase(dbFile().getPath(),null,SQLiteDatabase.OPEN_READONLY);
        }catch(Throwable e){Log.w(TAG,"open "+e.getMessage()); db=null;}
    }
    private static void updateStatusFromPrefs(){
        SharedPreferences p=prefs(); String built=p.getString("built_at","");
        status=db!=null?("Base offline "+p.getString("ufs","")+" • "+built+" • "
            +p.getInt("radars",0)+" radares"):"Base offline: baixando na 1ª conexão…";
    }
    public static void onLocation(Location loc){
        if(app==null||loc==null)return;
        prefs().edit().putLong("last_lat",Double.doubleToRawLongBits(loc.getLatitude()))
            .putLong("last_lon",Double.doubleToRawLongBits(loc.getLongitude())).apply();
        maybeUpdate(loc.getLatitude(),loc.getLongitude(),false);
        long now=System.currentTimeMillis();
        if(now-lastQuery<1500)return; lastQuery=now;
        final Location copy=new Location(loc);
        new Thread(new Runnable(){public void run(){query(copy);}}).start();
    }
    public static void forceUpdate(){
        if(app==null)return; SharedPreferences p=prefs();
        maybeUpdate(Double.longBitsToDouble(p.getLong("last_lat",0)),
            Double.longBitsToDouble(p.getLong("last_lon",0)),true);
    }
    private static synchronized void maybeUpdate(final double lat,final double lon,final boolean force){
        if(app==null||updating)return;
        long last=prefs().getLong("last_check",0);
        if(!force&&db!=null&&System.currentTimeMillis()-last<24L*3600*1000)return;
        updating=true;
        new Thread(new Runnable(){public void run(){
            try{doUpdate(lat,lon);}catch(Throwable e){Log.w(TAG,"update "+e);
                status="Base offline: falha na atualização (mantida a anterior)";}
            finally{synchronized(PardalDb.class){updating=false;}}
        }}).start();
    }
    private static byte[] download(String url)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(15000);c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent","APM888-Launcher");
        try{InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] b=new byte[16384];int n;while((n=in.read(b))>0)out.write(b,0,n);
            in.close();return out.toByteArray();}finally{c.disconnect();}
    }
    private static String sha(byte[] data)throws Exception{
        byte[] h=MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder sb=new StringBuilder();for(byte x:h)sb.append(String.format("%02x",x));return sb.toString();
    }
    private static void doUpdate(double lat,double lon)throws Exception{
        status="Base offline: verificando atualização…";
        JSONObject cat=new JSONObject(new String(download(CATALOG),"UTF-8"));
        String built=cat.optString("built_at","");
        JSONObject contract=cat.optJSONObject("contract");
        String release=contract!=null?contract.optString("release_url",""):"";
        if(release.isEmpty())release="https://github.com/Murkiriel/pardal/releases/latest/download/";
        JSONObject ufs=cat.getJSONObject("ufs");
        List<String> want=new ArrayList<>();
        Iterator<String> it=ufs.keys();
        while(it.hasNext()){String uf=it.next();if("BR".equals(uf))continue;
            JSONArray bb=ufs.getJSONObject(uf).optJSONArray("bbox");if(bb==null)continue;
            double la0=bb.getDouble(0),lo0=bb.getDouble(1),la1=bb.getDouble(2),lo1=bb.getDouble(3);
            if(lat==0&&lon==0){if("GO".equals(uf)||"MG".equals(uf)||"DF".equals(uf))want.add(uf);}
            else if(lat>=la0-0.6&&lat<=la1+0.6&&lon>=lo0-0.6&&lon<=lo1+0.6)want.add(uf);
        }
        Collections.sort(want);
        String key=built+"|"+want.toString();
        prefs().edit().putLong("last_check",System.currentTimeMillis()).apply();
        if(db!=null&&key.equals(prefs().getString("key",""))){updateStatusFromPrefs();return;}
        Map<String,String> sums=new HashMap<>();
        for(String line:new String(download(SUMS),"UTF-8").split("\n")){
            String[] p=line.trim().split("\\s+");if(p.length>=2)sums.put(p[1].replace("*",""),p[0]);}
        File tmpDb=new File(app.getFilesDir(),"pardal-new.db");tmpDb.delete();
        SQLiteDatabase nd=SQLiteDatabase.openOrCreateDatabase(tmpDb,null);
        int radars=0,points=0;
        try{
            nd.execSQL("CREATE TABLE radar(lat REAL,lng REAL,kind TEXT,lim INTEGER,active INTEGER,dir INTEGER,uf TEXT)");
            nd.execSQL("CREATE TABLE limpt(lat REAL,lng REAL,lim INTEGER,low INTEGER,est INTEGER,dir INTEGER,uf TEXT)");
            nd.beginTransaction();
            SQLiteStatement insR=nd.compileStatement("INSERT INTO radar VALUES(?,?,?,?,?,?,?)");
            SQLiteStatement insL=nd.compileStatement("INSERT INTO limpt VALUES(?,?,?,?,?,?,?)");
            for(String uf:want){
                String asset="pardal-"+uf+".zip";
                byte[] zip=download(release+asset);
                String expect=sums.get(asset);
                if(expect!=null&&!expect.equals(sha(zip)))throw new Exception("sha zip "+uf);
                JSONObject ufo=ufs.getJSONObject(uf);
                Map<String,byte[]> files=unzip(zip,uf);
                byte[] rc=files.get("radares.csv"),lc=files.get("limites_trechos.csv");
                if(rc==null||lc==null)throw new Exception("csv ausente "+uf);
                JSONObject cam=ufo.optJSONObject("cameras"),ll=ufo.optJSONObject("limit_lines");
                if(cam!=null&&!cam.optString("sha256","").equals(sha(rc)))throw new Exception("sha radares "+uf);
                if(ll!=null&&!ll.optString("sha256","").equals(sha(lc)))throw new Exception("sha limites "+uf);
                radars+=importRadars(insR,rc,uf);points+=importLimits(insL,lc,uf);
                Log.i(TAG,"UF "+uf+" ok zip="+zip.length);
            }
            nd.setTransactionSuccessful();
        }finally{try{nd.endTransaction();}catch(Throwable ignored){}nd.close();}
        synchronized(PardalDb.class){
            if(db!=null){try{db.close();}catch(Throwable ignored){}db=null;}
            File old=dbFile();old.delete();
            if(!tmpDb.renameTo(old))throw new Exception("troca base");
            openDb();
        }
        prefs().edit().putString("key",key).putString("built_at",built)
            .putString("ufs",want.toString()).putInt("radars",radars)
            .putInt("points",points).putLong("last_success",System.currentTimeMillis()).apply();
        updateStatusFromPrefs();Log.i(TAG,status+" pontos="+points);
    }
    private static Map<String,byte[]> unzip(byte[] zip,String uf)throws Exception{
        Map<String,byte[]> out=new HashMap<>();
        ZipInputStream z=new ZipInputStream(new ByteArrayInputStream(zip));ZipEntry e;
        while((e=z.getNextEntry())!=null){
            String name=e.getName();
            if(name.equals(uf+"/radares.csv")||name.equals(uf+"/limites_trechos.csv")){
                ByteArrayOutputStream o=new ByteArrayOutputStream();byte[] b=new byte[16384];int n;
                while((n=z.read(b))>0)o.write(b,0,n);
                out.put(name.substring(uf.length()+1),o.toByteArray());
            }
        }z.close();return out;
    }
    private static String[] csv(String line){
        List<String> out=new ArrayList<>();StringBuilder cur=new StringBuilder();boolean q=false;
        for(int i=0;i<line.length();i++){char c=line.charAt(i);
            if(c=='"'){if(q&&i+1<line.length()&&line.charAt(i+1)=='"'){cur.append('"');i++;}else q=!q;}
            else if(c==','&&!q){out.add(cur.toString());cur.setLength(0);}else cur.append(c);}
        out.add(cur.toString());return out.toArray(new String[0]);
    }
    private static int importRadars(SQLiteStatement ins,byte[] data,String uf)throws Exception{
        BufferedReader r=new BufferedReader(new InputStreamReader(new ByteArrayInputStream(data),"UTF-8"));
        r.readLine();String line;int n=0;
        while((line=r.readLine())!=null){String[] f=csv(line);if(f.length<9)continue;
            ins.bindDouble(1,Double.parseDouble(f[0]));ins.bindDouble(2,Double.parseDouble(f[1]));
            ins.bindString(3,f[2]);bindIntOrNull(ins,4,f[3]);bindIntOrNull(ins,5,f[5]);
            bindIntOrNull(ins,6,f[8]);ins.bindString(7,uf);ins.executeInsert();ins.clearBindings();n++;}
        return n;
    }
    private static int importLimits(SQLiteStatement ins,byte[] data,String uf)throws Exception{
        BufferedReader r=new BufferedReader(new InputStreamReader(new ByteArrayInputStream(data),"UTF-8"));
        r.readLine();String line;int n=0;
        while((line=r.readLine())!=null){String[] f=csv(line);if(f.length<8)continue;
            int lim=parseInt(f[0],0);if(lim<=0)continue;
            String wkt=f[7];int a=wkt.indexOf('('),b=wkt.lastIndexOf(')');
            if(a<0||b<0)continue;
            String[] pts=wkt.substring(a+1,b).split(",");
            double plat=0,plon=0;boolean first=true;
            for(String pt:pts){String[] xy=pt.trim().split("\\s+");if(xy.length<2)continue;
                double lon=Double.parseDouble(xy[0]),lat=Double.parseDouble(xy[1]);
                if(!first){ // ponto medio do segmento, rumo do segmento
                    double mlat=(lat+plat)/2,mlon=(lon+plon)/2;
                    if(distM(plat,plon,lat,lon)>=8){
                        ins.bindDouble(1,mlat);ins.bindDouble(2,mlon);ins.bindLong(3,lim);
                        bindIntOrNull(ins,4,f[3]);ins.bindLong(5,parseInt(f[2],0));
                        ins.bindLong(6,(long)bearing(plat,plon,lat,lon));ins.bindString(7,uf);
                        ins.executeInsert();ins.clearBindings();n++;
                    }
                }
                plat=lat;plon=lon;first=false;
            }
        }
        return n;
    }
    private static void bindIntOrNull(SQLiteStatement s,int i,String v){
        if(v==null||v.trim().isEmpty())s.bindNull(i);else s.bindLong(i,Long.parseLong(v.trim()));}
    private static int parseInt(String v,int d){try{return Integer.parseInt(v.trim());}catch(Exception e){return d;}}
    private static double distM(double la1,double lo1,double la2,double lo2){
        double dLa=Math.toRadians(la2-la1),dLo=Math.toRadians(lo2-lo1);
        double a=Math.sin(dLa/2)*Math.sin(dLa/2)+Math.cos(Math.toRadians(la1))
            *Math.cos(Math.toRadians(la2))*Math.sin(dLo/2)*Math.sin(dLo/2);
        return 6371000*2*Math.atan2(Math.sqrt(a),Math.sqrt(1-a));
    }
    private static double bearing(double la1,double lo1,double la2,double lo2){
        double dLo=Math.toRadians(lo2-lo1);
        double y=Math.sin(dLo)*Math.cos(Math.toRadians(la2));
        double x=Math.cos(Math.toRadians(la1))*Math.sin(Math.toRadians(la2))
            -Math.sin(Math.toRadians(la1))*Math.cos(Math.toRadians(la2))*Math.cos(dLo);
        return (Math.toDegrees(Math.atan2(y,x))+360)%360;
    }
    private static double angDiff(double a,double b){double d=Math.abs(a-b)%360;return d>180?360-d:d;}
    private static void query(Location loc){
        synchronized(PardalDb.class){openDb();if(db==null)return;}
        double lat=loc.getLatitude(),lon=loc.getLongitude();
        double heading=loc.hasBearing()?loc.getBearing():-1;
        double speed=loc.hasSpeed()?loc.getSpeed()*3.6:0;
        try{
            if("base".equals(State.radarSource)){
                Cursor c=db.rawQuery("SELECT lat,lng,kind,lim,dir FROM radar WHERE active=1 AND lat BETWEEN ? AND ? AND lng BETWEEN ? AND ?",
                    new String[]{""+(lat-0.02),""+(lat+0.02),""+(lon-0.02),""+(lon+0.02)});
                double best=1e9;int bestLim=0;String bestKind="";
                while(c.moveToNext()){
                    double d=distM(lat,lon,c.getDouble(0),c.getDouble(1));
                    if(d>1200)continue;
                    if(heading>=0&&speed>8&&angDiff(heading,bearing(lat,lon,c.getDouble(0),c.getDouble(1)))>70)continue;
                    if(!c.isNull(4)&&heading>=0&&speed>8&&angDiff(heading,c.getDouble(4))>60)continue;
                    if(d<best){best=d;bestLim=c.isNull(3)?0:c.getInt(3);bestKind=c.getString(2);}
                }c.close();
                if(best<=1000){
                    String kind="RED_LIGHT".equals(bestKind)?"Avanço de sinal":"Radar";
                    State.pushRadarAlert("base",kind+" a "+Math.round(best)+" m"
                        +(bestLim>0?" • limite "+bestLim+" km/h":"")+" • base offline",bestLim);
                }else State.clearRadarIfOrigin("base");
            }
            if("base".equals(State.limitSource)){
                Cursor c=db.rawQuery("SELECT lat,lng,lim,low,est,dir FROM limpt WHERE lat BETWEEN ? AND ? AND lng BETWEEN ? AND ?",
                    new String[]{""+(lat-0.003),""+(lat+0.003),""+(lon-0.003),""+(lon+0.003)});
                double bestScore=1e9;int bestLim=0,bestLow=0;boolean bestEst=false;
                while(c.moveToNext()){
                    double d=distM(lat,lon,c.getDouble(0),c.getDouble(1));
                    if(d>120)continue;
                    double dir=c.isNull(5)?-1:c.getDouble(5);
                    double pen=0;
                    if(heading>=0&&dir>=0){double diff=angDiff(heading,dir);
                        if(diff>60&&diff<120)pen=80; else if(diff>=120)pen=25;}
                    boolean est=c.getInt(4)==1;
                    double score=d+pen+(est?15:0);
                    if(score<bestScore){bestScore=score;bestLim=c.getInt(2);
                        bestLow=c.isNull(3)?0:c.getInt(3);bestEst=est;}
                }c.close();
                if(bestLim>0){
                    int use=bestEst&&bestLow>0?bestLow:bestLim;
                    State.pushRoadLimit(use,"base",bestEst);
                }
            }
        }catch(Throwable e){Log.w(TAG,"query "+e.getMessage());}
    }
}
