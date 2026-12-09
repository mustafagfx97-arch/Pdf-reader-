package com.medlibrary.app;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

final class IndexStore extends SQLiteOpenHelper {
 private static IndexStore instance;
 static synchronized IndexStore get(Context c){if(instance==null){instance=new IndexStore(c.getApplicationContext());instance.setWriteAheadLoggingEnabled(true);}return instance;}
 private IndexStore(Context c){super(c,"pdf_index.db",null,1);}
 @Override public void onCreate(SQLiteDatabase d){
 d.execSQL("CREATE TABLE books(k TEXT PRIMARY KEY,path TEXT NOT NULL,total INTEGER NOT NULL,done INTEGER DEFAULT 0,text_pages INTEGER DEFAULT 0,failed_pages INTEGER DEFAULT 0,complete INTEGER DEFAULT 0,outline_done INTEGER DEFAULT 0,error TEXT DEFAULT '')");
 d.execSQL("CREATE TABLE pages(k TEXT NOT NULL,p INTEGER NOT NULL,body TEXT NOT NULL,PRIMARY KEY(k,p))");
 d.execSQL("CREATE TABLE entries(id INTEGER PRIMARY KEY,k TEXT NOT NULL,kind INTEGER NOT NULL,title TEXT NOT NULL,p INTEGER NOT NULL,detail TEXT NOT NULL,UNIQUE(k,kind,title,p))");
 d.execSQL("CREATE INDEX entries_lookup ON entries(k,kind,id)");
 d.execSQL("CREATE TABLE drugs(k TEXT NOT NULL,name TEXT NOT NULL,p INTEGER NOT NULL,PRIMARY KEY(k,name,p))");
 }
 @Override public void onUpgrade(SQLiteDatabase d,int old,int next){}
 static String key(File f){String s=f.getAbsolutePath()+"|"+f.lastModified()+"|"+f.length();try{byte[] b=MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder();for(byte v:b)out.append(String.format(Locale.ROOT,"%02x",v&255));return out.toString();}catch(Exception e){throw new IllegalStateException(e);}}
 void ensure(String k,File f,int total){ContentValues v=new ContentValues();v.put("k",k);v.put("path",f.getAbsolutePath());v.put("total",total);getWritableDatabase().insertWithOnConflict("books",null,v,SQLiteDatabase.CONFLICT_IGNORE);}
 static final class State{int total,done,textPages,failed;boolean finished,outlineDone;String error="";}
 State state(String k){State s=new State();try(Cursor c=getReadableDatabase().rawQuery("SELECT total,done,text_pages,failed_pages,complete,outline_done,error FROM books WHERE k=?",new String[]{k})){if(c.moveToFirst()){s.total=c.getInt(0);s.done=c.getInt(1);s.textPages=c.getInt(2);s.failed=c.getInt(3);s.finished=c.getInt(4)!=0;s.outlineDone=c.getInt(5)!=0;s.error=c.getString(6);}}return s;}
 void error(String k,String e){ContentValues v=new ContentValues();v.put("error",e);getWritableDatabase().update("books",v,"k=?",new String[]{k});}
 void finish(String k,int total){ContentValues v=new ContentValues();v.put("total",total);v.put("complete",1);v.put("error","");getWritableDatabase().update("books",v,"k=? AND done>=?",new String[]{k,String.valueOf(total)});}
 void entry(SQLiteDatabase d,String k,int kind,PdfIndex.Hit h){ContentValues v=new ContentValues();v.put("k",k);v.put("kind",kind);v.put("title",h.title);v.put("p",h.page);v.put("detail",h.detail);d.insertWithOnConflict("entries",null,v,SQLiteDatabase.CONFLICT_IGNORE);}
 void saveOutline(String k,List<PdfIndex.Hit> hits){SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{d.delete("entries","k=? AND kind=1",new String[]{k});for(PdfIndex.Hit h:hits)entry(d,k,1,h);ContentValues v=new ContentValues();v.put("outline_done",1);d.update("books",v,"k=?",new String[]{k});d.setTransactionSuccessful();}finally{d.endTransaction();}}
 void linked(String k,PdfIndex.Hit h){entry(getWritableDatabase(),k,4,h);}
 void savePage(String k,int page,String text,List<PdfIndex.Hit> heads,Set<String> names,boolean failed){SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{int current=0;try(Cursor c=d.rawQuery("SELECT done FROM books WHERE k=?",new String[]{k})){if(c.moveToFirst())current=c.getInt(0);}if(page!=current){d.setTransactionSuccessful();return;}
 ContentValues v=new ContentValues();v.put("k",k);v.put("p",page);v.put("body",text);d.insertWithOnConflict("pages",null,v,SQLiteDatabase.CONFLICT_REPLACE);for(PdfIndex.Hit h:heads)entry(d,k,2,h);for(String name:names){ContentValues n=new ContentValues();n.put("k",k);n.put("name",name);n.put("p",page);d.insertWithOnConflict("drugs",null,n,SQLiteDatabase.CONFLICT_IGNORE);}
 d.execSQL("UPDATE books SET done=?,text_pages=text_pages+?,failed_pages=failed_pages+? WHERE k=?",new Object[]{page+1,text.isEmpty()?0:1,failed?1:0,k});d.setTransactionSuccessful();}finally{d.endTransaction();}}
 int count(String k,int kind){try(Cursor c=getReadableDatabase().rawQuery("SELECT count(*) FROM entries WHERE k=? AND kind=?",new String[]{k,String.valueOf(kind)})){return c.moveToFirst()?c.getInt(0):0;}}
 List<PdfIndex.Hit> entries(String k,int kind,String q,int limit){ArrayList<PdfIndex.Hit> out=new ArrayList<>();try(Cursor c=getReadableDatabase().rawQuery("SELECT title,p,detail FROM entries WHERE k=? AND kind=? AND instr(lower(title),lower(?))>0 ORDER BY "+(kind==1?"id":"p,id")+" LIMIT "+limit,new String[]{k,String.valueOf(kind),q})){while(c.moveToNext())out.add(new PdfIndex.Hit(c.getString(0),c.getInt(1),c.getString(2)));}return out;}
 List<PdfIndex.Hit> globalHits(String k,String q){ArrayList<PdfIndex.Hit> result=new ArrayList<>();HashSet<Integer> seen=new HashSet<>();for(int kind:new int[]{1,4,2})for(PdfIndex.Hit h:entries(k,kind,q,300)){if(seen.add(h.page))result.add(h);if(result.size()>=300)return result;}for(PdfIndex.Hit h:search(k,q)){if(seen.add(h.page))result.add(h);if(result.size()>=300)break;}return result;}
 List<PdfIndex.Hit> search(String k,String q){ArrayList<PdfIndex.Hit> out=new ArrayList<>();if(q.isEmpty())return out;try(Cursor c=getReadableDatabase().rawQuery("SELECT p,substr(body,max(1,instr(lower(body),lower(?))-55),?) FROM pages WHERE k=? AND instr(lower(body),lower(?))>0 ORDER BY p LIMIT 300",new String[]{q,String.valueOf(Math.min(500,q.length()+160)),k,q})){while(c.moveToNext())out.add(new PdfIndex.Hit(c.getString(1),c.getInt(0),"Text match"));}return out;}
 List<PdfIndex.Hit> drugs(String k,String q,int max){ArrayList<PdfIndex.Hit> out=new ArrayList<>();if(max<=0)return out;String sql=q.isEmpty()?"SELECT name,min(p),count(*) FROM drugs WHERE k=? GROUP BY name ORDER BY name LIMIT "+max:"SELECT name,p,1 FROM drugs WHERE k=? AND instr(name,?)>0 ORDER BY name,p LIMIT "+max;try(Cursor c=getReadableDatabase().rawQuery(sql,q.isEmpty()?new String[]{k}:new String[]{k,q})){while(c.moveToNext())out.add(new PdfIndex.Hit(c.getString(0),c.getInt(1),q.isEmpty()?c.getInt(2)+" matching pages • first mention":"Mention"));}return out;}
}
