package com.medlibrary.app;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;

final class PdfCanvas extends View {
 interface Callback {void zoom(float z);void tap(int page);void turn(int delta);}
 static final class Link {final RectF rect;final int page;Link(RectF r,int p){rect=r;page=p;}}
 final Callback cb;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
 final RectF dst=new RectF();Bitmap image;List<Link> links=Collections.emptyList();float zoom=1,ox=0,oy=0;boolean multi=false;
 final ScaleGestureDetector scale;final GestureDetector gesture;
 PdfCanvas(Context ctx,Callback c){super(ctx);cb=c;setBackgroundColor(0xff0b1118);setLayerType(View.LAYER_TYPE_HARDWARE,null);
 scale=new ScaleGestureDetector(ctx,new ScaleGestureDetector.SimpleOnScaleGestureListener(){public boolean onScale(ScaleGestureDetector d){zoomAt(d.getScaleFactor(),d.getFocusX(),d.getFocusY());return true;}});
 gesture=new GestureDetector(ctx,new GestureDetector.SimpleOnGestureListener(){public boolean onDown(MotionEvent e){return true;}public boolean onSingleTapConfirmed(MotionEvent e){if(multi)return true;layoutRect();if(dst.contains(e.getX(),e.getY())){float x=(e.getX()-dst.left)/dst.width(),y=(e.getY()-dst.top)/dst.height();for(Link l:links)if(l.rect.contains(x,y)){cb.tap(l.page);return true;}}cb.tap(-1);return true;}public boolean onDoubleTap(MotionEvent e){if(zoom>1.05f)reset();else zoomAt(2.2f,e.getX(),e.getY());return true;}public boolean onScroll(MotionEvent e1,MotionEvent e2,float dx,float dy){if(!multi&&!scale.isInProgress()){ox-=dx;oy-=dy;clamp();invalidate();}return true;}public boolean onFling(MotionEvent a,MotionEvent b,float vx,float vy){if(!multi&&zoom<=1.05f&&a!=null&&b!=null&&Math.abs(vx)>Math.abs(vy)*1.5&&Math.abs(b.getX()-a.getX())>60)cb.turn(vx<0?1:-1);return true;}});
 }
 void setPage(Bitmap b,List<Link> l,int theme){image=b;links=l;paint.setColorFilter(theme==2?new ColorMatrixColorFilter(new float[]{-.85f,0,0,0,235,0,-.85f,0,0,235,0,0,-.85f,0,235,0,0,0,1,0}):theme==1?new ColorMatrixColorFilter(new float[]{.98f,0,0,0,0,0,.92f,0,0,0,0,0,.79f,0,0,0,0,0,1,0}):null);clamp();invalidate();}
 void clearPage(){image=null;links=Collections.emptyList();invalidate();}
 void reset(){zoom=1;ox=oy=0;clamp();cb.zoom(zoom);invalidate();}
 void zoomBy(float f){zoomAt(f,getWidth()/2f,getHeight()/2f);}
 private float base(){return image==null?1:Math.min((float)getWidth()/image.getWidth(),(float)getHeight()/image.getHeight());}
 private void layoutRect(){if(image==null)return;float w=image.getWidth()*base()*zoom,h=image.getHeight()*base()*zoom;dst.set((getWidth()-w)/2+ox,(getHeight()-h)/2+oy,(getWidth()+w)/2+ox,(getHeight()+h)/2+oy);}
 private void clamp(){if(image==null)return;float w=image.getWidth()*base()*zoom,h=image.getHeight()*base()*zoom;float mx=Math.max(0,(w-getWidth())/2),my=Math.max(0,(h-getHeight())/2);ox=Math.max(-mx,Math.min(mx,ox));oy=Math.max(-my,Math.min(my,oy));layoutRect();}
 private void zoomAt(float f,float x,float y){if(image==null)return;float old=zoom;zoom=Math.max(1,Math.min(6,zoom*f));float ratio=zoom/old;ox=(ox+getWidth()/2f-x)*ratio-getWidth()/2f+x;oy=(oy+getHeight()/2f-y)*ratio-getHeight()/2f+y;clamp();cb.zoom(zoom);invalidate();}
 @Override protected void onSizeChanged(int w,int h,int ow,int oh){clamp();}
 @Override protected void onDraw(Canvas c){super.onDraw(c);if(image!=null&&!image.isRecycled()){layoutRect();c.drawBitmap(image,null,dst,paint);}}
 @Override public boolean onTouchEvent(MotionEvent e){if(e.getActionMasked()==MotionEvent.ACTION_DOWN)multi=false;if(e.getPointerCount()>1||e.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN)multi=true;scale.onTouchEvent(e);if(!multi)gesture.onTouchEvent(e);else if(e.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN){MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);gesture.onTouchEvent(cancel);cancel.recycle();}return true;}
}
