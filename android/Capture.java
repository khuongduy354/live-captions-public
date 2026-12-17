package local.fedora.captions;
import android.app.*;
import android.content.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import javax.net.ssl.*;
import java.security.KeyStore;

import java.util.concurrent.*;
import org.json.JSONObject;

public class Capture extends Service {
 private SSLSocketFactory sockets;
 SSLSocketFactory factory(Intent intent) throws Exception {
  KeyStore ks=KeyStore.getInstance(KeyStore.getDefaultType());
  ks.load(null,null);
  ks.setCertificateEntry("server",Server.verify(intent.getStringExtra("host"),intent.getStringExtra("pem")));
  TrustManagerFactory tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
  tm.init(ks);
  SSLContext ctx=SSLContext.getInstance("TLS");ctx.init(null,tm.getTrustManagers(),null);
  return ctx.getSocketFactory();
 }
 MediaProjection projection;
 AudioRecord recorder;
 WindowManager wm;
 TextView overlay;
 Handler main=new Handler(Looper.getMainLooper());
 volatile boolean active;
 volatile HttpURLConnection connection;
 ExecutorService uploads=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(1),new ThreadPoolExecutor.DiscardOldestPolicy());
 public IBinder onBind(Intent i){return null;}
 public int onStartCommand(Intent i,int flags,int id){
  if(i!=null && "stop".equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
  if(active || i==null)return START_NOT_STICKY;
  try{
   sockets=factory(i);
   NotificationManager n=getSystemService(NotificationManager.class);
   n.createNotificationChannel(new NotificationChannel("audio","Playback captions",NotificationManager.IMPORTANCE_LOW));
   PendingIntent stop=PendingIntent.getService(this,0,new Intent(this,Capture.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
   startForeground(1,new Notification.Builder(this,"audio").setContentTitle("Captioning playback on your server")
     .setSmallIcon(android.R.drawable.ic_media_play).setOngoing(true).addAction(0,"Stop",stop).build());
   Intent data=i.getParcelableExtra("data");
   projection=getSystemService(MediaProjectionManager.class).getMediaProjection(Activity.RESULT_OK,data);
   projection.registerCallback(new MediaProjection.Callback(){public void onStop(){stopSelf();}},main);
   AudioPlaybackCaptureConfiguration cfg=new AudioPlaybackCaptureConfiguration.Builder(projection)
      .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build();
   AudioFormat fmt=new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build();
   recorder=new AudioRecord.Builder().setAudioFormat(fmt).setBufferSizeInBytes(Math.max(64000,AudioRecord.getMinBufferSize(16000,16,2)*4)).setAudioPlaybackCaptureConfig(cfg).build();
   wm=getSystemService(WindowManager.class);
   overlay=new TextView(this);overlay.setTextColor(0xffffffff);overlay.setTextSize(17);overlay.setGravity(Gravity.CENTER);
   overlay.setBackgroundColor(0xd9101722);overlay.setPadding(24,12,24,12);overlay.setMaxLines(7);
   overlay.setText("Waiting for playback  ·  Drag to move");
   WindowManager.LayoutParams p=new WindowManager.LayoutParams(-1,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,android.graphics.PixelFormat.TRANSLUCENT);
   p.gravity=Gravity.BOTTOM;p.y=140;
   overlay.setOnTouchListener(new View.OnTouchListener(){
    float start;int base;
    public boolean onTouch(View v,MotionEvent e){
     if(e.getAction()==0){start=e.getRawY();base=p.y;}
     if(e.getAction()==2){p.y=Math.max(0,Math.min(getResources().getDisplayMetrics().heightPixels-v.getHeight(),base+(int)(start-e.getRawY())));wm.updateViewLayout(v,p);}
     return true;
    }});
   wm.addView(overlay,p);
   recorder.startRecording();active=true;
   new Thread(()->readAudio(i)).start();
  }catch(Exception e){Toast.makeText(this,"Capture failed. Check permissions and try again.",Toast.LENGTH_LONG).show();stopSelf();}
  return START_NOT_STICKY;
 }
 void readAudio(Intent i){
  ByteArrayOutputStream buf=new ByteArrayOutputStream();
  byte[] frame=new byte[3200];int silence=0;
  try{
   while(active){
    int n=recorder.read(frame,0,frame.length);
    if(n<=0)break;
    int peak=0;
    for(int k=0;k+1<n;k+=2)peak=Math.max(peak,Math.abs((frame[k]&255)+(frame[k+1]<<8)));
    silence=peak<175?silence+1:0;
    if(silence>0 && buf.size()==0)continue;
    buf.write(frame,0,n);
    if(buf.size()>=96000 || (silence>=3 && buf.size()>=32000)){
     byte[] data=buf.toByteArray();buf.reset();
     uploads.execute(()->send(i,data));
    }
   }
  }finally{if(active)main.post(()->stopSelf());}
 }
 Runnable clear=()->{if(active)overlay.setVisibility(View.GONE);};
 void show(String s){
  main.post(()->{if(active){main.removeCallbacks(clear);overlay.setVisibility(View.VISIBLE);overlay.setText(s);main.postDelayed(clear,7000);}});
 }
 // Only the newest clip is captioned. Older audio helps Whisper identify the language.
 byte[] history=new byte[0];
 long lastClip;
 void send(Intent i,byte[] data){
  if(!active)return;
  try{
   String context="";
   if("auto".equals(i.getStringExtra("src"))){
    long now=SystemClock.elapsedRealtime();
    if(now-lastClip>7000)history=new byte[0];
    lastClip=now;
    context="&context="+history.length;
    byte[] combined=java.util.Arrays.copyOf(history,history.length+data.length);
    System.arraycopy(data,0,combined,history.length,data.length);
    history=java.util.Arrays.copyOfRange(combined,Math.max(0,combined.length-160000),combined.length);
    data=combined;
   }
   HttpURLConnection c=(HttpURLConnection)new URL("https://"+i.getStringExtra("host")+":8765/v1/caption?src="+i.getStringExtra("src")+"&dst="+i.getStringExtra("dst")+context).openConnection();
   ((HttpsURLConnection)c).setSSLSocketFactory(sockets);connection=c;c.setInstanceFollowRedirects(false);c.setConnectTimeout(4000);c.setReadTimeout(25000);c.setDoOutput(true);c.setFixedLengthStreamingMode(data.length);
   c.setRequestProperty("Content-Type","application/octet-stream");
   try(OutputStream out=c.getOutputStream()){out.write(data);}
   if(c.getResponseCode()==429)return;
   try(BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(),"UTF-8"))){
    JSONObject obj=new JSONObject(r.readLine());
    String a=obj.getString("text"),b=obj.getString("translation");
    if(!a.isEmpty())show(b.isEmpty()?a:a+"\n"+b);
   }
  }catch(Exception e){show("Check Tailscale and server settings");}
  finally{if(connection!=null)connection.disconnect();}
 }
 public void onDestroy(){
  active=false;main.removeCallbacksAndMessages(null);uploads.shutdownNow();
  if(connection!=null)connection.disconnect();
  if(recorder!=null){try{recorder.stop();}catch(Exception ignored){}recorder.release();}
  if(projection!=null)projection.stop();
  if(overlay!=null && overlay.isAttachedToWindow())wm.removeView(overlay);
  super.onDestroy();
 }
}
