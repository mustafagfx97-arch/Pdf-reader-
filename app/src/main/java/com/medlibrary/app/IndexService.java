package com.medlibrary.app;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.*;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;

public final class IndexService extends Service {
 static final String CHANNEL="medlibrary_index",PAUSE="com.medlibrary.app.PAUSE_INDEX";
 static final int NOTIFY=105;
 static volatile boolean running=false,scanRunning=false;
 static volatile String activeKey="",activeName="",summary="Indexing pending";
 static volatile int completed=0,queued=0,failed=0,activePage=0,activeTotal=0;
 private static final ExecutorService serial=Executors.newSingleThreadExecutor();
 private final Handler main=new Handler(Looper.getMainLooper());
 private volatile boolean cancelled=false;
 private static volatile PdfIndex active;
 private boolean submitted=false;
 private volatile int latestStart=0;
 private PowerManager.WakeLock wake;
 static boolean paused(Context c){return c.getSharedPreferences("index_queue",0).getBoolean("paused",false);}
 static void setPaused(Context c,boolean p){c.getSharedPreferences("index_queue",0).edit().putBoolean("paused",p).apply();}
 static synchronized Set<String> selected(Context c){return new HashSet<>(c.getSharedPreferences("index_queue",0).getStringSet("selected_paths",Collections.emptySet()));}
 static synchronized void select(Context c,String path,boolean add){Set<String> set=selected(c);if(add)set.add(path);else set.remove(path);c.getSharedPreferences("index_queue",0).edit().putStringSet("selected_paths",set).apply();if(!add){PdfIndex ix=active;if(ix!=null&&ix.file.getAbsolutePath().equals(path))ix.cancelled=true;}}
 static void begin(Context c,int threshold){if(paused(c)||selected(c).isEmpty())return;c.getSharedPreferences("index_queue",0).edit().putInt("threshold",threshold).apply();try{c.startForegroundService(new Intent(c,IndexService.class));}catch(Exception e){summary="Open the app to resume indexing";}}
 static void pause(Context c){setPaused(c,true);c.stopService(new Intent(c,IndexService.class));summary="Paused • saved progress";}
 @Override public void onCreate(){super.onCreate();PDFBoxResourceLoader.init(getApplicationContext());NotificationManager n=getSystemService(NotificationManager.class);n.createNotificationChannel(new NotificationChannel(CHANNEL,"Book indexing",NotificationManager.IMPORTANCE_LOW));}
 @Override public int onStartCommand(Intent intent,int flags,int id){latestStart=id;if(intent!=null&&PAUSE.equals(intent.getAction())){pause(this);stopSelf();return START_NOT_STICKY;}if(paused(this)||selected(this).isEmpty()){stopSelf();return START_NOT_STICKY;}startForeground(NOTIFY,notification("Preparing your library",0,0));if(!submitted){submitted=true;cancelled=false;running=true;serial.execute(this::work);}return START_STICKY;}
 @Override public IBinder onBind(Intent i){return null;}
 private Notification notification(String text,int progress,int total){Intent open=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);PendingIntent pi=PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);PendingIntent pause=PendingIntent.getService(this,1,new Intent(this,IndexService.class).setAction(PAUSE),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
 Notification.Builder b=new Notification.Builder(this,CHANNEL).setContentTitle("MedLibrary • "+completed+"/"+queued+" indexed").setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setSmallIcon(android.R.drawable.ic_menu_agenda).setOnlyAlertOnce(true).setOngoing(true).setContentIntent(pi).addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,"Pause",pause).build());if(total>0)b.setProgress(total,progress,false);else b.setProgress(0,0,true);return b.build();}
 private final Runnable tick=new Runnable(){public void run(){if(cancelled||!submitted)return;PdfIndex ix=active;if(ix!=null){activePage=ix.done;activeTotal=ix.total;summary="Indexing "+(completed+failed+1)+"/"+queued+" • "+activePage+"/"+activeTotal+" pages";}else summary="Preparing library • "+completed+"/"+queued+" indexed";try{getSystemService(NotificationManager.class).notify(NOTIFY,notification(activeName.isEmpty()?summary:activeName+" • "+summary,activePage,activeTotal));}catch(Exception ignored){}main.postDelayed(this,2000);}};
 static final class Item{File f;int pages;Item(File f,int p){this.f=f;pages=p;}}
 private ArrayList<Item> list(){ArrayList<Item> items=new ArrayList<>();File path=getDatabasePath("library.db");if(!path.exists())return items;Set<String> chosen=selected(this);try(SQLiteDatabase d=SQLiteDatabase.openDatabase(path.getPath(),null,SQLiteDatabase.OPEN_READONLY);Cursor c=d.rawQuery("SELECT path,page_count FROM docs WHERE lower(name) LIKE '%.pdf' AND page_count>0 ORDER BY page_count DESC,name COLLATE NOCASE",null)){while(c.moveToNext()){File f=new File(c.getString(0));if(chosen.contains(f.getAbsolutePath())&&f.isFile())items.add(new Item(f,c.getInt(1)));}}return items;}
 private void work(){boolean success=false;try{if(cancelled)return;PowerManager pm=getSystemService(PowerManager.class);wake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"medlibrary:index");wake.acquire(6L*60*60*1000);completed=queued=failed=0;main.post(tick);
 while(scanRunning&&!cancelled)Thread.sleep(500);if(cancelled||paused(this))return;
 HashSet<String> attempted=new HashSet<>();while(!cancelled&&!paused(this)){while(scanRunning&&!cancelled)Thread.sleep(500);ArrayList<Item> list=list();queued=Math.max(queued,completed+failed+list.size());boolean more=false;for(Item item:list){if(cancelled||paused(this)||Thread.currentThread().isInterrupted())break;if(!selected(this).contains(item.f.getAbsolutePath()))continue;String k=IndexStore.key(item.f);if(!attempted.add(k))continue;more=true;PdfIndex ix=new PdfIndex(this,item.f,item.pages);if(ix.finished&&ix.outlineFinished){completed++;select(this,item.f.getAbsolutePath(),false);continue;}active=ix;activeKey=ix.key;activeName=item.f.getName();activeTotal=ix.total;activePage=ix.done;
 if(!ix.outlineFinished)ix.buildOutline();if(!cancelled&&!ix.cancelled)ix.build();ix.refreshState();if(cancelled)break;boolean removed=ix.cancelled;if(!removed&&ix.finished&&ix.outlineFinished){completed++;active=null;select(this,item.f.getAbsolutePath(),false);}else if(!removed)failed++;else attempted.remove(k);active=null;activeKey="";activeName="";activePage=activeTotal=0;}if(!more)break;}
 success=!cancelled&&!paused(this);summary=success?(completed+" selected PDFs indexed"+(failed>0?" • "+failed+" incomplete":"")):"Paused • progress saved";
 }catch(InterruptedException ignored){Thread.currentThread().interrupt();}catch(Exception|OutOfMemoryError e){summary="Indexing interrupted • reopen app to resume";}finally{if(wake!=null&&wake.isHeld())wake.release();active=null;activeKey="";activeName="";activePage=activeTotal=0;running=false;main.removeCallbacks(tick);main.post(()->{submitted=false;stopForeground(STOP_FOREGROUND_REMOVE);stopSelfResult(latestStart);});}}
 @Override public void onDestroy(){cancelled=true;PdfIndex ix=active;if(ix!=null)ix.cancelled=true;main.removeCallbacks(tick);if(paused(this))summary="Paused • saved progress";super.onDestroy();}
}
