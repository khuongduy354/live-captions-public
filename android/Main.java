package local.fedora.captions;
import android.app.*;
import android.content.*;
import android.media.projection.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.provider.Settings;
import android.net.Uri;
public class Main extends Activity {
 LinearLayout box;
 Spinner src,dst;
 TextView hostLabel;
 void chooseServer(){
  startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),4);
 }
 void importServer(Uri uri){
  try(java.io.InputStream in=getContentResolver().openInputStream(uri)){
   java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
   byte[] buf=new byte[1024];
   int count;
   while((count=in.read(buf))!=-1){
    if(bytes.size()+count>16384)throw new java.io.IOException();
    bytes.write(buf,0,count);
   }
   org.json.JSONObject obj=new org.json.JSONObject(bytes.toString("UTF-8"));
   String host=obj.getString("host"),pem=obj.getString("certificate");
   Server.verify(host,pem);
   new AlertDialog.Builder(this).setTitle("Use "+host+"?")
    .setMessage("Only accept settings from your own server. Playback audio will go to this address over Tailscale.")
    .setNegativeButton("Cancel",null).setPositiveButton("Save",(dialog,which)->{
      stopService(new Intent(this,Capture.class));
      getPreferences(0).edit().putString("host",host).putString("pem",pem).apply();
      hostLabel.setText(host);
    }).show();
  }catch(Exception e){Toast.makeText(this,"Choose a valid live-captions.json from your server.",Toast.LENGTH_LONG).show();}
 }
 String[] codes={"en","vi","ja","zh","off"};
 void label(String text,int size){
  TextView v=new TextView(this);v.setText(text);v.setTextSize(size);v.setPadding(0,24,0,12);box.addView(v);
 }
 Spinner choice(boolean target){
  Spinner s=new Spinner(this);
  String[] names={"English","Tiếng Việt","日本語","中文",target?"Captions only":"Auto-detect"};
  s.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,names));
  s.setSelection(getPreferences(0).getInt(target?"dst":"src",target?1:4));box.addView(s);return s;
 }
 void button(String text, View.OnClickListener listener){
  Button b=new Button(this);b.setText(text);b.setOnClickListener(listener);box.addView(b);
 }
 public void onCreate(Bundle b){
  super.onCreate(b);
  ScrollView scroll=new ScrollView(this);box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
  box.setPadding(52,110,52,110);scroll.addView(box);setContentView(scroll);
  label("Live Captions",30);
  label("Connect Tailscale. Import your server settings once. Only playback audio is sent.",16);
  hostLabel=new TextView(this);
  hostLabel.setText(getPreferences(0).getString("host","No server selected"));
  hostLabel.setTextSize(18);box.addView(hostLabel);
  button("Import server settings",v->chooseServer());
  label("Video language",14);src=choice(false);label("Translate into",14);dst=choice(true);
  label("Allow audio and display over apps. Choose Entire screen when Android asks. Then play your video. Drag captions to move.",15);
  button("Start captions",v->start());
  button("Stop captions",v->stopService(new Intent(this,Capture.class)));
 }
 void start(){
  if(!getPreferences(0).contains("host")){chooseServer();return;}
  if(checkSelfPermission("android.permission.RECORD_AUDIO")!=0){requestPermissions(new String[]{"android.permission.RECORD_AUDIO"},1);return;}
  if(!Settings.canDrawOverlays(this)){startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())),3);return;}
  getPreferences(0).edit().remove("code").putInt("src",src.getSelectedItemPosition()).putInt("dst",dst.getSelectedItemPosition()).apply();
  stopService(new Intent(this,Capture.class));
  startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(),2);
 }
 public void onRequestPermissionsResult(int req,String[] permissions,int[] results){
  super.onRequestPermissionsResult(req,permissions,results);
  if(req==1 && results.length>0 && results[0]==0)start();
 }
 public void onActivityResult(int req,int result,Intent data){
  super.onActivityResult(req,result,data);
  if(req==4 && result==RESULT_OK && data!=null)importServer(data.getData());
  if(req==3 && Settings.canDrawOverlays(this))start();
  if(req==2 && result==RESULT_OK && data!=null)
   startForegroundService(new Intent(this,Capture.class).putExtra("data",data)
    .putExtra("host",getPreferences(0).getString("host",""))
    .putExtra("pem",getPreferences(0).getString("pem",""))
    .putExtra("src",src.getSelectedItemPosition()==4?"auto":codes[src.getSelectedItemPosition()]).putExtra("dst",codes[dst.getSelectedItemPosition()]));
 }
}
